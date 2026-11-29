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
    @Test fun geteilterTextWirdNachAnmeldungDirektVerschluesseltIndexiert() {
        pruefgeraet()
        val betreff = "Synthetischer Archivtest 116"
        val text = "Nur ein synthetischer Nachrichtentext fuer den lokalen Suchindex."
        val vorher = FamilienArchivDaten.indexLesen(context).map { it.first }.toSet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog appears before email test") { credentialSichtbar() }
            pinEingeben()
            warte("archive is unlocked before email share") { hatText(activity, R.string.home_archive_total, true) }
            fun teilenUndAblageAnfragen() {
                context.startActivity(Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, betreff)
                    .putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                warte("share confirmation dialog visible") { dialogKnopf(activity, R.string.external_import_save) }
            }
            teilenUndAblageAnfragen()
            warte("direct encrypted index committed") {
                val neu = FamilienArchivDaten.indexLesen(context).firstOrNull { it.first !in vorher && betreff in it.second }
                neu != null && runCatching {
                    val textdatei = OcrHintergrundDienst.ocrDatei(context, neu.first)
                    text in OcrHintergrundDienst.ocrLesen(context, neu.first) &&
                        text !in textdatei.readBytes().toString(Charsets.UTF_8)
                }.getOrDefault(false)
            }
            val ersteIds = FamilienArchivDaten.indexLesen(context).filter { betreff in it.second }.map { it.first }.toSet()
            assertTrue(ersteIds.size == 1)
            teilenUndAblageAnfragen()
            warte("reject exact duplicate") { dialogKnopf(activity, R.string.duplicate_no) }
            warte("duplicate rejection completed") { dialogKnopf(activity, android.R.string.ok) }
            assertTrue(FamilienArchivDaten.indexLesen(context).filter { betreff in it.second }.map { it.first }.toSet() == ersteIds)
            teilenUndAblageAnfragen()
            warte("allow exact duplicate") { dialogKnopf(activity, R.string.duplicate_yes) }
            warte("duplicate saved separately") {
                val ids = FamilienArchivDaten.indexLesen(context).filter { betreff in it.second }.map { it.first }.toSet()
                val neu = (ids - ersteIds).singleOrNull()
                neu != null && ids.containsAll(ersteIds) &&
                    context.getSharedPreferences("archiv_duplikate_dateien_v1", 0)
                        .getString(neu, null)?.startsWith("gcm:v1:") == true
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun zentralesImportmenueSpeichertTextUndNotizVerschluesselt() {
        pruefgeraet()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            warte("credential dialog for central import") { credentialSichtbar() }
            pinEingeben()
            warte("archive opened") { hatText(activity, R.string.home_archive_total, true) }
            warte("central import button") { dialogKnopf(activity, R.string.import_add) }
            warte("six import sources") {
                var sichtbar = false
                instrumentation.runOnMainSync {
                    val knoepfe = fensterInhalte().filterIsInstance<android.widget.Button>().filter { it.isShown }.toList()
                    val quellen = listOf(R.string.import_scan, R.string.import_file, R.string.import_photo,
                        R.string.import_gallery, R.string.import_email, R.string.import_text)
                    sichtbar = quellen.all { res -> knoepfe.any { it.text.contains(activity.getString(res)) } }
                    if (sichtbar) knoepfe.first { it.text.contains(activity.getString(R.string.import_text)) }.performClick()
                }
                sichtbar
            }
            val text = "Synthetischer Menüimport\nDer digitale Inhalt muss direkt durchsuchbar sein."
            val notiz = "Synthetische Notiz, verschlüsselt gespeichert."
            warte("enter synthetic text") { dialogEingabe(activity, R.string.import_text_hint, text, R.string.home_next) }
            warte("save synthetic note") { dialogEingabe(activity, R.string.import_notes, notiz, R.string.external_import_save) }
            warte("encrypted text and note committed") {
                val id = FamilienArchivDaten.indexLesen(context).firstOrNull { "Synthetischer Menüimport" in it.second }?.first
                id != null && runCatching {
                    val textdatei = OcrHintergrundDienst.ocrDatei(context, id)
                    val gespeichert = context.getSharedPreferences("import_notizen", 0).getString(id, null)
                    OcrHintergrundDienst.ocrLesen(context, id) == text &&
                        text !in textdatei.readBytes().toString(Charsets.UTF_8) &&
                        gespeichert?.startsWith("gcm:v1:") == true && notiz !in gespeichert &&
                        ArchivEinstellungen(context, "import_notizen").lesen(id) == notiz
                }.getOrDefault(false)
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
    private fun dialogEingabe(activity: android.app.Activity, hint: Int, text: String, knopf: Int): Boolean {
        var gespeichert = false
        instrumentation.runOnMainSync {
            val eingabe = fensterInhalte().filterIsInstance<android.widget.EditText>().firstOrNull {
                it.isShown && it.hint?.toString() == activity.getString(hint)
            }
            if (eingabe != null) {
                eingabe.setText(text)
                gespeichert = fensterInhalte().filterIsInstance<android.widget.Button>()
                    .firstOrNull { it.isShown && it.text.toString().equals(activity.getString(knopf), true) }
                    ?.performClick() == true
            }
        }
        return gespeichert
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
