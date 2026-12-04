package de.dokumentenpilot.app

import android.content.Context
import android.content.pm.ApplicationInfo

internal object FamilienLizenzBuild {
    fun geraetetestErlaubt(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}
