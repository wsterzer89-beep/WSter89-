package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MappenChecklisteTest {
    @Test fun listetNurGueltigeZuordnungenUndWeitereUnterlagenOhneDoppelungen() {
        val gehalt = UnterlagenAnforderung("Gehaltsabrechnungen", 3, false)
        val steuer = UnterlagenAnforderung("Steuerbescheid", 1, false)
        val optional = UnterlagenAnforderung("Grundbuchauszug", 1, false, pflicht = false)
        val mappe = UnterlagenMappe("m", "Synthetisch", mutableListOf("a", "b", "c", "d", "geloescht"),
            anforderungen = mutableListOf(gehalt, steuer, optional),
            manuelleNachweise = mutableMapOf(
                gehalt.schluessel to mutableListOf("a", "a", "b", "geloescht"),
                steuer.schluessel to mutableListOf("b", "c")
            ), ausgeschlosseneNachweise = mutableMapOf(steuer.schluessel to mutableListOf("c")))
        val dokumente = listOf("a" to "Lohn Januar", "b" to "Lohn Februar", "c" to "Älterer Bescheid",
            "d" to "Textloser Scan", "fremd" to "Außerhalb der Mappe")
        val checkliste = MappenCheckliste(mappe, dokumente)
        assertEquals(1, checkliste.erfuellt)
        assertEquals(33, checkliste.prozent)
        assertEquals(listOf("a", "b"), checkliste.punkte[0].dokumente.map { it.first })
        assertFalse(checkliste.punkte[0].erfuellt)
        assertTrue(checkliste.punkte[1].erfuellt)
        assertEquals(listOf("c", "d"), checkliste.weitere.map { it.first })
    }

    @Test fun bestandUndChecklisteZaehlenDoppelteOderVerwaisteReferenzenNicht() {
        val punkt = UnterlagenAnforderung("Testnachweis", 1, false)
        val mappe = UnterlagenMappe("mappe", "Testmappe", mutableListOf("a", "a", "verwaist", "b"),
            anforderungen = mutableListOf(punkt),
            manuelleNachweise = mutableMapOf(punkt.schluessel to mutableListOf("a", "a", "verwaist")),
            ausgeschlosseneNachweise = mutableMapOf("anderer Punkt" to mutableListOf("a", "b")))
        val bestand = listOf("a" to "Geänderter Titel", "b" to "Weiterer Nachweis", "c" to "Andere Mappe")

        assertEquals(bestand.take(2), mappe.dokumenteImBestand(bestand))
        assertEquals(listOf(bestand[0]), MappenCheckliste(mappe, bestand).punkte.single().dokumente)
        assertTrue(mappe.dokumentEntfernen("a"))
        assertFalse(mappe.dokumentEntfernen("a"))
        assertEquals(listOf("verwaist"), mappe.manuelleNachweise[punkt.schluessel])
        assertEquals(listOf("b"), mappe.ausgeschlosseneNachweise["anderer Punkt"])
        assertEquals(listOf(bestand[1]), MappenCheckliste(mappe, bestand).weitere)
    }

    @Test fun langeMappeOrdnetJedesDokumentZuOderListetEsGenauEinmalAlsWeitereUnterlage() {
        val punkte = (1..150).map { UnterlagenAnforderung("Synthetischer Punkt $it", 1, false, id = "p$it") }
        val dokumente = (1..1000).map { "d$it" to "Synthetisches Dokument $it" }
        val mappe = UnterlagenMappe("m", "Große Mappe", dokumente.map { it.first }.toMutableList(),
            anforderungen = punkte.toMutableList())
        punkte.forEachIndexed { index, punkt -> mappe.nachweisHinzufuegen(punkt.schluessel, dokumente[index].first) }
        val checkliste = MappenCheckliste(mappe, dokumente)
        assertEquals(150, checkliste.erfuellt)
        assertEquals(100, checkliste.prozent)
        assertEquals(dokumente.drop(150), checkliste.weitere)
    }

    @Test fun automatischeZuordnungFuelltFreiePlaetzeUndBewahrtAusnahmen() {
        val steuer = UnterlagenAnforderung("Steuerbescheid", 1, false)
        val gehalt = UnterlagenAnforderung("Gehaltsabrechnungen", 3, false)
        val mappe = UnterlagenMappe("m", "Synthetisch", mutableListOf("manuell"), anforderungen = mutableListOf(steuer, gehalt))
        mappe.nachweisHinzufuegen(gehalt.schluessel, "manuell")
        mappe.nachweisEntfernen(gehalt.schluessel, "abgelehnt")
        val belege = listOf("manuell" to "Unlesbarer Scan.pdf", "monat2" to "Lohnabrechnung Februar 2025.pdf",
            "monat3" to "Lohnabrechnung März 2025.pdf", "abgelehnt" to "Lohnabrechnung April 2025.pdf",
            "steuerA" to "Steuerbescheid 2024.pdf", "steuerB" to "Steuerbescheid 2025.pdf")
        val ids = belege.map { it.first }.toSet()
        val treffer = AutomatischeUnterlagen.vorschlagen(belege, emptyMap(), mappe, mappe.checklistenpunkte())
        val eindeutig = AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, treffer, ids)
        assertEquals(setOf("monat2", "monat3"), eindeutig.map { it.id }.toSet())
        AutomatischeUnterlagen.uebernehmen(mappe, eindeutig, ids)
        assertEquals(setOf("manuell", "monat2", "monat3"), mappe.dokumentIds.toSet())
        assertFalse(mappe.nachweisErlaubt(gehalt.schluessel, "abgelehnt"))
        assertTrue(AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, treffer, ids).isEmpty())
    }
}
