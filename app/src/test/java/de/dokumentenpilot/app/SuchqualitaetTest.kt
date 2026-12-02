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

    @Test fun allgemeineEntgeltsucheFindetAuchUndatierteTitelUndMehrereTitelJeMonat() {
        val dokumente = listOf("a" to "Entgeltnachweis Arbeitgeber Alpha.pdf",
            "b" to "ENTGELT-NACHWEIS_Arbeitgeber-Beta.pdf",
            "c" to "Entgeltnachweis Arbeitgeber Alpha 09-2026.pdf",
            "d" to "Entgeltnachweis Arbeitgeber Alpha Korrektur 09-2026.pdf",
            "e" to "Lohnsteuerbescheinigung 2026.pdf")
        val texte = mapOf("a" to "Bitte reichen Sie folgende Unterlagen ein.")
        val anfrage = checkNotNull(AssistentErkennung.erkennen("Entgeltnachweis"))
        assertEquals(dokumente.take(4), AssistentSuche.assistentTreffer(dokumente, texte, anfrage))
        assertEquals(dokumente.take(4), dokumente.filter {
            AssistentSuche.ocrSuchePasst(it.second, texte[it.first].orEmpty(), "entgeltnachweis")
        })
        val anforderungen = UnterlagenErkennung.anforderungenErkennen("Entgeltnachweis")
        assertFalse(AssistentSuche.unterlagenZusammenstellen(dokumente, texte, anforderungen).any { it.first in setOf("a", "e") })
    }

    @Test fun titeltrefferWerdenVorDemBedarfsgerechtenIndexzugriffGemeldet() {
        val archiv = listOf("ocr" to "Scan 12.pdf", "titel" to "Entgeltnachweis Testbetrieb.pdf")
        val schritte = mutableListOf<String>()
        val treffer = AssistentSuche.dokumenteDurchsuchen(archiv, emptyMap(), "Entgeltnachweis",
            geprueft = {}, kandidat = { schritte.add("Treffer ${it.first}") },
            indexText = { id ->
                schritte.add("Index $id")
                "Entgeltabrechnung\nAbrechnungsmonat: 09/2026"
            })
        assertEquals(listOf("Treffer titel", "Index ocr", "Treffer ocr"), schritte)
        assertEquals(listOf("titel", "ocr"), treffer.map { it.first })
    }

    @Test fun aktuellerRentennachweisWirdNachAusstellungsdatumAutomatischZugeordnet() {
        val punkt = UnterlagenAnforderung("Renteninformation", null, true)
        val mappe = UnterlagenMappe("m", "Testmappe", mutableListOf(), anforderungen = mutableListOf(punkt))
        val belege = listOf("alt" to "Renteninformation A.pdf", "neu" to "Renteninformation B.pdf",
            "auskunft" to "Rentenauskunft 2026.pdf", "bescheid" to "Rentenbescheid 2026.pdf")
        val texte = mapOf("alt" to "Ausstellungsdatum: 15.03.2024", "neu" to "Ausstellungsdatum: 15.07.2026")
        val ids = belege.map { it.first }.toSet()
        val vorschlaege = AutomatischeUnterlagen.vorschlagen(belege, texte, mappe, listOf(punkt))
        assertEquals(setOf("alt", "neu"), vorschlaege.map { it.id }.toSet())
        assertEquals(listOf("neu"), AutomatischeUnterlagen.eindeutigeZuordnungen(
            mappe, vorschlaege, ids, belege.toMap(), texte).map { it.id })
    }

    @Test fun profilUndEinzelaufrufFindenDieselbenTreffer() {
        for (anzahl in listOf(50, 100, 500, 1000, 5000)) {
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
