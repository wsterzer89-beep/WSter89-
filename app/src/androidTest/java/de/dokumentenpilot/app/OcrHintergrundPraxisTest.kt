package de.dokumentenpilot.app

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run separately after the ordinary suite, with emulator screen security and notifications configured. */
@RunWith(AndroidJUnit4::class)
class OcrHintergrundPraxisTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun leereFreigabeNachAblaufUndEchteVerarbeitungMitAusgeschaltetemBildschirm() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ocrBackground") == "verify")
        assertTrue(AppSperre.geraetGeschuetzt(context))
        val queue = OcrWarteschlange(context)
        val ids = List(3) { "${UUID.randomUUID()}.dp" }
        val aktiv = ids.take(2).toSet()
        val vorher = FamilienArchivDaten.indexLesen(context)
        val modus = queue.modus
        val pausiert = queue.pausiert
        val nurLaden = queue.nurLaden
        val manager = context.getSystemService(NotificationManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)

        shell("cmd battery unplug")
        val anmeldung = AppSperre.anmeldung(context)
        check(AppSperre.speichern(context, anmeldung.copy(automatisch = false)))
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .getKey(FamilienArchivDaten.SCHLUESSEL, null) as SecretKey
            val ordner = File(context.filesDir, "dokumente").apply { mkdirs() }
            for ((position, id) in ids.withIndex()) {
                File(ordner, id).writeBytes(ArchivKryptografie.verschluesseln(pdf(position), key))
            }
            FamilienArchivDaten.indexSpeichern(context, vorher + ids.map { it to "Synthetische Hintergrund-PDF.pdf" })
            fun starten(dauer: Long?) {
                instrumentation.runOnMainSync {
                    queue.modus = OcrWarteschlange.Modus.AUTOMATISCH
                    queue.pausiert = false
                    queue.nurLaden = true
                    queue.einreihen(ids.map { OcrWarteschlange.Auftrag(it, null, false) })
                    // Test supplies the same in-memory authorization as the confirmed settings flow.
                    OcrHintergrundDienst.lokal(activity, true)
                    assertTrue(OcrHintergrundDienst.hintergrundStarten(activity, aktiv, dauer, true))
                }
            }

            starten(4_000L)
            warte("time-limited foreground notification") { manager.activeNotifications.any { it.id == 90 } }
            warte("expiration") { manager.activeNotifications.none { it.id == 90 } && manager.activeNotifications.any { it.id == 91 } }
            assertTrue(aktiv.none { OcrHintergrundDienst.ocrDatei(context, it).exists() })

            starten(null)
            warte("second authorization") { manager.activeNotifications.any { it.id == 90 } }
            manager.activeNotifications.first { it.id == 90 }.notification.actions[1].actionIntent.send()
            warte("notification cancel") { manager.activeNotifications.none { it.id == 90 } }
            assertTrue(aktiv.none { OcrHintergrundDienst.ocrDatei(context, it).exists() })

            starten(null)
            warte("foreground notification") { manager.activeNotifications.any { it.id == 90 } }
            manager.activeNotifications.first { it.id == 90 }.notification.actions[0].actionIntent.send()
            warte("notification pause") { queue.pausiert }
            shell("input keyevent KEYCODE_HOME")
            shell("am start -a android.settings.SETTINGS")
            warte("archive no longer in foreground") { !activity.hasWindowFocus() }
            shell("cmd battery set ac 1")
            shell("input keyevent KEYCODE_SLEEP")
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            warte("screen off and device locked") { !power.isInteractive && keyguard.isDeviceLocked }
            assertTrue(aktiv.none { OcrHintergrundDienst.ocrDatei(context, it).exists() })

            val seitenFortschritt = AtomicInteger()
            instrumentation.runOnMainSync {
                OcrHintergrundDienst.beobachter = { status, _ ->
                    if (status.hintergrund && !power.isInteractive)
                        seitenFortschritt.accumulateAndGet(status.seite, ::maxOf)
                }
            }
            manager.activeNotifications.first { it.id == 90 }.notification.actions[0].actionIntent.send()
            warte("notification resume") { !queue.pausiert }
            warte("both jobs committed while screen is off", 90_000L) {
                aktiv.all { OcrHintergrundDienst.ocrDatei(context, it).isFile } &&
                    manager.activeNotifications.none { it.id == 90 }
            }
            assertFalse(power.isInteractive)
            assertTrue(keyguard.isDeviceLocked)
            assertTrue("Page progression occurred outside the activity", seitenFortschritt.get() >= 2)
            assertTrue(aktiv.all { "Synthetischer" in OcrHintergrundDienst.ocrLesen(context, it) })
            assertFalse(OcrHintergrundDienst.ocrDatei(context, ids.last()).exists())
            assertTrue(manager.activeNotifications.any { it.id == 91 })
            android.util.Log.i("DokumentenPilotOCR", "Hintergrundnachweis: screen_off=true device_locked=true pages=${seitenFortschritt.get()} completed=2 excluded=1")
        } finally {
            AppSperre.speichern(context, anmeldung)
            instrumentation.runOnMainSync {
                OcrHintergrundDienst.beobachter = null
                OcrHintergrundDienst.lokal(activity, false)
                OcrHintergrundDienst.hintergrundBeenden()
                activity.finish()
            }
            shell("cmd battery reset")
            shell("input keyevent KEYCODE_WAKEUP")
            queue.modus = modus
            queue.pausiert = pausiert
            queue.nurLaden = nurLaden
            ids.forEach { id ->
                queue.abschliessen(id)
                File(context.filesDir, "dokumente/$id").delete()
                OcrHintergrundDienst.ocrDatei(context, id).delete()
            }
            FamilienArchivDaten.indexSpeichern(context, vorher)
        }
    }

    private fun warte(label: String, timeout: Long = 15_000L, test: () -> Boolean) {
        val bis = SystemClock.elapsedRealtime() + timeout
        while (!test() && SystemClock.elapsedRealtime() < bis) SystemClock.sleep(50L)
        assertTrue(label, test())
    }

    private fun shell(cmd: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(cmd))
            .use { it.readBytes() }
    }

    private fun pdf(serie: Int): ByteArray {
        val document = PdfDocument()
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f }
            for (seite in 1..6) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(800, 440, seite).create())
                page.canvas.drawText("Synthetischer Mietvertrag fuer ein Beispielhaus $serie $seite", 30f, 90f, paint)
                document.finishPage(page)
            }
            return ByteArrayOutputStream().use { document.writeTo(it); it.toByteArray() }
        } finally { document.close() }
    }
}
