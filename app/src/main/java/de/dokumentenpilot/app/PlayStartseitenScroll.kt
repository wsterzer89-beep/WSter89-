package de.dokumentenpilot.app

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Gives the categories the remaining viewport. If the measured header leaves too
 * little room, the outer scroll takes over without detaching the ad or search field.
 */
internal class PlayStartseitenScroll(
    context: Context,
    private val kopf: View,
    private val kategorien: ScrollView,
    private val mindesthoeheKategorien: Int
) : ScrollView(context) {
    private var gemeinsam = true

    init {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(kopf)
            addView(kategorien)
        })
    }

    override fun onMeasure(breite: Int, hoehe: Int) {
        kopf.measure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(breite), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val platz = MeasureSpec.getSize(hoehe) - kopf.measuredHeight
        gemeinsam = platz < mindesthoeheKategorien
        kategorien.layoutParams.height = if (gemeinsam) WRAP_CONTENT else platz
        super.onMeasure(breite, hoehe)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        gemeinsam && super.onInterceptTouchEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean =
        gemeinsam && super.onTouchEvent(event)
}
