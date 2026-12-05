package de.dokumentenpilot.app

import android.app.Activity
import android.view.ViewGroup

@Suppress("UNUSED_PARAMETER")
internal class PlusTestWerbung(activity: Activity) {
    fun datenschutzVerfuegbar() = false
    fun datenschutzAnzeigen() = Unit
    fun fensterFokusGeaendert() = Unit

    fun imVordergrund(@Suppress("UNUSED_PARAMETER") aktiv: Boolean) = Unit
    fun freigeben(frei: Boolean) = Unit
    fun aufStartseite(layout: ViewGroup) = Unit
}
