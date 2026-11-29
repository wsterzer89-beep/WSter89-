package de.dokumentenpilot.app

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ChecklistenSpeicherTest {
    @Test fun manuelleNachweiseUndFilterBleibenVerschluesseltErhalten() {
        val basis = InstrumentationRegistry.getInstrumentation().targetContext
        val ordner = File(basis.cacheDir, "checklisten-test-" + java.util.UUID.randomUUID()).apply { mkdir() }
        val kontext = object : ContextWrapper(basis) { override fun getFilesDir(): File = ordner }
        try {
            val speicher = UnterlagenMappen(kontext)
            val mappe = speicher.neueMappe("Synthetische Mappe")
            val art = "Gehaltsabrechnungen"
            val anforderung = UnterlagenAnforderung(art, 2, true, 2025, 202501, 202503, "Alex Muster")
            mappe.anforderungen.add(anforderung)
            mappe.dokumentIds.addAll(listOf("scan-a", "scan-b"))
            mappe.nachweiseZuordnen(art, listOf("scan-a", "scan-b"))
            val eigenerPunkt = UnterlagenAnforderung("Skizze", 2, false, id = "test-punkt",
                titel = "Baustellenskizze", beschreibung = "Synthetische Beschreibung", pflicht = false)
            mappe.punktSpeichern(eigenerPunkt, 0)
            assertTrue(mappe.nachweisHinzufuegen(eigenerPunkt.schluessel, "foto"))
            val entfernterPunkt = UnterlagenAnforderung("Kontoauszüge", 1, false)
            mappe.punktSpeichern(entfernterPunkt, 1)
            mappe.punktEntfernen(entfernterPunkt)
            speicher.speichern(listOf(mappe))
            assertNotNull(speicher.aendern(mappe.id) { it.nachweisEntfernen(art, "scan-a") })

            val geladen = UnterlagenMappen(kontext).laden().single()
            assertEquals(listOf(eigenerPunkt, anforderung), geladen.checklistenpunkte())
            assertEquals(listOf("foto"), geladen.manuelleNachweise[eigenerPunkt.schluessel])
            assertTrue(entfernterPunkt.schluessel in geladen.entferntePunkte)
            assertEquals(listOf("scan-b"), geladen.manuelleNachweise[art])
            assertFalse(geladen.nachweisErlaubt(art, "scan-a"))
            assertTrue("scan-a" in geladen.dokumentIds)
            assertFalse(File(ordner, "unterlagen_mappen.json").exists())
            assertFalse(File(ordner, "unterlagen_mappen.gcm").readBytes().toString(Charsets.UTF_8).contains("Alex Muster"))
        } finally {
            ordner.deleteRecursively()
        }
    }
}
