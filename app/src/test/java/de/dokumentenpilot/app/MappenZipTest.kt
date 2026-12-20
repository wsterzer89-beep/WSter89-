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
