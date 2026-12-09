package de.dokumentenpilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FamilienStandbyTest {
    @Test fun leaseEndetSpaetestensBeiAblaufDerNaechstenAutorisierung() {
        assertNull(FamilienStandby.aufschub(emptyList()))
        assertNull(FamilienStandby.aufschub(listOf(0L)))
        assertEquals(FamilienStandby.Aufschub(120_000L, 120_000L),
            FamilienStandby.aufschub(listOf(0L, 120_000L, 900_000L, null)))
        assertEquals(FamilienStandby.Aufschub(600_000L, 540_000L),
            FamilienStandby.aufschub(listOf(null)))
    }

    @Test fun fehlerGrenzenDieWartezeitAuchOhneNetzwerkSignal() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L),
            (1..7).map(FamilienStandby::wartezeit))
        assertEquals(60_000L, FamilienStandby.wartezeit(Int.MAX_VALUE))
    }
}
