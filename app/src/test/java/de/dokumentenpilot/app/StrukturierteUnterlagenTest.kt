package de.dokumentenpilot.app

import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class StrukturierteUnterlagenTest {
    private val bezug = YearMonth.of(2026, 11)
    private fun auswerten(brief: String, archiv: List<Pair<String, String>>, texte: Map<String, String> = emptyMap()): MappenCheckliste {
        val punkte = UnterlagenErkennung.schreibenErkennen(brief, bezug)
        val mappe = UnterlagenMappe("synthetisch", "Test", mutableListOf(), anforderungen = punkte.toMutableList())
        val titel = archiv.toMap()
        val treffer = AutomatischeUnterlagen.vorschlagen(archiv, texte, mappe, punkte)
        AutomatischeUnterlagen.uebernehmen(mappe,
            AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, treffer, titel.keys, titel, texte), titel.keys)
        return MappenCheckliste(mappe, archiv, texte)
    }

    @Test fun bedingteSpaetereUndGetrennteUnterlagen() {
        val punkte = UnterlagenErkennung.schreibenErkennen(
            """
            Datum: 01.11.2026
            Persönliche Unterlagen
            • Gehaltsnachweise der letzten drei Monate
            • Gegebenenfalls Kreditverträge mit aktueller Saldenbestätigung
            • Baugenehmigung, folgt später
            """.trimIndent(), bezug)
        assertEquals(4, punkte.size)
        assertEquals(setOf(202608, 202609, 202610), UnterlagenMonate.erwartet(punkte.first()))
        assertTrue(punkte.first().pflicht)
        assertTrue(punkte.drop(1).none { it.pflicht })
    }

    @Test fun zweiPersonenAbdeckungWirdNichtGepoolt() {
        val titel = listOf("a8", "a9", "a10", "b8", "b10").map { it to "Dokument $it" }
        val texte = titel.associate { (id, _) ->
            val person = if (id.startsWith("a")) "Testperson Alpha" else "Testperson Beta"
            id to "Entgeltabrechnung\nArbeitnehmer: $person\nAbrechnungsmonat: ${id.drop(1)}/2026"
        }
        val punkt = auswerten("Gehaltsnachweise der letzten drei Monate von Ihnen beiden", titel, texte).punkte.single()
        assertEquals(5, punkt.dokumente.size)
        assertEquals(setOf(202609), punkt.fehlendeMonate)
        assertFalse(punkt.erfuellt)
    }

    @Test fun steuerjahreGetrenntUndAusstellungsdatumKeinSteuerjahr() {
        val titel = listOf("a" to "Einkommensteuerbescheid.pdf", "b" to "Einkommensteuererklärung 2024.pdf")
        val punkt = auswerten("Steuerbescheide 2023, 2024 und 2025", titel, mapOf(
            "a" to "Einkommensteuerbescheid\nDatum 01.02.2025\nVeranlagungszeitraum 2023",
            "b" to "Einkommensteuererklärung\nVeranlagungszeitraum 2024")).punkte
        assertEquals(listOf(2023, 2024, 2025), punkt.map { it.anforderung.jahr })
        assertEquals(listOf("a"), punkt.first().dokumente.map { it.first })
        assertTrue(punkt.drop(1).all { it.dokumente.isEmpty() })
    }

    @Test fun mehrdeutigerAktuellerMonatWirdNichtDurchJuliErsetzt() {
        val archiv = listOf("j" to "Lohnabrechnung 07/2026", "a" to "Lohnabrechnung 08/2026",
            "s1" to "Gehaltsabrechnung 09/2026", "s2" to "Entgeltabrechnung 09/2026", "o" to "Lohnabrechnung 10/2026")
        val punkt = auswerten("Die letzten drei Gehaltsabrechnungen", archiv).punkte.single()
        assertEquals(setOf("a", "o"), punkt.dokumente.map { it.first }.toSet())
        assertFalse(punkt.erfuellt)
    }
    @Test fun synthetischerSuchkernBeiVierArchivgroessen() {
        val arten = listOf("Gehaltsabrechnungen", "Steuerbescheid", "Kontoauszüge", "Kreditvertrag")
        val punkte = arten.map { UnterlagenAnforderung(it, 1, false) }
        val passende = listOf("lohn" to "Lohnabrechnung 10/2026", "steuer" to "Einkommensteuerbescheid 2025",
            "bank" to "Kontoauszug Oktober 2026", "kredit" to "Verbraucherdarlehensvertrag")
        for (groesse in listOf(50, 100, 500, 1000)) {
            val archiv = passende + (1..groesse - passende.size).map { "x$it" to "Synthetischer Lieferschein $it" }
            val texte = archiv.associate { (id, _) -> id to "Synthetischer Testinhalt. ".repeat(20) }
            val mappe = UnterlagenMappe("synthetisch", "Test", mutableListOf(), anforderungen = punkte.toMutableList())
            fun einzelsuche() = punkte.flatMap { punkt ->
                ChecklistenZuordnung.kandidaten(archiv, texte, punkt, emptySet(), emptySet(), emptySet())
                    .filter { it.vorschlag }.map { it.id }
            }.toSet()
            fun gemeinsameSuche() = AutomatischeUnterlagen.vorschlagen(archiv, texte, mappe, punkte).map { it.id }.toSet()
            val erwartet = passende.map { it.first }.toSet()
            assertEquals(erwartet, einzelsuche())
            assertEquals(erwartet, gemeinsameSuche())
            val einzeln = kotlin.system.measureNanoTime { repeat(3) { assertEquals(erwartet, einzelsuche()) } }
            val gemeinsam = kotlin.system.measureNanoTime { repeat(3) { assertEquals(erwartet, gemeinsameSuche()) } }
            println("Archiv=$groesse, getrennte Kandidatensuche ns=$einzeln, gemeinsames Profil ns=$gemeinsam")
        }
    }
}
