package de.dokumentenpilot.app

import android.content.Context
import android.content.pm.ApplicationInfo

internal object FamilienWlanDiagnose {
    @Volatile private var debug = false

    fun initialisieren(context: Context) {
        debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    fun ereignis(code: String) {
        if (debug) android.util.Log.i("DokumentenPilotFamilie", code)
    }
}
