package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.KeyGenerator

class SicherungBlockformatTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun kurzerSchluesselUndSchluesselQrBleibenGueltig() {
        val code = Sicherungsschluessel.neu()
        val qrCode = checkNotNull(Sicherungsschluessel.ausQr(Sicherungsschluessel.qr(code)))
        for (blockformat in listOf(false, true)) {
            val bytes = ByteArrayOutputStream().apply {
                val w = SicherungFormat.Schreiber(this, code, blockformat)
                w.schreiben(SicherungFormat.METADATEN, byteArrayOf(42))
                w.beenden()
            }.toByteArray()
            assertEquals(if (blockformat) "DPBACK04" else "DPBACK02", bytes.decodeToString(0, 8))
            val r = SicherungFormat.Leser(bytes.inputStream(), qrCode)
            assertEquals(blockformat, r.blockformat)
            assertArrayEquals(byteArrayOf(42), r.lesen(SicherungFormat.METADATEN))
            assertEquals(0, r.lesen(SicherungFormat.ENDE).size)
        }
    }

    @Test fun abgebrochenesPdfHinterlaesstWederTeilkopieNochUeberschriebeneDatei() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vorlage = "%PDF-1.7\nSynthetisch\n%%EOF".toByteArray()
        val original = temp.newFile().apply { writeBytes(ArchivKryptografie.verschluesseln(vorlage, key)) }
        val vorher = original.readBytes()
        assertThrows(java.io.InterruptedIOException::class.java) {
            SicherungPdf.ablegen(original, vorlage.size, key, {}) { aus ->
                aus.write(vorlage, 0, 5)
                throw java.io.InterruptedIOException()
            }
        }
        assertArrayEquals(vorher, original.readBytes())
        assertEquals(listOf(original.name), temp.root.list()!!.toList())
    }

    @Test fun hundertMiBAlsEinPdfMitOcrUndZielarchiv() {
        val code = SicherungFormat.neuerSchluessel()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val backup = temp.newFile()
        val ziel = temp.newFile()
        val groesse = 100 * 1024 * 1024
        val erwartet = MessageDigest.getInstance("SHA-256")
        backup.outputStream().buffered().use { aus ->
            val w = SicherungFormat.Schreiber(aus, code, true)
            w.schreiben(SicherungFormat.METADATEN, "{}".toByteArray())
            w.pdfSchreiben(groesse, {}) { pdf ->
                val block = ByteArray(SicherungFormat.PDF_BLOCK) { 65 }
                repeat(groesse / block.size) { i ->
                    if (i == 0) "%PDF-1.7".toByteArray().copyInto(block)
                    if (i == 1) block.fill(65)
                    if (i == groesse / block.size - 1) "%%EOF\n".toByteArray().let { it.copyInto(block, block.size - it.size) }
                    erwartet.update(block)
                    pdf.write(block)
                }
            }
            w.schreiben(SicherungFormat.OCR, "Synthetische OCR".toByteArray())
            w.beenden()
        }
        backup.inputStream().buffered().use { ein ->
            val r = SicherungFormat.Leser(ein, code)
            assertTrue(r.blockformat)
            assertEquals("{}", r.lesen(SicherungFormat.METADATEN).decodeToString())
            r.pdfLesen({}) { n, quelle ->
                assertEquals(groesse, n)
                val hash = SicherungPdf.ablegen(ziel, n, key, {}, quelle)
                assertEquals(erwartet.digest().joinToString("") { "%02x".format(it) }, hash)
                assertEquals(hash, SicherungPdf.hash(ziel, key) {})
            }
            assertEquals("Synthetische OCR", r.lesen(SicherungFormat.OCR).decodeToString())
            assertEquals(0, r.lesen(SicherungFormat.ENDE).size)
        }
    }

    @Test fun falscherSchluesselManipulationAbbruchUndGrenze() {
        val code = SicherungFormat.neuerSchluessel()
        val block = ByteArray(SicherungFormat.PDF_BLOCK + 5)
        val daten = ByteArrayOutputStream().apply {
            val w = SicherungFormat.Schreiber(this, code, true)
            w.schreiben(SicherungFormat.METADATEN, "{}".toByteArray())
            assertThrows(IllegalArgumentException::class.java) {
                w.pdfSchreiben(SicherungFormat.MAX_PDF_DATEI + 1, {}) { error("Quelle geöffnet") }
            }
            w.pdfSchreiben(block.size, {}) { it.write(block) }
            w.schreiben(SicherungFormat.OCR, ByteArray(0))
            w.beenden()
        }.toByteArray()
        fun lesen(bytes: ByteArray, key: String, abbrechen: Boolean = false) {
            val r = SicherungFormat.Leser(bytes.inputStream(), key)
            r.lesen(SicherungFormat.METADATEN)
            r.pdfLesen({ if (abbrechen) throw java.io.InterruptedIOException() }) { _, stream ->
                stream(object : OutputStream() {
                    override fun write(b: Int) = Unit
                    override fun write(b: ByteArray, off: Int, len: Int) = Unit
                })
            }
            r.lesen(SicherungFormat.OCR)
            r.lesen(SicherungFormat.ENDE)
        }
        lesen(daten, code)
        assertThrows(SicherungFormat.Fehler::class.java) { lesen(daten, SicherungFormat.neuerSchluessel()) }
        assertThrows(SicherungFormat.Fehler::class.java) {
            lesen(daten.copyOf().apply { this[1000] = (this[1000].toInt() xor 1).toByte() }, code)
        }
        assertThrows(java.io.InterruptedIOException::class.java) { lesen(daten, code, abbrechen = true) }
        assertThrows(java.io.EOFException::class.java) { lesen(daten.copyOf(daten.size - 5), code) }
        assertThrows(SicherungFormat.Fehler::class.java) {
            lesen(daten.copyOf().apply { this[7] = '9'.code.toByte() }, code)
        }
    }
}
