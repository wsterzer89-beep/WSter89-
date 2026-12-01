package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class RentenAssistentRegressionTest {
    private val a = "a" to "Renteninformation Testperson A.pdf"
    private val b = "b" to "Renteninformation Testperson B.pdf"
    private val bescheid = "bescheid" to "Rentenbescheid Testperson A.pdf"
    private val brief = "brief" to "Anforderungsschreiben.pdf"
    private val nachweise = listOf(a, b, bescheid, brief)
    private val ocr = mapOf(
        "a" to "Ihre Renteninformation\nDie Deutsche Rentenversicherung benötigt für eine Beratung folgende Unterlagen.",
        "b" to "Ihre Renteninformation\nSynthetische Hochrechnung ohne Namensfeld.",
        "brief" to "Bitte reichen Sie Ihre Renteninformationen ein."
    )

    private fun assistent(anfrage: String, texte: Map<String, String>, dokumente: List<Pair<String, String>> = nachweise) =
        AssistentSuche.assistentTreffer(dokumente, texte, checkNotNull(AssistentErkennung.erkennen(anfrage)))
            .map { it.first }.toSet()

    private fun mappe(anfrage: String, texte: Map<String, String>, dokumente: List<Pair<String, String>> = nachweise): UnterlagenMappe {
        val punkte = UnterlagenErkennung.schreibenErkennen(anfrage, java.time.YearMonth.of(2026, 12))
        val mappe = UnterlagenMappe("test", "Synthetische Mappe", mutableListOf(), anforderungen = punkte.toMutableList())
        val titel = dokumente.toMap()
        val treffer = AutomatischeUnterlagen.vorschlagen(dokumente, texte, mappe, mappe.checklistenpunkte())
        AutomatischeUnterlagen.uebernehmen(mappe,
            AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, treffer, titel.keys, titel, texte), titel.keys)
        return mappe
    }

    @Test fun allgemeinInBeidenAssistentenMitUndOhneIndex() {
        for (wortlaut in listOf("Renteninformation", "Renteninformationen", "renteninformation")) {
            for (texte in listOf(ocr, ocr - "a" - "b", ocr - "b")) {
                assertEquals(setOf("a", "b"), assistent(wortlaut, texte))
                assertEquals(setOf("a", "b"), mappe(wortlaut, texte).manuelleNachweise.values.flatten().toSet())
            }
        }
    }

    @Test fun unmarkierterNameImSuchtextFiltertBeideAssistenten() {
        for (person in listOf("A", "B")) {
            val suche = "Renteninformation Testperson $person"
            assertEquals(setOf(person.lowercase()), assistent(suche, ocr))
            assertEquals(listOf(person.lowercase()), mappe(suche, ocr).manuelleNachweise.values.flatten())
        }
    }

    @Test fun genitivBeiderPersonenWaehltProPerson() {
        val dokumente = listOf("alt" to "Renteninformation Testperson A 2023.pdf",
            "neu" to "Renteninformation Testperson A 2025.pdf", "b" to "Renteninformation Testperson B 2024.pdf")
        val suche = "Aktuelle Renteninformationen beider Personen"
        assertEquals(setOf("neu", "b"), assistent(suche, emptyMap(), dokumente))
        assertEquals(setOf("neu", "b"), mappe(suche, emptyMap(), dokumente).manuelleNachweise.values.flatten().toSet())
    }

    @Test fun ausstellungsdatumStattGeburtsdatum() {
        val dokumente = listOf(a, b, "a2" to "Renteninformation Testperson A Korrektur.pdf")
        val texte = mapOf(
            "a" to "Name: Testperson A\nGeburtsdatum: 01.01.2000\nStand: 10.02.2025",
            "a2" to "Name: Testperson A\nGeburtsdatum: 01.01.2000\nAusstellungsdatum: 12.06.2026"
        )
        val suche = "Aktuelle Renteninformationen beider Personen"
        assertEquals(setOf("a2", "b"), assistent(suche, texte, dokumente))
        assertEquals(setOf("a2", "b"), mappe(suche, texte, dokumente).manuelleNachweise.values.flatten().toSet())
    }

    @Test fun unklareAktualitaetBleibtAlsTrefferSichtbar() {
        val dokumente = listOf(a, b, "a2" to "Renteninformation Testperson A Kopie.pdf")
        val texte = mapOf("a" to "Name: Testperson A", "a2" to "Name: Testperson A")
        assertEquals(setOf("a", "a2", "b"), assistent("Aktuelle Renteninformationen beider Personen", texte, dokumente))
    }

    @Test fun widersprechenderKopfUndBlosseErwaehnungSindKeineRenteninformation() {
        val dokumente = listOf(a, "umbenannt" to "Renteninformation Beleg.pdf", "text" to "Brief.pdf")
        val texte = mapOf("umbenannt" to "Rentenbescheid\nSynthetischer Bescheid", "text" to "Bitte reichen Sie Ihre Renteninformationen ein.")
        assertEquals(setOf("a"), assistent("Renteninformation", texte, dokumente))
        assertEquals(listOf("a"), mappe("Renteninformation", texte, dokumente).manuelleNachweise.values.flatten())
    }
}
