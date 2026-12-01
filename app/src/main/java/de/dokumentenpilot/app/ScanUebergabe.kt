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
        fun oeffnen(vorschau: (ByteArray) -> android.graphics.Bitmap): ExternerImport.Datei {
            val schluessel = checkNotNull(key)
            val pdf = ByteArray(groesse)
            try {
                var position = 0
                for ((index, block) in verschluesselt.withIndex()) {
                    val klar = ArchivKryptografie.entschluesseln(block, schluessel, blockNummer(index))
                    try {
                        klar.copyInto(pdf, position)
                        position += klar.size
                    } finally { klar.fill(0) }
                }
                check(position == groesse)
                return ExternerImport.Datei(id, name, pdf, vorschau(pdf))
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

            fun erstellen(datei: ExternerImport.Datei): Versiegelt {
                val bloecke = mutableListOf<ByteArray>()
                return try {
                    val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                    for ((index, offset) in (datei.pdf.indices step BLOCK).withIndex()) {
                        val klar = datei.pdf.copyOfRange(offset, minOf(offset + BLOCK, datei.pdf.size))
                        try { bloecke.add(ArchivKryptografie.verschluesseln(klar, key, blockNummer(index))) }
                        finally { klar.fill(0) }
                    }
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
    private val seiten: Int?,
    private val pdfUri: Boolean?
) {
    enum class Phase(val code: String) {
        START("01"), RESULTAT("02"), URI("03"), PDF("04"), PUFFER("05"),
        VORSCHAU("06"), ARCHIV("07"), ABGELAUFEN("08")
    }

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
        append("Exception=${fehler?.javaClass?.simpleName ?: "keine"}")
    }
}
