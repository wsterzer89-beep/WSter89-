package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.net.NetworkInterface

@RunWith(AndroidJUnit4::class)
class FamilienTestTransportTest {
    @Test fun lokaleTestrechteBleibenUndWerdenWiderrufen() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val profile = FamilienTestProfile(context)
        val ansehen = FamilienBerechtigungen.Aktion.ANSEHEN
        val suchen = FamilienBerechtigungen.Aktion.SUCHEN
        try {
            assertTrue(profile.entfernen())
            assertFalse(profile.rechteSpeichern("demo-1", setOf(ansehen)))
            assertTrue(profile.speichern())
            assertTrue(profile.rechteSpeichern("demo-1", setOf(ansehen, suchen)))
            assertTrue(profile.rechteSpeichern("demo-2", setOf(ansehen)))
            assertFalse(profile.rechteSpeichern("real-document", setOf(ansehen)))
            assertFalse(profile.rechteSpeichern("demo-1", setOf(FamilienBerechtigungen.Aktion.EINLADEN)))
            val erneut = FamilienTestProfile(context)
            assertTrue(erneut.vorhanden())
            assertEquals(setOf(ansehen, suchen), erneut.freigaben().single { it.bereichId == "demo-1" }.erlaubteAktionen)
            assertTrue(erneut.rechteSpeichern("demo-1", emptySet()))
            assertEquals(listOf("demo-2"), FamilienTestProfile(context).freigaben().map { it.bereichId })
            assertTrue(erneut.entfernen())
            assertFalse(FamilienTestProfile(context).vorhanden())
            assertTrue(FamilienTestProfile(context).freigaben().isEmpty())
            assertTrue(erneut.speichern())
            assertTrue(erneut.freigaben().isEmpty())
        } finally {
            assertTrue(profile.entfernen())
        }
    }

    @Test fun verschluesselteUebertragung() = vertrauensTransfer(false, false)

    @Test fun widerrufBlockiertUebertragung() = vertrauensTransfer(true, false)

    @Test fun fremderSchluesselBlockiertUebertragung() = vertrauensTransfer(false, true)

    @Test fun neueKopplungSpeichertBeideGeraete() = vertrauensTransfer(false, false, neu = true)

    @Test fun abgelehnteNeueKopplungSpeichertNichts() = vertrauensTransfer(false, false, neu = true, zustimmung = false)

    @Test fun ungueltigerTestaustauschSpeichertKeineNeueKopplung() =
        vertrauensTransfer(false, false, neu = true, ids = setOf("ungueltig"))

    @Test fun erneuteEinladungErgaenztEinseitigeAltbestaetigung() =
        vertrauensTransfer(false, false, neu = true, altbestaetigung = true)

    @Test fun nurFreigegebeneKennungenEmpfangen() = vertrauensTransfer(false, false, ids = setOf("demo-1"))

    @Test fun beideTestinhalteEmpfangen() = vertrauensTransfer(false, false, ids = setOf("demo-1", "demo-2"))

    @Test fun unbekannteKennungBlockiertTransfer() = vertrauensTransfer(false, false, ids = setOf("real-document"))

    @Test fun gegenseitigePdfFreigaben() = vertrauensTransfer(false, false, ids = setOf("demo-1"), rueckIds = setOf("demo-2"))

    @Test fun weiteresGeraetExplizitAufnehmen() = vertrauensTransfer(false, true, weitereAufnahme = true)

    @Test fun alterGlobalerWiderrufErzeugtTrustUndEofAufGegenseite() =
        vertrauensTransfer(true, true, weitereAufnahme = true, erwarteteAlteSperre = true)

    @Test fun neueEinladungRepariertGlobalenWiderrufOhneAltesGeraetFreizugeben() =
        vertrauensTransfer(true, true, weitereAufnahme = true, reparatur = true)

    @Test fun abgelehnteWiederaufnahmeLaesstGlobaleSperreBestehen() =
        vertrauensTransfer(true, true, zustimmung = false, weitereAufnahme = true, reparatur = true)

    @Test fun lizenzierterPlayTransportErlaubtBestaetigteWiederaufnahme() =
        vertrauensTransfer(true, true, weitereAufnahme = true, reparatur = true, playLizenz = true)

    @Test fun fehlendesPlusBeimEmpfangBlockiertWiederaufnahmeVorAltdatenbereinigung() =
        vertrauensTransfer(true, true, weitereAufnahme = true, reparatur = true, playLizenz = false)

    @Test fun fehlendesPlusBeimSenderBlockiertWiederaufnahmeVorAltdatenbereinigung() =
        vertrauensTransfer(true, true, weitereAufnahme = true, reparatur = true, playLizenz = false,
            ohnePlusBeimSender = true)

    @Test fun gesperrteInstallationVerhindertWeitereAufnahme() = vertrauensTransfer(true, true, weitereAufnahme = true)

    @Test fun gegenseitigeArchivPdfFreigaben() = vertrauensTransfer(false, false, archivtest = true)

    @Test fun partnerTitelAendern() =
        vertrauensTransfer(false, false, archivtest = true, archivUmbenennen = true)

    @Test fun partnerKategorieAendern() =
        vertrauensTransfer(false, false, archivtest = true, archivVerschieben = true)

    @Test fun loeschAnfrageImPartnerArchiv() =
        vertrauensTransfer(false, false, archivtest = true, archivLoeschen = true)

    @Test fun pdfEinreichungImPartnerArchiv() =
        vertrauensTransfer(false, false, archivtest = true, archivEinreichen = true)

    private fun vertrauensTransfer(widerrufen: Boolean, fremd: Boolean, neu: Boolean = false, zustimmung: Boolean = true, ids: Set<String> = emptySet(), rueckIds: Set<String> = emptySet(), weitereAufnahme: Boolean = false, archivtest: Boolean = false, archivUmbenennen: Boolean = false, archivVerschieben: Boolean = false, archivLoeschen: Boolean = false, archivEinreichen: Boolean = false, altbestaetigung: Boolean = false, reparatur: Boolean = false, erwarteteAlteSperre: Boolean = false, playLizenz: Boolean? = null, ohnePlusBeimSender: Boolean = false) {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("familien_geraete_vertrauen_instrumentation", android.content.Context.MODE_PRIVATE)
        assertTrue("Isolierte Testeinstellungen konnten nicht geleert werden", prefs.edit().clear().commit())
        val trust = FamilienGeraeteVertrauen.nurTest(prefs)
        val senderKey = FamilienGeraeteIdentitaet.nurTransporttest()
        val receiverKey = FamilienGeraeteIdentitaet.nurTransporttest()
        val receiverPrefs = context.getSharedPreferences("familien_geraete_empfaenger_instrumentation", android.content.Context.MODE_PRIVATE)
        assertTrue(receiverPrefs.edit().clear().commit())
        val receiverTrust = FamilienGeraeteVertrauen.nurTest(receiverPrefs)
        if (altbestaetigung) assertTrue(receiverTrust.bestaetigen(senderKey.fingerprint))
        val urspruenglich = if (fremd) FamilienGeraeteIdentitaet.nurTransporttest().fingerprint else receiverKey.fingerprint
        if (!neu) assertTrue(trust.bestaetigen(urspruenglich))
        val geloescht = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val senderPhasen = mutableListOf<String>()
        val empfaengerPhasen = mutableListOf<String>()
        if (widerrufen) assertTrue(trust.widerrufen())
        val ip = java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
            .flatMap { java.util.Collections.list(it.inetAddresses) }
            .filterIsInstance<java.net.Inet4Address>()
            .first { it.isSiteLocalAddress }.hostAddress!!
        val scope = FamilienTestLebenszyklus()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val identity = scope.registrieren(FamilienTestIdentitaet.erstellen())
            val server = scope.registrieren(FamilienTestServer.nurTransporttest(identity, ip))
            val session = FamilienTestSitzung { android.os.SystemClock.elapsedRealtime() }
            val invitation = FamilienTestEinladungFormat.Einladung(ip, server.port,
                Base64.getUrlEncoder().withoutPadding().encodeToString(session.einladungsToken()!!),
                identity.fingerprint)
            val rueckEmpfangen = mutableSetOf<String>()
            val archivIdA = "aec322ad-3fdf-41f6-ab39-0cee989fb333.dp"
            val archivIdB = "aec322ad-3fdf-41f6-ab39-0cee989fb334.dp"
            val empfangeneArchivIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val umbenannteArchivIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val verschobeneArchivIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val loeschAnfragen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val einreichungen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val neuerTitel = "Neuer synthetischer Titel"
            val zielKategorie = "Synthetische Zielkategorie"
            fun archiv(id: String, fremdeId: String, peer: String): FamilienArchivAustausch? {
                if (!archivtest) return null
                val pdf = checkNotNull(FamilienTestPdf.erstellen("demo-1"))
                val schluessel = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                val verschluesselt = ArchivKryptografie.verschluesseln(pdf, schluessel)
                pdf.fill(0)
                val eintrag = FamilienArchivAustausch.Eintrag(id, "Synthetisches Archivdokument", true, true,
                    umbenennbar = archivUmbenennen, quellKategorie = "Quelle",
                    zielKategorien = listOf(zielKategorie).takeIf { archivVerschieben }.orEmpty(),
                    loeschbar = archivLoeschen)
                return FamilienArchivAustausch(
                    katalog = { fingerprint -> if (fingerprint == peer && !archivEinreichen) listOf(eintrag) else emptyList() },
                    lesen = { fingerprint, dokument, liefern ->
                        assertEquals(peer, fingerprint)
                        assertEquals(id, dokument)
                        val klartext = ArchivKryptografie.entschluesseln(verschluesselt, schluessel)
                        try { liefern(klartext) } finally { klartext.fill(0) }
                        true
                    },
                    darfAnsehen = { fingerprint, dokument -> fingerprint == peer && dokument == id },
                    auswaehlen = { fingerprint, angebot, importZiele, verbunden ->
                        assertEquals(peer, fingerprint)
                        assertTrue(verbunden())
                        if (archivEinreichen) {
                            assertTrue(angebot.isEmpty())
                            FamilienArchivAustausch.Anfrage(id, einreichKategorie = importZiele.single())
                        } else {
                            assertEquals(fremdeId, angebot.single().id)
                            FamilienArchivAustausch.Anfrage(fremdeId, neuerTitel.takeIf { archivUmbenennen },
                                zielKategorie.takeIf { archivVerschieben }, loeschen = archivLoeschen)
                        }
                    },
                    umbenennen = { fingerprint, dokument, alt, neu ->
                        assertEquals(peer, fingerprint)
                        assertEquals(id, dokument)
                        assertEquals(eintrag.titel, alt)
                        assertEquals(neuerTitel, neu)
                        assertTrue(umbenannteArchivIds.add(id))
                        true
                    },
                    einreichZiele = { fingerprint ->
                        if (archivEinreichen && fingerprint == peer) listOf(zielKategorie) else emptyList()
                    },
                    darfEinreichen = { fingerprint, ziel -> archivEinreichen && fingerprint == peer && ziel == zielKategorie },
                    lokalePdf = { dokument ->
                        assertEquals(id, dokument)
                        FamilienArchivAustausch.LokalePdf(neuerTitel,
                            ArchivKryptografie.entschluesseln(verschluesselt, schluessel))
                    },
                    pdfEinreichen = { fingerprint, ziel, titel, bytes ->
                        assertEquals(peer, fingerprint)
                        assertEquals(zielKategorie, ziel)
                        assertEquals(neuerTitel, titel)
                        assertEquals("%PDF-", String(bytes, 0, 5, Charsets.US_ASCII))
                        assertTrue(einreichungen.add(id))
                        true
                    },
                    loeschen = { fingerprint, angeboten ->
                        assertEquals(peer, fingerprint)
                        assertEquals(id, angeboten.id)
                        assertTrue(loeschAnfragen.add(id))
                        false
                    },
                    aenderungGemeldet = { assertEquals(!archivLoeschen, it) },
                    verschieben = { fingerprint, dokument, quelle, ziel ->
                        assertEquals(peer, fingerprint)
                        assertEquals(id, dokument)
                        assertEquals("Quelle", quelle)
                        assertEquals(zielKategorie, ziel)
                        assertTrue(verschobeneArchivIds.add(id))
                        true
                    },
                    empfangen = { angebot, bytes, verlaengern ->
                        assertTrue(empfangeneArchivIds.add(angebot.id))
                        assertEquals("%PDF-", String(bytes, 0, 5, Charsets.US_ASCII))
                        assertTrue(verlaengern())
                    }
                )
            }
            fun lizenzAustausch(sender: Boolean): FamilienLizenzAustausch? = playLizenz?.let {
                val erlaubt = it || sender != ohnePlusBeimSender
                val austausch: FamilienLizenzAustausch = { input, output, _ ->
                    output.writeBoolean(erlaubt)
                    output.flush()
                    val remote = input.readBoolean()
                    if (erlaubt && remote) ({ true }) else null
                }
                austausch
            }
            val sender = executor.submit<Boolean> {
                runCatching { FamilienTestProtokoll.senden(server.annehmen(scope), session, vertrauen = trust, lokaleIdentitaet = senderKey, freigegebeneIds = { fingerprint ->
                    assertEquals(receiverKey.fingerprint, fingerprint)
                    ids
                }, pdfEmpfangen = { id, bytes ->
                    assertTrue(rueckEmpfangen.add(id))
                    assertEquals("%PDF-", String(bytes, 0, 5, Charsets.US_ASCII))
                }, weitereAufnahme = weitereAufnahme, lizenz = lizenzAustausch(true), phase = { senderPhasen.add(it) },
                    erneutAufnehmen = if (reparatur) ({ geloescht.add(it) }) else null,
                    archiv = archiv(archivIdA, archivIdB, receiverKey.fingerprint)) { lokal, partner ->
                    assertEquals(senderKey.fingerprint, lokal)
                    assertEquals(receiverKey.fingerprint, partner)
                    true
                } }.getOrDefault(false)
            }
            val peer = try {
                FamilienTestVerbindung.nurTransporttest(invitation, scope)
            } catch (clientError: Exception) {
                try {
                    sender.get(7, TimeUnit.SECONDS)
                } catch (serverError: java.util.concurrent.ExecutionException) {
                    val details = generateSequence(serverError.cause) { it.cause }.take(8).joinToString(" | ") { "${it.javaClass.name}: ${it.message}" }
                    throw AssertionError("Server handshake failed: $details", serverError.cause)
                } catch (serverError: Exception) {
                    clientError.addSuppressed(serverError)
                }
                throw clientError
            }
            val pdfIds = mutableSetOf<String>()
            val pdfPuffer = mutableListOf<ByteArray>()
            val received = runCatching { FamilienTestProtokoll.empfangen(peer, invitation, vertrauen = receiverTrust, lokaleIdentitaet = receiverKey, pdfEmpfangen = { id, bytes ->
                assertTrue(pdfIds.add(id))
                assertTrue(bytes.size in 5..FamilienTestPdf.MAX_BYTES)
                assertEquals("%PDF-", String(bytes, 0, 5, Charsets.US_ASCII))
                pdfPuffer.add(bytes)
            }, freigegebeneIds = { fingerprint ->
                assertEquals(senderKey.fingerprint, fingerprint)
                rueckIds
            }, lizenz = lizenzAustausch(false), phase = { empfaengerPhasen.add(it) }, archiv = archiv(archivIdB, archivIdA, senderKey.fingerprint)) { lokal, partner ->
                assertEquals(receiverKey.fingerprint, lokal)
                assertEquals(senderKey.fingerprint, partner)
                zustimmung
            } }
            val erfolgreich = playLizenz != false && (!widerrufen || reparatur) && (!fremd || weitereAufnahme) && zustimmung && ids.all { it == "demo-1" || it == "demo-2" }
            if (!erfolgreich) assertNull(received.getOrNull())
            else {
                val empfangen = received.getOrThrow()!!
                assertTrue(empfangen.startsWith("DokumentenPilot: synthetisches Testdokument, keine privaten Daten."))
                assertEquals("demo-1" in ids, empfangen.contains("Beispieldokument 1"))
                assertEquals("demo-2" in ids, empfangen.contains("Beispieldokument 2"))
                assertEquals("demo-1" in ids, empfangen.contains("Testinhalt: Familienakte, Musterfall 001."))
                assertEquals("demo-2" in ids, empfangen.contains("Testinhalt: Mustervertrag, Vorgang 002."))
            }
            assertEquals(if (erfolgreich) ids else emptySet<String>(), pdfIds)
            assertTrue(pdfPuffer.all { buffer -> buffer.all { it == 0.toByte() } })
            assertEquals(erfolgreich, sender.get(10, TimeUnit.SECONDS))
            if (erwarteteAlteSperre) {
                assertEquals("TRUST", senderPhasen.last())
                assertEquals("CONFIRM-REMOTE", empfaengerPhasen.last())
                assertTrue(received.exceptionOrNull() is java.io.EOFException)
            }
            if (reparatur) {
                assertEquals(if (erfolgreich) setOf(receiverKey.fingerprint) else emptySet<String>(), geloescht)
                assertEquals(FamilienGeraeteVertrauen.Status.ABGELEHNT, trust.status(urspruenglich))
                assertEquals(if (erfolgreich) setOf(receiverKey.fingerprint) else emptySet<String>(),
                    FamilienGeraeteVertrauen.nurTest(prefs).bestaetigtePeers())
                if (erfolgreich) assertEquals(setOf(senderKey.fingerprint), receiverTrust.bestaetigtePeers())
            }
            assertEquals(if (erfolgreich) rueckIds else emptySet<String>(), rueckEmpfangen)
            val archivIds = setOf(archivIdA, archivIdB)
            assertEquals(if (archivtest && !archivUmbenennen && !archivVerschieben && !archivLoeschen && !archivEinreichen) archivIds else emptySet<String>(), empfangeneArchivIds)
            assertEquals(if (archivUmbenennen) archivIds else emptySet<String>(), umbenannteArchivIds)
            assertEquals(if (archivVerschieben) archivIds else emptySet<String>(), verschobeneArchivIds)
            assertEquals(if (archivLoeschen) archivIds else emptySet<String>(), loeschAnfragen)
            assertEquals(if (archivEinreichen) archivIds else emptySet<String>(), einreichungen)
            if (weitereAufnahme && erfolgreich) {
                assertEquals(FamilienGeraeteVertrauen.Status.BESTAETIGT, trust.status(receiverKey.fingerprint))
                assertEquals(if (reparatur) 1 else 2, trust.bestaetigtePeers().size)
            }
            if (neu) {
                val expected = if (erfolgreich) FamilienGeraeteVertrauen.Status.BESTAETIGT else FamilienGeraeteVertrauen.Status.NEU
                assertEquals(expected, trust.status(receiverKey.fingerprint))
                assertEquals(expected, receiverTrust.status(senderKey.fingerprint))
            }
            assertNull(session.testdaten())
        } finally {
            scope.close()
            executor.shutdownNow()
            assertTrue(receiverPrefs.edit().clear().commit())
            assertTrue("Isolierte Testeinstellungen konnten nicht geleert werden", prefs.edit().clear().commit())
        }
    }

    @Test fun empfaengerAblehnung() = ablehnung(false, true)
    @Test fun senderAblehnung() = ablehnung(true, false)

    private fun ablehnung(empfaenger: Boolean, senderFreigabe: Boolean) {
        val ip = java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
            .flatMap { java.util.Collections.list(it.inetAddresses) }
            .filterIsInstance<java.net.Inet4Address>()
            .first { it.isSiteLocalAddress }.hostAddress!!
        val scope = FamilienTestLebenszyklus()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val identity = scope.registrieren(FamilienTestIdentitaet.erstellen())
            val server = scope.registrieren(FamilienTestServer.nurTransporttest(identity, ip))
            val session = FamilienTestSitzung { android.os.SystemClock.elapsedRealtime() }
            val invitation = FamilienTestEinladungFormat.Einladung(ip, server.port,
                Base64.getUrlEncoder().withoutPadding().encodeToString(session.einladungsToken()!!),
                identity.fingerprint)
            val sender = executor.submit<Boolean> {
                runCatching { FamilienTestProtokoll.senden(server.annehmen(scope), session, lokaleIdentitaet = FamilienGeraeteIdentitaet.nurTransporttest()) { _, _ -> senderFreigabe } }.getOrDefault(false)
            }
            val peer = try {
                FamilienTestVerbindung.nurTransporttest(invitation, scope)
            } catch (clientError: Exception) {
                try {
                    sender.get(7, TimeUnit.SECONDS)
                } catch (serverError: java.util.concurrent.ExecutionException) {
                    val details = generateSequence(serverError.cause) { it.cause }.take(8).joinToString(" | ") { "${it.javaClass.name}: ${it.message}" }
                    throw AssertionError("Server handshake failed: $details", serverError.cause)
                } catch (serverError: Exception) {
                    clientError.addSuppressed(serverError)
                }
                throw clientError
            }
            assertNull(runCatching { FamilienTestProtokoll.empfangen(peer, invitation, lokaleIdentitaet = FamilienGeraeteIdentitaet.nurTransporttest()) { _, _ -> empfaenger } }.getOrNull())
            assertFalse(sender.get(10, TimeUnit.SECONDS))
            assertNull(session.testdaten())
        } finally {
            scope.close()
            executor.shutdownNow()
        }
    }

    @Test fun tcpLoopbackKontrolle() {
        val address = java.net.InetAddress.getByName("127.0.0.1")
        val executor = Executors.newSingleThreadExecutor()
        try {
            java.net.ServerSocket(0, 1, address).use { server ->
                server.soTimeout = 10000
                val result = executor.submit<Int> {
                    server.accept().use { peer ->
                        peer.soTimeout = 10000
                        val received = peer.inputStream.read()
                        peer.outputStream.write(42)
                        peer.outputStream.flush()
                        received
                    }
                }
                java.net.Socket(address, server.localPort).use { peer ->
                    peer.soTimeout = 10000
                    peer.outputStream.write(17)
                    peer.outputStream.flush()
                    assertEquals(42, peer.inputStream.read())
                }
                assertEquals(17, result.get(12, TimeUnit.SECONDS))
            }
        } finally { executor.shutdownNow() }
    }

    @Test fun keystoreSignatur() {
        val identity = FamilienTestIdentitaet.erstellen()
        try {
            val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val entry = java.util.Collections.list(store.aliases())
                .filter { it.startsWith("familien_pilot_") }
                .map { store.getEntry(it, null) as java.security.KeyStore.PrivateKeyEntry }
                .first { java.security.MessageDigest.getInstance("SHA-256").digest(it.certificate.encoded)
                    .joinToString("") { b -> "%02x".format(b.toInt() and 255) } == identity.fingerprint }
            val message = "synthetic-signature-test".toByteArray()
            val signature = java.security.Signature.getInstance("SHA256withECDSA")
            signature.initSign(entry.privateKey)
            signature.update(message)
            val signed = signature.sign()
            signature.initVerify(entry.certificate.publicKey)
            signature.update(message)
            assertTrue(signature.verify(signed))
        } finally { identity.close() }
    }

    @Test fun tlsLoopback() {
        val identity = FamilienTestIdentitaet.erstellen()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val loopback = java.net.InetAddress.getByName("127.0.0.1")
            val server = identity.context.serverSocketFactory.createServerSocket(0, 1, loopback) as javax.net.ssl.SSLServerSocket
            server.use {
                server.enabledProtocols = arrayOf("TLSv1.3")
                server.soTimeout = 10000
                val sender = executor.submit<Int> {
                    (server.accept() as javax.net.ssl.SSLSocket).use { peer ->
                        peer.soTimeout = 10000
                        peer.startHandshake()
                        peer.outputStream.write(42)
                        peer.outputStream.flush()
                        42
                    }
                }
                val context = javax.net.ssl.SSLContext.getInstance("TLSv1.3")
                context.init(null, arrayOf(FamilienTestTls(identity.fingerprint)), null)
                try {
                    (context.socketFactory.createSocket(loopback, server.localPort) as javax.net.ssl.SSLSocket).use { peer ->
                        peer.enabledProtocols = arrayOf("TLSv1.3")
                        peer.soTimeout = 10000
                        peer.startHandshake()
                        assertEquals(42, peer.inputStream.read())
                    }
                    assertEquals(42, sender.get(12, TimeUnit.SECONDS))
                } catch (e: Exception) {
                    val serverFailure = runCatching { sender.get(12, TimeUnit.SECONDS) }.exceptionOrNull()
                    val details = generateSequence(serverFailure) { it.cause }.take(8).joinToString(" | ") { "${it.javaClass.name}: ${it.message}" }
                    throw AssertionError("Loopback client: ${e.javaClass.name}: ${e.message}; server: $details", e)
                }
            }
        } finally {
            executor.shutdownNow()
            identity.close()
        }
    }

    @Test fun falscherFingerabdruck() {
        val identity = FamilienTestIdentitaet.erstellen()
        try {
            val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val cert = java.util.Collections.list(store.aliases())
                .filter { it.startsWith("familien_pilot_") }
                .map { store.getCertificate(it) as java.security.cert.X509Certificate }
                .first { java.security.MessageDigest.getInstance("SHA-256").digest(it.encoded)
                    .joinToString("") { b -> "%02x".format(b.toInt() and 255) } == identity.fingerprint }
            FamilienTestTls(identity.fingerprint).checkServerTrusted(arrayOf(cert), "EC")
            try {
                FamilienTestTls("0".repeat(64)).checkServerTrusted(arrayOf(cert), "EC")
                fail("Wrong certificate pin accepted")
            } catch (_: java.security.cert.CertificateException) { }
        } finally { identity.close() }
    }
}
