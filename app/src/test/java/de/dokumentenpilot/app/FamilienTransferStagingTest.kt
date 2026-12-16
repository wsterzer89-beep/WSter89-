package de.dokumentenpilot.app

import java.io.EOFException
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.DigestInputStream
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FamilienTransferStagingTest {
    @get:Rule val temp = TemporaryFolder()

    private val pdf = "%PDF-".toByteArray()

    private fun quelle(groesse: Int) = object : InputStream() {
        private var position = 0
        override fun read(): Int =
            if (position == groesse) -1 else if (position < pdf.size) pdf[position++].toInt() else {
                position++
                90
            }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check(len <= FamilienTransferStaging.BLOCKGROESSE)
            if (position == groesse) return -1
            val n = minOf(len, groesse - position)
            b.fill(90, off, off + n)
            for (i in 0 until minOf(n, (pdf.size - position).coerceAtLeast(0))) b[off + i] = pdf[position + i]
            position += n
            return n
        }
    }

    private fun erwartung(groesse: Int): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(quelle(groesse), digest).use { input ->
            val bytes = ByteArray(FamilienTransferStaging.BLOCKGROESSE)
            while (input.read(bytes) != -1) Unit
        }
        return digest.digest()
    }

    @Test fun alteUndNeueGrenzeWerdenBlockweiseVerschluesseltUndVollstaendigGelesen() {
        for (groesse in listOf(FamilienTransferStaging.ALT_MAX, FamilienTransferStaging.STREAM_MAX)) {
            val ordner = temp.newFolder()
            val erwartet = erwartung(groesse)
            var gesehen = 0
            var platz = 0L
            FamilienTransferStaging.empfangen(ordner, quelle(groesse), groesse, erwartet,
                {}, { platz = it }, { check(it > gesehen); gesehen = it }).use { datei ->
                assertEquals(groesse, gesehen)
                assertEquals(platz, ordner.listFiles()!!.single().length())
                val dateikopf = ordner.listFiles()!!.single().inputStream().use { ByteArray(pdf.size).also(DataInputStream(it)::readFully) }
                assertFalse(pdf.contentEquals(dateikopf))
                val digest = MessageDigest.getInstance("SHA-256")
                var geschrieben = 0
                datei.ausgeben(object : OutputStream() {
                    override fun write(b: Int) = error("Kein Einzelbytepfad")
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        assertTrue(len <= FamilienTransferStaging.BLOCKGROESSE)
                        digest.update(b, off, len)
                        geschrieben += len
                    }
                }, {})
                assertEquals(groesse, geschrieben)
                assertArrayEquals(erwartet, digest.digest())
                val archiv = temp.newFolder()
                val ziel = archiv.resolve("gross.dp")
                val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                datei.archivdatei(ziel, key, {}, {})
                assertEquals(groesse.toLong() + ArchivKryptografie.DATEI_OVERHEAD, ziel.length())
                assertEquals(12, ziel.inputStream().use { it.read() })
                assertTrue(ziel.delete())
            }
            assertTrue(ordner.listFiles()!!.isEmpty())
        }
    }

    @Test fun groessenlimitUndPlatzmangelStoppenVorDemEinlesen() {
        val ordner = temp.newFolder()
        val quelle = object : InputStream() {
            override fun read(): Int = error("Inhalt darf nicht gelesen werden")
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilienTransferStaging.empfangen(ordner, quelle, FamilienTransferStaging.STREAM_MAX + 1,
                ByteArray(32), {}, {})
        }
        assertThrows(IllegalStateException::class.java) {
            FamilienTransferStaging.empfangen(ordner, quelle, 1024, ByteArray(32), {}, { error("Platzmangel") })
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }

    @Test fun unvollstaendigeFalscheOderWiderrufeneUebertragungHinterlaesstKeineDatei() {
        val ordner = temp.newFolder()
        val n = 2 * FamilienTransferStaging.BLOCKGROESSE
        assertThrows(EOFException::class.java) {
            FamilienTransferStaging.empfangen(ordner, quelle(n - 1), n, erwartung(n), {}, {})
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilienTransferStaging.empfangen(ordner, quelle(n), n, ByteArray(32), {}, {})
        }
        var freigabe = true
        assertThrows(IllegalStateException::class.java) {
            FamilienTransferStaging.empfangen(ordner, quelle(n), n, erwartung(n),
                { check(freigabe) }, {}, { freigabe = false })
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }

    @Test fun archivdateiBleibtKompatibelUndErsetztKeineBestehendeDatei() {
        val n = 2 * FamilienTransferStaging.BLOCKGROESSE
        val ordner = temp.newFolder()
        val archiv = temp.newFolder()
        val schluessel = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val erwartet = erwartung(n)
        FamilienTransferStaging.empfangen(ordner, quelle(n), n, erwartet, {}, {}).use { datei ->
            val ziel = archiv.resolve("ziel.dp")
            datei.archivdatei(ziel, schluessel, {}, {})
            val gespeichert = ziel.readBytes()
            assertArrayEquals(erwartet, MessageDigest.getInstance("SHA-256")
                .digest(ArchivKryptografie.entschluesseln(gespeichert, schluessel)))
            assertThrows(java.nio.file.FileAlreadyExistsException::class.java) {
                datei.archivdatei(ziel, schluessel, {}, {})
            }
            assertArrayEquals(gespeichert, ziel.readBytes())
            var pruefungen = 0
            assertThrows(IllegalStateException::class.java) {
                datei.archivdatei(archiv.resolve("abgebrochen.dp"), schluessel,
                    { check(++pruefungen < 5) }, {})
            }
            assertEquals(listOf("ziel.dp"), archiv.listFiles()!!.map { it.name })
        }
    }

    @Test fun beschaedigterBlockErreichtDasZielNicht() {
        val ordner = temp.newFolder()
        val n = 1024
        FamilienTransferStaging.empfangen(ordner, quelle(n), n, erwartung(n), {}, {}).use { datei ->
            RandomAccessFile(ordner.listFiles()!!.single(), "rw").use { file ->
                val byte = file.readUnsignedByte()
                file.seek(0)
                file.writeByte(byte xor 1)
            }
            assertThrows(AEADBadTagException::class.java) {
                datei.ausgeben(object : OutputStream() {
                    override fun write(b: Int) = error("Beschädigter Block darf nicht ausgegeben werden")
                }, {})
            }
        }
        assertTrue(ordner.listFiles()!!.isEmpty())
    }
}
