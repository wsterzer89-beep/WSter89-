package de.dokumentenpilot.app

import android.app.Activity
import android.view.ViewGroup
import android.widget.ScrollView

@Suppress("UNUSED_PARAMETER")
internal class PlusTestWerbung(activity: Activity) {
    fun datenschutzVerfuegbar() = false
    fun datenschutzAnzeigen() = Unit
    fun fensterFokusGeaendert() = Unit

    fun imVordergrund(@Suppress("UNUSED_PARAMETER") aktiv: Boolean) = Unit
    fun freigeben(frei: Boolean) = Unit
    fun aufStartseite(layout: ViewGroup, scroll: ScrollView, gemeinsam: ScrollView?) = Unit
}
