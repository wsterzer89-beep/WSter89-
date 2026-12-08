package de.dokumentenpilot.app

import java.text.NumberFormat
import java.text.ParsePosition
import java.util.Currency
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlusPreisAnzeigeTest {
    @Test
    fun playPreisBleibtUnveraendert() {
        assertEquals("4,99 PLN", PlusPreisAnzeige.preis("4,99 PLN", Locale.GERMANY))
        assertEquals("$4.49", PlusPreisAnzeige.preis("$4.49", Locale.FRANCE))
    }

    @Test
    fun geplanterDeutschlandpreisWechseltDarstellungUndBehaeltEuro() {
        val deutsch = PlusPreisAnzeige.preis(null, Locale.GERMANY)
        assertTrue(deutsch.contains("3,99") && deutsch.contains("€"))
        val englisch = PlusPreisAnzeige.preis("", Locale.US)
        assertEquals("€3.99", englisch)
        for (code in listOf("ar", "es", "fr", "pl", "ru", "tr", "uk")) {
            val locale = Locale.forLanguageTag(code)
            val text = PlusPreisAnzeige.preis(null, locale)
            val parser = NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance("EUR")
            }
            val position = ParsePosition(0)
            val betrag = parser.parse(text, position)
            assertEquals(code, text.length, position.index)
            assertEquals(code, 3.99, checkNotNull(betrag).toDouble(), 0.0001)
            assertTrue(code, text.contains("€") || text.contains("EUR"))
        }
    }
}
