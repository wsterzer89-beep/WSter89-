package de.dokumentenpilot.app

import android.app.Activity

@Suppress("UNUSED_PARAMETER")
internal class PlusKaufidentitaet(activity: Activity) {
    val verfuegbar = false
    fun konto(interaktiv: Boolean, danach: (PlusKaufbindung.Konto?) -> Unit) = danach(null)
    fun integritaet(hash: String, danach: (String?) -> Unit) = danach(null)
}
