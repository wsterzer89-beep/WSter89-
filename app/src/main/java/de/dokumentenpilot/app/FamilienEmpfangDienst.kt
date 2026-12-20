package de.dokumentenpilot.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference

/** The only process-owned grant is one explicitly requested ciphertext receive. */
class FamilienEmpfangDienst : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var beobachtet: Auftrag? = null
    private var wach: android.os.PowerManager.WakeLock? = null
    private val wache = object : Runnable {
        override fun run() {
            val job = beobachtet
            if (job == null || aktiv !== job || !job.empfang.aktiv() || !job.pilot.aktiv()) {
                job?.let { beenden(applicationContext, it.pilot, abbrechen = true) }
                stopSelf()
                return
            }
            handler.postDelayed(this, minOf(1_000L, job.empfang.restzeit()))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val job = aktiv
        if (intent?.action == ABBRUCH) {
            if (job?.id == intent.getStringExtra(EXTRA_AUFTRAG)) {
                job?.let { beenden(applicationContext, it.pilot, abbrechen = true) }
                stopSelf(startId)
            } else if (job == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (job == null || !job.empfang.aktiv()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        beobachtet = job
        try {
            ServiceCompat.startForeground(this, NOTIF, meldung(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
            if (wach == null) {
                wach = getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "$packageName:FamilienEmpfang")
                    .apply { setReferenceCounted(false); acquire(FamilienGrossTransfer.EMPFANG_MAX_MS) }
            }
            job.dienstAktiv = true
            handler.removeCallbacks(wache)
            handler.post(wache)
        } catch (_: Exception) {
            beenden(applicationContext, job.pilot, abbrechen = true)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        beobachtet?.let { beenden(applicationContext, it.pilot, abbrechen = true) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        handler.removeCallbacks(wache)
        beobachtet?.let { beenden(applicationContext, it.pilot, abbrechen = true, dienstStoppen = false) }
        wach?.let { if (it.isHeld) runCatching { it.release() } }
        super.onDestroy()
    }

    private fun meldung(): Notification {
        val job = checkNotNull(beobachtet)
        val id = job.id
        val lokal = createConfigurationContext(android.content.res.Configuration(resources.configuration).apply {
            setLocales(job.sprachen)
        })
        val abbruch = PendingIntent.getService(this, 0,
            Intent(this, FamilienEmpfangDienst::class.java).setAction(ABBRUCH)
                .setData(android.net.Uri.parse("dp-empfang:$id")).putExtra(EXTRA_AUFTRAG, id),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(lokal.getString(R.string.family_right_copy))
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .addAction(Notification.Action.Builder(null, lokal.getString(android.R.string.cancel), abbruch).build())
            .build()
    }

    internal class Auftrag(
        val pilot: FamilienTestPilot, val dokument: String, val kategorie: String,
        val empfang: FamilienGrossTransfer.Empfang, val sprachen: android.os.LocaleList
    ) {
        val id = java.util.UUID.randomUUID().toString()
        @Volatile var dienstAktiv = false
    }

    companion object {
        private const val ABBRUCH = "de.dokumentenpilot.app.family.RECEIVE_CANCEL"
        private const val EXTRA_AUFTRAG = "auftrag"
        private const val KANAL = "familien_empfang"
        private const val NOTIF = 7105
        private val sperre = Any()
        @Volatile internal var aktiv: Auftrag? = null
            private set
        @Volatile private var archivUi: WeakReference<MainActivity>? = null

        internal fun archivUi(aktuell: MainActivity) { archivUi = WeakReference(aktuell) }
        internal fun archivUi(): MainActivity? = archivUi?.get()

        internal fun starten(context: Context, job: Auftrag): Boolean = synchronized(sperre) {
            if (aktiv != null || !job.pilot.aktiv()) return@synchronized false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(KANAL,
                context.getString(R.string.family_right_copy), NotificationManager.IMPORTANCE_LOW))
            if (!manager.areNotificationsEnabled() ||
                manager.getNotificationChannel(KANAL)?.importance == NotificationManager.IMPORTANCE_NONE)
                return@synchronized false
            aktiv = job
            try {
                ContextCompat.startForegroundService(context, Intent(context, FamilienEmpfangDienst::class.java))
                true
            } catch (_: Exception) {
                aktiv = null
                job.empfang.abbrechen()
                false
            }
        }

        internal fun beenden(context: Context, pilot: FamilienTestPilot, abbrechen: Boolean,
                             dienstStoppen: Boolean = true) {
            val job = synchronized(sperre) {
                val aktuell = aktiv
                if (aktuell?.pilot !== pilot) return
                aktiv = null
                aktuell.empfang.abbrechen()
                if (dienstStoppen) context.stopService(Intent(context, FamilienEmpfangDienst::class.java))
                aktuell
            }
            if (abbrechen) job.pilot.close()
        }
    }
}
