package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class ChecklistenBearbeitenTest {
    @Test fun umbenennenUndSortierenBehaeltStabileZuordnungenAuchOhneOcr() {
        val mappe = UnterlagenMappe("m", "Synthetisch", mutableListOf(),
            angeforderteUnterlagen = mutableListOf("Steuerbescheid"))
        val neu = UnterlagenAnforderung("Handschrift", 2, false, id = "eigener-punkt",
            beschreibung = "Synthetisch", pflicht = false)
        mappe.punktSpeichern(neu, 1)
        assertTrue(mappe.nachweisHinzufuegen(neu.schluessel, "foto"))
        assertTrue(mappe.nachweisHinzufuegen(neu.schluessel, "scan"))
        mappe.punktSpeichern(neu.copy(dokumentenart = "Skizze", titel = "Skizze"), 0)
        assertEquals(listOf("Skizze", "Steuerbescheid"), mappe.checklistenpunkte().map { it.anzeigeTitel })
        assertEquals(listOf("foto", "scan"), mappe.manuelleNachweise[neu.schluessel])

        assertTrue(mappe.nachweisHinzufuegen(neu.schluessel, "neues-foto", ersetzen = "foto"))
        assertFalse(mappe.nachweisHinzufuegen(neu.schluessel, "anderes", ersetzen = "foto"))
        assertFalse(mappe.nachweisErlaubt(neu.schluessel, "foto"))
        assertEquals(listOf("scan", "neues-foto"), mappe.manuelleNachweise[neu.schluessel])
        assertEquals(listOf("foto", "scan", "neues-foto"), mappe.dokumentIds)

        mappe.punktEntfernen(neu)
        assertEquals(listOf("Steuerbescheid"), mappe.checklistenpunkte().map { it.anzeigeTitel })
        assertEquals(3, mappe.dokumentIds.size)
        assertFalse(mappe.nachweisHinzufuegen(neu.schluessel, "foto"))
    }

    @Test fun automatikErgaenztEigenePunkteUndRespektiertEntfernteZuordnungen() {
        val mappe = UnterlagenMappe("m", "Test", mutableListOf())
        val punkt = UnterlagenAnforderung("Bauskizze", 2, false, id = "eigener-punkt")
        mappe.punktSpeichern(punkt, 0)
        mappe.nachweisHinzufuegen(punkt.schluessel, "manuell")
        mappe.nachweisEntfernen(punkt.schluessel, "entfernt")
        val dokumente = listOf("neu" to "Bauskizze.pdf", "entfernt" to "Bauskizze 2.pdf", "manuell" to "Foto.pdf")
        val treffer = AutomatischeUnterlagen.vorschlagen(dokumente, emptyMap(), mappe, mappe.checklistenpunkte())
        assertEquals(listOf("neu"), treffer.map { it.id })
        AutomatischeUnterlagen.uebernehmen(mappe, treffer, dokumente.map { it.first }.toSet())
        assertEquals(listOf("manuell", "neu"), mappe.manuelleNachweise[punkt.schluessel])
    }
}
