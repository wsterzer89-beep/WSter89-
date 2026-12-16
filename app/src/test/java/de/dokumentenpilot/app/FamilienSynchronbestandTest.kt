package de.dokumentenpilot.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilienSynchronbestandTest {
    @Test fun bestandIstAnFormatPeerUndLokaleIdentitaetGebunden() {
        assertTrue(FamilienSynchronbestand.passt(2, "peer", "peer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(1, "peer", "peer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "anderer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "peer", "owner", "anderer"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "peer", "", ""))
    }
}
