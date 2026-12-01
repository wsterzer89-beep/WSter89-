package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import java.time.YearMonth

class DokumentKlassifikationTest {
    @Test fun kreditvertraegeErkennenOhneAngeboteZuVerknuepfen() {
        val punkt = UnterlagenErkennung.anforderungenErkennen("Bitte reichen Sie Ihren aktuellen Kreditvertrag ein.").single()
        val archiv = listOf("gut" to "Verbraucherdarlehensvertrag.pdf", "angebot" to "Kreditangebot zum Darlehensvertrag.pdf",
            "auszug" to "Kontoauszug.pdf", "platzhalter" to "Bankunterlagen.pdf")
        val texte = mapOf("auszug" to "IBAN\nKreditrate zum Kreditvertrag", "platzhalter" to "Bitte reichen Sie den Kreditvertrag ein.")
        val mappe = UnterlagenMappe("mappe", "Synthetische Unterlagen", mutableListOf(), anforderungen = mutableListOf(punkt))
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(archiv, texte, mappe, listOf(punkt))
        assertEquals(listOf("gut"), vorschlaege.map { it.id })
        assertEquals(listOf("gut"), AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, vorschlaege,
            archiv.map { it.first }.toSet()).map { it.id })
    }

    @Test fun lohnUndGenerischeEinkommensnachweiseBleibenGerichtet() {
        assertTrue(DokumentKlassifikation.passt("Gehaltsabrechnungen", "L0hnabrechnung 202609.pdf", ""))
        assertTrue(DokumentKlassifikation.passt("Gehaltsabrechnungen", "Payroll September 2026.pdf", ""))
        assertTrue(DokumentKlassifikation.passt("Einkommensnachweis", "Payroll September 2026.pdf", ""))
        assertFalse(DokumentKlassifikation.passt("Gehaltsabrechnungen", "Lohnsteuerbescheinigung 2026.pdf", "Gehaltsabrechnung"))
        assertFalse(DokumentKlassifikation.passt("Gehaltsabrechnungen", "Einkommensnachweis.pdf", ""))
    }

    @Test fun relativeZeitHatVerlaesslichenErsatzUndRespektiertWidersprueche() {
        val text = "Gehaltsnachweise der vergangenen drei Monate"
        fun periode(brief: String) = UnterlagenErkennung.anforderungenErkennen(brief, YearMonth.of(2026, 2))
            .single().let(UnterlagenMonate::erwartet)
        assertEquals(setOf(202511, 202512, 202601), periode(text))
        assertEquals(setOf(202608, 202609, 202610), periode("Schreibdatum: 15.11.2026\n$text"))
        assertTrue(periode("Datum: 01.11.2026\nStand: 10.10.2026\n$text").isEmpty())
    }
}
