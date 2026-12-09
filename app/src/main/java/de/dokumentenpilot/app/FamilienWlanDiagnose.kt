package de.dokumentenpilot.app

import android.content.Context
import android.content.pm.ApplicationInfo

internal object FamilienWlanDiagnose {
    @Volatile private var debug = false

    fun initialisieren(context: Context) {
        debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    private data class Ereignis(val code: String, val zeit: Long)
    private val verlauf = ArrayDeque<Ereignis>()
    private val letzteProCode = linkedMapOf<String, Ereignis>()

    @Synchronized
    fun ereignis(code: String) {
        if (!debug) return
        val eintrag = Ereignis(code, System.currentTimeMillis())
        letzteProCode[code] = eintrag
        if (verlauf.size == 24) verlauf.removeFirst()
        verlauf.addLast(eintrag)
        android.util.Log.i("DokumentenPilotFamilie", code)
    }

    @Synchronized
    fun bericht(context: Context): String {
        val (dienst, autorisiert, cpu) = FamilienHintergrundDienst.diagnoseStatus()
        val bereit = FamilienHintergrundDienst.erreichbar()
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val wlan = runCatching { FamilienTestWlan.erfassen(cm).gueltig() }.getOrDefault(false)
        val strom = context.getSystemService(android.os.PowerManager::class.java)
        val format = android.text.format.DateFormat.getTimeFormat(context)
        fun text(e: Ereignis?): String = e?.let { "${format.format(java.util.Date(it.zeit))}  ${it.code}" } ?: "—"
        fun status(aktiv: Boolean) = if (aktiv) "Ja" else "Nein"
        fun letzter(vararg codes: String) = text(codes.mapNotNull(letzteProCode::get).maxByOrNull { it.zeit })
        val fehler = letzteProCode.values.filter {
            it.code.contains("FEHLER") || it.code.contains("ABGELEHNT") ||
                it.code == "CLIENT_KEIN_ENDPUNKT" || it.code == "WLAN_NICHT_AUTORISIERT" ||
                it.code == "SITZUNG_ABGELEHNT_ODER_UNTERBROCHEN"
        }.maxByOrNull { it.zeit }
        return buildString {
            appendLine("Dieses Gerät · Zustände des entfernten Geräts sind nicht live abrufbar.")
            appendLine("Hintergrunddienst aktiv · ${status(dienst)}")
            appendLine("Hintergrundautorisierung gültig · ${status(autorisiert)}")
            appendLine("CPU-WakeLock aktiv · ${status(cpu)}")
            appendLine("WLAN verfügbar · ${status(wlan)}")
            appendLine("WLAN-Geräteerkennung angekündigt · ${status(bereit)}")
            appendLine("Server bereit · ${status(bereit)}")
            appendLine("Letzte eingehende Anfrage · ${letzter("TCP_ANNAHME")}")
            appendLine("Letzte erfolgreiche Authentifizierung · ${letzter("AUTH_OK", "CLIENT_AUTH_OK")}")
            appendLine("Letzter Verbindungsfehler · ${text(fehler)}")
            appendLine("Energiesparmodus · ${status(strom.isPowerSaveMode)}")
            appendLine("Doze · ${status(strom.isDeviceIdleMode)}")
            appendLine("Letzte Statusmeldung · ${text(verlauf.lastOrNull())}")
            appendLine()
            verlauf.reversed().groupBy { it.code }.values.forEach { gleiche ->
                appendLine(text(gleiche.first()) + if (gleiche.size > 1) " · ×${gleiche.size}" else "")
            }
        }.trimEnd()
    }
}
