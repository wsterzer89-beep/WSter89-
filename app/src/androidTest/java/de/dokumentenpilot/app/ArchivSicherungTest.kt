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
    @Test fun hundertMiBDokumentMitVorbereitungOcrUndAtomarerUebernahme() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val quelle = TestArchiv(app)
        val ziel = TestArchiv(app)
        val backup = File.createTempFile("sicherung-100mib-", ".dpbackup", app.cacheDir)
        try {
            val id = "${UUID.randomUUID()}.dp"
            val datei = File(File(quelle.filesDir, "dokumente").apply { mkdirs() }, id)
            val key = ArchivSchluessel.holen(quelle, erzeugen = true)
            val groesse = SicherungFormat.MAX_PDF_DATEI
            val hash = SicherungPdf.ablegen(datei, groesse, key, {}, blockformat = true) { aus ->
                val block = ByteArray(SicherungFormat.PDF_BLOCK) { 65 }
                repeat(groesse / block.size) { i ->
                    if (i == 0) "%PDF-1.7".toByteArray().copyInto(block)
                    if (i == 1) block.fill(65)
                    if (i == groesse / block.size - 1) "%%EOF".toByteArray().let { it.copyInto(block, block.size - it.size) }
                    aus.write(block)
                }
            }
            FamilienArchivDaten.indexSpeichern(quelle, listOf(id to "Synthetisches Großdokument"))
            OcrIndexBestand.speichern(quelle, id, "Synthetischer OCR-Text", key) {}
            val code = SicherungFormat.neuerSchluessel()
            backup.outputStream().buffered().use { ArchivSicherung(quelle).sichern(it, code) { _, _ -> } }
            val restore = ArchivSicherung(ziel)
            backup.inputStream().buffered().use { ein ->
                restore.vorbereiten(ein, code) { _, _ -> }.use { plan ->
                    assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
                    restore.uebernehmen(plan) {}
                }
            }
            val neu = FamilienArchivDaten.indexLesen(ziel).single().first
            val zielKey = ArchivSchluessel.holen(ziel)
            assertEquals(hash, SicherungPdf.hash(File(File(ziel.filesDir, "dokumente"), neu), zielKey) {})
            assertEquals("Synthetischer OCR-Text", OcrHintergrundDienst.ocrLesen(ziel, neu))
            assertEquals(hash, SicherungPdf.hash(datei, key) {})
        } finally {
            backup.delete()
            quelle.close()
            ziel.close()
        }
    }

    @Test fun historischeV1SicherungErhaeltDokumentKategorieMappeUndOcr() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ziel = TestArchiv(instrumentation.targetContext)
        val code = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
        fun quelle() = instrumentation.context.assets.open("dokumentenpilot-altbackup-v1.dpbackup")
        try {
            val restore = ArchivSicherung(ziel)
            assertThrows(SicherungFormat.Fehler::class.java) {
                quelle().use { restore.vorbereiten(it, "BA" + code.drop(2)) { _, _ -> }.close() }
            }
            assertThrows(java.io.IOException::class.java) {
                quelle().use { restore.vorbereiten(it, code) { _, _ -> throw java.io.IOException("Simulierter Schreibabbruch") }.close() }
            }
            assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
            quelle().use { alt -> restore.vorbereiten(alt, code) { _, _ -> }.use { restore.uebernehmen(it) {} } }
            val (id, titel) = FamilienArchivDaten.indexLesen(ziel).single()
            assertEquals("Synthetisch", titel)
            assertArrayEquals("%PDF-1.4\nSynthetischer Altbestand\n".toByteArray(),
                FamilienArchivDaten.entschluesseln(ziel, id))
            assertEquals("Belege", ArchivEinstellungen(ziel, ArchivEinstellungen.KATEGORIEN).lesen(id))
            assertEquals("Alte Notiz", ArchivEinstellungen(ziel, "import_notizen").lesen(id))
            assertEquals("Testmappe", UnterlagenMappen(ziel).laden().single().name)
            assertEquals(listOf(id), UnterlagenMappen(ziel).laden().single().dokumentIds)
            assertEquals("Synthetischer OCR-Altbestand", OcrHintergrundDienst.ocrLesen(ziel, id))
            quelle().use { alt -> restore.vorbereiten(alt, code) { _, _ -> }.use { assertEquals(1, it.duplikate) } }
        } finally {
            ziel.close()
        }
    }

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
            // Error bypasses the in-process exception handler after writing the journal.
            vorbereiten().use { plan ->
                var schritte = 0
                assertThrows(SimuliertesProzessende::class.java) {
                    restore.uebernehmen(plan) { if (++schritte == 3) throw SimuliertesProzessende() }
                }
            }
            assertTrue(File(ziel.filesDir, "sicherung-rollback.gcm").exists())
            assertTrue(OcrHintergrundDienst.ocrDatei(ziel, zielId).exists())
            ArchivSicherung(ziel).rollback()
            assertFalse(OcrHintergrundDienst.ocrDatei(ziel, zielId).exists())
            assertEquals(listOf(zielId to "Zielname"), FamilienArchivDaten.indexLesen(ziel))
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

    @Test fun tlsGeraetewechselMitFuenftausendDokumentenUndUnveraenderterQuelle() =
        tlsGeraetewechsel(5_000, gross = false)

    @Test fun tlsGeraetewechselMitHundertMiBEinzeldateiUndUnveraenderterQuelle() =
        tlsGeraetewechsel(3, gross = true)

    private fun tlsGeraetewechsel(anzahl: Int, gross: Boolean) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val quelle = TestArchiv(app)
        val ziel = TestArchiv(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val messung = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        try {
            val quellKey = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val zielKey = ArchivSchluessel.holen(ziel, erzeugen = true)
            val ordner = File(quelle.filesDir, "dokumente").apply { mkdirs() }
            val erwartet = linkedMapOf<String, String>()
            val index = List(anzahl) { nummer ->
                val id = "${UUID.randomUUID()}.dp"
                val titel = "Synthetischer Beleg $nummer"
                val datei = File(ordner, id)
                if (gross && nummer == 2) {
                    val laenge = SicherungFormat.MAX_PDF_DATEI
                    erwartet[titel] = SicherungPdf.ablegen(datei, laenge, quellKey, {}, blockformat = true) { aus ->
                        val block = ByteArray(SicherungFormat.PDF_BLOCK) { 65 }
                        repeat(laenge / block.size) { i ->
                            if (i == 0) "%PDF-1.7".toByteArray().copyInto(block)
                            if (i == 1) block.fill(65)
                            if (i == laenge / block.size - 1)
                                "%%EOF".toByteArray().let { it.copyInto(block, block.size - it.size) }
                            aus.write(block)
                        }
                    }
                } else {
                    val pdf = "%PDF-1.4\n%$nummer ${"D".repeat(4_000)}\n%%EOF".toByteArray()
                    erwartet[titel] = DokumentDuplikate.sha256(pdf)
                    datei.writeBytes(ArchivKryptografie.verschluesseln(pdf, quellKey))
                }
                id to titel
            }
            FamilienArchivDaten.indexSpeichern(quelle, index)
            val ids = index.take(3).map { it.first }
            val kategorien = ArchivEinstellungen(quelle, ArchivEinstellungen.KATEGORIEN)
            assertTrue(kategorien.mehrereSpeichern(mapOf(ids[0] to "Eigene Testkategorie", ids[2] to "Allgemein")))
            assertTrue(ArchivEinstellungen(quelle, ArchivEinstellungen.EIGENE).speichern("liste", "Eigene Testkategorie"))
            assertTrue(ArchivEinstellungen(quelle, "import_notizen").speichern(ids[0], "Synthetische Notiz"))
            OcrIndexBestand.speichern(quelle, ids[0], "Synthetischer OCR-Text", quellKey) {}
            OcrWarteschlange(quelle).nurLaden = true

            val mappen = UnterlagenMappen(quelle)
            val mappe = mappen.neueMappe("Synthetische Mappe").copy(
                anforderungsmappe = true, anforderungsQuelle = ids[2], archivTexteOffen = true)
            mappe.dokumentIds.addAll(ids)
            mappe.angeforderteUnterlagen.add("Eigener Punkt")
            mappe.anforderungen.add(UnterlagenAnforderung("Testbeleg", 1, false, id = "test", titel = "Eigener Punkt"))
            mappe.manuelleNachweise["test"] = mutableListOf(ids[0])
            mappe.offeneNachweise["test"] = mutableListOf(ids[1])
            mappe.ausgeschlosseneNachweise["test"] = mutableListOf(ids[2])
            mappe.entferntePunkte.add("Entfernter Punkt")
            mappen.speichern(listOf(mappe))

            val quelleTransfer = ArchivSicherung(quelle) { quellKey }
            val zielTransfer = ArchivSicherung(ziel)
            assertEquals(gross, quelleTransfer.transferBrauchtBlockformat())
            if (gross) assertThrows(SicherungPdf.ZuGross::class.java) { quelleTransfer.transferPlatzbedarf() }
            val loopback = java.net.InetAddress.getLoopbackAddress()
            val vorherPss = android.os.Debug.getPss()
            val maxPss = java.util.concurrent.atomic.AtomicLong(vorherPss)
            val empfangen = java.util.concurrent.atomic.AtomicLong()
            val quellCode = java.util.concurrent.atomic.AtomicReference<String>()
            val zielCode = java.util.concurrent.atomic.AtomicReference<String>()
            messung.scheduleAtFixedRate({
                maxPss.accumulateAndGet(android.os.Debug.getPss(), ::maxOf)
            }, 0, 500, java.util.concurrent.TimeUnit.MILLISECONDS)
            val start = android.os.SystemClock.elapsedRealtime()
            FamilienTestIdentitaet.erstellen(10).use { tls ->
                val server = tls.context.serverSocketFactory.createServerSocket(0, 1, loopback) as javax.net.ssl.SSLServerSocket
                server.use { listener ->
                    listener.enabledProtocols = arrayOf("TLSv1.3")
                    listener.soTimeout = 10_000
                    val qr = GeraetewechselProtokoll.einladen("192.168.10.3", listener.localPort, tls.fingerprint, blockformat = gross)
                    val sender = worker.submit {
                        (listener.accept() as javax.net.ssl.SSLSocket).use { socket ->
                            socket.enabledProtocols = arrayOf("TLSv1.3")
                            socket.soTimeout = 300_000
                            socket.startHandshake()
                            val ein = java.io.DataInputStream(socket.inputStream)
                            val aus = java.io.DataOutputStream(socket.outputStream)
                            GeraetewechselProtokoll.austausch(ein, aus, qr,
                                GeraetewechselProtokoll.Autorisierung(android.os.SystemClock::elapsedRealtime),
                                { quellCode.set(it); true }, {}) { quelleRolle, _, _ ->
                                check(quelleRolle)
                                GeraetewechselArchivTransfer(quelleTransfer, ein, aus, {}, blockformat = gross) { _, _, _ -> }
                                    .senden("en") {}
                            }
                        }
                    }
                    val client = GeraetewechselProtokoll.tlsClient(checkNotNull(GeraetewechselProtokoll.lesen(qr.qr())))
                    (client.socketFactory.createSocket(loopback, listener.localPort) as javax.net.ssl.SSLSocket).use { socket ->
                        socket.enabledProtocols = arrayOf("TLSv1.3")
                        socket.soTimeout = 300_000
                        socket.startHandshake()
                        assertEquals("TLSv1.3", socket.session.protocol)
                        val ein = java.io.DataInputStream(socket.inputStream)
                        val aus = java.io.DataOutputStream(socket.outputStream)
                        GeraetewechselProtokoll.austausch(ein, aus, qr, null, { zielCode.set(it); true }, {}) { quelleRolle, _, _ ->
                            check(!quelleRolle)
                            GeraetewechselArchivTransfer(zielTransfer, ein, aus, {}, blockformat = gross) { _, _, bytes -> empfangen.set(bytes) }
                                .empfangen({ bedarf -> check(ziel.cacheDir.usableSpace > bedarf) }, { plan ->
                                    assertEquals(anzahl, plan.neu.size)
                                    assertEquals(0, plan.duplikate)
                                    assertTrue(FamilienArchivDaten.indexLesen(ziel).isEmpty())
                                    true
                                }, {}) { sprache -> assertEquals("en", sprache) }
                        }
                    }
                    sender.get(30, java.util.concurrent.TimeUnit.SECONDS)
                }
            }
            val dauer = (android.os.SystemClock.elapsedRealtime() - start).coerceAtLeast(1)
            messung.shutdownNow()
            assertEquals(quellCode.get(), zielCode.get())
            val zielIndex = FamilienArchivDaten.indexLesen(ziel)
            assertEquals(erwartet, zielIndex.associate { (id, titel) ->
                titel to SicherungPdf.hash(File(File(ziel.filesDir, "dokumente"), id), zielKey) {}
            })
            assertEquals(index, FamilienArchivDaten.indexLesen(quelle))
            assertEquals(erwartet, index.associate { (id, titel) ->
                titel to SicherungPdf.hash(File(ordner, id), quellKey) {}
            })
            val zielIds = ids.map { id -> zielIndex.single { it.second == index.first { eintrag -> eintrag.first == id }.second }.first }
            val zielMappe = UnterlagenMappen(ziel).laden().single()
            assertEquals(mappe.copy(id = zielMappe.id, dokumentIds = zielIds.toMutableList(),
                manuelleNachweise = mutableMapOf("test" to mutableListOf(zielIds[0])),
                offeneNachweise = mutableMapOf("test" to mutableListOf(zielIds[1])),
                ausgeschlosseneNachweise = mutableMapOf("test" to mutableListOf(zielIds[2])),
                anforderungsQuelle = zielIds[2]), zielMappe)
            assertEquals(mappe, mappen.laden().single())
            assertEquals("Eigene Testkategorie", ArchivEinstellungen(ziel, ArchivEinstellungen.KATEGORIEN).lesen(zielIds[0]))
            assertEquals(listOf("Eigene Testkategorie"), FamilienArchivDaten.kategorien(ziel))
            assertEquals("Synthetische Notiz", ArchivEinstellungen(ziel, "import_notizen").lesen(zielIds[0]))
            assertEquals("Synthetischer OCR-Text", OcrHintergrundDienst.ocrLesen(ziel, zielIds[0]))
            assertFalse(OcrWarteschlange(ziel).enthaelt(zielIds[0]))
            assertTrue(OcrWarteschlange(ziel).nurLaden)
            val chiffriert = File(File(ziel.filesDir, "dokumente"), zielIds[0]).readBytes()
            assertThrows(javax.crypto.AEADBadTagException::class.java) {
                ArchivKryptografie.entschluesseln(chiffriert, quellKey)
            }
            assertEquals(erwartet[index[0].second], DokumentDuplikate.sha256(ArchivKryptografie.entschluesseln(chiffriert, zielKey)))
            assertTrue(empfangen.get() > (if (gross) SicherungFormat.MAX_PDF_DATEI else 20_000_000).toLong())
            android.util.Log.i("DokumentenPilotQR", "QR_TLS_OK docs=$anzahl bytes=${empfangen.get()} duration_ms=$dauer " +
                "pss_start_kib=$vorherPss pss_max_sample_kib=${maxPss.get()}")
        } finally {
            worker.shutdownNow()
            messung.shutdownNow()
            quelle.close()
            ziel.close()
        }
    }

    private class SimuliertesProzessende : Error()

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
