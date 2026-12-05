package de.dokumentenpilot.app

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.lang.ref.WeakReference

/** Only Google's official sample banner. Build opt-in and a fresh Free result are both required. */
internal class PlusTestWerbung(private val activity: Activity) {
    private var frei = false
    private var vordergrund = false
    private var gestartet = false
    private var startseite = WeakReference<ViewGroup>(null)
    private var banner: AdView? = null

    fun datenschutzVerfuegbar(): Boolean = activity.resources.getBoolean(R.bool.dp_testanzeigen) &&
        UserMessagingPlatform.getConsentInformation(activity).privacyOptionsRequirementStatus ==
        com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun datenschutzAnzeigen() {
        if (!datenschutzVerfuegbar()) return
        entfernen()
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { fehler ->
            if (fehler == null) pruefen()
        }
    }

    fun fensterFokusGeaendert() {
        if (activity.hasWindowFocus()) pruefen() else entfernen()
    }

    fun imVordergrund(aktiv: Boolean) {
        vordergrund = aktiv
        if (!aktiv) entfernen() else pruefen()
    }

    fun freigeben(frei: Boolean) {
        this.frei = frei
        if (!frei) entfernen() else pruefen()
    }

    fun aufStartseite(layout: ViewGroup) {
        if (startseite.get() === layout) return
        entfernen()
        startseite = WeakReference(layout)
        layout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { pruefen() }
            override fun onViewDetachedFromWindow(view: View) {
                if (startseite.get() === view) entfernen()
            }
        })
    }

    private fun erlaubt() = vordergrund && activity.hasWindowFocus() && frei && activity.resources.getBoolean(R.bool.dp_testanzeigen) &&
        startseite.get()?.isAttachedToWindow == true && !activity.isFinishing && !activity.isDestroyed &&
        PlusPruefdienst(activity).nachweis() == null

    private fun pruefen() {
        if (!erlaubt() || gestartet || banner != null) return
        gestartet = true
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { fehler ->
                if (fehler == null && consent.canRequestAds() && erlaubt()) {
                    MobileAds.initialize(activity) {
                        activity.runOnUiThread {
                            gestartet = false
                            if (erlaubt() && consent.canRequestAds() && banner == null) anzeigen()
                        }
                    }
                } else gestartet = false
            }
        }, { gestartet = false })
    }

    private fun anzeigen() {
        val layout = startseite.get() ?: return
        val werbung = AdView(activity).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = "ca-app-pub-3940256099942544/6300978111"
        }
        banner = werbung
        layout.addView(werbung, LinearLayout.LayoutParams(-1, -2))
        werbung.loadAd(AdRequest.Builder().build())
    }

    private fun entfernen() {
        banner?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        banner = null
    }
}
