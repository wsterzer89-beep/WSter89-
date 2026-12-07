package de.dokumentenpilot.app

import android.content.Context
import android.util.Base64

/** Encrypted preference values, bound to both preference file and entry name. */
internal class ArchivEinstellungen(private val context: Context, private val name: String) {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun schreibstand(): Map<String, *> = prefs.all

    fun vorhanden(eintrag: String): Boolean = prefs.contains(eintrag)

    fun lesen(eintrag: String): String? = synchronized(lock) {
        val wert = prefs.getString(eintrag, null) ?: return@synchronized null
        if (wert.startsWith(PREFIX)) {
            val daten = Base64.decode(wert.removePrefix(PREFIX), Base64.NO_WRAP)
            val klartext = ArchivKryptografie.entschluesseln(daten, ArchivSchluessel.holen(context), aad(eintrag))
            try { klartext.toString(Charsets.UTF_8) } finally { klartext.fill(0) }
        } else {
            check(speichern(eintrag, wert))
            wert
        }
    }

    fun alleLesen(): Map<String, String> {
        val daten = prefs.all
        if (daten.isEmpty()) return emptyMap()
        val key = ArchivSchluessel.holen(context)
        return daten.mapNotNull { (id, wert) ->
            if (wert !is String) return@mapNotNull null
            if (!wert.startsWith(PREFIX)) return@mapNotNull id to lesen(id)!!
            val bytes = ArchivKryptografie.entschluesseln(
                Base64.decode(wert.removePrefix(PREFIX), Base64.NO_WRAP), key, aad(id))
            try { id to bytes.toString(Charsets.UTF_8) } finally { bytes.fill(0) }
        }.toMap()
    }

    fun speichern(eintrag: String, wert: String?): Boolean = synchronized(lock) {
        if (wert == null) return@synchronized prefs.edit().remove(eintrag).commit()
        val key = ArchivSchluessel.holen(context, erzeugen = true)
        prefs.edit().putString(eintrag, verschluesseln(eintrag, wert, key)).commit()
    }

    fun mehrereSpeichern(werte: Map<String, String?>): Boolean = synchronized(lock) {
        if (werte.isEmpty()) return@synchronized true
        val editor = prefs.edit()
        val key = ArchivSchluessel.holen(context, erzeugen = true)
        for ((eintrag, wert) in werte) {
            if (wert == null) editor.remove(eintrag)
            else editor.putString(eintrag, verschluesseln(eintrag, wert, key))
        }
        editor.commit()
    }

    private fun verschluesseln(eintrag: String, wert: String, key: javax.crypto.SecretKey): String {
        val klartext = wert.toByteArray(Charsets.UTF_8)
        val daten = try { ArchivKryptografie.verschluesseln(klartext, key, aad(eintrag)) } finally { klartext.fill(0) }
        return PREFIX + Base64.encodeToString(daten, Base64.NO_WRAP)
    }

    private fun aad(eintrag: String) = "de.dokumentenpilot.pref.v1:$name:$eintrag".toByteArray(Charsets.UTF_8)

    companion object {
        private val lock = Any()
        private const val PREFIX = "gcm:v1:"
        const val KATEGORIEN = "dokument_kategorien"
        const val EIGENE = "eigene_kategorien"
        const val FAMILIE = "familien_archiv_regeln_v1"
        const val NAMEN = "familien_geraete_vertrauen_v1"
        val speicher = listOf(KATEGORIEN, EIGENE, FAMILIE, NAMEN)

        fun verschluesselteWerteVorhanden(context: Context): Boolean = speicher.any { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.values.any { wert ->
                wert is String && wert.startsWith(PREFIX)
            }
        }

        fun migrieren(context: Context) = synchronized(lock) {
            for (name in speicher) {
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                val ziel = ArchivEinstellungen(context, name)
                val alt = prefs.all.filter { (id, wert) ->
                    wert is String && !wert.startsWith(PREFIX) && (name != NAMEN || id.startsWith("name:"))
                }
                if (alt.isEmpty()) continue
                val key = ArchivSchluessel.holen(context, erzeugen = true)
                val editor = prefs.edit()
                for ((id, wert) in alt) editor.putString(id, ziel.verschluesseln(id, wert as String, key))
                check(editor.commit())
            }
        }
    }
}
