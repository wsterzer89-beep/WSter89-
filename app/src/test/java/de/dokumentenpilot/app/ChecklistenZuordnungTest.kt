package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class ChecklistenZuordnungTest {
    @Test fun entfernenNurFuerEineAnforderung() {
        val mappe = UnterlagenMappe("test", "Test", mutableListOf("a", "b"))
        mappe.nachweiseZuordnen("A", listOf("a", "b"))
        mappe.nachweiseZuordnen("B", listOf("a"))
        mappe.nachweisEntfernen("A", "a")
        assertFalse(mappe.nachweisErlaubt("A", "a"))
        assertTrue(mappe.nachweisErlaubt("B", "a"))
        assertEquals(listOf("b"), mappe.manuelleNachweise["A"])
        assertEquals(listOf("a", "b"), mappe.dokumentIds)
        mappe.nachweiseZuordnen("A", listOf("a", "b"))
        assertTrue(mappe.nachweisErlaubt("A", "a"))
    }

    @Test fun automatischerTrefferKannEntferntWerden() {
        val mappe = UnterlagenMappe("test", "Test", mutableListOf("a"))
        mappe.nachweisEntfernen("A", "a")
        mappe.nachweisEntfernen("A", "a")
        assertEquals(listOf("a"), mappe.ausgeschlosseneNachweise["A"])
        assertFalse(mappe.nachweisErlaubt("A", "a"))
    }
    @Test fun erkenntAchtArtenAusTitelInhaltUndSynonymen() {
        val beispiele = listOf(
            Triple("Renteninformationen", "Muster_Anna_Renten-Information_2024.pdf", ""),
            Triple("Steuerbescheid", "Muster_Ben_2023_Finanzamt.pdf", "Bescheid über die Einkommensteuer\nVeranlagungszeitraum: 2023"),
            Triple("Gehaltsabrechnungen", "Ben_Muster_Lohnabrechnung_2025-02.pdf", ""),
            Triple("Kontoauszüge", "Ben_Muster_2024.pdf", "Kontoauszug Nr. 2"),
            Triple("Darlehensvertrag", "Muster_Darlehens_Vertrag_2025.pdf", ""),
            Triple("Versicherungsunterlagen", "Abschrift_Muster.pdf", "Versicherungsschein Hausrat"),
            Triple("Eigenkapitalnachweis", "proof_of_equity_funds_Alex_2025.pdf", ""),
            Triple("Grundbuchauszug", "Muster_Grundbuch_2021.pdf", "Auszug aus dem Grundbuch")
        )
        val nichtErkannt = beispiele.mapNotNull { (art, titel, text) ->
            val treffer = ChecklistenZuordnung.kandidaten(listOf("D" to titel), mapOf("D" to text),
                UnterlagenAnforderung(art, null, false), emptySet(), emptySet(), emptySet())
            art.takeUnless { treffer.single().vorschlag }
        }
        assertEquals(emptyList<String>(), nichtErkannt)
    }

    @Test fun priorisiertMappeUndHaeltManuelleAuswahlOhneOcrVerfuegbar() {
        val dokumente = listOf("a" to "Anna_Steuerbescheid_2023.pdf", "b" to "Ben_Steuerbescheid_2024.pdf",
            "c" to "Scan.pdf", "d" to "Clara_Steuerbescheid_2024.pdf")
        val anforderung = UnterlagenAnforderung("tax assessment", 2, false)
        val kandidaten = ChecklistenZuordnung.kandidaten(dokumente, emptyMap(), anforderung,
            setOf("b"), setOf("d"), setOf("c"))
        assertEquals(listOf("c", "b", "a", "d"), kandidaten.map { it.id })
        assertFalse(kandidaten.first().vorschlag)
        assertFalse(kandidaten.last().vorschlag)
        assertEquals(listOf("a"), kandidaten.filter { it.passt(ChecklistenZuordnung.suchwoerter("Anna 2023")) }.map { it.id })
        assertEquals(listOf("b"), kandidaten.filter { it.passt(ChecklistenZuordnung.suchwoerter("Ben 2024")) }.map { it.id })
    }

    @Test fun steuerjahrVorrangVorDateidatumUndMehrdeutigkeit() {
        assertEquals(2023, AssistentSuche.steuerjahr("Anna_2024_Steuerbescheid.pdf", "Einkommensteuerbescheid 2024\nVeranlagungszeitraum: 2023"))
        assertEquals(2024, AssistentSuche.steuerjahr("Anna_Steuerbescheid_final_2024.pdf", ""))
        assertNull(AssistentSuche.steuerjahr("Anna_Steuerbescheid_2023_2024.pdf", ""))
    }

    @Test fun freierChecklistenpunktUndAnforderungsschreiben() {
        val anforderung = UnterlagenAnforderung("Bescheinigung Studienplatz", null, false)
        val kandidaten = ChecklistenZuordnung.kandidaten(listOf("a" to "Bescheinigung_Alex.pdf"),
            mapOf("a" to "Studienplatz zugeteilt"), anforderung, emptySet(), emptySet(), emptySet())
        assertTrue(kandidaten.single().vorschlag)
        assertFalse(ChecklistenZuordnung.kandidaten(listOf("a" to "Anforderung Steuerbescheid.pdf"), emptyMap(),
            UnterlagenAnforderung("Steuerbescheid", null, false), emptySet(), emptySet(), emptySet()).single().vorschlag)
    }
}
