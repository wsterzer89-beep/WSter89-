package de.dokumentenpilot.app

import android.net.Network
import android.os.SystemClock

/** Only authenticated local endpoints from this process and the same live WLAN binding. */
internal object FamilienWlanEndpunkte {
    private data class Ziel(val netz: Network, val ip: String, val ende: Long, val endpunkt: FamilienArchivWlan.Endpunkt)
    private val ziele = mutableMapOf<Pair<String, Boolean>, Ziel>()

    @Synchronized
    fun merken(peer: String, netz: FamilienTestWlan.Bindung, endpunkt: FamilienArchivWlan.Endpunkt) {
        val dauer = if (endpunkt.hintergrund) 12 * 60 * 60_000L else 10 * 60_000L
        ziele[peer to endpunkt.hintergrund] = Ziel(netz.netz, netz.ip, SystemClock.elapsedRealtime() + dauer, endpunkt)
    }

    @Synchronized
    fun finden(peer: String, netz: FamilienTestWlan.Bindung, bearbeiten: Boolean): List<FamilienArchivWlan.Endpunkt> {
        val jetzt = SystemClock.elapsedRealtime()
        ziele.entries.removeAll { it.value.ende <= jetzt || it.value.netz != netz.netz || it.value.ip != netz.ip }
        return FamilienArchivWlan.reihenfolge(ziele.filterKeys { it.first == peer }.values.map { it.endpunkt }, bearbeiten)
            .filter { runCatching { netz.peerPruefen(java.net.InetAddress.getByName(it.einladung.host)) }.isSuccess }
    }

    @Synchronized
    fun entfernen(peer: String) {
        ziele.keys.removeAll { it.first == peer }
    }
}
