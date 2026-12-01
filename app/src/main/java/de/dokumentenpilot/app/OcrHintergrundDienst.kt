package de.dokumentenpilot.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.SecretKey

/** No lease is ever restored from disk or reconstructed from intent extras. */
internal class OcrFreigabe(val ids: Set<String>, val bis: Long?, val nurLaden: Boolean) {
    fun gueltig(jetzt: Long): Boolean = bis == null || jetzt < bis
    fun erlaubt(id: String, jetzt: Long): Boolean = id in ids && gueltig(jetzt)
}

class OcrHintergrundDienst : Service() {
    private data class Start(val token: String, val freigabe: OcrFreigabe)
    internal data class Status(val id: String? = null, val seite: Int = 0, val seiten: Int = 0,
                               val hintergrund: Boolean = false)
    private class Lauf(val auftrag: OcrWarteschlange.Auftrag) {
        @Volatile var abgebrochen = false
        private var thread: Thread? = null
        @Synchronized fun beginnen(): Boolean {
            if (abgebrochen) return false
            thread = Thread.currentThread()
            return true
        }
        @Synchronized fun verlassen() { thread = null }
        @Synchronized fun abbrechen() {
            abgebrochen = true
            thread?.interrupt()
        }
    }

    private val queue by lazy { OcrWarteschlange(this) }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var lease: OcrFreigabe? = null
    private var lauf: Lauf? = null
    private var wecker: PowerManager.WakeLock? = null
    private var seite = 0
    private var seiten = 0
    private var erledigt = 0
    private var fehler = 0
    private var warForeground = false
    @Volatile private var autorisierungFehlt = false
    private var letzteMeldung: Triple<Status, Int, Int>? = null
    private val pruefen = Runnable { weiter() }
    private val strom = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = weiter()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instanz = this
        androidx.core.content.ContextCompat.registerReceiver(this, strom, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> {
                val eingang = ausstehend
                if (eingang == null || intent.getStringExtra("token") != eingang.token) {
                    if (!warForeground) stopSelf()
                    return START_NOT_STICKY
                }
                ausstehend = null
                manager.createNotificationChannel(NotificationChannel(KANAL, getString(R.string.ocr_settings), NotificationManager.IMPORTANCE_LOW))
                try {
                    startForeground(NOTIF, meldung(R.string.ocr_background_running))
                    warForeground = true
                    letzteMeldung = null
                    lease = eingang.freigabe
                    autorisierungFehlt = false
                    erledigt = 0
                    fehler = 0
                    manager.cancel(ABSCHLUSS)
                    if (lauf != null) wecken()
                } catch (_: RuntimeException) {
                    hinweis?.invoke(R.string.ocr_background_start_failed)
                    weiter()
                    return START_NOT_STICKY
                }
            }
            PAUSE -> {
                if (lease == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                queue.pausiert = !queue.pausiert
            }
            STOPP -> {
                abbrechen()
                return START_NOT_STICKY
            }
            NORMAL -> Unit
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        weiter()
        return START_NOT_STICKY
    }

    private fun ladeAkku(): Boolean {
        val akku = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (akku?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    private fun sichtbareMeldungErlaubt(): Boolean = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(KANAL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun erlaubt(auftrag: OcrWarteschlange.Auftrag): Boolean {
        if (autorisierungFehlt || queue.pausiert || queue.modus == OcrWarteschlange.Modus.AUS ||
            !AppSperre.geraetGeschuetzt(this) || (!auftrag.manuell && queue.modus != OcrWarteschlange.Modus.AUTOMATISCH)) return false
        val freigabe = lease
        if (freigabe != null) {
            if (!freigabe.erlaubt(auftrag.id, SystemClock.elapsedRealtime()) || !sichtbareMeldungErlaubt()) return false
            if (freigabe.nurLaden && !ladeAkku()) return false
        } else if (vordergrund == null) return false
        return auftrag.manuell || !queue.nurLaden || ladeAkku()
    }

    private fun weiter() {
        handler.removeCallbacks(pruefen)
        val freigabe = lease
        if (freigabe != null) {
            if (!freigabe.gueltig(SystemClock.elapsedRealtime()) || !sichtbareMeldungErlaubt() ||
                !AppSperre.geraetGeschuetzt(this) || queue.modus == OcrWarteschlange.Modus.AUS) {
                beenden(R.string.ocr_background_expired)
                return
            }
            // elapsedRealtime includes deep sleep. Recheck before accessing or committing a PDF.
            val rest = freigabe.bis?.minus(SystemClock.elapsedRealtime()) ?: 15_000L
            handler.postDelayed(pruefen, rest.coerceIn(1L, 15_000L))
        }
        val auftraege = queue.auftraege().filter { freigabe == null || it.id in freigabe.ids }
        val aktiv = lauf
        if (aktiv != null) {
            if (!erlaubt(aktiv.auftrag) || auftraege.none { it.id == aktiv.auftrag.id }) aktiv.abbrechen()
            anzeigen()
            return
        }
        if (freigabe != null && auftraege.isEmpty()) {
            beenden(R.string.ocr_background_done)
            return
        }
        val naechster = auftraege.firstOrNull(::erlaubt)
        if (naechster == null) {
            anzeigen()
            if (freigabe == null && ausstehend == null) stopSelf()
            return
        }
        analysieren(naechster)
    }

    private fun analysieren(auftrag: OcrWarteschlange.Auftrag) {
        val job = Lauf(auftrag)
        lauf = job
        seite = 0
        seiten = 0
        anzeigen()
        if (lease != null) wecken()

        arbeiter.execute {
            val id = auftrag.id
            var fertig = false
            var indexNeu = false
            var fehlerhaft = false
            var zuletzt = 0L
            fun pruefen() {
                if (job.abgebrochen || Thread.currentThread().isInterrupted ||
                    !erlaubt(auftrag) || !queue.enthaelt(id)) throw InterruptedException()
            }
            fun fortschritt(nummer: Int, gesamt: Int, sofort: Boolean = false) {
                val jetzt = SystemClock.elapsedRealtime()
                if (!sofort && nummer != gesamt && jetzt - zuletzt < 350L) return
                zuletzt = jetzt
                handler.post {
                    if (lauf === job && !job.abgebrochen) {
                        seite = nummer
                        seiten = gesamt
                        anzeigen()
                    }
                }
            }
            try {
                if (!job.beginnen()) throw InterruptedException()
                pruefen()
                if (!dokumentIdVorhanden(id)) {
                    queue.abschliessen(id)
                } else if (!(auftrag.manuell && queue.unvollstaendig(id)) &&
                    runCatching { ocrLesen(this, id).isNotBlank() }.getOrDefault(false)) {
                    queue.abschliessen(id, unvollstaendig = queue.unvollstaendig(id))
                    OcrZwischenstand.ordner(this, id).deleteRecursively()
                } else {
                    val key = schluessel()
                    val pdf = archivLesen(id, key)
                    try {
                        pruefen()
                        val stand = OcrZwischenstand(this, id, key, pdf)
                        val erkannt = OcrHilfe.textAusPdfFortsetzen(this, pdf, stand,
                            verarbeiten = { nummer, gesamt ->
                                pruefen()
                                fortschritt(nummer, gesamt, sofort = zuletzt == 0L)
                            }, vorSpeichern = { pruefen() }, gespeichert = { nummer, gesamt ->
                                fortschritt(nummer, gesamt)
                            })
                        val anforderungen = if (auftrag.mappe != null)
                            UnterlagenErkennung.anforderungenErkennen(erkannt.text) else emptyList()
                        pruefen()
                        if (!dokumentIdVorhanden(id)) throw InterruptedException()
                        synchronized(OcrIndexBestand) {
                            pruefen()
                            if (erkannt.text.isNotBlank()) ocrSpeichern(id, erkannt.text, key) { pruefen() }
                            val hatText = ocrDatei(this, id).length() > ArchivKryptografie.DATEI_OVERHEAD
                            if (dokumentIdVorhanden(id)) {
                                queue.abschliessen(id, fehler = erkannt.unvollstaendig && !hatText,
                                    unvollstaendig = erkannt.unvollstaendig && hatText,
                                    keinText = !hatText && !erkannt.unvollstaendig)
                                indexNeu = hatText
                                fehlerhaft = erkannt.unvollstaendig && !hatText
                            } else ocrDatei(this, id).delete()
                        }
                        if (dokumentIdVorhanden(id)) {
                            auftrag.mappe?.let {
                                if (anforderungen.isNotEmpty()) runCatching { mappeErgaenzen(it, anforderungen) }
                            }
                        }
                        if (!erkannt.unvollstaendig) stand.loeschen()
                    } finally { pdf.fill(0) }
                }
                fertig = true
            } catch (_: InterruptedException) {
                // Keep every atomically completed page for a newly authorized run.
            } catch (_: Exception) {
                if (!job.abgebrochen && !Thread.currentThread().isInterrupted && erlaubt(auftrag) && queue.enthaelt(id)) {
                    queue.abschliessen(id, fehler = true)
                    fehlerhaft = true
                }
            } finally {
                job.verlassen()
                Thread.interrupted()
            }
            handler.post {
                if (lauf !== job) return@post
                lauf = null
                schlafen()
                seite = 0
                seiten = 0
                if (lease != null) {
                    if (indexNeu) erledigt++
                    if (fehlerhaft) fehler++
                }
                if (fertig || fehlerhaft) beobachter?.invoke(status, id)
                weiter()
            }
        }
    }

    private fun dokumentIdVorhanden(id: String): Boolean =
        FamilienArchivAustausch.gueltig(id) && File(filesDir, "dokumente/$id").isFile &&
            FamilienArchivDaten.indexLesen(this).any { it.first == id }

    private fun archivLesen(id: String, key: SecretKey): ByteArray =
        ArchivKryptografie.entschluesseln(File(filesDir, "dokumente/$id").readBytes(), key)

    private fun ocrSpeichern(id: String, text: String, key: SecretKey, pruefen: () -> Unit) {
        val klartext = text.toByteArray(Charsets.UTF_8)
        val verschluesselt = try { ArchivKryptografie.verschluesseln(klartext, key) } finally { klartext.fill(0) }
        val datei = AtomicFile(ocrDatei(this, id))
        val ausgabe = datei.startWrite()
        try {
            ausgabe.write(verschluesselt)
            pruefen()
            datei.finishWrite(ausgabe)
        } catch (e: Exception) {
            datei.failWrite(ausgabe)
            throw e
        }
    }

    private fun mappeErgaenzen(id: String, anforderungen: List<UnterlagenAnforderung>) {
        UnterlagenMappen(this).aendern(id) { mappe ->
            for (anforderung in anforderungen) {
                val art = anforderung.dokumentenart
                if (art in mappe.entferntePunkte || mappe.anforderungen.any { it.schluessel == art }) continue
                mappe.anforderungen.add(anforderung)
                if (art !in mappe.angeforderteUnterlagen) mappe.angeforderteUnterlagen.add(art)
            }
        }
    }

    private fun anzeigen() {
        val neu = Status(lauf?.takeUnless { it.abgebrochen }?.auftrag?.id, seite, seiten, lease != null)
        if (status != neu) {
            status = neu
            beobachter?.invoke(status, null)
        }
        val freigabe = lease ?: return
        val titel = when {
            queue.pausiert -> R.string.ocr_background_paused
            lauf == null -> R.string.ocr_background_waiting
            else -> R.string.ocr_background_running
        }
        val stand = Triple(neu, titel, queue.auftraege().count { it.id in freigabe.ids })
        if (warForeground && stand != letzteMeldung && sichtbareMeldungErlaubt()) {
            letzteMeldung = stand
            manager.notify(NOTIF, meldung(titel))
        }
    }

    private fun meldung(titel: Int): Notification {
        fun aktion(name: String) = PendingIntent.getService(this, 0,
            Intent(this, OcrHintergrundDienst::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val anzahl = lease?.ids?.let { ids -> queue.auftraege().count { it.id in ids } } ?: 0
        return Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle(getString(titel))
            .setContentText(listOfNotNull(getString(R.string.ocr_background_pending, anzahl),
                getString(R.string.ocr_progress, seite, seiten).takeIf { seiten > 0 }).joinToString(" · "))
            .setProgress(seiten, (seite - 1).coerceAtLeast(0), seiten == 0)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(if (queue.pausiert) R.string.ocr_resume else R.string.ocr_pause), aktion(PAUSE)).build())
            .addAction(Notification.Action.Builder(null, getString(android.R.string.cancel), aktion(STOPP)).build())
            .build()
    }

    private fun wecken() {
        if (wecker?.isHeld == true) return
        wecker = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DokumentenPilot:OCR").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
    }

    private fun schlafen() {
        wecker?.let { if (it.isHeld) it.release() }
        wecker = null
    }

    private fun abbrechen() {
        autorisierungFehlt = true
        beenden(null)
    }

    private fun beenden(meldung: Int?) {
        val warAutorisiert = lease != null
        lease = null
        handler.removeCallbacks(pruefen)
        lauf?.abbrechen()
        schlafen()
        if (warForeground) {
            warForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        if (warAutorisiert && meldung != null && sichtbareMeldungErlaubt()) {
            manager.notify(ABSCHLUSS, Notification.Builder(this, KANAL)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentTitle(getString(meldung))
                .setContentText(getString(R.string.ocr_background_result, erledigt, fehler))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build())
        }
        status = Status()
        beobachter?.invoke(status, null)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = beenden(R.string.ocr_background_expired)

    override fun onDestroy() {
        handler.removeCallbacks(pruefen)
        lauf?.abbrechen()
        schlafen()
        lease = null
        unregisterReceiver(strom)
        if (instanz === this) {
            instanz = null
            status = Status()
            beobachter?.invoke(status, null)
        }
        super.onDestroy()
    }

    companion object {
        private const val START = "ocr.authorisiert"
        private const val NORMAL = "ocr.lokal"
        private const val PAUSE = "ocr.pausieren"
        private const val STOPP = "ocr.abbrechen"
        private const val KANAL = "ocr_lokal"
        private const val NOTIF = 90
        private const val ABSCHLUSS = 91
        private val arbeiter = Executors.newSingleThreadExecutor()
        @Volatile private var vordergrund: Context? = null
        private var instanz: OcrHintergrundDienst? = null
        private var ausstehend: Start? = null
        internal var status = Status()
            private set
        internal var beobachter: ((Status, String?) -> Unit)? = null
        internal var hinweis: ((Int) -> Unit)? = null

        internal fun lokal(context: Context, entsperrt: Boolean) {
            if (entsperrt) vordergrund = context
            else if (vordergrund === context) vordergrund = null
            val dienst = instanz
            if (dienst != null) dienst.weiter()
            else if (entsperrt && OcrWarteschlange(context).auftraege().isNotEmpty()) {
                runCatching { context.startService(Intent(context, OcrHintergrundDienst::class.java).setAction(NORMAL)) }
            }
        }

        internal fun hintergrundStarten(context: Context, ids: Set<String>, dauerMs: Long?, nurLaden: Boolean): Boolean {
            if (vordergrund !== context || ids.isEmpty() || status.hintergrund || ausstehend != null ||
                !AppSperre.geraetGeschuetzt(context)) return false
            val start = Start(UUID.randomUUID().toString(),
                OcrFreigabe(ids.toSet(), dauerMs?.let { SystemClock.elapsedRealtime() + it }, nurLaden))
            ausstehend = start
            return runCatching {
                context.startForegroundService(Intent(context, OcrHintergrundDienst::class.java)
                    .setAction(START).putExtra("token", start.token))
                true
            }.getOrElse { ausstehend = null; false }
        }

        internal fun hintergrundBeenden() {
            ausstehend = null
            instanz?.takeIf { it.lease != null }?.abbrechen()
        }

        internal fun dokumentEntfernt(id: String) {
            instanz?.lauf?.takeIf { it.auftrag.id == id }?.abbrechen()
        }

        private fun schluessel(): SecretKey = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(FamilienArchivDaten.SCHLUESSEL, null) as? SecretKey ?: error("Archivschlüssel fehlt")

        internal fun ocrDatei(context: Context, id: String): File {
            require(FamilienArchivAustausch.gueltig(id))
            return File(File(context.filesDir, "ocr_index").apply { mkdirs() }, "$id.ocr")
        }

        internal fun ocrLesen(context: Context, id: String): String {
            val klartext = ArchivKryptografie.entschluesseln(AtomicFile(ocrDatei(context, id)).readFully(), schluessel())
            return try { klartext.toString(Charsets.UTF_8) } finally { klartext.fill(0) }
        }
    }
}
