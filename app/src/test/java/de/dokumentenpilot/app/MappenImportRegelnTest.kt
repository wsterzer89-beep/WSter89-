package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MappenImportRegelnTest {
    @Test fun loeschplanUnterscheidetMappenDokumenteUndEigenstaendigesArchiv() {
        val bestand = listOf("nur" to "Scan", "anfrage" to "Altes Arbeitsschreiben",
            "mehrfach" to "Zweite Mappe", "kategorie" to "Kategorie", "beides" to "Kategorie und Mappe",
            "ohne" to "Eigenständiges Archiv", "unklar" to "Alter Bestand", "privat" to "Bewusst erhalten")
        val zuordnungen = mapOf("nur" to MappenImportRegeln.NUR_MAPPE,
            "anfrage" to MappenImportRegeln.KATEGORIE, "mehrfach" to MappenImportRegeln.NUR_MAPPE,
            "kategorie" to "Versicherungen", "beides" to "Allgemein",
            "ohne" to MappenImportRegeln.OHNE_KATEGORIE, "privat" to MappenImportRegeln.OHNE_KATEGORIE_PRIVAT)
        val haupt = UnterlagenMappe("a", "Testmappe",
            (bestand.map { it.first } + listOf("nur", "verwaist")).toMutableList())
        val weitere = UnterlagenMappe("b", "Weitere Testmappe", mutableListOf("mehrfach", "beides"))

        for (mappe in listOf(haupt, haupt.copy(anforderungsmappe = true))) {
            val plan = MappenImportRegeln.loeschplan(mappe, listOf(mappe, weitere), bestand, zuordnungen)
            assertEquals(listOf("nur", "anfrage"), plan.loeschen.map { it.first })
            assertEquals(listOf("mehrfach", "kategorie", "beides", "ohne", "unklar", "privat"),
                plan.behalten.map { it.first })
        }
    }

    @Test
    fun nurPrivateUnreferenzierteDateienWerdenAusgewaehlt() {
        val ids = listOf("privat", "original", "geteilt", "ocr", "fehlt", "privat")
        val ergebnis = MappenImportRegeln.loeschbareIds(
            ids, setOf("geteilt"), setOf("ocr"),
            setOf("privat", "original", "geteilt", "ocr")
        ) { if (it == "original") "Allgemein" else MappenImportRegeln.KATEGORIE }
        assertEquals(listOf("privat"), ergebnis)
    }

    @Test
    fun keineAuswahlOhnePrivateKategorie() {
        assertEquals(emptyList<String>(), MappenImportRegeln.loeschbareIds(
            listOf("a"), emptySet(), emptySet(), setOf("a")
        ) { "Allgemein" })
    }
}
