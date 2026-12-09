package de.dokumentenpilot.app

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Discovery offers addresses only. Trust always comes from the signed TLS transcript. */
internal object FamilienArchivWlan {
    private const val TYP = "_dp-archiv._tcp."
    private val fingerprint = Regex("[0-9a-f]{64}")

    fun anmelden(nsd: NsdManager, port: Int, geraet: String, pin: String, hintergrund: Boolean, netz: android.net.Network): AutoCloseable {
        val info = NsdServiceInfo().apply {
            serviceName = "dp-" + UUID.randomUUID()
            serviceType = TYP
            if (android.os.Build.VERSION.SDK_INT >= 33) network = netz
            setPort(port)
            setAttribute("geraet", geraet)
            setAttribute("tls", pin)
            if (hintergrund) setAttribute("hintergrund", "1")
        }
        val registriert = java.util.concurrent.CompletableFuture<Boolean>()
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { registriert.complete(true) }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { registriert.complete(false) }
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        val anmeldung = AutoCloseable {
            runCatching { nsd.unregisterService(listener) }
            if (hintergrund) FamilienWlanDiagnose.ereignis("NSD_ABMELDUNG")
        }
        try {
            check(registriert.get(5, TimeUnit.SECONDS))
            if (hintergrund) FamilienWlanDiagnose.ereignis("NSD_REGISTRIERT")
            return anmeldung
        } catch (fehler: Exception) {
            if (hintergrund) FamilienWlanDiagnose.ereignis("NSD_REGISTRIERUNG_FEHLER")
            anmeldung.close()
            throw fehler
        }
    }

    internal data class Endpunkt(val einladung: FamilienTestEinladungFormat.Einladung, val hintergrund: Boolean)

    internal fun reihenfolge(endpunkte: List<Endpunkt>, bearbeiten: Boolean): List<Endpunkt> =
        endpunkte.distinct().sortedByDescending { it.hintergrund != bearbeiten }

    @Suppress("DEPRECATION")
    fun suchen(
        nsd: NsdManager, geraet: String, netz: FamilienTestWlan.Bindung, bearbeiten: Boolean, aktiv: () -> Boolean
    ): List<Endpunkt> {
        val dienste = ArrayBlockingQueue<NsdServiceInfo>(32)
        val fehlgeschlagen = java.util.concurrent.atomic.AtomicBoolean()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { fehlgeschlagen.set(true) }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { dienste.offer(info) }
            override fun onServiceLost(info: NsdServiceInfo) { dienste.remove(info) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            nsd.discoverServices(TYP, NsdManager.PROTOCOL_DNS_SD, netz.netz, java.util.concurrent.Executor { it.run() }, listener)
        } else nsd.discoverServices(TYP, NsdManager.PROTOCOL_DNS_SD, listener)
        var ende = SystemClock.elapsedRealtime() + 10_000L
        val gefunden = mutableListOf<Endpunkt>()
        try {
            while (!fehlgeschlagen.get() && aktiv() && SystemClock.elapsedRealtime() < ende) {
                val dienst = dienste.poll(350, TimeUnit.MILLISECONDS) ?: continue
                val antwort = java.util.concurrent.CompletableFuture<NsdServiceInfo?>()
                val aufloesen = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, error: Int) { antwort.complete(null) }
                    override fun onServiceResolved(info: NsdServiceInfo) { antwort.complete(info) }
                }
                val aufloesenBis = minOf(ende, SystemClock.elapsedRealtime() + 2_000L)
                nsd.resolveService(dienst, aufloesen)
                val info = try {
                    while (aktiv() && SystemClock.elapsedRealtime() < ende && !antwort.isDone) {
                        try {
                            antwort.get(250, TimeUnit.MILLISECONDS)
                        } catch (_: java.util.concurrent.TimeoutException) {
                            if (SystemClock.elapsedRealtime() >= aufloesenBis) break
                        }
                    }
                    antwort.getNow(null)
                } finally {
                    if (!antwort.isDone && android.os.Build.VERSION.SDK_INT >= 34)
                        runCatching { nsd.stopServiceResolution(aufloesen) }
                } ?: continue
                if (info.attributes["geraet"]?.toString(Charsets.US_ASCII) != geraet) continue
                val pin = info.attributes["tls"]?.toString(Charsets.US_ASCII) ?: continue
                val hosts = if (android.os.Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
                val host = hosts.firstOrNull { runCatching { netz.peerPruefen(it) }.isSuccess } ?: continue
                if (!fingerprint.matches(pin) || info.port !in 1024..65535 ||
                    !aktiv() || runCatching { netz.peerPruefen(host) }.isFailure) continue
                // The reconnect protocol does not use an invitation token.
                val einladung = FamilienTestEinladungFormat.Einladung(host.hostAddress ?: continue, info.port, "A".repeat(43), pin)
                val hintergrund = info.attributes.containsKey("hintergrund")
                gefunden.add(Endpunkt(einladung, hintergrund))
                // Keep a short window for other endpoints, including a foreground service
                // with more operations when only a background service has replied so far.
                val sammelzeit = if (hintergrund != bearbeiten) 700L else 1_700L
                ende = minOf(ende, SystemClock.elapsedRealtime() + sammelzeit)
                if (gefunden.map { it.hintergrund }.distinct().size == 2) break
                if (gefunden.size == 1) ende = minOf(ende, SystemClock.elapsedRealtime() + 3_000L)
            }
            return if (aktiv()) reihenfolge(gefunden, bearbeiten) else emptyList()
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }
}
