package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class DokumentSucheRegressionTest {
    @Test fun aliaseUndPeriodenSindVerbindlicheSuchkriterien() {
        assertTrue(AssistentSuche.ocrSuchePasst("Muster_Entgeltabrechnung_202609.pdf", "", "Gehaltsabrechnung September 2026"))
        assertFalse(AssistentSuche.ocrSuchePasst("Muster_Entgeltabrechnung_202608.pdf", "", "Gehaltsabrechnung September 2026"))
        assertTrue(AssistentSuche.ocrSuchePasst("Lohnabrechnung 2026-10.pdf", "", "Lohnabrechnung Oktober"))
        assertTrue(AssistentSuche.ocrSuchePasst("Einkommensteuerbescheid.pdf", "Veranlagungszeitraum 2025", "Einkommensteuerbescheid 2025"))
        assertFalse(AssistentSuche.ocrSuchePasst("Einkommensteuerbescheid.pdf", "Veranlagungszeitraum 2024", "Einkommensteuerbescheid 2025"))
        assertTrue(AssistentSuche.ocrSuchePasst("Renteninformation.pdf", "", "Renteninfromation"))
    }

    @Test fun monatSeptemberWirdNichtDurchJuliErsetzt() {
        val punkt = UnterlagenErkennung.anforderungenErkennen("Gehaltsabrechnungen August bis Oktober 2026").single()
        val archiv = listOf("j" to "Lohnabrechnung 202607.pdf", "a" to "Entgeltabrechnung August 2026.pdf",
            "s" to "Brutto-Netto-Abrechnung_202609.pdf", "o" to "Entgeltabrechnung 10/2026.pdf")
        for (ohneSeptember in listOf(false, true)) {
            val bestand = archiv.filterNot { ohneSeptember && it.first == "s" }
            val mappe = UnterlagenMappe("m", "Synthetische Abnahme", mutableListOf(), anforderungen = mutableListOf(punkt))
            val ids = bestand.map { it.first }.toSet()
            val vorschlaege = AutomatischeUnterlagen.vorschlagen(bestand, emptyMap(), mappe, listOf(punkt))
            AutomatischeUnterlagen.uebernehmen(mappe, AutomatischeUnterlagen.eindeutigeZuordnungen(
                mappe, vorschlaege, ids, bestand.toMap()), ids)
            val ergebnis = MappenCheckliste(mappe, bestand).punkte.single()
            assertEquals(if (ohneSeptember) setOf("a", "o") else setOf("a", "s", "o"),
                ergebnis.dokumente.map { it.first }.toSet())
            assertEquals(if (ohneSeptember) setOf(202609) else emptySet<Int>(), ergebnis.fehlendeMonate)
            assertEquals(if (ohneSeptember) 67 else 100, MappenCheckliste(mappe, bestand).prozent)
        }
    }

    @Test fun kontoAbdeckungErfordertLueckenloseTage() {
        val monat = 202609
        val anfang = checkNotNull(KontoAbdeckung.tage("", "Buchungszeitraum: 01.09.2026 bis 14.09.2026", monat))
        val mitte = checkNotNull(KontoAbdeckung.tage("", "Auszugszeitraum: 10.09.2026 bis 18.09.2026", monat))
        val ende = checkNotNull(KontoAbdeckung.tage("", "Auszugszeitraum: 2026-09-15 bis 2026-09-30", monat))
        assertFalse(KontoAbdeckung.vollstaendig(monat, listOf(anfang, mitte)))
        assertTrue(KontoAbdeckung.vollstaendig(monat, listOf(anfang, mitte, ende)))
        assertNull(KontoAbdeckung.tage("", "Auszugsdatum: 30.09.2026", monat))
    }
}
