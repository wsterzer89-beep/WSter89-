package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class AutomatischeUnterlagenTest {
    @Test fun dokumentartenVorschlagenUndNurAusgewaehlteNachweiseBestaetigen() {
        val belege = listOf(
            Triple("Renteninformation", "Lena_Renten-Information_2024.pdf", ""),
            Triple("Steuerbescheid", "Lena_Muster_Bescheid_2025.pdf", "Bescheid über die Einkommensteuer\nSteuerjahr: 2024"),
            Triple("Gehaltsabrechnungen", "Lena_Muster_Lohnabrechnung_02_2024.pdf", ""),
            Triple("Kontoauszüge", "Februar.pdf", "Kontoauszug Februar 2024"),
            Triple("Kreditvertrag", "Darlehens_Vertrag_2024.pdf", ""),
            Triple("Versicherungspolice", "Police.pdf", "Versicherungsschein Hausrat"),
            Triple("Eigenkapitalnachweis", "proof_of_equity_funds.pdf", ""),
            Triple("Grundbuchauszug", "Grundbuch.pdf", "Auszug aus dem Grundbuch")
        )
        val anforderungen = belege.map { (art, _, _) -> UnterlagenAnforderung(art, 1, false,
            jahr = 2024.takeIf { art == "Steuerbescheid" }, namensFilter = "Lena Muster".takeIf { art == "Steuerbescheid" }) }
        val dokumente = belege.mapIndexed { index, (_, titel, _) -> "d$index" to titel } +
            listOf("falsch" to "Lena_Muster_Steuerbescheid_2023.pdf", "vorlage" to "Anforderungsschreiben.pdf")
        val texte = belege.mapIndexed { index, (_, _, text) -> "d$index" to text }.toMap() +
            ("vorlage" to "Bitte reichen Sie folgende Unterlagen ein: Kontoauszug und Steuerbescheid.")
        val mappe = UnterlagenMappe("m", "Synthetisch", mutableListOf("d1"), anforderungen = anforderungen.toMutableList())
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(dokumente, texte, mappe, anforderungen)
        assertEquals((0..7).map { "d$it" }.toSet(), vorschlaege.map { it.id }.toSet())
        assertEquals("d1", vorschlaege.first().id)
        assertTrue(mappe.manuelleNachweise.isEmpty())

        val ausgewaehlt = vorschlaege.filter { it.id in setOf("d1", "d3") }
        AutomatischeUnterlagen.uebernehmen(mappe, ausgewaehlt, dokumente.map { it.first }.toSet())
        assertEquals(listOf("d1", "d3"), mappe.dokumentIds)
        assertEquals(mapOf("Steuerbescheid" to listOf("d1"), "Kontoauszüge" to listOf("d3")), mappe.manuelleNachweise)
        assertEquals(6, AutomatischeUnterlagen.vorschlagen(dokumente, texte, mappe, anforderungen).size)
    }

    @Test fun mehrdeutigeAuswahlWirdNichtAbgehaktUndAblehnungBleibtWirksam() {
        val anforderungen = listOf("Steuerbescheid", "Kontoauszüge").map { UnterlagenAnforderung(it, 1, false) }
        val mappe = UnterlagenMappe("m", "Synthetisch", mutableListOf(), anforderungen = anforderungen.toMutableList())
        val belege = listOf("a" to "Steuerbescheid 2024 und Kontoauszug.pdf", "b" to "Kontoauszug.pdf")
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(belege, emptyMap(), mappe, anforderungen)
        assertEquals(2, vorschlaege.first { it.id == "a" }.arten.size)
        mappe.nachweisEntfernen("Kontoauszüge", "b")
        AutomatischeUnterlagen.uebernehmen(mappe, vorschlaege, setOf("a", "b"))
        assertEquals(listOf("a"), mappe.dokumentIds)
        assertTrue(mappe.manuelleNachweise.isEmpty())
    }

    @Test fun strukturierteSucheErkenntNamensTrennzeichenUndLokalisierteArten() {
        val gesucht = UnterlagenAnforderung("tax assessment", 1, false, 2024, namensFilter = "Lena Muster")
        val liste = listOf("a" to "Lena_Muster_2024_Steuerbescheid.pdf", "b" to "Lena_Anders_2024_Steuerbescheid.pdf")
        assertEquals(listOf(liste.first()), AssistentSuche.unterlagenZusammenstellen(liste, emptyMap(), listOf(gesucht)))
    }
}
