package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class SuchqualitaetTest {
    private val renten = listOf("a" to "Renteninformation Testperson A", "b" to "Renteninformation Testperson B")

    @Test fun allgemeinAlleRenteninformationenPersonFiltert() {
        val allgemein = UnterlagenErkennung.anforderungenErkennen("Renteninformation")
        assertEquals(renten, AssistentSuche.unterlagenZusammenstellen(renten, emptyMap(), allgemein))
        val person = UnterlagenErkennung.anforderungenErkennen("Renteninformation für Testperson B")
        assertEquals(renten.takeLast(1), AssistentSuche.unterlagenZusammenstellen(renten, emptyMap(), person))
    }

    @Test fun klarerTitelWirdAuchBeiWiderspruechlicherKlassifikationGefunden() {
        assertTrue(ArchivAnzeige.passt(true, "Renteninformation Testperson A.pdf",
            "Bitte reichen Sie folgende Unterlagen ein.", "Renteninformation"))
    }

    @Test fun energieausweiseUndIndividuelleTitelOhneOcr() {
        val titel = listOf("Energieausweis", "Energieausweis Wohnhaus", "Energiebedarfsausweis", "Energieverbrauchsausweis")
        assertTrue(titel.all { ArchivAnzeige.passt(true, it, "", "Energieausweis") })
        val docs = titel.map { it to it }
        assertEquals(docs, AssistentSuche.unterlagenZusammenstellen(docs, emptyMap(),
            UnterlagenErkennung.anforderungenErkennen("Energieausweis")))
        assertTrue(ArchivAnzeige.passt(true, "Sonderarchiv_Überblick-Q7.pdf", "", "Sonderarchiv Überblick Q7"))
        assertTrue(ArchivAnzeige.passt(true, "Notiz.pdf", "Sonderarchiv Überblick Q7", "Überblick Q7"))
        val individuell = listOf("t" to "Sonderarchiv_Überblick-Q7.pdf", "i" to "Notiz.pdf")
        assertEquals(individuell, AssistentSuche.freieSuche(individuell,
            mapOf("i" to "Sonderarchiv Überblick Q7"), "Sonderarchiv Überblick Q7"))
    }
    @Test fun jeweilsAktuellsteRenteninformationMitKlarerPerson() {
        val docs = listOf("a1" to "Renteninformation Testperson A 2024.pdf",
            "b1" to "Renteninformation Testperson B 2025.pdf", "a2" to "Renteninformation Testperson A 2026.pdf")
        val anforderungen = UnterlagenErkennung.anforderungenErkennen("Aktuelle Renteninformation von beiden Personen")
        assertTrue(anforderungen.single().mehrerePersonen)
        assertEquals(setOf("a2", "b1"), AssistentSuche.unterlagenZusammenstellen(docs, emptyMap(),
            anforderungen).map { it.first }.toSet())
    }

    @Test fun profilUndEinzelaufrufFindenDieselbenTreffer() {
        for (anzahl in listOf(50, 100, 500, 1000)) {
            val dokumente = renten + (3..anzahl).map { "d$it" to "Synthetische Ablage $it.pdf" }
            val text = "Synthetischer Archivtext ohne Fachbezug. ".repeat(5)
            val suche = "Renteninformation"
            fun einzeln() = dokumente.filter { AssistentSuche.ocrSuchePasst(it.second, text, suche) }
            fun gemeinsam(): List<Pair<String, String>> {
                val anfrage = AssistentSuche.Suchanfrage(suche)
                val titel = dokumente.filter { anfrage.titelPasst(it.second) }
                val ids = titel.mapTo(hashSetOf()) { it.first }
                return titel + dokumente.filter { it.first !in ids && anfrage.restPasst(it.second, text) }
            }
            assertEquals(renten, einzeln())
            assertEquals(renten, gemeinsam())
            val gesamtEinzeln = kotlin.system.measureNanoTime { repeat(3) { assertEquals(renten, einzeln()) } }
            val gesamtGemeinsam = kotlin.system.measureNanoTime { repeat(3) { assertEquals(renten, gemeinsam()) } }
            val titel = kotlin.system.measureNanoTime {
                val anfrage = AssistentSuche.Suchanfrage(suche)
                assertEquals(renten, dokumente.filter { anfrage.titelPasst(it.second) })
            }
            println("Archiv=$anzahl einzeln_ns=$gesamtEinzeln gemeinsam_ns=$gesamtGemeinsam titel_ns=$titel")
        }
    }
}
