package de.dokumentenpilot.app

import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MappenZipTest {
    @Test
    fun zipDateinameBereinigtMappennamen() {
        assertEquals("_Belege_2026.zip", MappenZip.dateiname("../Belege/2026.ZIP", "Dokumente.zip"))
        assertEquals("_CON.zip", MappenZip.dateiname("CON", "Dokumente.zip"))
        assertEquals("Dokumente.zip", MappenZip.dateiname(" ... ", "Dokumente.zip"))
    }

    @Test
    fun flacheEindeutigeDateinamenUndUnveraenderteInhalte() {
        val inhalt = "%PDF-Synthetisch".toByteArray()
        val ausgabe = ByteArrayOutputStream()
        val fortschritt = mutableListOf<Pair<Int, Long>>()
        MappenZip.schreiben(ausgabe, listOf("../Ab.pdf", "../ab.PDF", "CON.pdf").map {
            MappenZip.Dokument(it) { inhalt.inputStream() }
        }, {}) { anzahl, bytes -> fortschritt += anzahl to bytes }
        ZipInputStream(ausgabe.toByteArray().inputStream()).use { zip ->
            listOf("_Ab.pdf", "_ab (2).pdf", "_CON.pdf").forEach { name ->
                assertEquals(name, zip.nextEntry.name)
                assertArrayEquals(inhalt, zip.readBytes())
            }
            assertEquals(null, zip.nextEntry)
        }
        assertEquals(3 to inhalt.size.toLong() * 3, fortschritt.last())
    }

    @Test
    fun langeUnicodeNamenBleibenGueltigUndPortabel() {
        val titel = "𐐀".repeat(90) + "مستند.pdf"
        val ausgabe = ByteArrayOutputStream()
        MappenZip.schreiben(ausgabe, List(2) {
            MappenZip.Dokument(titel) { byteArrayOf(1).inputStream() }
        }, {}) { _, _ -> }
        ZipInputStream(ausgabe.toByteArray().inputStream()).use { zip ->
            val basis = "𐐀".repeat(60)
            assertEquals("$basis.pdf", zip.nextEntry.name)
            val zweiterName = zip.nextEntry.name
            assertEquals("$basis (2).pdf", zweiterName)
            org.junit.Assert.assertTrue(zweiterName.toByteArray(Charsets.UTF_8).size <= 255)
        }
    }

    @Test
    fun safKopieMeldetBytesUndWeistAbbruchOderUnvollstaendigeDateiAb() {
        val daten = ByteArray(140_000) { it.toByte() }
        val ausgabe = ByteArrayOutputStream()
        var stand = 0L
        MappenZip.kopieren(daten.inputStream(), ausgabe, daten.size.toLong(), {}) { stand = it }
        assertEquals(daten.size.toLong(), stand)
        assertArrayEquals(daten, ausgabe.toByteArray())
        assertThrows(IllegalStateException::class.java) {
            MappenZip.kopieren(daten.inputStream(), ByteArrayOutputStream(), stand + 1, {}) {}
        }
        assertThrows(IllegalStateException::class.java) {
            MappenZip.kopieren(daten.inputStream(), ByteArrayOutputStream(), stand - 1, {}) {}
        }
        val teil = ByteArrayOutputStream()
        var abbruch = false
        assertThrows(CancellationException::class.java) {
            MappenZip.kopieren(daten.inputStream(), teil, stand, {
                if (abbruch) throw CancellationException()
            }) { abbruch = true }
        }
        assertEquals(64 * 1024, teil.size())
    }

    @Test
    fun abbruchVorDemZweitenDokumentOeffnetDessenQuelleNicht() {
        var abgeschlossen = 0
        assertThrows(CancellationException::class.java) {
            MappenZip.schreiben(ByteArrayOutputStream(), listOf(
                MappenZip.Dokument("Erstes") { byteArrayOf(1).inputStream() },
                MappenZip.Dokument("Zweites") { error("Quelle geöffnet") }
            ), { if (abgeschlossen == 1) throw CancellationException() }) { anzahl, _ ->
                abgeschlossen = anzahl
            }
        }
        assertEquals(1, abgeschlossen)
    }
}
