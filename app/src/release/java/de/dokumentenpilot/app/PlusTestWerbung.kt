package de.dokumentenpilot.app

import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.LoadAdError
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
    private var beschriftung: TextView? = null
    private var fehlgeschlagen = false
    private var gescrollt = false
    private var scroll = WeakReference<ScrollView>(null)
    private var gemeinsamerScroll = WeakReference<ScrollView>(null)

    fun datenschutzVerfuegbar(): Boolean = activity.resources.getBoolean(R.bool.dp_testanzeigen) &&
        UserMessagingPlatform.getConsentInformation(activity).privacyOptionsRequirementStatus ==
        com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun datenschutzAnzeigen() {
        if (!datenschutzVerfuegbar()) return
        entfernen()
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { fehler ->
            if (fehler == null) {
                fehlgeschlagen = false
                pruefen()
            }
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
        platzAktualisieren()
        if (!frei) entfernen() else pruefen()
    }

    fun aufStartseite(layout: ViewGroup, scroll: ScrollView, gemeinsam: ScrollView?) {
        if (!activity.resources.getBoolean(R.bool.dp_testanzeigen)) return
        if (startseite.get() === layout) return
        entfernen()
        startseite = WeakReference(layout)
        this.scroll = WeakReference(scroll)
        gemeinsamerScroll = WeakReference(gemeinsam)
        fehlgeschlagen = false
        gescrollt = false
        platzAktualisieren()
        listOfNotNull(scroll, gemeinsam).forEach { bereich ->
            bereich.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_MOVE) gescrollt = true
                false
            }
            bereich.setOnScrollChangeListener { _, _, _, _, _ ->
                if (startseite.get() === layout) pruefen()
            }
        }
        layout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { pruefen() }
            override fun onViewDetachedFromWindow(view: View) {
                if (startseite.get() === view) entfernen()
            }
        })
    }

    private fun platzAktualisieren() {
        val platz = startseite.get() ?: return
        platz.minimumHeight = if (frei && !fehlgeschlagen) {
            (56 * activity.resources.displayMetrics.density + 0.5f).toInt()
        } else 0
    }

    private fun erlaubt() = vordergrund && activity.hasWindowFocus() && frei &&
        activity.resources.getBoolean(R.bool.dp_testanzeigen) &&
        startseite.get()?.isAttachedToWindow == true && !activity.isFinishing && !activity.isDestroyed &&
        PlusPruefdienst(activity).nachweis() == null

    private fun platzSichtbar(): Boolean {
        val platz = startseite.get() ?: return false
        return gescrollt && ((scroll.get()?.scrollY ?: 0) > 0 || (gemeinsamerScroll.get()?.scrollY ?: 0) > 0) &&
            platz.width > 0 && platz.getGlobalVisibleRect(Rect())
    }

    private fun pruefen() {
        if (fehlgeschlagen || gestartet || banner != null || !platzSichtbar() || !erlaubt()) return
        gestartet = true
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (!erlaubt() || !platzSichtbar()) {
                gestartet = false
                return@requestConsentInfoUpdate
            }
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { fehler ->
                if (fehler == null && consent.canRequestAds() && erlaubt() && platzSichtbar()) {
                    MobileAds.initialize(activity) {
                        activity.runOnUiThread {
                            gestartet = false
                            if (erlaubt() && platzSichtbar() && consent.canRequestAds() && banner == null) anzeigen()
                        }
                    }
                } else {
                    gestartet = false
                    if (fehler != null || !consent.canRequestAds()) {
                        fehlgeschlagen = true
                        platzAktualisieren()
                    }
                }
            }
        }, {
            gestartet = false
            fehlgeschlagen = true
            platzAktualisieren()
        })
    }

    private fun anzeigen() {
        val layout = startseite.get() ?: return
        val werbung = AdView(activity).apply {
            val breite = (layout.width / activity.resources.displayMetrics.density).toInt()
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, breite))
            adUnitId = "ca-app-pub-3940256099942544/9214589741"
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    if (banner !== this@apply || beschriftung != null || !erlaubt()) return
                    beschriftung = TextView(activity).apply {
                        setText(R.string.plus_ad_test_label)
                        textSize = 11f
                        gravity = android.view.Gravity.CENTER
                    }.also { layout.addView(it, 0, LinearLayout.LayoutParams(-1, -2)) }
                }


                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (banner !== this@apply) return
                    fehlgeschlagen = true
                    entfernen()
                    platzAktualisieren()
                }
            }
        }
        banner = werbung
        layout.addView(werbung, LinearLayout.LayoutParams(-1, -2))
        werbung.loadAd(AdRequest.Builder().build())
    }

    private fun entfernen() {
        beschriftung?.let { (it.parent as? ViewGroup)?.removeView(it) }
        beschriftung = null
        banner?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        banner = null
    }
}
