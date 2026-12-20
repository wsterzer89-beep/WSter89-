package de.dokumentenpilot.app

import android.os.CancellationSignal
import android.os.SystemClock
import java.util.concurrent.CompletableFuture
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Only incoming document bytes are held here. No archive key or plaintext file is used. */
internal class ScanUebergabe(val diagnose: ScanDiagnose) {
    val signal = CancellationSignal()
    val fertig = CompletableFuture<Versiegelt>()
    val verfuegbarBis = SystemClock.elapsedRealtime() + 120_000L

    fun pruefen() {
        signal.throwIfCanceled()
        if (SystemClock.elapsedRealtime() >= verfuegbarBis) throw android.os.OperationCanceledException()
    }

    fun schliessen() {
        fertig.whenComplete { eingang, _ -> eingang?.schliessen() }
        // Provider cancellation may make a remote Binder call.
        if (!fertig.isDone) Thread { signal.cancel() }.start()
    }

    class Versiegelt private constructor(
        private val id: String,
        private val name: String,
        private var verschluesselt: List<ByteArray>,
        private val groesse: Int,
        private var key: SecretKey?
    ) {
        @Synchronized
        fun oeffnen(pruefen: () -> Unit = {}, vorschau: (ByteArray) -> android.graphics.Bitmap): ExternerImport.Datei {
            pruefen()
            val schluessel = checkNotNull(key)
            val pdf = ByteArray(groesse)
            try {
                var position = 0
                for ((index, block) in verschluesselt.withIndex()) {
                    pruefen()
                    val klar = ArchivKryptografie.entschluesseln(block, schluessel, blockNummer(index))
                    try {
                        klar.copyInto(pdf, position)
                        position += klar.size
                    } finally { klar.fill(0) }
                }
                check(position == groesse)
                pruefen()
                val bild = vorschau(pdf)
                try {
                    pruefen()
                    return ExternerImport.Datei(id, name, pdf, bild)
                } catch (e: Exception) {
                    bild.recycle()
                    throw e
                }
            } catch (e: Exception) {
                pdf.fill(0)
                throw e
            } finally { schliessen() }
        }

        @Synchronized
        fun schliessen() {
            key = null
            verschluesselt.forEach { it.fill(0) }
            verschluesselt = emptyList()
        }

        companion object {
            private const val BLOCK = 64 * 1024
            private fun blockNummer(index: Int) = java.nio.ByteBuffer.allocate(Int.SIZE_BYTES).putInt(index).array()

            fun erstellen(datei: ExternerImport.Datei, pruefen: () -> Unit = {}): Versiegelt {
                val bloecke = mutableListOf<ByteArray>()
                return try {
                    pruefen()
                    val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                    for ((index, offset) in (datei.pdf.indices step BLOCK).withIndex()) {
                        pruefen()
                        val klar = datei.pdf.copyOfRange(offset, minOf(offset + BLOCK, datei.pdf.size))
                        try { bloecke.add(ArchivKryptografie.verschluesseln(klar, key, blockNummer(index))) }
                        finally { klar.fill(0) }
                    }
                    pruefen()
                    Versiegelt(datei.id, datei.name, bloecke, datei.pdf.size, key)
                } catch (e: Exception) {
                    bloecke.forEach { it.fill(0) }
                    throw e
                } finally { datei.freigeben() }
            }
        }
    }
}

internal class ScanDiagnose(
    private val version: String,
    private val api: Int,
    private val status: String,
    @Volatile var seiten: Int?,
    @Volatile var pdfUri: Boolean?
) {
    enum class Phase(val code: String) {
        START("01"), RESULTAT("02"), URI("03"), PDF("04"), PUFFER("05"),
        VORSCHAU("06"), ARCHIV("07"), ABGELAUFEN("08")
    }

    enum class Teil(val code: String, val hinweis: String) {
        TARGET("02A", "Scanner-Rückgabe ohne gültiges Importziel"),
        RESULT_OBJECT("02B", "Scanner-Ergebnisobjekt konnte nicht gelesen werden"),
        PDF_URI("02C", "PDF-Angaben konnten nicht gelesen werden"),
        PAGE_URIS("02D", "Seitenangaben konnten nicht gelesen werden"),
        URI_POLICY("02E", "Scanner-URI außerhalb der zulässigen Quellen"),
        PAGE_COUNT("02F", "Scanner meldet eine unzulässige Seitenzahl"),
        PAGE_POLICY("02G", "Seitenliste unvollständig oder nicht zulässig"),
        NO_SOURCE("02H", "Scanner hat keine nutzbare Quelle geliefert"),
        OPEN_STREAM("03A", "Quelldatei konnte nicht geöffnet werden"),
        COPY_STREAM("03B", "Datei konnte nicht vollständig gelesen werden"),
        PDF_VALIDATION("04A", "Format, PDF oder Seitenzahl konnten nicht bestätigt werden"),
        ARCHIVE_WRITE("07A", "Verschlüsselte Archivablage fehlgeschlagen")
    }
    class Fehler(val teil: Teil) : IllegalArgumentException()

    @Volatile var teil: Teil? = null
    @Volatile var phase = Phase.RESULTAT
    @Volatile var zugriff = "offen"
    @Volatile var pdf = "offen"
    @Volatile var archiv = "offen"

    fun bericht(fehler: Throwable?): String = buildString {
        appendLine("DP-SCAN-${phase.code}")
        appendLine("Schritt=${phase.name}")
        appendLine("App=$version")
        appendLine("Android=${android.os.Build.VERSION.RELEASE} (API $api)")
        appendLine("Ergebnis=$status")
        appendLine("Seiten=${seiten ?: "unbekannt"}")
        appendLine("PDF-URI=${pdfUri ?: "unbekannt"}")
        appendLine("Dateizugriff=$zugriff")
        appendLine("PDF-Prüfung=$pdf")
        appendLine("Archivspeicherung=$archiv")
        val ursache = fehler?.cause ?: fehler
        val sub = (fehler as? Fehler)?.teil ?: teil
        appendLine("Untercode=${sub?.code ?: phase.code}")
        appendLine("Exception=${ursache?.javaClass?.simpleName ?: "keine"}")
        appendLine("Hinweis=${sub?.hinweis ?: phase.name}")
        // Stack frame metadata only. Exception or cause messages can contain URIs and paths.
        ursache?.stackTrace?.asSequence()?.filter {
            it.className.startsWith("de.dokumentenpilot.app.") ||
                it.className.startsWith("com.google.mlkit.") ||
                it.className.startsWith("android.content.ContentResolver")
        }?.take(6)?.forEach {
            appendLine("Frame=${it.className}.${it.methodName}:${it.lineNumber}")
        }
    }
}
