package de.dokumentenpilot.app

import android.content.Context

/** Only document IDs and scheduling flags are persisted here. OCR text stays in the encrypted index. */
internal class OcrWarteschlange(context: Context) {
    enum class Modus { AUTOMATISCH, MANUELL, AUS }
    data class Auftrag(val id: String, val mappe: String?, val manuell: Boolean)

    private val prefs = context.getSharedPreferences("ocr_warteschlange", Context.MODE_PRIVATE)
    var modus: Modus
        get() = Modus.entries.firstOrNull { it.name == prefs.getString("modus", null) } ?: Modus.AUTOMATISCH
        set(wert) { prefs.edit().putString("modus", wert.name).apply() }
    var pausiert: Boolean
        get() = prefs.getBoolean("pausiert", false)
        set(wert) { prefs.edit().putBoolean("pausiert", wert).apply() }
    var nurLaden: Boolean
        get() = prefs.getBoolean("nur_laden", false)
        set(wert) { prefs.edit().putBoolean("nur_laden", wert).apply() }

    fun enthaelt(id: String): Boolean = prefs.contains("auftrag:$id")

    fun manuellVorgemerkt(id: String): Boolean = prefs.getString("auftrag:$id", null)?.startsWith("1|") == true

    fun auftraege(): List<Auftrag> = prefs.all.entries.mapNotNull { (key, value) ->
        if (!key.startsWith("auftrag:") || value !is String) return@mapNotNull null
        val teile = value.split('|', limit = 2)
        Auftrag(key.removePrefix("auftrag:"), teile.getOrNull(1)?.ifBlank { null }, teile.first() == "1")
    }.sortedWith(compareByDescending<Auftrag> { it.manuell }.thenBy { it.id })

    fun einreihen(auftraege: List<Auftrag>) {
        val vorhanden = auftraege().associateBy { it.id }
        val editor = prefs.edit()
        for (neu in auftraege) {
            if (!FamilienArchivAustausch.gueltig(neu.id)) continue
            val alt = vorhanden[neu.id]
            if (!neu.manuell && (alt != null || fehlgeschlagen(neu.id) || keinText(neu.id))) continue
            editor.putString("auftrag:${neu.id}", "${if (neu.manuell) 1 else 0}|${neu.mappe ?: alt?.mappe.orEmpty()}")
            editor.remove("fehler:${neu.id}").remove("kein_text:${neu.id}")
        }
        editor.apply()
    }

    fun familienImportEinreihen(id: String) {
        require(FamilienArchivAustausch.gueltig(id))
        val key = "auftrag:$id"
        if (!prefs.contains(key) && !fehlgeschlagen(id) && !keinText(id))
            check(prefs.edit().putString(key, "0|").commit())
    }

    fun abschliessen(id: String, fehler: Boolean = false, unvollstaendig: Boolean = false, keinText: Boolean = false) {
        prefs.edit().remove("auftrag:$id").apply {
            if (keinText) putBoolean("kein_text:$id", true) else remove("kein_text:$id")
            if (fehler) putBoolean("fehler:$id", true) else remove("fehler:$id")
            if (unvollstaendig) putBoolean("teilweise:$id", true) else remove("teilweise:$id")
        }.apply()
    }

    fun verwerfen() {
        val editor = prefs.edit()
        auftraege().forEach { editor.remove("auftrag:${it.id}") }
        editor.apply()
    }

    fun unvollstaendig(id: String): Boolean = prefs.getBoolean("teilweise:$id", false)

    fun keinText(id: String): Boolean = prefs.getBoolean("kein_text:$id", false)

    fun fehlgeschlagen(id: String): Boolean = prefs.getBoolean("fehler:$id", false)

    fun indexStand(): Map<String, *> = prefs.all.filterKeys {
        it.startsWith("auftrag:") || it.startsWith("teilweise:")
    }

    fun naechster(ladegeraet: Boolean): Auftrag? {
        if (pausiert || modus == Modus.AUS) return null
        return auftraege().firstOrNull { it.manuell ||
            (modus == Modus.AUTOMATISCH && (!nurLaden || ladegeraet)) }
    }
}
