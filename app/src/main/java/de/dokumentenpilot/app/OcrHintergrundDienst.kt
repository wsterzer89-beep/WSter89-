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
    private var lease: OcrFreigabe? = null
    private var lauf: Lauf? = null
    private var wecker: PowerManager.WakeLock? = null
    private var seite = 0
    private var seiten = 0
    private var erledigt = 0
    private var fehler = 0
    private var warForeground = false
    private var autorisierungFehlt = false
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
            val rest = freigabe.bis?.minus(SystemClock.elapsedRealtime()) ?: 1000L
            handler.postDelayed(pruefen, rest.coerceIn(1L, 1000L))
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
        val deadline = lease?.bis
        if (lease != null) wecken()

        arbeiter.execute {
            val id = auftrag.id
            var resultat: OcrHilfe.Ergebnis? = null
            var bereitsIndexiert = false
            var anforderungen = emptyList<UnterlagenAnforderung>()
            fun arbeitErlaubt() = !job.abgebrochen && (deadline == null || SystemClock.elapsedRealtime() < deadline)
            try {
                if (job.beginnen() && arbeitErlaubt() && dokumentIdVorhanden(id)) {
                    bereitsIndexiert = runCatching { ocrLesen(this, id).isNotBlank() }.getOrDefault(false)
                    if (!bereitsIndexiert && arbeitErlaubt()) {
                        val pdf = archivLesen(id)
                        try {
                            if (arbeitErlaubt()) resultat = OcrHilfe.textAusPdfMitFortschritt(this, pdf) { seite, gesamt ->
                                if (!arbeitErlaubt()) throw InterruptedException()
                                handler.post {
                                    if (lauf === job && !job.abgebrochen) {
                                        this.seite = seite
                                        this.seiten = gesamt
                                        anzeigen()
                                    }
                                }
                            }
                        } finally { pdf.fill(0) }
                        if (arbeitErlaubt() && auftrag.mappe != null)
                            anforderungen = resultat?.text?.let(UnterlagenErkennung::anforderungenErkennen).orEmpty()
                    }
                }
            } catch (_: Exception) {
                resultat = null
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
                if (!job.abgebrochen && erlaubt(auftrag) && queue.auftraege().any { it.id == id }) {
                    if (!dokumentIdVorhanden(id)) {
                        queue.abschliessen(id)
                    } else if (bereitsIndexiert) {
                        queue.abschliessen(id, unvollstaendig = queue.unvollstaendig(id))
                    } else {
                        val erkannt = resultat
                        val ok = erkannt != null && runCatching { ocrSpeichern(id, erkannt.text) }.isSuccess
                        queue.abschliessen(id, fehler = !ok, unvollstaendig = ok && erkannt?.unvollstaendig == true)
                        if (lease != null) { if (ok) erledigt++ else fehler++ }
                        if (ok) {
                            auftrag.mappe?.let { if (anforderungen.isNotEmpty()) runCatching { mappeErgaenzen(it, anforderungen) } }
                            beobachter?.invoke(status, id)
                        }
                    }
                }
                weiter()
            }
        }
    }

    private fun dokumentIdVorhanden(id: String): Boolean =
        FamilienArchivAustausch.gueltig(id) && File(filesDir, "dokumente/$id").isFile &&
            FamilienArchivDaten.indexLesen(this).any { it.first == id }

    private fun archivLesen(id: String): ByteArray =
        ArchivKryptografie.entschluesseln(File(filesDir, "dokumente/$id").readBytes(), schluessel())

    private fun ocrSpeichern(id: String, text: String) {
        val klartext = text.toByteArray(Charsets.UTF_8)
        val verschluesselt = try { ArchivKryptografie.verschluesseln(klartext, schluessel()) } finally { klartext.fill(0) }
        val datei = AtomicFile(ocrDatei(this, id))
        val ausgabe = datei.startWrite()
        try {
            ausgabe.write(verschluesselt)
            datei.finishWrite(ausgabe)
        } catch (e: Exception) {
            datei.failWrite(ausgabe)
            throw e
        }
    }

    private fun mappeErgaenzen(id: String, anforderungen: List<UnterlagenAnforderung>) {
        val verwaltung = UnterlagenMappen(this)
        val mappen = verwaltung.laden()
        val mappe = mappen.find { it.id == id } ?: return
        for (anforderung in anforderungen) {
            val art = anforderung.dokumentenart
            mappe.anforderungen.removeAll { it.dokumentenart == art }
            mappe.anforderungen.add(anforderung)
            if (art !in mappe.angeforderteUnterlagen) mappe.angeforderteUnterlagen.add(art)
        }
        verwaltung.speichern(mappen)
    }

    private fun anzeigen() {
        status = Status(lauf?.takeUnless { it.abgebrochen }?.auftrag?.id, seite, seiten, lease != null)
        beobachter?.invoke(status, null)
        if (warForeground && lease != null && sichtbareMeldungErlaubt()) {
            manager.notify(NOTIF, meldung(when {
                queue.pausiert -> R.string.ocr_background_paused
                lauf == null -> R.string.ocr_background_waiting
                else -> R.string.ocr_background_running
            }))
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
        private var vordergrund: Context? = null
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
