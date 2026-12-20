package de.dokumentenpilot.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilienSynchronbestandTest {
    @Test fun vollstaendigerKatalogErfordertEindeutigeBegrenzteEintraege() {
        val doc = FamilienArchivAustausch.Eintrag("00000000-0000-0000-0000-000000000001.dp", "Test", false, false)
        assertTrue(FamilienSynchronbestand.vollstaendig(emptyList()))
        assertTrue(FamilienSynchronbestand.vollstaendig(listOf(doc)))
        assertFalse(FamilienSynchronbestand.vollstaendig(listOf(doc, doc)))
        assertFalse(FamilienSynchronbestand.vollstaendig(listOf(doc.copy(id = "../test.dp"))))
        assertFalse(FamilienSynchronbestand.vollstaendig(listOf(doc.copy(titel = "x".repeat(201)))))
        assertFalse(FamilienSynchronbestand.vollstaendig(listOf(doc.copy(mappen = List(33) { "Mappe $it" }))))
    }

    @Test fun bestandIstAnFormatPeerUndLokaleIdentitaetGebunden() {
        assertTrue(FamilienSynchronbestand.passt(2, "peer", "peer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(1, "peer", "peer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "anderer", "owner", "owner"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "peer", "owner", "anderer"))
        assertFalse(FamilienSynchronbestand.passt(2, "peer", "peer", "", ""))
    }
}
