package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlusAngebotsAktionenTest {
    @Test
    fun kaufBenoetigtSichereKonfigurationPlayPreisUndGeeignetenLizenzstatus() {
        for (status in PlusPlayPreis.Zustand.entries) {
            assertFalse(PlusAngebotsAktionen.kaufen(false, true, status))
            assertFalse(PlusAngebotsAktionen.kaufen(true, false, status))
            assertEquals(
                status in setOf(PlusPlayPreis.Zustand.FREI, PlusPlayPreis.Zustand.ABGEBROCHEN, PlusPlayPreis.Zustand.WIDERRUFEN),
                PlusAngebotsAktionen.kaufen(true, true, status)
            )
        }
    }

    @Test
    fun wiederherstellungBrauchtKeinenPreisAberSichereKonfiguration() {
        for (status in PlusPlayPreis.Zustand.entries) {
            assertFalse(PlusAngebotsAktionen.wiederherstellen(false, status))
            assertEquals(
                status != PlusPlayPreis.Zustand.AKTIV && status != PlusPlayPreis.Zustand.PRUEFT,
                PlusAngebotsAktionen.wiederherstellen(true, status)
            )
        }
    }
}
