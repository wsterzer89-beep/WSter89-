package de.dokumentenpilot.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilienSynchronbestandTest {
    @Test fun anzeigeIstAnBootUndMonotoneStundeGebunden() {
        val grenze = FamilienSynchronbestand.ANZEIGEDAUER
        assertTrue(FamilienSynchronbestand.gueltig(7, 7, 20L, 20L + grenze - 1))
        assertFalse(FamilienSynchronbestand.gueltig(7, 7, 20L, 20L + grenze))
        assertFalse(FamilienSynchronbestand.gueltig(7, 8, 20L, 40L))
        assertFalse(FamilienSynchronbestand.gueltig(7, 7, 20L, 19L))
        assertFalse(FamilienSynchronbestand.gueltig(-1, -1, 20L, 40L))
    }
}
