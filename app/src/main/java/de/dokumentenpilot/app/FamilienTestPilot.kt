package de.dokumentenpilot.app

import android.os.SystemClock
import java.net.SocketTimeoutException
import java.util.Base64

/** Worker-thread controller for synthetic pilot only. Close on UI cancellation or lock. */
internal class FamilienTestPilot(context: android.content.Context) : AutoCloseable {
    @Volatile private var bindung: FamilienTestWlan.Bindung? = null
    private fun wlan(): FamilienTestWlan.Bindung = checkNotNull(bindung).also { it.pruefen() }
    private val freigaben = FamilienGeraeteFreigaben(context)
    private val vertrauen = FamilienGeraeteVertrauen(context)
    private val archivPeers = java.util.concurrent.ConcurrentHashMap<javax.net.ssl.SSLSocket, String>()
    fun archivSitzungenBeenden(betroffen: (String) -> Boolean) {
        archivPeers.forEach { (socket, peer) -> if (betroffen(peer)) runCatching { socket.close() } }
    }

    private val scope = FamilienTestLebenszyklus()
    private val sitzung = FamilienTestSitzung { SystemClock.elapsedRealtime() }
    init { scope.registrieren(AutoCloseable { sitzung.beenden() }) }

    fun einladen(adresse: String, anzeigen: (String) -> Unit, aktivieren: () -> Boolean = { true }, pdfEmpfangen: ((String, ByteArray) -> Unit)? = null, weitereAufnahme: Boolean = false, archiv: FamilienArchivAustausch? = null, bestaetigen: (String, String) -> Boolean): Boolean {
        try {
            val netz = wlan()
            check(adresse == netz.ip)
            val identitaet = scope.registrieren(FamilienTestIdentitaet.erstellen())
            val server = scope.registrieren(FamilienTestServer(identitaet, netz))
            val token = sitzung.einladungsToken() ?: return false
            val code = try {
                FamilienTestEinladungFormat.kodieren(FamilienTestEinladungFormat.Einladung(
                    adresse, server.port, Base64.getUrlEncoder().withoutPadding().encodeToString(token),
                    identitaet.fingerprint))
            } finally { token.fill(0) }
            anzeigen(code)
            if (!aktivieren() || !aktiv()) return false
            while (aktiv()) {
                val peer = try { server.annehmen(scope) } catch (_: SocketTimeoutException) { continue }
                netz.pruefen()
                server.close()
                return FamilienTestProtokoll.senden(peer, sitzung, ::aktiv, vertrauen, freigegebeneIds = { fingerprint -> freigaben.sichtbareTestdokumente(fingerprint).map { it.id }.toSet() }, pdfEmpfangen = pdfEmpfangen, weitereAufnahme = weitereAufnahme, archiv = archiv) { lokal, partner -> aktiv() && bestaetigen(lokal, partner) && aktiv() }
            }
            return false
        } finally { close() }
    }

    fun beitreten(code: String, pdfEmpfangen: ((String, ByteArray) -> Unit)? = null, weitereAufnahme: Boolean = false, archiv: FamilienArchivAustausch? = null, bestaetigen: (String, String) -> Boolean): String? {
        try {
            val einladung = FamilienTestEinladungFormat.lesen(code) ?: return null
            if (!scope.aktiv()) return null
            val peer = FamilienTestVerbindung.verbinden(einladung, scope, wlan())
            return FamilienTestProtokoll.empfangen(peer, einladung, ::aktiv, vertrauen, pdfEmpfangen = pdfEmpfangen, freigegebeneIds = { fingerprint -> freigaben.sichtbareTestdokumente(fingerprint).map { it.id }.toSet() }, weitereAufnahme = weitereAufnahme, archiv = archiv) { lokal, partner -> aktiv() && bestaetigen(lokal, partner) && aktiv() }
                ?.takeIf { aktiv() }
        } finally { close() }
    }

    fun archivBereitstellen(
        nsd: android.net.nsd.NsdManager, archiv: FamilienArchivAustausch,
        hintergrund: Boolean = false, zugelassen: (String) -> Boolean = { true },
        bereit: () -> Unit = {}, verbunden: (String) -> Unit
    ) {
        try {
            val netz = wlan()
            val identitaet = scope.registrieren(FamilienTestIdentitaet.erstellen())
            val server = scope.registrieren(FamilienTestServer(identitaet, netz))
            val lokal = FamilienGeraeteIdentitaet.laden().fingerprint
            scope.registrieren(FamilienArchivWlan.anmelden(nsd, server.port, lokal, identitaet.fingerprint, hintergrund))
            if (aktiv()) bereit()
            fun austauschen(verbindung: javax.net.ssl.SSLSocket) {
                try {
                    runCatching {
                        FamilienTestProtokoll.wiederverbinden(verbindung, true, null, ::aktiv, vertrauen, archiv,
                            zugelassen = zugelassen) { peer ->
                            archivPeers[verbindung] = peer
                            verbunden(peer)
                        }
                    }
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
                val verbindung = try { server.annehmen(scope) } catch (_: Exception) {
                    if (worker != null) kapazitaet.release()
                    continue
                }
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
        } finally { close() }
    }

    fun archivOeffnen(nsd: android.net.nsd.NsdManager, geraet: String, archiv: FamilienArchivAustausch, bearbeiten: Boolean = false, verbunden: (String, Boolean) -> Unit): Boolean {
        try {
            if (vertrauen.status(geraet) != FamilienGeraeteVertrauen.Status.BESTAETIGT) return false
            val netz = wlan()
            val ziele = FamilienArchivWlan.suchen(nsd, geraet, netz, bearbeiten, ::aktiv)
            for (ziel in ziele) {
                if (!aktiv()) break
                var authentifiziert = false
                val erfolgreich = runCatching {
                    val verbindung = FamilienTestVerbindung.verbinden(ziel.einladung, scope, netz)
                    FamilienTestProtokoll.wiederverbinden(verbindung, false, geraet, ::aktiv, vertrauen, archiv) { peer ->
                        authentifiziert = true
                        verbunden(peer, ziel.hintergrund)
                    }
                }.getOrDefault(false)
                if (authentifiziert || erfolgreich) return erfolgreich
            }
            return false
        } finally { close() }
    }

    fun wlanUeberwachen(cm: android.net.ConnectivityManager) {
        check(bindung == null)
        val netz = FamilienTestWlan.erfassen(cm)
        bindung = netz
        scope.registrieren(FamilienTestWlan.beobachten(netz, this))
        netz.pruefen()
    }

    fun aktiv(): Boolean = scope.aktiv() && (bindung?.gueltig() == true)

    override fun close() { sitzung.beenden(); scope.close() }
}
