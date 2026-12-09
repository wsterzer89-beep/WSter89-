package de.dokumentenpilot.app

import de.dokumentenpilot.app.FamilienBerechtigungen.Aktion
import de.dokumentenpilot.app.FamilienBerechtigungen.Bereich
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilienFreigabeUebersichtTest {
    private val owner = "owner"
    private val alpha = "alpha"
    private val beta = "beta"
    private val gamma = "gamma"

    private fun eintrag(id: String, kategorie: String = "Verträge") =
        FamilienArchivDaten.Eintrag(FamilienBerechtigungen.Dokument(id, owner, kategorie, setOf("mappe")),
            "Synthetisch $id", mapOf("mappe" to "Belege"))

    private fun regel(peer: String, bereich: Bereich, id: String, vararg rechte: Aktion, automatisch: Boolean = false) =
        FamilienBerechtigungen.Freigabe(peer, bereich, id, rechte.toSet(),
            setOf("a", "b").takeUnless { bereich == Bereich.DOKUMENT }.orEmpty(),
            automatisch, archivEigentuemerId = owner)

    @Test fun ueberlappendeRegelnZaehlenProEmpfaengerEinmalUndPrivateAusnahmenGewinnen() {
        val a = eintrag("a")
        val b = eintrag("b")
        val neu = eintrag("neu")
        val mappe = regel(alpha, Bereich.MAPPE, "mappe", Aktion.ANSEHEN, automatisch = true)
        val direkt = regel(alpha, Bereich.DOKUMENT, "a", Aktion.ANSEHEN, Aktion.SUCHEN)
        val archiv = regel(beta, Bereich.GESAMTES_ARCHIV, "", Aktion.ANSEHEN)
        val dritte = regel(gamma, Bereich.DOKUMENT, "b", Aktion.ANSEHEN, Aktion.ASSISTENT)
        val regeln = FamilienArchivFreigaben.Regeln(listOf(mappe, direkt, archiv, dritte), emptySet())
        val katalog = listOf(a, a, b, neu)
        val fuerAlpha = FamilienFreigabeUebersicht.zugriffe(alpha, katalog, regeln.copy(privat = setOf("b")), emptyList())
        val fuerBeta = FamilienFreigabeUebersicht.zugriffe(beta, katalog, regeln, emptyList())
        val fuerGamma = FamilienFreigabeUebersicht.zugriffe(gamma, katalog, regeln, emptyList())
        assertEquals(listOf("a", "neu"), fuerAlpha.map { it.eintrag.dokument.id })
        assertEquals(listOf(mappe, direkt), fuerAlpha.first().urspruenge)
        assertEquals(listOf("a", "b"), fuerBeta.map { it.eintrag.dokument.id })
        assertEquals(setOf(Aktion.ANSEHEN), fuerBeta.first().rechte)
        assertEquals(listOf("b"), fuerGamma.map { it.eintrag.dokument.id })
        assertEquals(setOf(Aktion.ANSEHEN, Aktion.ASSISTENT), fuerGamma.single().rechte)
    }

    @Test fun gruppenUndSucheNutzenNurWirksameZugriffeUndZaehlenEindeutigeDateien() {
        val a = eintrag("a").copy(titel = "Synthetischer Übertrag.pdf", mappen = mapOf("mappe" to "Belege", "zweite" to "Archiv"))
        val b = eintrag("b").copy(titel = "Synthetischer Privatbeleg.pdf")
        val c = eintrag("c", "Familie").let {
            it.copy(dokument = it.dokument.copy(mappenIds = emptySet()), mappen = emptyMap())
        }
        val archiv = regel(alpha, Bereich.GESAMTES_ARCHIV, "", Aktion.ANSEHEN, automatisch = true)
        val kategorie = regel(alpha, Bereich.KATEGORIE, "Verträge", Aktion.ANSEHEN, Aktion.UEBERNEHMEN)
        val direkt = regel(alpha, Bereich.DOKUMENT, "a", Aktion.ANSEHEN, Aktion.WEITERGEBEN)
        val regeln = FamilienArchivFreigaben.Regeln(listOf(archiv, kategorie, direkt), setOf("b"))
        val katalog = listOf(a, a, b, c)
        val zugriffe = FamilienFreigabeUebersicht.zugriffe(alpha, katalog, regeln, emptyList())
        val anzeige = FamilienDokumentAnzeige.Bestand(zugriffe + zugriffe)
        val gruppe = FamilienDokumentAnzeige.Gruppierung.entries
        val kategorien = anzeige.gruppen(gruppe[0], "", "Ohne Mappe") { it }
        assertEquals(mapOf("Familie" to 1, "Verträge" to 1), kategorien.associate { it.name to it.dokumente.size })
        val mappen = anzeige.gruppen(gruppe[1], "", "Ohne Mappe") { it }
        assertEquals(mapOf("Belege" to 1, "Archiv" to 1, "Ohne Mappe" to 1),
            mappen.associate { it.name to it.dokumente.size })
        assertEquals(2, anzeige.gruppen(gruppe[2], "", "Ohne Mappe") { it }.single().dokumente.size)
        val treffer = anzeige.gruppen(gruppe[2], "UEBERTRAG", "Ohne Mappe") { it }.single().dokumente.single()
        assertEquals(setOf(Aktion.ANSEHEN, Aktion.UEBERNEHMEN, Aktion.WEITERGEBEN), treffer.rechte)
        assertTrue(anzeige.gruppen(gruppe[2], "Privatbeleg", "Ohne Mappe") { it }.single().dokumente.isEmpty())
        assertEquals(listOf("b"), FamilienDokumentAnzeige.ausnahmen(katalog, regeln).map { it.dokument.id })
        val nachLoeschung = FamilienFreigabeUebersicht.zugriffe(alpha, listOf(b, c), regeln, emptyList())
        assertEquals(listOf("c"), FamilienDokumentAnzeige.Bestand(nachLoeschung)
            .gruppen(gruppe[2], "", "Ohne Mappe") { it }.single().dokumente.map { it.eintrag.dokument.id })
    }

    @Test fun widerrufZeigtVerbleibendenZugriffUndGeaenderteRechte() {
        val a = eintrag("a")
        val b = eintrag("b")
        val mappe = regel(alpha, Bereich.MAPPE, "mappe", Aktion.ANSEHEN, Aktion.SUCHEN)
        val direkt = regel(alpha, Bereich.DOKUMENT, "a", Aktion.ANSEHEN)
        val regeln = FamilienArchivFreigaben.Regeln(listOf(mappe, direkt), emptySet())
        val vorher = FamilienFreigabeUebersicht.zugriffe(alpha, listOf(a, b), regeln, emptyList())
        val nachher = FamilienFreigabeUebersicht.zugriffe(alpha, listOf(a, b), regeln.copy(freigaben = listOf(direkt)), emptyList())
        assertEquals(FamilienFreigabeUebersicht.Widerruf(1, 1, 1),
            FamilienFreigabeUebersicht.auswirkung(vorher, nachher, mappe))
        assertTrue(FamilienFreigabeUebersicht.umfasst(nachher.single(), Bereich.KATEGORIE, "Verträge"))
    }

    @Test fun privaterMappenausschlussSchlaegtArchivKategorieUndDirekteRegelnAuchFuerNeueDokumente() {
        val a = eintrag("a")
        val neu = eintrag("neu")
        val ausserhalb = eintrag("ausserhalb").let { it.copy(dokument = it.dokument.copy(mappenIds = emptySet()), mappen = emptyMap()) }
        val katalog = listOf(a, a, neu, ausserhalb)
        val regelnA = FamilienArchivFreigaben.Regeln(listOf(
            regel(alpha, Bereich.GESAMTES_ARCHIV, "", Aktion.ANSEHEN, automatisch = true),
            regel(alpha, Bereich.KATEGORIE, "Verträge", Aktion.ANSEHEN, automatisch = true),
            regel(alpha, Bereich.DOKUMENT, "a", Aktion.ANSEHEN, Aktion.SUCHEN)
        ), emptySet())
        val regelnB = FamilienArchivFreigaben.Regeln(
            listOf(regel(beta, Bereich.GESAMTES_ARCHIV, "", Aktion.ANSEHEN, automatisch = true)), emptySet())
        val sperre = regelnA.ausschluss(Bereich.MAPPE, "mappe", entziehen = true)
        assertEquals(listOf("ausserhalb"), FamilienFreigabeUebersicht.zugriffe(alpha, katalog, sperre, emptyList())
            .map { it.eintrag.dokument.id })
        assertEquals(3, FamilienFreigabeUebersicht.zugriffe(beta, katalog, regelnB, emptyList()).size)
        assertEquals(listOf("ausserhalb"), FamilienArchivDaten.neuesAngebot(alpha, katalog, emptyList(), sperre, false).map { it.id })
        assertEquals(regelnA, sperre.ausschluss(Bereich.MAPPE, "mappe", entziehen = false))
    }
}
