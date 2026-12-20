package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import javax.crypto.KeyGenerator

class ArchivPdfBloeckeTest {
    @get:Rule val temp = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun hundertMiBWerdenGestreamtUndBleibenMitAltemArchivLesbar() {
        val n = 100 * 1024 * 1024
        val datei = temp.newFile()
        val block = ByteArray(ArchivPdfBloecke.BLOCK)
        val hash = SicherungPdf.ablegen(datei, n, key, {}, blockformat = true) { aus ->
            "%PDF-1.7".toByteArray().copyInto(block)
            repeat(n / block.size) { i ->
                if (i == 1) block.fill(65)
                if (i == n / block.size - 1) "%%EOF".toByteArray().let { it.copyInto(block, block.size - it.size) }
                aus.write(block)
            }
        }
        assertEquals(24L * 1024 * 1024, FamilienGrossTransfer.budget(n, blockformat = true))
        assertEquals(n, SicherungPdf.groesse(datei))
        val digest = MessageDigest.getInstance("SHA-256")
        SicherungPdf.lesen(datei, n, key, {}, object : OutputStream() {
            override fun write(b: Int) = error("Block erwartet")
            override fun write(b: ByteArray, off: Int, len: Int) {
                assertTrue(len <= ArchivPdfBloecke.BLOCK)
                digest.update(b, off, len)
            }
        }, authentifiziertVorAusgabe = true)
        assertEquals(hash, digest.digest().joinToString("") { "%02x".format(it) })
        ArchivPdfBloecke.Leser(datei, key).use {
            val text = ByteArray(5)
            assertEquals(5, it.lesen(n - 5L, text, 5) {})
            assertEquals("%%EOF", text.decodeToString())
        }

        SicherungPdf.eingabe(datei, key) {}.use { stream ->
            val teil = ByteArray(9)
            assertEquals(5, stream.read(teil, 2, 5))
            assertEquals("%PDF-", teil.decodeToString(2, 7))
        }

        val alt = temp.newFile().apply { writeBytes(ArchivKryptografie.verschluesseln("%PDF-1.7\n%%EOF".toByteArray(), key)) }
        assertFalse(ArchivPdfBloecke.istBlockdatei(alt))
        assertEquals("%PDF-1.7\n%%EOF", SicherungPdf.dateiBytes(alt, key).decodeToString())
    }

    @Test fun ausgetauschteBloeckeUndVerkuerzungScheitern() {
        val datei = temp.newFile()
        val block = ByteArray(ArchivPdfBloecke.BLOCK)
        ArchivPdfBloecke.schreiben(datei, block.size * 2, key, {}) { aus -> repeat(2) { aus.write(block) } }
        RandomAccessFile(datei, "rw").use { aus ->
            val blockLaenge = block.size + ArchivKryptografie.DATEI_OVERHEAD
            val kopf = aus.length() - 2L * blockLaenge
            aus.seek(kopf + blockLaenge)
            val kopie = ByteArray(blockLaenge).also(aus::readFully)
            aus.seek(kopf)
            aus.write(kopie)
        }
        ArchivPdfBloecke.Leser(datei, key).use { leser ->
            assertThrows(javax.crypto.AEADBadTagException::class.java) {
                leser.lesen(0, block, block.size) {}
            }
        }
        RandomAccessFile(datei, "rw").use { it.setLength(it.length() - 1) }
        assertThrows(IllegalArgumentException::class.java) { SicherungPdf.groesse(datei) }
    }
}
