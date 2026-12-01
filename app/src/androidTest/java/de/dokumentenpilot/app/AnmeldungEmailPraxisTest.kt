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
            pinEingeben()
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

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun geteiltePdfKannOhneTextGespeichertUndAlsDuplikatGesteuertWerden() {
        pruefgeraet()
        val titel = "Synthetischer geteilter Scan.pdf"
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears before PDF share") { credentialSichtbar() }
            pinEingeben()
            warte("archive is unlocked before PDF share") { hatText(activity, R.string.home_archive_total, true) }
            val uri = android.net.Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/pdf")
            fun teilenUndAblageAnfragen() {
                context.startActivity(Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                warte("PDF confirmation dialog visible") { dialogKnopf(activity, R.string.external_import_save) }
            }
            fun archivIds() = FamilienArchivDaten.indexLesen(context).filter { it.second == titel }.map { it.first }.toSet()
            teilenUndAblageAnfragen()
            warte("PDF stored") { archivIds().size == 1 }
            warte("first import completed") { dialogKnopf(activity, android.R.string.ok) }
            val ersteIds = archivIds()
            teilenUndAblageAnfragen()
            warte("reject exact duplicate") { dialogKnopf(activity, R.string.duplicate_no) }
            warte("duplicate rejection completed") { dialogKnopf(activity, android.R.string.ok) }
            assertTrue(archivIds() == ersteIds)
            teilenUndAblageAnfragen()
            warte("allow exact duplicate") { dialogKnopf(activity, R.string.duplicate_yes) }
            warte("duplicate stored separately") { archivIds().size == 2 && archivIds().containsAll(ersteIds) }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun zentralesImportmenueZeigtNurVierDokumentquellen() {
        pruefgeraet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog for central import") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened") { hatText(activity, R.string.home_archive_total, true) }
            warte("central import button") { dialogKnopf(activity, R.string.import_add) }
            warte("four import sources") {
                var sichtbar = false
                instrumentation.runOnMainSync {
                    val knoepfe = fensterInhalte().filterIsInstance<android.widget.Button>()
                        .filter { it.isShown && it.text.contains('\n') }.toList()
                    val quellen = listOf(R.string.import_scan, R.string.import_file, R.string.import_photo, R.string.import_gallery)
                    sichtbar = knoepfe.size == 4 && quellen.all { res -> knoepfe.any { it.text.contains(activity.getString(res)) } }
                }
                sichtbar
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    private fun dialogKnopf(activity: android.app.Activity, text: Int): Boolean {
        var geklickt = false
        instrumentation.runOnMainSync {
            geklickt = fensterInhalte().filterIsInstance<android.widget.Button>()
                .firstOrNull { it.isShown && it.text.toString().equals(activity.getString(text), true) }
                ?.performClick() == true
        }
        return geklickt
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    private fun fensterInhalte(): Sequence<android.view.View> {
        fun inhalt(view: android.view.View): Sequence<android.view.View> = sequence {
            yield(view)
            if (view is android.view.ViewGroup)
                for (i in 0 until view.childCount) yieldAll(inhalt(view.getChildAt(i)))
        }
        return android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap(::inhalt)
    }

    private fun pruefgeraet() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("anmeldungPraxis") == "verify")
        assertTrue(context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        assertTrue(AppSperre.speichern(context, AppSperre.Methode.GERAET))
        assertTrue(AppSperre.speichern(context, AppSperre.Anmeldung()))
    }

    private fun pinEingeben() {
        // The resumed Settings activity can precede the PIN widget becoming ready.
        SystemClock.sleep(900)
        shell("input text 482619")
        shell("input keyevent KEYCODE_ENTER")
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
