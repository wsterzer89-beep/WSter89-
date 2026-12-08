package de.dokumentenpilot.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat

internal class PlusAngebot(
    private val context: Context,
    private val textfarbe: Int,
    private val sekundaerfarbe: Int,
    private val kartenfarbe: Int,
    private val button: (String, () -> Unit) -> Button
) {
    private lateinit var kaufen: Button
    private lateinit var wiederherstellen: Button
    private var konfiguriert = false
    private var playPreis: String? = null
    private var zustand = PlusPlayPreis.Zustand.PRUEFT

    private val preis = text(21f, fett = true)
    private val status = text(14f).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    fun inhalt(schliessen: () -> Unit): ScrollView = ScrollView(context).apply {
        isFillViewport = true
        val seite = spalte()
        addView(seite)
        val titel = text(26f, fett = true, res = R.string.family_plus_title)
        ViewCompat.setAccessibilityHeading(titel, true)
        seite.addView(titel)
        seite.addView(karte().apply {
            addView(preis)
            addView(text(15f, res = R.string.plus_lifetime))
            addView(status)
            kaufen = button(context.getString(R.string.plus_buy)) {}.apply {
                textSize = 15f
                minimumHeight = dp(48)
                isEnabled = false
            }
            wiederherstellen = button(context.getString(R.string.plus_restore)) {}.apply {
                textSize = 15f
                minimumHeight = dp(48)
                isEnabled = false
            }
            addView(kaufen)
            addView(wiederherstellen)
        }, abstand())
        seite.addView(karte().apply {
            vorteil(android.R.drawable.ic_menu_search, R.string.plus_doc_title, R.string.plus_doc_body)
            vorteil(android.R.drawable.ic_menu_agenda, R.string.plus_files_title, R.string.plus_files_body)
            vorteil(android.R.drawable.ic_menu_sort_by_size, R.string.plus_checklist_title, R.string.plus_checklist_body)
            vorteil(android.R.drawable.ic_menu_share, R.string.plus_family_title, R.string.plus_family_body)
            vorteil(android.R.drawable.ic_menu_edit, R.string.plus_manage_title, R.string.plus_manage_body)
            vorteil(android.R.drawable.ic_menu_view, R.string.plus_no_ads_title, R.string.plus_no_ads_body)
        }, abstand())
        seite.addView(karte().apply {
            addView(text(16f, fett = true, res = R.string.plus_family_title))
            addView(text(14f, res = R.string.family_plus_rule))
        }, abstand())
        seite.addView(karte().apply {
            addView(text(16f, fett = true, res = R.string.plus_free_title))
            addView(text(14f, res = R.string.plus_free_body))
        }, abstand())
        seite.addView(button(context.getString(android.R.string.cancel), schliessen), abstand())
        preisAnzeigen(null)
    }

    fun demoAnzeigen() {
        status.setText(R.string.plus_demo_active)
    }

    fun kaufEinrichten(verfuegbar: Boolean, kauf: () -> Unit, restore: () -> Unit) {
        konfiguriert = verfuegbar
        kaufen.setOnClickListener { kauf() }
        wiederherstellen.setOnClickListener { restore() }
        statusAnzeigen(if (verfuegbar) PlusPlayPreis.Zustand.PRUEFT else PlusPlayPreis.Zustand.NICHT_VERFUEGBAR)
    }

    fun preisAnzeigen(wert: String?) {
        playPreis = wert?.takeIf { it.isNotBlank() }
        preis.textSize = if (playPreis == null) 15f else 21f
        preis.text = playPreis?.let { context.getString(R.string.family_plus_price, it) }
            ?: context.getString(
                R.string.family_plus_price_unknown,
                PlusPreisAnzeige.preis(null, context.resources.configuration.locales[0])
            )
        aktionenAktualisieren()
    }

    fun statusAnzeigen(wert: PlusPlayPreis.Zustand) {
        zustand = wert
        status.setText(when (wert) {
            PlusPlayPreis.Zustand.PRUEFT -> R.string.plus_checking
            PlusPlayPreis.Zustand.FREI -> R.string.plus_free
            PlusPlayPreis.Zustand.AKTIV -> R.string.plus_active
            PlusPlayPreis.Zustand.AUSSTEHEND -> R.string.plus_pending
            PlusPlayPreis.Zustand.ABGEBROCHEN -> R.string.plus_cancelled
            PlusPlayPreis.Zustand.WIDERRUFEN -> R.string.plus_revoked
            PlusPlayPreis.Zustand.NICHT_VERFUEGBAR -> R.string.family_plus_unavailable
        })
        aktionenAktualisieren()
    }

    private fun aktionenAktualisieren() {
        kaufen.isEnabled = PlusAngebotsAktionen.kaufen(konfiguriert, playPreis != null, zustand)
        wiederherstellen.isEnabled = PlusAngebotsAktionen.wiederherstellen(konfiguriert, zustand)
        kaufen.alpha = if (kaufen.isEnabled) 1f else 0.55f
        wiederherstellen.alpha = if (wiederherstellen.isEnabled) 1f else 0.55f
    }

    private fun LinearLayout.vorteil(icon: Int, titel: Int, beschreibung: Int) {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            addView(ImageView(context).apply {
                setImageResource(icon)
                setColorFilter(textfarbe)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
            addView(spalte().apply {
                addView(text(16f, fett = true, res = titel))
                addView(text(14f, res = beschreibung))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    private fun text(groesse: Float, fett: Boolean = false, res: Int? = null) = TextView(context).apply {
        textSize = groesse
        setTextColor(if (fett) textfarbe else sekundaerfarbe)
        if (fett) setTypeface(null, Typeface.BOLD)
        if (res != null) setText(res)
        setPadding(0, dp(2), 0, dp(4))
    }

    private fun karte() = spalte().apply {
        background = GradientDrawable().apply {
            setColor(kartenfarbe)
            cornerRadius = dp(16).toFloat()
        }
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    private fun spalte() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun abstand() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }

    private fun dp(wert: Int) = (wert * context.resources.displayMetrics.density + 0.5f).toInt()
}

internal object PlusAngebotsAktionen {
    fun kaufen(konfiguriert: Boolean, preisVorhanden: Boolean, zustand: PlusPlayPreis.Zustand) =
        konfiguriert && preisVorhanden && when (zustand) {
            PlusPlayPreis.Zustand.FREI, PlusPlayPreis.Zustand.ABGEBROCHEN, PlusPlayPreis.Zustand.WIDERRUFEN -> true
            else -> false
        }

    fun wiederherstellen(konfiguriert: Boolean, zustand: PlusPlayPreis.Zustand) =
        konfiguriert && zustand != PlusPlayPreis.Zustand.PRUEFT && zustand != PlusPlayPreis.Zustand.AKTIV
}
