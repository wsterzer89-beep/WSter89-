package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Owns assistant windows for the current unlocked session. */
internal class AssistentFenster(private val zugriff: () -> Boolean) {
    private val dialoge = mutableSetOf<AlertDialog>()

    fun erlaubt(): Boolean = zugriff()

    fun zeigen(dialog: AlertDialog): AlertDialog {
        if (!erlaubt()) return dialog
        dialoge.removeAll { !it.isShowing }
        if (!DemoProfil.aktiv) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialoge.add(dialog)
        return dialog
    }

    fun schliessen() {
        val offen = dialoge.toList()
        dialoge.clear()
        offen.forEach { it.dismiss() }
    }
}

internal class AssistentArbeitsanzeige(private val activity: Activity) {
    private val dunkel = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val schrift = if (dunkel) 0xFFE5F4FF.toInt() else 0xFF0B2645.toInt()
    private val akzent = if (dunkel) 0xFF6DE7D6.toInt() else 0xFF097B70.toInt()
    private fun dp(wert: Int) = (wert * activity.resources.displayMetrics.density).toInt()

    val layout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(12), dp(20), dp(12))
        setBackgroundColor(if (dunkel) 0xFF102C49.toInt() else 0xFFF0F7FA.toInt())
    }
    private val status = TextView(activity).apply {
        textSize = 16f
        setTextColor(schrift)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        this@AssistentArbeitsanzeige.layout.addView(this)
    }
    private val balken = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(akzent)
        indeterminateTintList = ColorStateList.valueOf(akzent)
        this@AssistentArbeitsanzeige.layout.addView(this, LinearLayout.LayoutParams(-1, dp(16)))
    }
    private val zaehler = zusatz()
    private val vorschau = zusatz()
    private val hinweis = zusatz()
    private fun zusatz() = TextView(activity).apply {
        textSize = 14f
        setTextColor(schrift)
        visibility = View.GONE
        this@AssistentArbeitsanzeige.layout.addView(this)
    }

    fun phase(label: Int, geprueft: Int? = null, gesamt: Int? = null) {
        val meldung = activity.getString(label)
        if (status.text != meldung) status.text = meldung
        balken.visibility = View.VISIBLE
        val messbar = geprueft != null && gesamt != null && gesamt > 0
        balken.isIndeterminate = !messbar
        if (messbar) {
            balken.max = checkNotNull(gesamt)
            balken.setProgress(checkNotNull(geprueft).coerceIn(0, gesamt), true)
            zaehler.text = activity.getString(R.string.assistant_documents_checked, geprueft, gesamt)
            zaehler.visibility = View.VISIBLE
        } else zaehler.visibility = View.GONE
    }

    fun zwischenstand(namen: List<String>) {
        vorschau.text = if (namen.isEmpty()) "" else
            activity.getString(R.string.assistant_provisional, namen.take(3).joinToString("\n"))
        vorschau.visibility = if (namen.isEmpty()) View.GONE else View.VISIBLE
    }

    fun fehlendeTexte(anzahl: Int) {
        hinweis.text = if (anzahl > 0) activity.getString(R.string.assistant_incomplete_index, anzahl) else ""
        hinweis.visibility = if (anzahl > 0) View.VISIBLE else View.GONE
    }

    fun fertig(label: Int) {
        status.setText(label)
        balken.visibility = View.GONE
        zaehler.visibility = View.GONE
        zwischenstand(emptyList())
    }
}

/** Worker-side progress contains actual unique documents examined, never simulated percentages. */
internal class AssistentFortschritt(
    private val gesamt: Int,
    private val senden: (Int, Int, Int, List<String>) -> Unit,
    private val zeit: () -> Long = SystemClock::elapsedRealtime
) {
    private val geprueft = mutableSetOf<String>()
    private val vorschau = linkedSetOf<String>()
    private var zuletzt = -100L
    private var phase = R.string.assistant_scan

    fun phase(label: Int) {
        abbruchPruefen()
        phase = label
        val messbar = label == R.string.assistant_scan || label == R.string.assistant_existing
        senden(label, if (messbar) geprueft.size else -1, if (messbar) gesamt else -1, vorschau.toList())
    }

    fun dokument(doc: Pair<String, String>) {
        abbruchPruefen()
        if (geprueft.add(doc.first)) sendenFallsFaellig()
    }

    fun kandidat(doc: Pair<String, String>) {
        abbruchPruefen()
        if (vorschau.size < 3 && vorschau.add(doc.second)) sendenFallsFaellig()
    }

    private fun sendenFallsFaellig() {
        val jetzt = zeit()
        if (jetzt - zuletzt < 90 && geprueft.size != gesamt) return
        zuletzt = jetzt
        val messbar = phase == R.string.assistant_scan || phase == R.string.assistant_existing
        senden(phase, if (messbar) geprueft.size else -1, if (messbar) gesamt else -1, vorschau.toList())
    }

    companion object {
        fun abbruchPruefen() {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
        }
    }
}
