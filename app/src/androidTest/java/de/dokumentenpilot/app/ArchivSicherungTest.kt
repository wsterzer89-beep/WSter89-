package de.dokumentenpilot.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InterruptedIOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ArchivSicherungTest {
    @Test fun prueftVorUebernahmeUndErhaeltNotizenMappenOcrUndDuplikate() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val quelle = TestArchiv(app)
        val ziel = TestArchiv(app)
        try {
            val id = "${UUID.randomUUID()}.dp"
            val pdf = "%PDF-1.4\nSynthetischer Beleg\n%%EOF".toByteArray()
            val key = ArchivSchluessel.holen(quelle, erzeugen = true)
            File(File(quelle.filesDir, "dokumente").apply { mkdirs() }, id)
                .writeBytes(ArchivKryptografie.verschluesseln(pdf, key))
            FamilienArchivDaten.indexSpeichern(quelle, listOf(id to "Synthetischer Beleg"))
            assertTrue(ArchivEinstellungen(quelle, ArchivEinstellungen.KATEGORIEN).speichern(id, "Test"))
            assertTrue(ArchivEinstellungen(quelle, ArchivEinstellungen.EIGENE).speichern("liste", "Allgemein\nTest"))
            assertTrue(ArchivEinstellungen(quelle, "import_notizen").speichern(id, "Synthetische Notiz"))
            OcrIndexBestand.speichern(quelle, id, "Synthetischer OCR-Text", key) {}
            OcrWarteschlange(quelle).nurLaden = true
            val mappen = UnterlagenMappen(quelle)
            val mappe = mappen.neueMappe("Synthetische Mappe")
            mappe.dokumentIds.add(id)
            mappe.angeforderteUnterlagen.add("Synthetischer Beleg")
            mappe.manuelleNachweise["Synthetischer Beleg"] = mutableListOf(id)
            mappen.speichern(listOf(mappe))
            val code = SicherungFormat.neuerSchluessel()
            val export = ByteArrayOutputStream().apply { ArchivSicherung(quelle).sichern(this, code) { _, _ -> } }
                .toByteArray()
            val restore = ArchivSicherung(ziel)
            assertThrows(Exception::class.java) {
                restore.vorbereiten(export.copyOf(export.size - 2).inputStream(), code) { _, _ -> }
            }
            assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
            restore.vorbereiten(export.inputStream(), code) { _, _ -> }.use { plan ->
                var schritte = 0
                assertThrows(InterruptedIOException::class.java) {
                    restore.uebernehmen(plan) { if (++schritte == 3) throw InterruptedIOException() }
                }
            }
            assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
            assertTrue(UnterlagenMappen(ziel).laden().isEmpty())
            assertFalse(OcrWarteschlange(ziel).nurLaden)
            restore.vorbereiten(export.inputStream(), code) { _, _ -> }.use { plan -> restore.uebernehmen(plan) {} }
            val (zielId, titel) = FamilienArchivDaten.indexLesen(ziel).single()
            assertEquals("Synthetischer Beleg", titel)
            assertArrayEquals(pdf, FamilienArchivDaten.entschluesseln(ziel, zielId))
            assertEquals("Synthetische Notiz", ArchivEinstellungen(ziel, "import_notizen").lesen(zielId))
            assertEquals("Test", ArchivEinstellungen(ziel, ArchivEinstellungen.KATEGORIEN).lesen(zielId))
            assertTrue(OcrWarteschlange(ziel).nurLaden)
            assertEquals("Synthetischer OCR-Text", OcrHintergrundDienst.ocrLesen(ziel, zielId))
            assertEquals(listOf(zielId), UnterlagenMappen(ziel).laden().single().manuelleNachweise.values.single())
            restore.vorbereiten(export.inputStream(), code) { _, _ -> }.use { plan ->
                assertEquals(1, plan.duplikate)
                assertTrue(plan.neu.isEmpty())
                assertTrue(plan.neueMappen.isEmpty())
            }
            assertTrue(FamilienGeraeteVertrauen(ziel).bestaetigtePeers().isEmpty())
        } finally {
            quelle.close()
            ziel.close()
        }
    }

    @Test fun geraetewechselErgaenztDuplikatOcrMitRollback() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val quelle = TestArchiv(app)
        val ziel = TestArchiv(app)
        try {
            val pdf = "%PDF-1.4\nSynthetischer Gerätewechsel\n%%EOF".toByteArray()
            fun ablegen(context: Context, titel: String): Pair<String, javax.crypto.SecretKey> {
                val id = "${UUID.randomUUID()}.dp"
                val key = ArchivSchluessel.holen(context, erzeugen = true)
                File(File(context.filesDir, "dokumente").apply { mkdirs() }, id)
                    .writeBytes(ArchivKryptografie.verschluesseln(pdf, key))
                FamilienArchivDaten.indexSpeichern(context, listOf(id to titel))
                return id to key
            }
            val (quellId, key) = ablegen(quelle, "Quellname")
            val (zielId) = ablegen(ziel, "Zielname")
            val notizen = ArchivEinstellungen(ziel, "import_notizen")
            assertTrue(notizen.speichern(zielId, "Bestehende Zielnotiz"))
            OcrIndexBestand.speichern(quelle, quellId, "Synthetischer OCR-Text", key) {}
            val code = Sicherungsschluessel.neu()
            val wire = ByteArrayOutputStream().apply {
                val strom = GeraetewechselDaten.Ausgabe(java.io.DataOutputStream(this)) {}
                ArchivSicherung(quelle).sichern(strom, code, "en") { _, _ -> }
                strom.abschliessen()
            }.toByteArray()
            val restore = ArchivSicherung(ziel)
            fun vorbereiten() = restore.vorbereiten(GeraetewechselDaten.Eingabe(
                java.io.DataInputStream(wire.inputStream())) {}, code, geraetewechsel = true) { _, _ -> }
            vorbereiten().use { plan ->
                assertEquals(setOf(zielId), plan.ocrErgaenzungen)
                assertEquals(1, plan.duplikate)
                assertNull(plan.sprache)
                var schritte = 0
                assertThrows(InterruptedIOException::class.java) {
                    restore.uebernehmen(plan) { if (++schritte == 3) throw InterruptedIOException() }
                }
            }
            assertFalse(OcrHintergrundDienst.ocrDatei(ziel, zielId).exists())
            vorbereiten().use { restore.uebernehmen(it) {} }
            assertEquals(listOf(zielId to "Zielname"), FamilienArchivDaten.indexLesen(ziel))
            assertEquals("Bestehende Zielnotiz", notizen.lesen(zielId))
            assertEquals("Synthetischer OCR-Text", OcrHintergrundDienst.ocrLesen(ziel, zielId))
            assertArrayEquals(pdf, FamilienArchivDaten.entschluesseln(quelle, quellId))
        } finally {
            quelle.close()
            ziel.close()
        }
    }

    @Test fun dateiauswahlWartetAuchNachNeuerstellungAufArchivFreigabe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(android.content.Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            var freigegeben = false
            var gestartet = 0
            var fenster: android.app.AlertDialog? = null
            val datei = android.net.Uri.parse("content://synthetisch/sicherung.dpbackup")
            fun oberflaeche() = SicherungOberflaeche(activity, java.util.concurrent.Executor { it.run() },
                { freigegeben }, { gestartet++; fenster = it }, {}, { text, _ ->
                    android.widget.Button(activity).apply { this.text = text }
                }, {})
            instrumentation.runOnMainSync {
                val vorNeuerstellung = oberflaeche()
                assertTrue(vorNeuerstellung.ergebnis(6912, android.app.Activity.RESULT_OK, android.content.Intent().setData(datei)))
                assertEquals(0, gestartet)
                assertEquals(datei.toString(), vorNeuerstellung.vorgemerkteWiederherstellung())
                val nachNeuerstellung = oberflaeche()
                nachNeuerstellung.vorgemerkteWiederherstellung(checkNotNull(vorNeuerstellung.vorgemerkteWiederherstellung()))
                nachNeuerstellung.fortsetzen()
                assertEquals(0, gestartet)
                freigegeben = true
                nachNeuerstellung.fortsetzen()
                nachNeuerstellung.fortsetzen()
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals(1, gestartet)
                assertNotNull(fenster)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun grosseSicherungNachEntfernenDesQuellSchluesselsWiederherstellen() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val quelle = TestArchiv(app)
        val ziel = TestArchiv(app)
        val alias = "sicherung-test-${UUID.randomUUID()}"
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        // The temporary share provider only serves explicitly authorized sharing sessions.
        val providerOrdner = File(app.cacheDir, "kamera").apply { mkdirs() }
        val datei = File(providerOrdner, "$alias.dpbackup")
        try {
            val altKey = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
                init(android.security.keystore.KeyGenParameterSpec.Builder(alias,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            }.generateKey()
            val ordner = File(quelle.filesDir, "dokumente").apply { mkdirs() }
            val erwartet = mutableMapOf<String, String>()
            val index = List(8) { i ->
                val id = "${UUID.randomUUID()}.dp"
                val titel = "Synthetischer Beleg $i"
                val pdf = ByteArray(9 * 1024 * 1024) { (65 + i).toByte() }
                "%PDF-1.4\n".toByteArray().copyInto(pdf)
                "%%EOF".toByteArray().copyInto(pdf, pdf.size - 5)
                erwartet[titel] = DokumentDuplikate.sha256(pdf)
                File(ordner, id).writeBytes(ArchivKryptografie.verschluesseln(pdf, altKey))
                id to titel
            }
            FamilienArchivDaten.indexSpeichern(quelle, index)
            val code = SicherungFormat.neuerSchluessel()
            datei.outputStream().use { ArchivSicherung(quelle) { altKey }.sichern(it, code) { _, _ -> } }
            assertTrue(datei.length() >= 70_000_000L)
            store.deleteEntry(alias)
            assertFalse(store.containsAlias(alias))

            val restore = ArchivSicherung(ziel)
            datei.inputStream().use { ein ->
                assertThrows(SicherungFormat.Fehler::class.java) {
                    restore.vorbereiten(ein, SicherungFormat.neuerSchluessel()) { _, _ -> }
                }
            }
            datei.inputStream().use { ein ->
                assertThrows(InterruptedIOException::class.java) {
                    restore.vorbereiten(ein, code) { n, _ -> if (n >= 2) throw InterruptedIOException() }
                }
            }
            assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
            val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.kamera", datei)
            val fortschritt = mutableListOf<Long>()
            SicherungQuelle.lesen(app.contentResolver, uri) { ein, laenge ->
                assertEquals(datei.length(), laenge)
                val gelesen = SicherungQuelle.Fortschritt(ein) { fortschritt.add(it) }
                restore.vorbereiten(gelesen, code) { _, _ -> }.use { restore.uebernehmen(it) {} }
            }
            assertTrue(fortschritt.zipWithNext().all { (vorher, nachher) -> vorher <= nachher })
            assertEquals(datei.length(), fortschritt.last())
            val wiederhergestellt = FamilienArchivDaten.indexLesen(ziel).associate { (id, titel) ->
                titel to DokumentDuplikate.sha256(FamilienArchivDaten.entschluesseln(ziel, id))
            }
            assertEquals(erwartet, wiederhergestellt)
        } finally {
            if (store.containsAlias(alias)) store.deleteEntry(alias)
            datei.delete()
            quelle.close()
            ziel.close()
        }
    }

    private class TestArchiv(private val app: Context) : ContextWrapper(app), AutoCloseable {
        private val id = "sicherung-test-${UUID.randomUUID()}"
        private val root = File(app.cacheDir, id).apply { mkdir() }
        private val prefs = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
            app.getSharedPreferences("$id-$name".also { prefs.add(it) }, mode)

        override fun close() {
            prefs.forEach(app::deleteSharedPreferences)
            root.deleteRecursively()
        }
    }
}
