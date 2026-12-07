package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class SicherungFormatTest {
    private val code = SicherungFormat.neuerSchluessel()

    private fun sichern(anzahl: Int): ByteArray = ByteArrayOutputStream().apply {
        val schreiber = SicherungFormat.Schreiber(this, code)
        schreiber.schreiben(SicherungFormat.METADATEN, "synthetische Metadaten".toByteArray())
        repeat(anzahl) {
            schreiber.schreiben(SicherungFormat.PDF, "%PDF-$it".toByteArray())
            schreiber.schreiben(SicherungFormat.OCR, "Synthetischer Text $it".toByteArray())
        }
        schreiber.beenden()
    }.toByteArray()

    private fun lesen(daten: ByteArray, anzahl: Int, schluessel: String = code) {
        val leser = SicherungFormat.Leser(daten.inputStream(), schluessel)
        assertEquals("synthetische Metadaten", leser.lesen(SicherungFormat.METADATEN).decodeToString())
        repeat(anzahl) {
            assertEquals("%PDF-$it", leser.lesen(SicherungFormat.PDF).decodeToString())
            assertEquals("Synthetischer Text $it", leser.lesen(SicherungFormat.OCR).decodeToString())
        }
        assertTrue(leser.lesen(SicherungFormat.ENDE).isEmpty())
    }

    @Test fun archiveBisTausendDokumenteLesbar() {
        for (anzahl in listOf(10, 100, 500, 1000)) lesen(sichern(anzahl), anzahl)
    }

    @Test fun textUndMetadatenNichtImKlartext() {
        val ausgabe = sichern(10).decodeToString()
        assertFalse(ausgabe.contains("synthetische Metadaten"))
        assertFalse(ausgabe.contains("Synthetischer Text"))
    }

    @Test fun falscherSchluesselManipulationAbbruchUndAnhangWerdenAbgewiesen() {
        val original = sichern(10)
        assertThrows(Exception::class.java) { lesen(original, 10, SicherungFormat.neuerSchluessel()) }
        for (stelle in listOf(0, 10, 50, original.lastIndex)) {
            val aenderung = original.copyOf()
            aenderung[stelle] = (aenderung[stelle].toInt() xor 1).toByte()
            assertThrows(Exception::class.java) { lesen(aenderung, 10) }
        }
        assertThrows(Exception::class.java) { lesen(original.copyOf(original.size - 1), 10) }
        assertThrows(Exception::class.java) { lesen(original + byteArrayOf(0), 10) }
    }
}
