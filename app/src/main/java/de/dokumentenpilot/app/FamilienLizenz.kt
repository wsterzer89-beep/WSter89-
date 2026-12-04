package de.dokumentenpilot.app

import android.content.Context

/** Single gate for the current family pilot. Production requires verified device-bound Play entitlements. */
internal object FamilienLizenz {
    const val PLUS_PRODUKT = "dokumentenpilot_plus"

    fun erlaubt(context: Context): Boolean = FamilienLizenzBuild.geraetetestErlaubt(context)
}
