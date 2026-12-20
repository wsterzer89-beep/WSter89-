
package de.dokumentenpilot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Build
import android.system.Os
import android.system.OsConstants
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

object OcrHilfe {
    internal data class Ergebnis(val text: String, val unvollstaendig: Boolean)
    // A timed-out ML Kit task may still be borrowing its bitmap while local OCR runs.
    private var ausstehendeErkennung: Task<Text>? = null

    @Synchronized
    fun alteTempDateienEntfernen(context: Context) {
        context.cacheDir.listFiles()?.filter {
            it.isFile && it.name.startsWith("ocr_") && it.name.endsWith(".pdf")
        }?.forEach { it.delete() }
    }

    @Synchronized
    fun textAusPdf(context: Context, pdfDaten: ByteArray): String =
        textAusPdf(context, pdfDaten, mlKitAktiv = true).text

    @androidx.annotation.VisibleForTesting
    @Synchronized
    internal fun textAusPdfNurLokal(context: Context, pdfDaten: ByteArray): String =
        textAusPdf(context, pdfDaten, mlKitAktiv = false, textebene = false).text

    @Synchronized
    internal fun textAusPdfMitFortschritt(context: Context, pdfDaten: ByteArray,
                                        fortschritt: (Int, Int) -> Unit): Ergebnis =
        textAusPdf(context, pdfDaten, mlKitAktiv = true, fortschritt = fortschritt)

    // A prior ML Kit timeout must never select a different engine for the same request.
    @Synchronized
    internal fun textAusAnforderung(context: Context, pdf: ByteArray, pruefen: () -> Unit): Ergebnis =
        textAusPdf(context, pdf, mlKitAktiv = false, fortschritt = { _, _ -> pruefen() })

    @Synchronized
    internal fun textAusPdfFortsetzen(
        context: Context, pdf: ByteArray, stand: OcrZwischenstand,
        verarbeiten: (Int, Int) -> Unit, vorSpeichern: () -> Unit, gespeichert: (Int, Int) -> Unit
    ): Ergebnis = textAusPdf(context, pdf, mlKitAktiv = true, fortschritt = verarbeiten,
        vorhanden = stand::lesen, seiteSpeichern = { seite, gesamt, text ->
            vorSpeichern()
            stand.speichern(seite, gesamt, text)
            gespeichert(seite, gesamt)
        })

    @Synchronized
    internal fun textAusBlockPdfFortsetzen(
        context: Context, stand: OcrZwischenstand, oeffnen: () -> ParcelFileDescriptor,
        verarbeiten: (Int, Int) -> Unit, vorSpeichern: () -> Unit, gespeichert: (Int, Int) -> Unit
    ): Ergebnis = textAusPdf(context, null, mlKitAktiv = true, fortschritt = verarbeiten,
        vorhanden = stand::lesen, seiteSpeichern = { seite, gesamt, text ->
            vorSpeichern()
            stand.speichern(seite, gesamt, text)
            gespeichert(seite, gesamt)
        }, deskriptorOeffnen = oeffnen)

    @androidx.annotation.VisibleForTesting
    @Synchronized
    internal fun textAusPdfNurRaster(context: Context, pdfDaten: ByteArray): String =
        textAusPdf(context, pdfDaten, mlKitAktiv = true, textebene = false).text

    private fun textAusPdf(context: Context, pdfDaten: ByteArray?, mlKitAktiv: Boolean,
                           textebene: Boolean = true, fortschritt: (Int, Int) -> Unit = { _, _ -> },
                           vorhanden: (Int, Int) -> String? = { _, _ -> null },
                           seiteSpeichern: (Int, Int, String?) -> Unit = { _, _, _ -> },
                           deskriptorOeffnen: (() -> ParcelFileDescriptor)? = null): Ergebnis {
        val temporaereDatei = if (deskriptorOeffnen == null)
            File.createTempFile("ocr_", ".pdf", context.cacheDir) else null

        val erkannteTexte = StringBuilder()
        var unvollstaendig = false
        var ersterFehler: Exception? = null
        var mlKitVerwenden = mlKitAktiv && ausstehendeErkennung?.isComplete != false
        if (ausstehendeErkennung?.isComplete == true) ausstehendeErkennung = null

        try {
            val dateiDeskriptor = deskriptorOeffnen?.invoke()
                ?: ParcelFileDescriptor.open(checkNotNull(temporaereDatei), ParcelFileDescriptor.MODE_READ_WRITE)
            val renderer = try {
                if (temporaereDatei != null) {
                    check(temporaereDatei.delete())
                    ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(dateiDeskriptor.fileDescriptor))
                        .use { it.write(checkNotNull(pdfDaten)) }
                    Os.lseek(dateiDeskriptor.fileDescriptor, 0, OsConstants.SEEK_SET)
                }
                PdfRenderer(dateiDeskriptor)
            } catch (e: Exception) {
                dateiDeskriptor.close()
                throw e
            }
            renderer.use {
                val eingebettet = if (textebene && pdfDaten != null && Build.VERSION.SDK_INT < 35)
                    PdfTextebene.aeltereAndroidVersionen(context, pdfDaten, renderer.pageCount) else emptyMap()
                    var erkenner: com.google.mlkit.vision.text.TextRecognizer? = null

                    val sprache = when (context.resources.configuration.locales[0].language) {
                        "ar" -> "ara"
                        "ru" -> "rus"
                        "uk" -> "ukr"
                        else -> null
                    }
                    val lokaleOcr = mutableMapOf<String, LokaleSchriftOcr>()
                    try {
                        for (seiteNummer in 0 until renderer.pageCount) {

                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val nummer = seiteNummer + 1
                            val gesamt = renderer.pageCount
                            val indexiert = vorhanden(nummer, gesamt)
                            if (indexiert != null) {
                                erkannteTexte.append(indexiert).append("\n")
                                continue
                            }
                            fortschritt(nummer, gesamt)
                            val seiteBeginn = erkannteTexte.length
                            try {
                            renderer.openPage(seiteNummer).use seitenVerarbeitung@{ seite ->
                                val eingebetteterText = if (textebene && Build.VERSION.SDK_INT >= 35) runCatching {
                                    val inhalte = seite.textContents
                                    val bloecke = inhalte.mapNotNull { inhalt ->
                                        val grenzen = inhalt.bounds.singleOrNull() ?: return@mapNotNull null
                                        OcrLesereihenfolge.Block(inhalt.text, grenzen.left.toInt(), grenzen.top.toInt(),
                                            grenzen.right.toInt(), grenzen.bottom.toInt())
                                    }
                                    val sortiert = if (bloecke.size == inhalte.size && bloecke.size > 1)
                                        OcrLesereihenfolge.sortieren(bloecke, seite.width) else null
                                    sortiert?.joinToString("\n") { it.text } ?: inhalte.joinToString("\n") { it.text }
                                }.getOrDefault("") else eingebettet[seiteNummer].orEmpty()
                                val seitenText = PdfTextebene.gedrehtenTextKorrigieren(eingebetteterText)
                                if (PdfTextebene.nutzbar(seitenText)) {
                                    erkannteTexte.append(seitenText).append("\n")
                                    return@seitenVerarbeitung
                                }

                                val faktor = minOf(2.0, 2400.0 / maxOf(seite.width, seite.height))

                                val bitmap = Bitmap.createBitmap(
                                    (seite.width * faktor).toInt().coerceAtLeast(1),
                                    (seite.height * faktor).toInt().coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888
                                )

                                var aufgabe: Task<Text>? = null
                                try {
                                    bitmap.eraseColor(Color.WHITE)

                                    seite.render(
                                        bitmap,
                                        null,
                                        null,
                                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                    )

                                    val ergebnis = if (mlKitVerwenden) {
                                        try {
                                            val client = erkenner ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                                                .also { erkenner = it }
                                            val task = client.process(InputImage.fromBitmap(bitmap, 0))
                                            aufgabe = task
                                            ausstehendeErkennung = task
                                            Tasks.await(task, 60, TimeUnit.SECONDS)
                                        } catch (fehler: InterruptedException) {
                                            Thread.currentThread().interrupt()
                                            throw fehler
                                        } catch (fehler: Exception) {
                                            if (ersterFehler == null) ersterFehler = fehler
                                            mlKitVerwenden = false
                                            null
                                        }
                                    } else null

                                    var latein = if (ergebnis != null) {
                                        val bloecke = ergebnis.textBlocks.mapNotNull { block ->
                                            block.boundingBox?.let {
                                                OcrLesereihenfolge.Block(block.text, it.left, it.top, it.right, it.bottom)
                                            }
                                        }
                                        val sortiert = if (bloecke.size == ergebnis.textBlocks.size)
                                            OcrLesereihenfolge.sortieren(bloecke, bitmap.width) else null
                                        sortiert?.joinToString("\n\n") { it.text } ?: ergebnis.text
                                    } else {
                                        try {
                                            val lokal = lokaleOcr.getOrPut("deu+eng") {
                                                LokaleSchriftOcr.oeffnen(context, "deu+eng")
                                            }
                                            lokalerLateinText(lokal, bitmap)
                                        } catch (fehler: InterruptedException) {
                                            Thread.currentThread().interrupt()
                                            throw fehler
                                        } catch (fehler: Exception) {
                                            if (ersterFehler == null) ersterFehler = fehler
                                            ""
                                        }
                                    }
                                    if (textebene && ergebnis != null) {
                                        val vorhandeneArten = SynonymKatalog.erkannteArten(latein).toSet()
                                        val eingebetteteArten = SynonymKatalog.erkannteArten(seitenText)
                                        val kurzerText = latein.count { it.isLetter() } < 48 && vorhandeneArten.size < 2
                                        if (kurzerText || !vorhandeneArten.containsAll(eingebetteteArten)) {
                                            val ergaenzung = try {
                                                val lokal = lokaleOcr.getOrPut("deu+eng") {
                                                    LokaleSchriftOcr.oeffnen(context, "deu+eng")
                                                }
                                                lokalerLateinText(lokal, bitmap)
                                            } catch (fehler: InterruptedException) {
                                                throw fehler
                                            } catch (_: Exception) {
                                                ""
                                            }
                                            if (!vorhandeneArten.containsAll(SynonymKatalog.erkannteArten(ergaenzung))) {
                                                latein = listOf(latein, ergaenzung).filter { it.isNotBlank() }
                                                    .distinct().joinToString("\n")
                                            }
                                        }
                                    }
                                    val strukturierteListe = UnterlagenErkennung.listenpunkteErkennen(latein).size >= 2
                                    val lateinArten = SynonymKatalog.erkannteArten(latein)
                                    val lateinBuchstaben = latein.count { it.isLetter() }
                                    // A Latin result does not rule out other scripts on the same page.
                                    val kandidaten = (listOfNotNull(sprache) + listOf("ara", "rus", "ukr")).distinct()
                                    // Structured Latin lists already suppress supplemental script lines.
                                    // Preserve the existing fallback for non-Latin locales and weak Latin results.
                                    val aktiveKandidaten = if (strukturierteListe && sprache == null && lateinBuchstaben >= 20)
                                        emptyList() else kandidaten
                                    val schriftTexte = mutableMapOf<Character.UnicodeScript, Pair<Int, String>>()
                                    var besterText = latein
                                    var besteAnzahl = lateinBuchstaben
                                    var besteArten = lateinArten.size
                                    for (modell in aktiveKandidaten) {
                                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                        val (engine, text) = try {
                                            val lokal = lokaleOcr.getOrPut(modell) { LokaleSchriftOcr.oeffnen(context, modell) }
                                            lokal to lokal.text(bitmap)
                                        } catch (fehler: InterruptedException) {
                                            Thread.currentThread().interrupt()
                                            throw fehler
                                        } catch (fehler: Exception) {
                                            // An optional model must not discard other OCR results.
                                            continue
                                        }
                                        val bewertung = OcrBewertung.bewertung(text, modell, engine.letzteKonfidenz)
                                        val schrift = if (modell == "ara") Character.UnicodeScript.ARABIC else Character.UnicodeScript.CYRILLIC
                                        val schriftZeilen = text.lineSequence().filter { zeile ->
                                            val buchstaben = zeile.filter { it.isLetter() }
                                            val passend = buchstaben.count { Character.UnicodeScript.of(it.code) == schrift }
                                            passend >= 4 && passend * 2 >= buchstaben.length
                                        }.joinToString("\n")
                                        if (schriftZeilen.isNotBlank() &&
                                            (engine.letzteKonfidenz + 1) > (schriftTexte[schrift]?.first ?: 0)) {
                                            schriftTexte[schrift] = (engine.letzteKonfidenz + 1) to schriftZeilen
                                        }
                                        val erkannteArten = SynonymKatalog.erkannteArten(text).size
                                        if ((sprache != null || lateinBuchstaben < 20) && engine.letzteKonfidenz >= 50 && bewertung > 0 &&
                                            (erkannteArten > besteArten || (erkannteArten == besteArten && bewertung > besteAnzahl))) {
                                            besterText = text
                                            besteAnzahl = bewertung
                                            besteArten = erkannteArten
                                        }
                                    }
                                    val beginn = erkannteTexte.length
                                    erkannteTexte.append(besterText.ifBlank { seitenText })
                                    if (besterText.isNotBlank() &&
                                        !SynonymKatalog.erkannteArten(besterText).containsAll(SynonymKatalog.erkannteArten(seitenText))) {
                                        erkannteTexte.append("\n").append(seitenText)
                                    }
                                    // Keep the Latin result if the selected model lost known document families.
                                    if (!SynonymKatalog.erkannteArten(besterText).containsAll(lateinArten)) {
                                        val vorhandeneZeilen = besterText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                                        val ergaenzung = latein.lineSequence().filter { it.trim() !in vorhandeneZeilen }.joinToString("\n")
                                        if (ergaenzung.isNotBlank()) erkannteTexte.append("\n").append(ergaenzung)
                                    }
                                    // Preserve structured Latin checklists without appending competing OCR lines.
                                    for ((schrift, kandidat) in schriftTexte) {
                                        if (strukturierteListe) break
                                        if (besterText.none { Character.UnicodeScript.of(it.code) == schrift && it.isLetter() }) {
                                            erkannteTexte.append("\n").append(kandidat.second)
                                        }
                                    }

                                    if ((beginn until erkannteTexte.length).none { erkannteTexte[it].isLetterOrDigit() }) {
                                        unvollstaendig = true
                                    }
                                    erkannteTexte.append("\n")

                                } finally {
                                    val task = aufgabe
                                    if (task?.isComplete == true && ausstehendeErkennung === task) {
                                        ausstehendeErkennung = null
                                    }
                                    if (task != null && !task.isComplete) {
                                        task.addOnCompleteListener(Executor { it.run() }) { bitmap.recycle() }
                                    } else {
                                        bitmap.recycle()
                                    }
                                }
                            }
                            } catch (e: InterruptedException) {
                                throw e
                            } catch (e: Exception) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                erkannteTexte.setLength(seiteBeginn)
                                if (ersterFehler == null) ersterFehler = e
                            }
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val text = erkannteTexte.substring(seiteBeginn).trim()
                                .takeIf { wert -> wert.any(Char::isLetterOrDigit) }
                            if (text == null) unvollstaendig = true
                            seiteSpeichern(nummer, gesamt, text)
                        }
                    } finally {
                        try {
                            lokaleOcr.values.forEach { it.close() }
                        } finally {
                            erkenner?.close()
                        }
                    }
            }
        } finally {
            temporaereDatei?.delete()
        }

        val text = erkannteTexte.toString().trim().also {
            if (it.none(Char::isLetterOrDigit)) {
                ersterFehler?.let { fehler -> throw fehler }
                throw IllegalStateException("Kein Text im PDF erkannt")
            }
        }
        return Ergebnis(text, unvollstaendig)
    }
    private fun lokalerLateinText(engine: LokaleSchriftOcr, bitmap: Bitmap): String {
        var bester = ""
        var bestePunkte = 0
        for (winkel in listOf(0f, 90f, 180f, 270f)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val ausgerichtet = if (winkel == 0f) bitmap else Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(winkel) }, false
            )
            val text = try {
                engine.text(ausgerichtet)
            } finally {
                if (ausgerichtet !== bitmap) ausgerichtet.recycle()
            }
            val konfidenz = engine.letzteKonfidenz
            val buchstaben = text.count { it.isLetter() }
            val arten = SynonymKatalog.erkannteArten(text).size
            val punkte = konfidenz * buchstaben.coerceAtMost(100) + arten * 1000
            if (punkte > bestePunkte) {
                bester = text
                bestePunkte = punkte
            }
            if (konfidenz >= 70 && (arten >= 2 || buchstaben >= 30)) break
        }
        return bester
    }
}

