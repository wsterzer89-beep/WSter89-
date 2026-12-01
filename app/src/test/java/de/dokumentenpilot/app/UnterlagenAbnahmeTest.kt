package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class UnterlagenAbnahmeTest {
    private fun auswerten(brief: String, archiv: List<Pair<String, String>>, texte: Map<String, String> = emptyMap()): MappenCheckliste {
        val punkte = UnterlagenErkennung.anforderungenErkennen(brief)
        val mappe = UnterlagenMappe("m", "Nachweismappe", mutableListOf(), anforderungen = punkte.toMutableList())
        val ids = archiv.map { it.first }.toSet()
        val treffer = AutomatischeUnterlagen.vorschlagen(archiv, texte, mappe, punkte)
        AutomatischeUnterlagen.uebernehmen(mappe, AutomatischeUnterlagen.eindeutigeZuordnungen(
            mappe, treffer, ids, archiv.toMap(), texte), ids)
        return MappenCheckliste(mappe, archiv, texte)
    }

    private val lohn = "Schreibdatum: 15.04.2025\nBitte reichen Sie Gehaltsabrechnungen der letzten drei Monate ein."
    private val archiv = listOf("j" to "Lohnabrechnung 2025-01.pdf", "f" to "Entgeltabrechnung Februar 2025.pdf",
        "m" to "Synthetische Abrechnung.pdf", "a" to "Lohnabrechnung April 2025.pdf")
    private val texte = mapOf("m" to "Bezügemitteilung\nAbrechnungsmonat:\nMärz 2025\nAuszahlung 04.04.2025")

    @Test fun dreiVerschiedeneMonate() {
        val punkt = auswerten(lohn, archiv, texte).punkte.single()
        assertTrue(punkt.erfuellt)
        assertEquals(setOf("j", "f", "m"), punkt.dokumente.map { it.first }.toSet())
    }

    @Test fun teilabdeckungNenntFehlendenMonatUndZaehltKopienNicht() {
        val auswahl = archiv.filter { it.first != "m" }
        val punkt = auswerten(lohn, auswahl).punkte.single()
        assertEquals(2, punkt.monatsAbdeckung)
        assertEquals(setOf(202503), punkt.fehlendeMonate)
        val mitKopie = auswerten(lohn, auswahl + ("f2" to "Entgeltabrechnung 02.2025 Kopie.pdf")).punkte.single()
        assertFalse(mitKopie.erfuellt)
        assertEquals(setOf(202502, 202503), mitKopie.fehlendeMonate)
    }

    @Test fun kontoauszugKannMehrereMonateAbdecken() {
        val punkt = auswerten("Kontoauszüge von 11/2024 bis 02/2025",
            listOf("a" to "Kontoauszug Quartal.pdf", "b" to "Bankauszug Februar 2025.pdf"),
            mapOf("a" to "Kontoauszug\nAuszugszeitraum: 01.11.2024 bis 31.01.2025")).punkte.single()
        assertTrue(punkt.erfuellt)
        assertEquals(4, punkt.monatsAbdeckung)
        assertEquals(2, punkt.dokumente.size)
    }

    @Test fun veranlagungsjahrUndKeineVorlageAlsNachweis() {
        val punkt = auswerten("Einkommensteuerbescheid für das Steuerjahr 2023",
            listOf("r" to "Bescheid.pdf", "f" to "Steuerbescheid 2024.pdf", "v" to "Bitte beachten.pdf"),
            mapOf("r" to "Einkommensteuerbescheid\nDatum 05.04.2025\nVeranlagungszeitraum 2023",
                "v" to "Bitte reichen Sie folgende Unterlagen ein: Einkommensteuerbescheid für das Jahr 2023.")).punkte.single()
        assertEquals(listOf("r"), punkt.dokumente.map { it.first })
    }

    @Test fun fehlendesBezugsdatumErzeugtKeineVollstaendigkeit() {
        val punkt = auswerten("Gehaltsabrechnungen der letzten sechs Monate", archiv, texte).punkte.single()
        assertEquals(6, punkt.anforderung.relativeMonate)
        assertTrue(punkt.dokumente.isEmpty())
        assertFalse(punkt.erfuellt)
    }
}
