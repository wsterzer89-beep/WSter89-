package de.dokumentenpilot.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnmeldungEmailPraxisTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun automatischeGeraeteanmeldungUndRueckkehrAusAndererApp() {
        pruefgeraet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears automatically") { credentialSichtbar() }
            shell("input text 482619")
            shell("input keyevent KEYCODE_ENTER")
            warte("archive opened after successful credential") { hatText(activity, R.string.home_archive_total, true) }
            val wurzel = activity.findViewById<android.view.View>(android.R.id.content)
            val archiv = wurzel as android.view.ViewGroup
            val inhalt = archiv.getChildAt(0)
            shell("input keyevent KEYCODE_HOME")
            shell("am start -a android.settings.SETTINGS")
            warte("main activity no longer focused") { !activity.hasWindowFocus() }
            shell("am start -n de.dokumentenpilot.app/.MainActivity")
            warte("archive resumed") { activity.hasWindowFocus() }
            instrumentation.runOnMainSync {
                assertTrue(archiv.getChildAt(0) === inhalt)
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun geteilterTextWirdNachAnmeldungDirektVerschluesseltIndexiert() {
        pruefgeraet()
        val betreff = "Synthetischer Archivtest 116"
        val text = "Nur ein synthetischer Nachrichtentext fuer den lokalen Suchindex."
        val vorher = FamilienArchivDaten.indexLesen(context).map { it.first }.toSet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, betreff)
            .putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears for shared email") { credentialSichtbar() }
            shell("input text 482619")
            shell("input keyevent KEYCODE_ENTER")
            warte("share confirmation dialog visible") { shell("uiautomator dump /sdcard/dp-test-ui.xml && cat /sdcard/dp-test-ui.xml").contains(betreff) }
            // The dialog's positive button has the standard platform identifier.
            val xml = shell("cat /sdcard/dp-test-ui.xml")
            val knopf = Regex("""resource-id="android:id/button1"[^>]+bounds="\[(\d+),(\d+)]\[(\d+),(\d+)]"""")
                .find(xml) ?: error("Import confirmation button absent")
            val (x1, y1, x2, y2) = knopf.destructured
            shell("input tap ${(x1.toInt() + x2.toInt()) / 2} ${(y1.toInt() + y2.toInt()) / 2}")
            warte("direct encrypted index committed") {
                val neu = FamilienArchivDaten.indexLesen(context).firstOrNull { it.first !in vorher && betreff in it.second }
                neu != null && runCatching { text in OcrHintergrundDienst.ocrLesen(context, neu.first) }.getOrDefault(false)
            }
        } finally {
            shell("rm -f /sdcard/dp-test-ui.xml")
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun pruefgeraet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("anmeldungPraxis") == "verify")
        assertTrue(context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        assertTrue(AppSperre.speichern(context, AppSperre.Methode.GERAET))
        assertTrue(AppSperre.speichern(context, AppSperre.Anmeldung()))
    }

    private fun credentialSichtbar(): Boolean = shell("dumpsys activity activities")
        .lineSequence().any { "ResumedActivity" in it && ("ConfirmLock" in it || "ConfirmDeviceCredential" in it) }

    private fun hatText(activity: android.app.Activity, res: Int, formatiert: Boolean): Boolean {
        var gefunden = false
        val erwartet = if (formatiert) activity.getString(res, 0).substringBefore('0').trim() else activity.getString(res)
        fun pruefen(view: android.view.View): Boolean {
            if (view is android.widget.TextView && view.text.toString().startsWith(erwartet)) return true
            if (view is android.view.ViewGroup) return (0 until view.childCount).any { pruefen(view.getChildAt(it)) }
            return false
        }
        instrumentation.runOnMainSync { gefunden = pruefen(activity.window.decorView) }
        return gefunden
    }

    private fun warte(label: String, bedingung: () -> Boolean) {
        val ende = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < ende) {
            if (bedingung()) return
            SystemClock.sleep(200)
        }
        error(label)
    }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(cmd))
            .bufferedReader().use { it.readText() }
}
