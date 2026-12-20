package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.os.SystemClock
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors

/** Exports a snapshot of own archive IDs. Picker return only copies a previously authorized ZIP. */
internal class MappenZipExport(
    private val activity: Activity,
    private val fenster: AssistentFenster,
    private val quellDatei: (String) -> File,
    private val entschluesseln: (String) -> ByteArray
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var lauf: CancellationSignal? = null
    private var dialog: AlertDialog? = null
    private var zip: File? = null
    private var pickerOffen = false
    private var kopieren: CancellationSignal? = null
    private var geschlossen = false

    fun starten(mappenname: String, dokumente: List<Pair<String, String>>, speichern: Boolean) {
        if (geschlossen || !fenster.erlaubt() || pickerOffen || lauf != null ||
            zip != null || kopieren != null || dokumente.isEmpty()) return
        val signal = CancellationSignal()
        lauf = signal
        val anzeige = arbeitsdialog(signal)
        val app = activity.applicationContext
        val auswahl = dokumente.distinctBy { it.first }
        worker.execute {
            var datei: File? = null
            val fehler = try {
                signal.throwIfCanceled()
                val groesse = auswahl.fold(1024L * 1024) { summe, (id, _) ->
                    signal.throwIfCanceled()
                    val quelle = quellDatei(id)
                    check(quelle.isFile)
                    val laenge = quelle.length()
                    Math.addExact(summe, Math.addExact(laenge + laenge / 500, 1024))
                }
                if (app.cacheDir.usableSpace < groesse) throw PlatzFehlt()
                val ziel = TemporaerePdfFreigabe.neueDatei(app, "zip_versand", MappenZip.dateiname(mappenname, activity.getString(R.string.folder_zip_filename)))
                datei = ziel
                val eintraege = auswahl.map { (id, titel) ->
                    MappenZip.Dokument(titel) {
                        signal.throwIfCanceled()
                        val daten = entschluesseln(id)
                        object : ByteArrayInputStream(daten) {
                            override fun close() { daten.fill(0) }
                        }
                    }
                }
                var letzterStand = 0L
                MappenZip.schreiben(ziel.outputStream().buffered(), eintraege, signal::throwIfCanceled) { anzahl, bytes ->
                    val jetzt = SystemClock.elapsedRealtime()
                    if (anzahl == eintraege.size || jetzt - letzterStand >= 150) {
                        letzterStand = jetzt
                        main.post {
                            if (lauf === signal && !signal.isCanceled && fenster.erlaubt())
                                anzeige.setMessage(activity.getString(R.string.folder_zip_progress, anzahl,
                                    eintraege.size, groesseFormatieren(bytes)))
                        }
                    }
                }
                signal.throwIfCanceled()
                null
            } catch (_: PlatzFehlt) {
                R.string.folder_zip_no_space
            } catch (_: OperationCanceledException) {
                null
            } catch (_: Exception) {
                R.string.folder_zip_failed
            }
            main.post {
                if (lauf !== signal || signal.isCanceled || fehler != null || !fenster.erlaubt()) {
                    datei?.let { TemporaerePdfFreigabe.verwerfen(app, it) }
                    if (lauf === signal) {
                        lauf = null
                        dialog?.dismiss()
                        dialog = null
                        if (!signal.isCanceled && fehler != null && fenster.erlaubt()) meldung(fehler)
                    }
                } else {
                    lauf = null
                    dialog?.dismiss()
                    dialog = null
                    datei?.let { bestaetigen(it, speichern) }
                }
            }
        }
    }

    private fun arbeitsdialog(signal: CancellationSignal, fuerSpeichern: Boolean = false): AlertDialog {
        val anzeige = AlertDialog.Builder(activity)
            .setTitle(R.string.folder_zip_title)
            .setMessage(R.string.folder_zip_working)
            .setNegativeButton(android.R.string.cancel) { _, _ -> signal.cancel() }
            .setOnCancelListener { signal.cancel() }
            .create()
        if (fuerSpeichern) {
            // Only the progress of the already authorized export is shown over a locked archive.
            anzeige.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            anzeige.show()
        } else fenster.zeigen(anzeige)
        dialog = anzeige
        return anzeige
    }

    private fun bestaetigen(datei: File, speichern: Boolean) {
        zip = datei
        // Only a private cache file exists until the user confirms an external destination.
        main.postDelayed({
            if (zip == datei) verwerfen()
        }, 120_000L)
        val fensterDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.folder_zip_title)
            .setMessage(activity.getString(R.string.folder_zip_size,
                groesseFormatieren(datei.length())))
            .setPositiveButton(if (speichern) R.string.folder_zip_save else R.string.folder_zip_share) { _, _ ->
                if (zip != datei || !fenster.erlaubt()) {
                    verwerfen()
                } else if (speichern) {
                    try {
                        pickerOffen = true
                        @Suppress("DEPRECATION")
                        activity.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/zip"
                            putExtra(Intent.EXTRA_TITLE, datei.name)
                        }, ANFRAGE)
                    } catch (_: Exception) {
                        pickerOffen = false
                        verwerfen()
                        meldung(R.string.folder_zip_failed)
                    }
                } else {
                    try {
                        val uri = TemporaerePdfFreigabe.freigeben(activity, datei, LESEFREIGABE_MS)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newRawUri(datei.name, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        activity.startActivity(Intent.createChooser(intent, null))
                        zip = null
                    } catch (_: Exception) {
                        verwerfen()
                        meldung(R.string.folder_zip_failed)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        fensterDialog.setOnDismissListener {
            if (dialog === fensterDialog) dialog = null
            if (!pickerOffen && zip == datei) verwerfen()
        }
        dialog = fenster.zeigen(fensterDialog)
    }

    fun ergebnis(request: Int, result: Int, daten: Intent?): Boolean {
        if (request != ANFRAGE) return false
        val uri = daten?.data?.takeIf {
            result == Activity.RESULT_OK && it.scheme == "content" &&
                DocumentsContract.isDocumentUri(activity, it)
        }
        if (!pickerOffen) {
            // A recreated activity has no export state. Clean up the system picker's new target.
            if (uri != null && !geschlossen) worker.execute {
                val entfernt = zielEntfernen(uri)
                main.post { if (!geschlossen && !entfernt) meldung(R.string.folder_zip_partial) }
            }
            return true
        }
        pickerOffen = false
        val datei = zip
        zip = null
        if (uri == null) {
            datei?.let { TemporaerePdfFreigabe.verwerfen(activity, it) }
            if (result == Activity.RESULT_OK) meldung(R.string.folder_zip_failed)
            return true
        }
        val signal = CancellationSignal()
        kopieren = signal
        val app = activity.applicationContext
        val laenge = datei?.length() ?: 0L
        activity.window.decorView.post {
            if (kopieren === signal && !geschlossen && !activity.isFinishing && !activity.isDestroyed)
                arbeitsdialog(signal, fuerSpeichern = true)
        }
        worker.execute {
            val erfolgreich = try {
                checkNotNull(datei)
                signal.throwIfCanceled()
                val descriptor = checkNotNull(app.contentResolver.openFileDescriptor(uri, "w", signal))
                signal.setOnCancelListener { runCatching { descriptor.close() } }
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { ausgabe ->
                    datei.inputStream().use { quelle ->
                        var zuletzt = 0L
                        MappenZip.kopieren(quelle, ausgabe, laenge, signal::throwIfCanceled) { bytes ->
                            val jetzt = SystemClock.elapsedRealtime()
                            if (bytes == laenge || jetzt - zuletzt >= 150) {
                                zuletzt = jetzt
                                main.post {
                                    if (kopieren === signal && !signal.isCanceled) dialog?.setMessage(
                                        activity.getString(R.string.folder_zip_copy_progress,
                                            groesseFormatieren(bytes), groesseFormatieren(laenge)))
                                }
                            }
                        }
                    }
                }
                true
            } catch (_: Exception) {
                false
            } finally {
                signal.setOnCancelListener(null)
                datei?.let { TemporaerePdfFreigabe.verwerfen(app, it) }
            }
            val teilDateiEntfernt = erfolgreich || zielEntfernen(uri)
            main.post {
                if (kopieren === signal) {
                    kopieren = null
                    dialog?.dismiss()
                    dialog = null
                    if (!geschlossen && !teilDateiEntfernt) meldung(R.string.folder_zip_partial)
                    else if (!geschlossen && !signal.isCanceled)
                        meldung(if (erfolgreich) R.string.folder_zip_saved else R.string.folder_zip_failed)
                }
            }
        }
        return true
    }

    fun archivVerlassen() {
        lauf?.cancel()
        kopieren?.cancel()
        if (!pickerOffen) verwerfen()
    }

    fun schliessen() {
        geschlossen = true
        lauf?.cancel()
        kopieren?.cancel()
        verwerfen()
        dialog?.dismiss()
        worker.shutdown()
    }

    private fun verwerfen() {
        zip?.let { TemporaerePdfFreigabe.verwerfen(activity, it) }
        zip = null
    }

    private fun zielEntfernen(uri: Uri): Boolean = runCatching {
        DocumentsContract.deleteDocument(activity.contentResolver, uri)
    }.getOrDefault(false)

    private fun groesseFormatieren(bytes: Long): String =
        android.text.BidiFormatter.getInstance(
            activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        ).unicodeWrap(Formatter.formatFileSize(activity, bytes))

    private fun meldung(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private class PlatzFehlt : Exception()

    companion object {
        private const val ANFRAGE = 9047
        private const val LESEFREIGABE_MS = 10 * 60_000L
    }
}
