package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FamilienArchivEndpunktTest {
    private fun endpunkt(port: Int, hintergrund: Boolean) = FamilienArchivWlan.Endpunkt(
        FamilienTestEinladungFormat.Einladung("192.168.1.20", port, "A".repeat(43), "a".repeat(64)), hintergrund)

    @Test fun lesenVerwendetHintergrundAuchWennFamilienoberflaecheZuerstGefundenWird() {
        val oberflaeche = endpunkt(10001, false)
        val dienst = endpunkt(10002, true)
        assertEquals(listOf(dienst, oberflaeche),
            FamilienArchivWlan.reihenfolge(listOf(oberflaeche, dienst, dienst), bearbeiten = false))
        assertEquals(listOf(dienst), FamilienArchivWlan.reihenfolge(listOf(dienst), bearbeiten = false))
    }

    @Test fun bearbeitungVerbleibtBeimVorhandenenVordergrundpfad() {
        val oberflaeche = endpunkt(10001, false)
        val dienst = endpunkt(10002, true)
        assertEquals(listOf(oberflaeche), FamilienArchivWlan.reihenfolge(listOf(dienst, oberflaeche), bearbeiten = true))
        assertEquals(emptyList<FamilienArchivWlan.Endpunkt>(), FamilienArchivWlan.reihenfolge(listOf(dienst), bearbeiten = true))
    }
}
