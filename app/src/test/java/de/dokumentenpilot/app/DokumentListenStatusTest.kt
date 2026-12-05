package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class DokumentListenStatusTest {
    @Test fun kategorieErscheintNurWennSieZurOrientierungBeitraegt() {
        assertFalse(DokumentListenStatus.kategorieZeigen("Allgemein", "Allgemein"))
        assertFalse(DokumentListenStatus.kategorieZeigen("Eigene Kategorie", "Eigene Kategorie"))
        assertTrue(DokumentListenStatus.kategorieZeigen("Eigene Kategorie", null))
        assertTrue(DokumentListenStatus.kategorieZeigen("Abweichend", "Eigene Kategorie"))
        assertFalse(DokumentListenStatus.kategorieZeigen("", null))
    }

    @Test fun teilweiserTextIstKeinFehlerUndVorhandenerTextBleibtBeiDeaktivierungSichtbar() {
        fun status(text: Boolean = false, teilweise: Boolean = false, laeuft: Boolean = false,
                   fehler: Boolean = false, aus: Boolean = false) =
            DokumentListenStatus.ocr(text, teilweise, false, laeuft, fehler, aus)
        assertEquals(DokumentListenStatus.Ocr.TEILWEISE, status(text = true, teilweise = true))
        assertEquals(DokumentListenStatus.Ocr.VERFUEGBAR, status(text = true, aus = true))
        assertEquals(DokumentListenStatus.Ocr.FEHLER, status(fehler = true))
        assertEquals(DokumentListenStatus.Ocr.LAEUFT, status(laeuft = true))
        assertEquals(DokumentListenStatus.Ocr.AUS, status(aus = true))
        assertEquals(DokumentListenStatus.Ocr.AUSSTEHEND, status())
    }

    @Test fun statusfarbenErreichenInBeidenModiKontrastFuerKleineSchrift() {
        fun luminanz(farbe: Int): Double =
            listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722).sumOf { (schieben, gewicht) ->
                val kanal = ((farbe shr schieben) and 255) / 255.0
                gewicht * if (kanal <= 0.04045) kanal / 12.92 else ((kanal + 0.055) / 1.055).pow(2.4)
            }
        for (status in DokumentListenStatus.Ocr.entries) {
            val hell = luminanz(status.farbe(false))
            val dunkel = luminanz(status.farbe(true))
            assertTrue(status.name, 1.05 / (hell + 0.05) >= 4.5)
            assertTrue(status.name, (dunkel + 0.05) / (luminanz(0xFF232C3B.toInt()) + 0.05) >= 4.5)
        }
    }
}
