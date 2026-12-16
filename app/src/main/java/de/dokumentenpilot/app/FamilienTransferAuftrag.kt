package de.dokumentenpilot.app

import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey

/**
 * In-memory authorization for one download. The caller supplies live peer and archive checks.
 * Being able to receive ciphertext does not imply authorization to publish an archive file.
 */
internal class FamilienTransferAuftrag(
    val peer: String,
    val dokument: String,
    private val monoton: () -> Long,
    private val weiterhinFreigegeben: (String, String) -> Boolean,
    private val archivEntsperrt: () -> Boolean
) : AutoCloseable {
    private val beginn = monoton()
    private val abgebrochen = AtomicBoolean()
    private var bestand: FamilienTransferStaging? = null

    init {
        require(peer.matches(Regex("[0-9a-f]{64}")))
        require(FamilienArchivAustausch.gueltig(dokument))
    }

    private fun pruefen() {
        val jetzt = monoton()
        check(!abgebrochen.get() && jetzt >= beginn && jetzt - beginn < GUELTIGKEIT &&
            runCatching { weiterhinFreigegeben(peer, dokument) }.getOrDefault(false))
    }

    @Synchronized
    fun empfangen(ordner: File, quelle: InputStream, groesse: Int, sha256: ByteArray,
                  platzPruefen: (Long) -> Unit, fortschritt: (Int) -> Unit = {}) {
        check(bestand == null)
        // The receiving archive must still be exportable with its existing backup format.
        require(groesse <= SicherungFormat.MAX_PDF) { "Dokument überschreitet die Sicherungsgrenze dieses Archivs" }
        bestand = FamilienTransferStaging.empfangen(ordner, quelle, groesse, sha256, ::pruefen,
            platzPruefen, fortschritt)
    }

    /** Returns false when publication needs a freshly unlocked archive. Keeps only encrypted staging. */
    @Synchronized
    fun archivdatei(ziel: File, archivschluessel: SecretKey, platzPruefen: (Long) -> Unit): Boolean {
        val vorbereitet = checkNotNull(bestand)
        fun freigabeGueltig() {
            try {
                pruefen()
            } catch (e: IllegalStateException) {
                close()
                throw e
            }
        }
        freigabeGueltig()
        if (!archivEntsperrt()) return false
        try {
            vorbereitet.archivdatei(ziel, archivschluessel, {
                freigabeGueltig()
                if (!archivEntsperrt()) throw ArchivGesperrt()
            }, platzPruefen)
        } catch (_: ArchivGesperrt) {
            return false
        }
        close()
        return true
    }

    override fun close() {
        abgebrochen.set(true)
        synchronized(this) {
            bestand?.close()
            bestand = null
        }
    }

    private class ArchivGesperrt : IllegalStateException()

    companion object {
        private const val GUELTIGKEIT = 5 * 60_000L
    }
}
