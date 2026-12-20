package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private temporary transfer spool. Only the live job holds its one-use key. */
internal class FamilienTransferStaging private constructor(
    private val datei: File,
    private var schluessel: SecretKey?,
    val groesse: Int,
    private val digest: ByteArray
) : AutoCloseable {
    private var geschlossen = false
    val hash: String get() = digest.joinToString("") { "%02x".format(it) }

    /** Writes authenticated blocks. The destination must commit only after this call succeeds. */
    @Synchronized
    fun ausgeben(ziel: OutputStream, erlaubt: () -> Unit) {
        check(!geschlossen)
        DataInputStream(datei.inputStream().buffered()).use { input ->
            for (position in 0 until groesse step BLOCKGROESSE) {
                erlaubt()
                val laenge = minOf(BLOCKGROESSE, groesse - position)
                val iv = ByteArray(IV).also(input::readFully)
                val daten = ByteArray(laenge + TAG).also(input::readFully)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, checkNotNull(schluessel), GCMParameterSpec(TAG * 8, iv))
                cipher.updateAAD(aad(groesse, position))
                val klar = cipher.doFinal(daten)
                try {
                    erlaubt()
                    ziel.write(klar)
                } finally {
                    klar.fill(0)
                }
            }
            check(input.read() == -1)
            erlaubt()
        }
    }

    /** Publishes one encrypted archive file atomically. The caller still owns the archive index transaction. */
    @Synchronized
    fun archivdatei(ziel: File, archivschluessel: SecretKey, erlaubt: () -> Unit, platzPruefen: (Long) -> Unit) {
        check(!geschlossen)
        erlaubt()
        platzPruefen(groesse.toLong() + ArchivKryptografie.DATEI_OVERHEAD)
        val ordner = checkNotNull(ziel.parentFile)
        val zwischen = File.createTempFile("familie-archiv-", ".gcm", ordner)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, archivschluessel)
            require(cipher.iv.size == IV)
            FileOutputStream(zwischen).use { dateiAusgabe ->
                dateiAusgabe.write(IV)
                dateiAusgabe.write(cipher.iv)
                ausgeben(object : OutputStream() {
                    override fun write(b: Int) = error("Block erwartet")
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        cipher.update(bytes, offset, length)?.let(dateiAusgabe::write)
                    }
                }, erlaubt)
                dateiAusgabe.write(cipher.doFinal())
                dateiAusgabe.fd.sync()
            }
            check(zwischen.length() == groesse.toLong() + ArchivKryptografie.DATEI_OVERHEAD)
            erlaubt()
            // Same directory and filesystem. POSIX link is atomic and never replaces an existing file.
            Files.createLink(ziel.toPath(), zwischen.toPath())
        } finally {
            zwischen.delete()
        }
    }

    @Synchronized
    override fun close() {
        if (geschlossen) return
        geschlossen = true
        schluessel = null
        datei.delete()
    }

    companion object {
        const val ALT_MAX = 20 * 1024 * 1024
        const val STREAM_MAX = 100 * 1024 * 1024
        internal const val BLOCKGROESSE = 128 * 1024
        private const val IV = 12
        private const val TAG = 16
        private val PDF = byteArrayOf(37, 80, 68, 70, 45)

        fun empfangen(
            ordner: File,
            quelle: InputStream,
            groesse: Int,
            sha256: ByteArray,
            erlaubt: () -> Unit,
            platzPruefen: (Long) -> Unit,
            fortschritt: (Int) -> Unit = {}
        ): FamilienTransferStaging {
            require(sha256.size == 32)
            val erwartet = sha256.copyOf()
            return empfangenMitNachweis(ordner, quelle, groesse, { erwartet }, erlaubt, platzPruefen, fortschritt)
        }

        fun empfangenMitNachweis(
            ordner: File,
            quelle: InputStream,
            groesse: Int,
            nachweis: () -> ByteArray,
            erlaubt: () -> Unit,
            platzPruefen: (Long) -> Unit,
            fortschritt: (Int) -> Unit = {}
        ): FamilienTransferStaging {
            require(groesse in PDF.size..STREAM_MAX)
            erlaubt()
            val anzahl = (groesse - 1) / BLOCKGROESSE + 1
            platzPruefen(groesse.toLong() + anzahl * (IV + TAG))
            val schluessel = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val datei = File.createTempFile("familie-", ".gcm", ordner)
            val puffer = ByteArray(BLOCKGROESSE)
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                val input = DataInputStream(quelle)
                lateinit var hash: ByteArray
                FileOutputStream(datei).use { dateiAusgabe ->
                    val output = DataOutputStream(dateiAusgabe.buffered())
                    for (position in 0 until groesse step BLOCKGROESSE) {
                        erlaubt()
                        val laenge = minOf(BLOCKGROESSE, groesse - position)
                        input.readFully(puffer, 0, laenge)
                        erlaubt()
                        if (position == 0) require(PDF.indices.all { it < laenge && PDF[it] == puffer[it] })
                        digest.update(puffer, 0, laenge)
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.ENCRYPT_MODE, schluessel)
                        require(cipher.iv.size == IV)
                        cipher.updateAAD(aad(groesse, position))
                        output.write(cipher.iv)
                        output.write(cipher.doFinal(puffer, 0, laenge))
                        fortschritt(position + laenge)
                    }
                    hash = digest.digest()
                    require(MessageDigest.isEqual(nachweis(), hash))
                    erlaubt()
                    output.flush()
                    dateiAusgabe.fd.sync()
                    erlaubt()
                }
                return FamilienTransferStaging(datei, schluessel, groesse, hash)
            } catch (e: Exception) {
                datei.delete()
                throw e
            } finally {
                puffer.fill(0)
            }
        }

        private fun aad(groesse: Int, position: Int): ByteArray =
            ByteBuffer.allocate(12).putInt(1).putInt(groesse).putInt(position).array()
    }
}
