package de.dokumentenpilot.app

import android.content.Context

internal object FamilienLizenzBuild {
    fun geraetetestErlaubt(context: Context): Boolean = context.packageName == "de.dokumentenpilot.app.demo"
}
