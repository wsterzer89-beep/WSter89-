package de.dokumentenpilot.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.nsd.NsdManager
import android.os.IBinder
import android.os.Build
import android.os.SystemClock
import android.os.PowerManager

internal class FamilienHintergrundRechte(
    private val prefs: android.content.SharedPreferences, private val vertrauen: FamilienGeraeteVertrauen
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("familien_hintergrund_v1", Context.MODE_PRIVATE),
        FamilienGeraeteVertrauen(context)
    )

    fun dauer(peer: String): FamilienFreigabedauer =
        if (vertrauen.status(peer) == FamilienGeraeteVertrauen.Status.BESTAETIGT)
            FamilienFreigabedauer.ausEinstellung(prefs.all[peer])
        else FamilienFreigabedauer.AUS

    fun erlaubt(peer: String) = dauer(peer) != FamilienFreigabedauer.AUS

    fun entfernen(peer: String): Boolean = prefs.edit().remove(peer).commit()

    fun speichern(peer: String, dauer: FamilienFreigabedauer): Boolean =
        vertrauen.status(peer) == FamilienGeraeteVertrauen.Status.BESTAETIGT &&
            prefs.edit().putString(peer, dauer.name).commit()

}

/** Explicitly started, read-only local sharing. Never unlocks or retains an Activity. */
class FamilienHintergrundDienst : Service() {
    @Volatile private var pilot: FamilienTestPilot? = null
    private val laufzeit = FamilienHintergrundLaufzeit(SystemClock::elapsedRealtime)
    private val rechte by lazy { FamilienHintergrundRechte(this) }
    private val signal = java.util.concurrent.Semaphore(0)
    @Volatile private var gestartet = false
    @Volatile private var erreichbar = false
    @Volatile private var cpu: PowerManager.WakeLock? = null
    private val cpuErneuern = Runnable { cpuAktualisieren() }

    private fun cpuAktualisieren() {
        timer.removeCallbacks(cpuErneuern)
        val aktive = laufzeit.aktive(rechte::erlaubt)
        val manager = getSystemService(NotificationManager::class.java)
        if (!gestartet || aktive.isEmpty() || !FamilienLizenz.erlaubt(this) || !AppSperre.geraetGeschuetzt(this) ||
            !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(KANAL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            cpuFreigeben()
            if (gestartet) abbrechen()
            return
        }
        val lease = FamilienStandby.aufschub(aktive.map(laufzeit::rest)) ?: run {
            abbrechen()
            return
        }
        try {
            val lock = cpu ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DokumentenPilot:Familienarchiv")
                .apply { setReferenceCounted(false) }.also { cpu = it }
            val warAktiv = lock.isHeld
            lock.acquire(lease.dauer)
            if (!warAktiv) FamilienWlanDiagnose.ereignis("CPU_AKTIV")
        } catch (_: RuntimeException) {
            FamilienWlanDiagnose.ereignis("CPU_FEHLER")
        }
        timer.postDelayed(cpuErneuern, lease.pruefung)
    }

    private fun cpuFreigeben() {
        timer.removeCallbacks(cpuErneuern)
        cpu?.let {
            if (it.isHeld) {
                it.release()
                FamilienWlanDiagnose.ereignis("CPU_FREIGEGEBEN")
            }
        }
        cpu = null
    }

    private fun aufwecken() {
        if (signal.availablePermits() == 0) signal.release()
    }

    private val ablauf = Runnable { ablaufPlanen() }
    private fun ablaufPlanen() {
        timer.removeCallbacks(ablauf)
        aufwecken()
        val aktive = laufzeit.aktive(rechte::erlaubt)
        if (aktive.isEmpty()) abbrechen()
        else {
            pilot?.archivSitzungenBeenden { it !in aktive }
            cpuAktualisieren()
            if (!gestartet) return
            aktive.mapNotNull(laufzeit::rest).minOrNull()?.let {
                timer.postDelayed(ablauf, it.coerceAtLeast(1L))
            }
        }
    }
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())

    private val stromBeobachter = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val strom = context.getSystemService(PowerManager::class.java)
            val code = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> "BILDSCHIRM_AUS"
                Intent.ACTION_SCREEN_ON -> "BILDSCHIRM_AN"
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> if (strom.isDeviceIdleMode) "DOZE_AN" else "DOZE_AUS"
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> if (strom.isPowerSaveMode) "ENERGIESPAREN_AN" else "ENERGIESPAREN_AUS"
                else -> return
            }
            FamilienWlanDiagnose.ereignis(code)
        }
    }

    override fun onCreate() {
        super.onCreate()
        androidx.core.content.ContextCompat.registerReceiver(this, stromBeobachter, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOPP) {
            startAuftraege.clear()
            letzteMeldung = null
            abbrechen()
            return START_NOT_STICKY
        }
        if (intent?.action != START || !FamilienLizenz.erlaubt(this)) {
            abbrechen()
            return START_NOT_STICKY
        }
        FamilienWlanDiagnose.initialisieren(this)
        val peer = intent.getStringExtra(GERAET)
        if (peer == null || !startAuftraege.remove(peer, intent.getLongExtra(AUFTRAG, 0L))) {
            if (!gestartet) stopSelf(startId)
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        if (!AppSperre.geraetGeschuetzt(this) || !rechte.erlaubt(peer) || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(KANAL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            letzteMeldung = "Gerätefreigabe oder Benachrichtigungen fehlen. Der Dienst wurde nicht gestartet."
            if (!gestartet) abbrechen()
            return START_NOT_STICKY
        }
        manager.createNotificationChannel(NotificationChannel(KANAL, "Familienarchiv im WLAN", NotificationManager.IMPORTANCE_LOW))
        val autorisiert = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NETZ, Network::class.java)
                         else @Suppress("DEPRECATION") intent.getParcelableExtra<Network>(NETZ)
        val cm = getSystemService(ConnectivityManager::class.java)
        val netz = runCatching { FamilienTestWlan.erfassen(cm) }.getOrNull()
        if (netz == null || netz.netz != autorisiert || (gestartet && !passtZumUrsprung(netz))) {
            letzteMeldung = "Start fehlgeschlagen. Verbinde dich erneut mit dem privaten WLAN."
            if (!gestartet) abbrechen()
            return START_NOT_STICKY
        }
        val zugangspunkt = if (gestartet) ursprungsNetz?.zugangspunkt else
            runCatching { FamilienTestWlan.zugangspunkt(this, netz) }.getOrNull()
        try {
            if (!gestartet && Build.VERSION.SDK_INT >= 29) {
                val typ = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    if (zugangspunkt != null) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
                startForeground(87, benachrichtigung(wartet = true), typ)
            } else if (!gestartet) startForeground(87, benachrichtigung(wartet = true))
        } catch (_: RuntimeException) {
            letzteMeldung = "Android hat den Start des Hintergrunddienstes abgelehnt."
            abbrechen()
            return START_NOT_STICKY
        }
        letzteMeldung = null
        laufzeit.aktivieren(peer, rechte.dauer(peer))
        if (laufzeit.aktive(rechte::erlaubt).isEmpty()) {
            abbrechen()
            return START_NOT_STICKY
        }
        if (!gestartet) {
            ursprungsNetz = Ursprung(netz.netz, zugangspunkt)
            gestartet = true
            instanz = this
            FamilienWlanDiagnose.ereignis("DIENST_START")
            Thread({ bereitstellen(cm) }, "Familienarchiv-WLAN").start()
        }
        ablaufPlanen()
        return START_NOT_STICKY
    }

    private fun benachrichtigung(wartet: Boolean): Notification {
        val ende = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOPP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (wartet) "Familienarchiv im WLAN derzeit nicht erreichbar" else "Familienarchiv im WLAN verfügbar")
            .setContentText("Bestätigte, freigegebene Geräte können Dokumente lesen.")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Alle Hintergrundzugriffe beenden", ende).build())
            .build()
    }

    private fun benachrichtigungAktualisieren(wartet: Boolean) {
        timer.post {
            if (gestartet && instanz === this) {
                getSystemService(NotificationManager::class.java).notify(87, benachrichtigung(wartet))
            }
        }
    }

    private data class Ursprung(val netz: Network, val zugangspunkt: FamilienTestWlan.Zugangspunkt?)
    @Volatile private var ursprungsNetz: Ursprung? = null

    private fun passtZumUrsprung(netz: FamilienTestWlan.Bindung): Boolean {
        val ursprung = ursprungsNetz ?: return false
        val aktuell = if (ursprung.zugangspunkt == null) null else
            runCatching { FamilienTestWlan.zugangspunkt(this, netz) }.getOrNull()
        return FamilienTestWlan.wiederaufnahme(ursprung.netz == netz.netz, ursprung.zugangspunkt, aktuell)
    }

    private fun bereitstellen(cm: ConnectivityManager) {
        val vertrauen = FamilienGeraeteVertrauen(this)
        val freigaben = FamilienArchivFreigaben(this)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) = aufwecken()
            override fun onLost(network: android.net.Network) = aufwecken()
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: android.net.NetworkCapabilities) = aufwecken()
            override fun onLinkPropertiesChanged(network: android.net.Network, properties: android.net.LinkProperties) = aufwecken()
        }
        val manager = getSystemService(NotificationManager::class.java)
        fun aktiv() = gestartet && AppSperre.geraetGeschuetzt(this) && laufzeit.aktive(rechte::erlaubt).isNotEmpty() &&
            manager.areNotificationsEnabled() && manager.getNotificationChannel(KANAL)?.importance != NotificationManager.IMPORTANCE_NONE
        var beobachtet = false
        var wartet = false
        var fehler = 0
        try {
            val owner = FamilienGeraeteIdentitaet.laden().fingerprint
            cm.registerDefaultNetworkCallback(callback)
            beobachtet = true
            while (aktiv()) {
                val netz = runCatching { FamilienTestWlan.erfassen(cm) }.getOrNull()
                if (netz == null || !passtZumUrsprung(netz)) {
                    if (!wartet) {
                        wartet = true
                        benachrichtigungAktualisieren(wartet = true)
                    }
                    FamilienWlanDiagnose.ereignis("WLAN_NICHT_AUTORISIERT")
                    fehler = 0
                    signal.acquire()
                    continue
                }
                wartet = false
                val aktuell = FamilienTestPilot(this, listenerDauerMinuten = 12 * 60L)
                val multicast = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                    .createMulticastLock("DokumentenPilot-Familienarchiv")
                pilot = aktuell
                try {
                    if (!aktiv()) break
                    aktuell.wlanUeberwachen(netz)
                    multicast.setReferenceCounted(false)
                    multicast.acquire()
                    fun erlaubt(peer: String) = gestartet && AppSperre.geraetGeschuetzt(this) && aktuell.aktiv() && netz.gueltig() &&
                        (netz.netz == ursprungsNetz?.netz || passtZumUrsprung(netz)) && rechte.erlaubt(peer) && laufzeit.rest(peer) != 0L && manager.areNotificationsEnabled() &&
                        manager.getNotificationChannel(KANAL)?.importance != NotificationManager.IMPORTANCE_NONE
                    fun katalog(id: String? = null) = FamilienArchivDaten.vomDatentraeger(this, owner, id)
                    fun zugriff(peer: String, id: String) = FamilienArchivZugriff(owner,
                        bestaetigt = { vertrauen.status(it) == FamilienGeraeteVertrauen.Status.BESTAETIGT },
                        aktiv = { erlaubt(peer) }, katalog = { katalog(id).map { it.dokument } },
                        freigaben = { freigaben.lesen(owner, peer)?.freigaben.orEmpty() },
                        privat = { freigaben.lesen(owner, peer)?.privat.orEmpty() },
                        lesen = { FamilienArchivDaten.entschluesseln(this, it) },
                        ausgeschlossen = { freigaben.lesen(owner, peer)?.ausgeschlossen(it) ?: true })
                    val schreiben = FamilienArchivSchreiben(this, owner, ::erlaubt)
                    val archiv = FamilienArchivAustausch(
                        katalog = { peer ->
                            if (!erlaubt(peer)) null else freigaben.lesen(owner, peer)?.let {
                                FamilienArchivDaten.neuesAngebot(peer, katalog(), FamilienArchivDaten.kategorien(this), it,
                                    bearbeiten = true, loeschen = false)
                            }
                        },
                        lesen = { peer, id, liefern ->
                            FamilienGrossTransfer.legacyErlaubt(this, id) && zugriff(peer, id).ansehen(peer, id, liefern)
                        },
                        blockQuelle = { peer, id ->
                            if (erlaubt(peer)) FamilienGrossTransfer.quelle(this, id) else null
                        },
                        darfAnsehen = { peer, id -> zugriff(peer, id).darfAnsehen(peer, id) },
                        auswaehlen = { _, _, _, _ -> null },
                        empfangen = { _, _, _ -> },
                        umbenennen = schreiben::umbenennen,
                        verschieben = schreiben::verschieben,
                        darfKopie = { peer, id, kopie -> erlaubt(peer) &&
                            FamilienArchivDaten.darfKopie(peer, katalog(id), id, kopie, freigaben.lesen(owner, peer)) }
                    )
                    aktuell.archivBereitstellen(getSystemService(NsdManager::class.java), archiv, hintergrund = true,
                        zugelassen = ::erlaubt, bereit = {
                            fehler = 0
                            erreichbar = true
                            letzteMeldung = null
                            benachrichtigungAktualisieren(wartet = false)
                        }) { peer ->
                        getSharedPreferences("familien_letzte_verbindung", MODE_PRIVATE).edit()
                            .putLong(peer, System.currentTimeMillis()).apply()
                    }
                } catch (_: Exception) {
                    if (aktiv() && netz.gueltig()) {
                        fehler = (fehler + 1).coerceAtMost(7)
                        letzteMeldung = "WLAN-Ankündigung nicht verfügbar. Der Dienst versucht die Bereitstellung erneut."
                        FamilienWlanDiagnose.ereignis("BEREITSTELLUNG_FEHLER")
                    }
                } finally {
                    erreichbar = false
                    aktuell.close()
                    if (multicast.isHeld) runCatching { multicast.release() }
                    pilot = null
                }
                if (fehler > 0 && aktiv() && netz.gueltig()) {
                    benachrichtigungAktualisieren(wartet = true)
                    signal.tryAcquire(FamilienStandby.wartezeit(fehler), java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
        } catch (_: Exception) {
            if (gestartet) letzteMeldung = "Der Hintergrunddienst konnte das Archiv nicht im WLAN bereitstellen."
        } finally {
            if (beobachtet) runCatching { cm.unregisterNetworkCallback(callback) }
            stopSelf()
        }
    }

    private fun abbrechen() {
        if (gestartet) FamilienWlanDiagnose.ereignis("AUTORISIERUNGEN_BEENDET")
        gestartet = false
        erreichbar = false
        cpuFreigeben()
        laufzeit.alleBeenden()
        pilot?.close()
        aufwecken()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        FamilienWlanDiagnose.ereignis("ANDROID_DIENST_TIMEOUT")
        abbrechen()
    }

    override fun onDestroy() {
        FamilienWlanDiagnose.ereignis("DIENST_STOP")
        unregisterReceiver(stromBeobachter)
        timer.removeCallbacksAndMessages(null)
        if (gestartet && laufzeit.aktive(rechte::erlaubt).isNotEmpty() && letzteMeldung == null)
            letzteMeldung = "Der Hintergrunddienst ist nicht mehr verfügbar. Aktiviere ihn bei Bedarf erneut."
        gestartet = false
        erreichbar = false
        cpuFreigeben()
        laufzeit.alleBeenden()
        pilot?.close()
        aufwecken()
        if (instanz === this) instanz = null
        super.onDestroy()
    }

    companion object {
        private const val GERAET = "geraet"
        private const val NETZ = "netz"
        private const val AUFTRAG = "auftrag"
        private val auftragsnummer = java.util.concurrent.atomic.AtomicLong()
        private val startAuftraege = java.util.concurrent.ConcurrentHashMap<String, Long>()
        internal fun startAusstehend(peer: String) = startAuftraege.containsKey(peer)
        internal const val KANAL = "familien_archiv_wlan"
        private const val START = "de.dokumentenpilot.app.FAMILIEN_HINTERGRUND_START"
        private const val STOPP = "de.dokumentenpilot.app.FAMILIEN_HINTERGRUND_STOPP"
        @Volatile private var instanz: FamilienHintergrundDienst? = null

        @Volatile internal var letzteMeldung: String? = null
            private set
        internal fun erreichbar() = instanz?.let {
            val manager = it.getSystemService(NotificationManager::class.java)
            it.gestartet && it.erreichbar && it.pilot?.aktiv() == true && AppSperre.geraetGeschuetzt(it) &&
                manager.areNotificationsEnabled() && manager.getNotificationChannel(KANAL)?.importance != NotificationManager.IMPORTANCE_NONE
        } == true

        internal fun diagnoseStatus(): Triple<Boolean, Boolean, Boolean> {
            val dienst = instanz ?: return Triple(false, false, false)
            return Triple(dienst.gestartet, dienst.gestartet && dienst.laufzeit.aktive(dienst.rechte::erlaubt).isNotEmpty(),
                dienst.cpu?.isHeld == true)
        }

        internal fun netzErlaubt(netz: FamilienTestWlan.Bindung) = instanz?.passtZumUrsprung(netz) ?: true
        internal fun rest(peer: String): Long? {
            val dienst = instanz ?: return 0L
            return if (dienst.rechte.erlaubt(peer)) dienst.laufzeit.rest(peer) else 0L
        }
        internal fun starten(context: Context, peer: String, netz: Network) {
            val nummer = auftragsnummer.incrementAndGet()
            startAuftraege[peer] = nummer
            try {
                val intent = Intent(context, FamilienHintergrundDienst::class.java).setAction(START)
                    .putExtra(GERAET, peer).putExtra(NETZ, netz).putExtra(AUFTRAG, nummer)
                checkNotNull(if (instanz?.gestartet == true) context.startService(intent)
                    else context.startForegroundService(intent))
            } catch (e: Exception) {
                startAuftraege.remove(peer, nummer)
                throw e
            }
        }
        internal fun dauerAendern(peer: String, neu: FamilienFreigabedauer) {
            instanz?.let {
                it.laufzeit.aendern(peer, neu)
                it.ablaufPlanen()
            }
        }
        internal fun geraetBeenden(peer: String) {
            startAuftraege.remove(peer)
            instanz?.let {
                FamilienWlanDiagnose.ereignis("INDIVIDUELLER_ZUGRIFF_BEENDET")
                it.laufzeit.beenden(peer)
                it.ablaufPlanen()
            }
        }
        internal fun sitzungenBeenden(peers: Set<String>? = null) {
            instanz?.let {
                it.pilot?.archivSitzungenBeenden { peer -> peers == null || peer in peers }
                it.ablaufPlanen()
            }
        }
        internal fun beenden(context: Context) {
            startAuftraege.clear()
            letzteMeldung = null
            instanz?.abbrechen()
            context.stopService(Intent(context, FamilienHintergrundDienst::class.java))
        }
    }
}
