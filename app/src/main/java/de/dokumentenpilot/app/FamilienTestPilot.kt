package de.dokumentenpilot.app

import android.os.SystemClock
import java.net.SocketTimeoutException
import java.util.Base64

/** Worker-thread controller for synthetic pilot only. Close on UI cancellation or lock. */
internal class FamilienTestPilot(context: android.content.Context, private val listenerDauerMinuten: Long = 10) : AutoCloseable {
    private val app = context.applicationContext
    private val kopplungsschritte = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile var kopplungsphase = "WLAN"
        private set(wert) {
            if (field != wert) kopplungsschritte.add(wert)
            field = wert
        }

    fun diagnose(rolle: String, fehler: Throwable?, zusammenfassung: String): String {
        val paket = app.packageManager.getPackageInfo(app.packageName, 0)
        return listOf(
            "DokumentenPilot ${paket.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(paket)})",
            "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
            "Role: $rolle",
            "Family protocol: ${FamilienTestProtokoll.VERSION + if (FamilienLizenzBuild.geraetetestErlaubt(app)) 0 else 1}",
            "TLS: ${if ("TOKEN" in kopplungsschritte) "OK" else "not completed"}",
            "Trust: ${if ("CONFIRM-LOCAL" in kopplungsschritte) "confirmation permitted" else "not completed"}",
            "Steps: " + (listOf("WLAN") + kopplungsschritte).joinToString(" > "),
            "Failure: $kopplungsphase / ${fehler?.javaClass?.simpleName ?: "protocol declined or cancelled"}",
            zusammenfassung
        ).joinToString("\n")
    }

    @Volatile private var bindung: FamilienTestWlan.Bindung? = null
    private fun wlan(): FamilienTestWlan.Bindung = checkNotNull(bindung).also { it.pruefen() }
    private val freigaben = FamilienGeraeteFreigaben(context)
    private val vertrauen = FamilienGeraeteVertrauen(context)
    private val archivPeers = java.util.concurrent.ConcurrentHashMap<javax.net.ssl.SSLSocket, String>()
    fun archivSitzungenBeenden(betroffen: (String) -> Boolean) {
        archivPeers.forEach { (socket, peer) -> if (betroffen(peer)) runCatching { socket.close() } }
    }

    private val scope = FamilienTestLebenszyklus(listenerDauerMinuten)
    private val sitzung = FamilienTestSitzung { SystemClock.elapsedRealtime() }
    init {
        FamilienWlanDiagnose.initialisieren(context)
        scope.registrieren(AutoCloseable { sitzung.beenden() })
    }

    fun einladen(adresse: String, anzeigen: (String) -> Unit, aktivieren: () -> Boolean = { true }, pdfEmpfangen: ((String, ByteArray) -> Unit)? = null, weitereAufnahme: Boolean = false, archiv: FamilienArchivAustausch? = null, status: (String) -> Unit = {}, erneutAufnehmen: ((String) -> Boolean)? = null, bestaetigen: (String, String) -> Boolean): Boolean {
        fun stand(phase: String) {
            kopplungsphase = phase
            status(phase)
        }
        try {
            check(!DemoProfil.aktiv && FamilienLizenz.erlaubt(app))
            val netz = wlan()
            check(adresse == netz.ip)
            kopplungsphase = "TLS-CERT"
            val identitaet = scope.registrieren(FamilienTestIdentitaet.erstellen())
            val server = scope.registrieren(FamilienTestServer(identitaet, netz))
            val token = sitzung.einladungsToken() ?: return false
            val code = try {
                FamilienTestEinladungFormat.kodieren(FamilienTestEinladungFormat.Einladung(
                    adresse, server.port, Base64.getUrlEncoder().withoutPadding().encodeToString(token),
                    identitaet.fingerprint))
            } finally { token.fill(0) }
            kopplungsphase = "INVITE"
            anzeigen(code)
            if (!aktivieren()) {
                stand("INVITE-NOT-ACTIVATED")
                return false
            }
            if (!aktiv()) {
                stand("LISTENER-UNAVAILABLE")
                return false
            }
            stand("WAIT-TCP")
            while (aktiv()) {
                var eingehend = false
                val peer = try {
                    server.annehmen(scope) {
                        eingehend = true
                        stand("TLS")
                    }
                } catch (e: SocketTimeoutException) {
                    if (eingehend) throw e
                    continue
                }
                netz.pruefen()
                server.close()
                return FamilienTestProtokoll.senden(peer, sitzung, ::aktiv, vertrauen, freigegebeneIds = { fingerprint -> freigaben.sichtbareTestdokumente(fingerprint).map { it.id }.toSet() }, pdfEmpfangen = pdfEmpfangen, weitereAufnahme = weitereAufnahme, archiv = archiv, lizenz = FamilienLizenz.fuerVerbindung(app), phase = ::stand, erneutAufnehmen = erneutAufnehmen) { lokal, partner -> aktiv() && bestaetigen(lokal, partner) && aktiv() }
            }
            stand("LISTENER-STOPPED")
            return false
        } finally { close() }
    }

    fun beitreten(code: String, pdfEmpfangen: ((String, ByteArray) -> Unit)? = null, weitereAufnahme: Boolean = false, archiv: FamilienArchivAustausch? = null, erneutAufnehmen: ((String) -> Boolean)? = null, bestaetigen: (String, String) -> Boolean): String? {
        try {
            check(!DemoProfil.aktiv && FamilienLizenz.erlaubt(app))
            val einladung = FamilienTestEinladungFormat.lesen(code) ?: return null
            if (!scope.aktiv()) return null
            val netz = wlan()
            val peer = FamilienTestVerbindung.verbinden(einladung, scope, netz) { kopplungsphase = it }
            return FamilienTestProtokoll.empfangen(peer, einladung, ::aktiv, vertrauen, pdfEmpfangen = pdfEmpfangen, freigegebeneIds = { fingerprint -> freigaben.sichtbareTestdokumente(fingerprint).map { it.id }.toSet() }, weitereAufnahme = weitereAufnahme, archiv = archiv, lizenz = FamilienLizenz.fuerVerbindung(app), phase = { kopplungsphase = it }, erneutAufnehmen = erneutAufnehmen) { lokal, partner -> aktiv() && bestaetigen(lokal, partner) && aktiv() }
                ?.takeIf { aktiv() }
        } finally { close() }
    }

    fun archivBereitstellen(
        nsd: android.net.nsd.NsdManager, archiv: FamilienArchivAustausch,
        hintergrund: Boolean = false, zugelassen: (String) -> Boolean = { true },
        bereit: () -> Unit = {}, verbunden: (String) -> Unit
    ) {
        try {
            check(!DemoProfil.aktiv && FamilienLizenz.erlaubt(app))
            val netz = wlan()
            val identitaet = scope.registrieren(FamilienTestIdentitaet.erstellen(if (hintergrund) listenerDauerMinuten + 2 else 10))
            val server = scope.registrieren(FamilienTestServer(identitaet, netz))
            if (hintergrund) FamilienWlanDiagnose.ereignis("SERVER_START")
            val lokal = FamilienGeraeteIdentitaet.laden().fingerprint
            scope.registrieren(FamilienArchivWlan.anmelden(nsd, server.port, lokal, identitaet.fingerprint, hintergrund, netz.netz))
            if (aktiv()) bereit()
            fun austauschen(verbindung: javax.net.ssl.SSLSocket) {
                try {
                    val erfolgreich = runCatching {
                        FamilienTestProtokoll.wiederverbinden(verbindung, true, null, ::aktiv, vertrauen, archiv,
                            zugelassen = zugelassen, lizenz = FamilienLizenz.fuerVerbindung(app)) { peer ->
                            if (hintergrund) FamilienWlanDiagnose.ereignis("AUTH_OK")
                            archivPeers[verbindung] = peer
                            verbunden(peer)
                        }
                    }
                    if (hintergrund && !erfolgreich.getOrDefault(false))
                        FamilienWlanDiagnose.ereignis("SITZUNG_ABGELEHNT_ODER_UNTERBROCHEN")
                } finally {
                    archivPeers.remove(verbindung)
                    scope.entfernen(verbindung)
                    runCatching { verbindung.close() }
                }
            }
            val worker = if (hintergrund) java.util.concurrent.Executors.newFixedThreadPool(4) else null
            if (worker != null) scope.registrieren(AutoCloseable { worker.shutdownNow() })
            val kapazitaet = java.util.concurrent.Semaphore(4)
            while (aktiv()) {
                if (worker != null && !kapazitaet.tryAcquire(300, java.util.concurrent.TimeUnit.MILLISECONDS)) continue
                val verbindung = try {
                    server.annehmen(scope, archiv = true) {
                        if (hintergrund) FamilienWlanDiagnose.ereignis("TCP_ANNAHME")
                    }
                } catch (_: SocketTimeoutException) {
                    if (worker != null) kapazitaet.release()
                    continue
                } catch (_: Exception) {
                    if (worker != null) kapazitaet.release()
                    if (hintergrund && aktiv()) FamilienWlanDiagnose.ereignis("TLS_ANNAHME_FEHLER")
                    continue
                }
                if (hintergrund) FamilienWlanDiagnose.ereignis("TLS_ANNAHME_OK")
                if (worker == null) austauschen(verbindung)
                else try {
                    worker.execute {
                        try { austauschen(verbindung) } finally { kapazitaet.release() }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    scope.entfernen(verbindung)
                    runCatching { verbindung.close() }
                    kapazitaet.release()
                }
            }
        } finally {
            close()
            if (hintergrund) FamilienWlanDiagnose.ereignis("SERVER_STOP")
        }
    }

    fun archivOeffnen(nsd: android.net.nsd.NsdManager, geraet: String, archiv: FamilienArchivAustausch, bearbeiten: Boolean = false, verbunden: (String, Boolean) -> Unit): Boolean {
        try {
            check(!DemoProfil.aktiv && FamilienLizenz.erlaubt(app))
            if (vertrauen.status(geraet) != FamilienGeraeteVertrauen.Status.BESTAETIGT) return false
            val netz = wlan()
            fun versuchen(ziel: FamilienArchivWlan.Endpunkt): Boolean? {
                if (!aktiv()) return null
                var authentifiziert = false
                val erfolgreich = runCatching {
                    val verbindung = FamilienTestVerbindung.verbinden(ziel.einladung, scope, netz, archiv = true)
                    FamilienTestProtokoll.wiederverbinden(verbindung, false, geraet, ::aktiv, vertrauen, archiv,
                        lizenz = FamilienLizenz.fuerVerbindung(app), verweigert = { peer ->
                            FamilienSynchronbestand(app).entfernen(peer)
                            FamilienWlanEndpunkte.entfernen(peer)
                        }) { peer ->
                        authentifiziert = true
                        FamilienWlanEndpunkte.merken(peer, netz, ziel)
                        FamilienWlanDiagnose.ereignis("CLIENT_AUTH_OK")
                        verbunden(peer, ziel.hintergrund)
                    }
                }.getOrDefault(false)
                if (authentifiziert && !erfolgreich && aktiv()) FamilienWlanDiagnose.ereignis("CLIENT_ARCHIV_FEHLER")
                return erfolgreich.takeIf { authentifiziert || it }
            }
            val bekannte = FamilienWlanEndpunkte.finden(geraet, netz, bearbeiten)
            val (direkt, ersatz) = bekannte.partition { it.hintergrund != bearbeiten }
            for (ziel in direkt) {
                FamilienWlanDiagnose.ereignis("CLIENT_DIREKT_VERSUCH")
                versuchen(ziel)?.let { return it }
            }
            if (!aktiv()) return false
            FamilienWlanDiagnose.ereignis("CLIENT_NSD_SUCHT")
            val ziele = try {
                FamilienArchivWlan.suchen(nsd, geraet, netz, bearbeiten, ::aktiv)
            } catch (_: Exception) {
                if (aktiv()) FamilienWlanDiagnose.ereignis("CLIENT_NSD_FEHLER")
                emptyList()
            }
            if (ziele.isEmpty() && aktiv()) FamilienWlanDiagnose.ereignis("CLIENT_KEIN_ENDPUNKT")
            for (ziel in (ziele + ersatz).distinct().filterNot { it in direkt }) {
                versuchen(ziel)?.let { return it }
            }
            if ((direkt.isNotEmpty() || ersatz.isNotEmpty() || ziele.isNotEmpty()) && aktiv())
                FamilienWlanDiagnose.ereignis("CLIENT_KEINE_AUTHENTIFIZIERTE_SITZUNG")
            return false
        } finally { close() }
    }

    fun wlanUeberwachen(cm: android.net.ConnectivityManager) {
        wlanUeberwachen(FamilienTestWlan.erfassen(cm))
    }

    fun wlanUeberwachen(netz: FamilienTestWlan.Bindung) {
        check(bindung == null)
        bindung = netz
        scope.registrieren(FamilienTestWlan.beobachten(netz, this))
        netz.pruefen()
    }

    fun aktiv(): Boolean = scope.aktiv() && (bindung?.gueltig() == true)

    override fun close() { sitzung.beenden(); scope.close() }
}
