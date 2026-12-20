package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FamilienSynchronbestandAndroidTest {
    @Test fun vollstaendigerEmpfangErsetztVerschluesseltenBestandAuchBeiLeeremKatalog() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("familie_synchronbestand_test_trust", 0)
        prefs.edit().clear().commit()
        val trust = FamilienGeraeteVertrauen.nurTest(prefs)
        val peer = "a".repeat(64)
        val zweiter = "b".repeat(64)
        assertTrue(trust.weiteresGeraetBestaetigen(peer))
        assertTrue(trust.weiteresGeraetBestaetigen(zweiter))
        val bestand = FamilienSynchronbestand(context, trust)
        val doc = FamilienArchivAustausch.Eintrag("fca27388-6161-4c35-a4c0-701bee636cf7.dp",
            "Synthetischer Namensbeleg", true, false, quellKategorie = "Synthetisch", mappen = listOf("Mappe"))
        val archiv = FamilienArchivAustausch(
            katalog = { emptyList() }, lesen = { _, _, _ -> false }, darfAnsehen = { _, _ -> false },
            auswaehlen = { _, _, _, _ -> null }, empfangen = { _, _, _ -> error("Keine Inhaltsübernahme") },
            katalogEmpfangen = { id, eintraege, _ -> assertTrue(bestand.speichern(id, eintraege)) }
        )
        try {
            assertTrue(bestand.speichern(peer, listOf(doc)))
            assertFalse(bestand.speichern(peer, emptyList()) { false })
            val metadaten = FamilienSynchronbestand.Dokument(doc.titel, doc.quellKategorie, doc.mappen)
            assertEquals(listOf(metadaten), FamilienSynchronbestand(context, trust).lesen(peer)?.dokumente)
            assertNull(bestand.lesen(zweiter))
            val werte = context.getSharedPreferences("familien_synchronbestand_v1", 0).all
            assertTrue(werte.values.any { it.toString().startsWith("gcm:v1:") })
            assertFalse(werte.toString().contains(doc.titel))
            val ausgabe = java.io.DataOutputStream(java.io.ByteArrayOutputStream())
            val teilweise = java.io.DataInputStream(byteArrayOf(0, 0, 0, 1).inputStream())
            assertTrue(runCatching { archiv.empfangen(peer, teilweise, ausgabe, { true }, metadaten = true) {} }.isFailure)
            assertEquals(listOf(metadaten), bestand.lesen(peer)?.dokumente)
            val leer = java.io.DataInputStream(byteArrayOf(0, 0, 0, 0, 0).inputStream())
            assertTrue(archiv.empfangen(peer, leer, ausgabe, { true }, metadaten = true) {})
            assertEquals(emptyList<FamilienSynchronbestand.Dokument>(), bestand.lesen(peer)?.dokumente)
            assertTrue(trust.geraetWiderrufen(peer))
            assertNull(bestand.lesen(peer))
        } finally {
            bestand.entfernen(peer)
            bestand.entfernen(zweiter)
            prefs.edit().clear().commit()
        }
    }
}
