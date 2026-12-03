package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

@RunWith(AndroidJUnit4::class)
class FamilienArchivWiederverbindungTest {
    @Test fun erneutOeffnenUndMehrerePdfsAnzeigen() {
        val geraete = TestGeraete()
        val empfangen = mutableListOf<String>()
        assertEquals(true to true, geraete.verbinden { _, _, _, _ -> null })
        assertEquals(true to true, geraete.verbinden(empfangen = empfangen) { _, katalog, _, verbunden ->
            assertTrue(verbunden())
            assertEquals(listOf("Synthetische Kategorie"), katalog.map { it.quellKategorie }.distinct())
            assertEquals(listOf("Synthetische Mappe"), katalog.first().mappen)
            val naechstes = katalog.firstOrNull { it.id !in empfangen }
            naechstes?.let { FamilienArchivAustausch.Anfrage(it.id) }
        })
        assertEquals(geraete.eintraege.map { it.id }, empfangen)
    }

    @Test fun widerrufenesGeraetErhaeltKeinenKatalog() {
        val geraete = TestGeraete()
        assertTrue(geraete.serverVertrauen.geraetWiderrufen(geraete.client.fingerprint))
        assertEquals(false to false, geraete.verbinden { _, _, _, _ -> error("Unerlaubter Katalog") })
    }

    @Test fun widerrufBeendetAktiveVorschau() {
        val geraete = TestGeraete()
        val empfangen = mutableListOf<String>()
        val result = geraete.verbinden(empfangen = empfangen, beiVorschau = { verlaengern ->
            assertTrue(geraete.serverVertrauen.geraetWiderrufen(geraete.client.fingerprint))
            assertFalse(runCatching { verlaengern() }.getOrDefault(false))
        }) { _, katalog, _, _ -> FamilienArchivAustausch.Anfrage(katalog.first().id) }
        assertFalse(result.first)
        assertFalse(result.second)
    }

    @Test fun abweichenderEigentuemerErhaeltKeineFreigabe() {
        val geraete = TestGeraete()
        assertEquals(false to false, geraete.verbinden(erwartet = "0".repeat(64)) { _, _, _, _ ->
            error("Unerwarteter Katalog")
        })
    }

    @Test fun hintergrundZugriffStandardmaessigAusUndBeiWiderrufGesperrt() {
        val geraete = TestGeraete()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("hintergrund_instrumentation", 0)
        assertTrue(prefs.edit().clear().commit())
        val rechte = FamilienHintergrundRechte(prefs, geraete.serverVertrauen)
        val peer = geraete.client.fingerprint
        assertFalse(rechte.erlaubt(peer))
        assertEquals(false to false, geraete.verbinden(zugelassen = rechte::erlaubt) { _, _, _, _ ->
            error("Ohne Freigabe darf kein Katalog gesendet werden")
        })
        assertTrue(prefs.edit().putBoolean(peer, true).commit())
        assertEquals(FamilienFreigabedauer.MINUTEN_30, rechte.dauer(peer))
        assertTrue(rechte.speichern(peer, FamilienFreigabedauer.STUNDE))
        assertEquals(FamilienFreigabedauer.STUNDE, FamilienHintergrundRechte(prefs, geraete.serverVertrauen).dauer(peer))
        assertEquals(true to true, geraete.verbinden(zugelassen = rechte::erlaubt) { _, katalog, _, _ ->
            assertEquals(2, katalog.size)
            null
        })
        assertTrue(rechte.speichern(peer, FamilienFreigabedauer.AUS))
        assertFalse(rechte.erlaubt(peer))
        assertEquals(false to false, geraete.verbinden(zugelassen = rechte::erlaubt) { _, _, _, _ ->
            error("Nach Widerruf darf kein Katalog gesendet werden")
        })
    }

    @Test fun ablaufVerweigertVorschauUndErneuteVerbindung() {
        val geraete = TestGeraete()
        val peer = geraete.client.fingerprint
        val zeit = java.util.concurrent.atomic.AtomicLong()
        val laufzeit = FamilienHintergrundLaufzeit(zeit::get)
        laufzeit.aktivieren(peer, FamilienFreigabedauer.MINUTEN_30)
        val zugelassen: (String) -> Boolean = { laufzeit.rest(it) != 0L }
        val result = geraete.verbinden(zugelassen = zugelassen, beiVorschau = { verlaengern ->
            zeit.set(30 * 60_000L)
            assertFalse(runCatching { verlaengern() }.getOrDefault(false))
        }) { _, katalog, _, _ -> FamilienArchivAustausch.Anfrage(katalog.first().id) }
        assertEquals(false to false, result)
        assertEquals(false to false, geraete.verbinden(zugelassen = zugelassen) { _, _, _, _ ->
            error("Abgelaufene Sitzungen dürfen keinen Katalog erhalten")
        })
    }

    @Test fun dreiFamilienidentitaetenMitGleichzeitigenUnabhaengigenSitzungen() {
        val eigentuemer = FamilienGeraeteIdentitaet.nurTransporttest()
        val a = TestGeraete("a", eigentuemer)
        val b = TestGeraete("b", eigentuemer)
        val c = TestGeraete("c", eigentuemer)
        val zeit = java.util.concurrent.atomic.AtomicLong()
        val laufzeit = FamilienHintergrundLaufzeit(zeit::get)
        val aId = a.client.fingerprint
        val bId = b.client.fingerprint
        laufzeit.aktivieren(aId, FamilienFreigabedauer.STUNDE)
        laufzeit.aktivieren(bId, FamilienFreigabedauer.STUNDEN_4)
        val erlaubt: (String) -> Boolean = { laufzeit.rest(it) != 0L }
        assertEquals(false to false, c.verbinden(zugelassen = erlaubt) { _, _, _, _ ->
            error("Inaktives Familienmitglied erhielt Zugriff")
        })
        val aOffen = java.util.concurrent.CountDownLatch(1)
        val bOffen = java.util.concurrent.CountDownLatch(1)
        val gestoppt = java.util.concurrent.CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val aSitzung = pool.submit<Pair<Boolean, Boolean>> {
                a.verbinden(zugelassen = erlaubt, beiVorschau = { weiter ->
                    aOffen.countDown()
                    assertTrue(gestoppt.await(5, TimeUnit.SECONDS))
                    assertFalse(runCatching { weiter() }.getOrDefault(false))
                }) { _, liste, _, _ -> FamilienArchivAustausch.Anfrage(liste.first().id) }
            }
            val bSitzung = pool.submit<Pair<Boolean, Boolean>> {
                var geoeffnet = false
                b.verbinden(zugelassen = erlaubt, beiVorschau = { weiter ->
                    bOffen.countDown()
                    assertTrue(gestoppt.await(5, TimeUnit.SECONDS))
                    assertTrue(weiter())
                }) { _, liste, _, _ ->
                    if (geoeffnet) null else {
                        geoeffnet = true
                        FamilienArchivAustausch.Anfrage(liste.first().id)
                    }
                }
            }
            assertTrue(aOffen.await(5, TimeUnit.SECONDS))
            assertTrue(bOffen.await(5, TimeUnit.SECONDS))
            laufzeit.beenden(aId)
            gestoppt.countDown()
            assertEquals(false to false, aSitzung.get(10, TimeUnit.SECONDS))
            assertEquals(true to true, bSitzung.get(10, TimeUnit.SECONDS))
        } finally {
            gestoppt.countDown()
            pool.shutdownNow()
        }
        zeit.set(240L * 60_000)
        assertEquals(0L, laufzeit.rest(bId))
        laufzeit.aktivieren(c.client.fingerprint, FamilienFreigabedauer.UNBEGRENZT)
        assertEquals(true to true, c.verbinden(zugelassen = erlaubt) { _, katalog, _, _ ->
            assertEquals(c.eintraege, katalog)
            null
        })
        laufzeit.alleBeenden()
        assertTrue(laufzeit.aktive { true }.isEmpty())
    }

    @Test fun dreissigNeueTlsSitzungenUeberDenselbenListenerOeffnenEinPdf() {
        val geraete = TestGeraete("dreissig")
        val zeit = java.util.concurrent.atomic.AtomicLong()
        val laufzeit = FamilienHintergrundLaufzeit(zeit::get)
        val peer = geraete.client.fingerprint
        laufzeit.aktivieren(peer, FamilienFreigabedauer.UNBEGRENZT)
        val erlaubt: (String) -> Boolean = { laufzeit.rest(it) != 0L }
        val dauer = mutableListOf<Long>()
        geraete.listener { tls, listener ->
            repeat(30) { lauf ->
                // The authorization clock spans four hours. Wall-clock and Android idle
                // behavior are covered separately on physical devices.
                zeit.set(lauf * 8L * 60_000)
                val beginn = android.os.SystemClock.elapsedRealtime()
                val empfangen = mutableListOf<String>()
                var angefragt = false
                assertEquals(true to true, geraete.verbinden(empfangen = empfangen, zugelassen = erlaubt,
                    bestehenderListener = tls to listener) { _, katalog, _, verbunden ->
                    assertTrue(verbunden())
                    assertEquals(geraete.eintraege, katalog)
                    if (angefragt) null else {
                        angefragt = true
                        FamilienArchivAustausch.Anfrage(katalog.first().id)
                    }
                })
                assertEquals(listOf(geraete.eintraege.first().id), empfangen)
                assertFalse(listener.isClosed)
                dauer.add(android.os.SystemClock.elapsedRealtime() - beginn)
            }
            laufzeit.beenden(peer)
            assertEquals(false to false, geraete.verbinden(zugelassen = erlaubt,
                bestehenderListener = tls to listener) { _, _, _, _ ->
                error("Ein beendeter Hintergrundzugriff darf sich nicht erneut verbinden")
            })
        }
        android.util.Log.i("DokumentenPilotFamilie", "TEST_30_VON_30 Gesamt-ms=${dauer.sum()} Median-ms=${dauer.sorted()[15]} Max-ms=${dauer.max()}")
    }

    private class TestGeraete(
        private val kennung: String = "",
        private val server: FamilienGeraeteIdentitaet = FamilienGeraeteIdentitaet.nurTransporttest()
    ) {
        val client = FamilienGeraeteIdentitaet.nurTransporttest()
        val serverVertrauen = vertrauen("server", client.fingerprint)
        private val clientVertrauen = vertrauen("client", server.fingerprint)
        val eintraege = listOf(
            FamilienArchivAustausch.Eintrag("fca27388-6161-4c35-a4c0-701bee636cf7.dp", "Synthetisch A", true, true,
                quellKategorie = "Synthetische Kategorie", mappen = listOf("Synthetische Mappe")),
            FamilienArchivAustausch.Eintrag("fca27388-6161-4c35-a4c0-701bee636cf8.dp", "Synthetisch B", true, false,
                quellKategorie = "Synthetische Kategorie")
        )

        private fun vertrauen(rolle: String, peer: String): FamilienGeraeteVertrauen {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val prefs = context.getSharedPreferences("reconnect_instrumentation_${rolle}_$kennung", 0)
            assertTrue(prefs.edit().clear().commit())
            return FamilienGeraeteVertrauen.nurTest(prefs).also { assertTrue(it.bestaetigen(peer)) }
        }

        fun <T> listener(block: (FamilienTestIdentitaet, SSLServerSocket) -> T): T {
            val loopback = InetAddress.getLoopbackAddress()
            return FamilienTestIdentitaet.erstellen().use { tls ->
                (tls.context.serverSocketFactory.createServerSocket(0, 4, loopback) as SSLServerSocket).use { listener ->
                    listener.enabledProtocols = arrayOf("TLSv1.3")
                    listener.soTimeout = 5_000
                    block(tls, listener)
                }
            }
        }

        fun verbinden(
            empfangen: MutableList<String> = mutableListOf(),
            erwartet: String = server.fingerprint,
            beiVorschau: ((() -> Boolean) -> Unit)? = null,
            zugelassen: (String) -> Boolean = { true },
            bestehenderListener: Pair<FamilienTestIdentitaet, SSLServerSocket>? = null,
            auswahl: (String, List<FamilienArchivAustausch.Eintrag>, List<String>, () -> Boolean) -> FamilienArchivAustausch.Anfrage?
        ): Pair<Boolean, Boolean> {
            if (bestehenderListener == null) return listener { tls, listener ->
                verbinden(empfangen, erwartet, beiVorschau, zugelassen, tls to listener, auswahl)
            }
            val (tls, listener) = bestehenderListener
            val loopback = InetAddress.getLoopbackAddress()
            val executor = Executors.newSingleThreadExecutor()
            try {
                val serverResult = executor.submit<Boolean> {
                    (listener.accept() as SSLSocket).use { peer ->
                        peer.soTimeout = 5_000
                        peer.startHandshake()
                        val archiv = FamilienArchivAustausch(
                            katalog = { eintraege },
                            lesen = { _, id, liefern ->
                                val dokument = checkNotNull(FamilienTestPdf.erstellen("demo-1"))
                                try { liefern(dokument) } finally { dokument.fill(0) }
                                eintraege.any { it.id == id }
                            },
                            darfAnsehen = { _, id -> eintraege.any { it.id == id } },
                            auswaehlen = { _, _, _, _ -> error("Eigentümer zeigt keine Liste") },
                            empfangen = { _, _, _ -> error("Eigentümer empfängt kein PDF") }
                        )
                        FamilienTestProtokoll.wiederverbinden(peer, true, null, { true }, serverVertrauen, archiv, server, zugelassen = zugelassen)
                    }
                }
                val context = SSLContext.getInstance("TLSv1.3").apply {
                    init(null, arrayOf(FamilienTestTls(tls.fingerprint)), null)
                }
                (context.socketFactory.createSocket(loopback, listener.localPort) as SSLSocket).use { peer ->
                    peer.enabledProtocols = arrayOf("TLSv1.3")
                    peer.soTimeout = 5_000
                    peer.startHandshake()
                    val archiv = FamilienArchivAustausch(
                        katalog = { error("Anfragendes Gerät liefert keinen Katalog") },
                        lesen = { _, _, _ -> false },
                        darfAnsehen = { _, _ -> false },
                        auswaehlen = auswahl,
                        empfangen = { dokument, bytes, verlaengern ->
                            assertFalse(bytes.isEmpty())
                            assertTrue(verlaengern())
                            empfangen.add(dokument.id)
                            beiVorschau?.invoke(verlaengern)
                        }
                    )
                    val clientResult = try {
                        FamilienTestProtokoll.wiederverbinden(peer, false, erwartet,
                            { true }, clientVertrauen, archiv, client)
                    } catch (fehler: java.io.IOException) {
                        if (beiVorschau == null) throw fehler
                        false
                    }
                    return serverResult.get(10, TimeUnit.SECONDS) to clientResult
                }
            } finally {
                executor.shutdownNow()
            }
        }
    }
}
