package de.dokumentenpilot.app

import android.content.Context
import android.util.Base64

/** Encrypted preference values, bound to both preference file and entry name. */
internal class ArchivEinstellungen(private val context: Context, private val name: String) {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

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

    fun speichern(eintrag: String, wert: String?): Boolean = synchronized(lock) {
        if (wert == null) return@synchronized prefs.edit().remove(eintrag).commit()
        val key = ArchivSchluessel.holen(context, erzeugen = true)
        val klartext = wert.toByteArray(Charsets.UTF_8)
        val daten = try { ArchivKryptografie.verschluesseln(klartext, key, aad(eintrag)) } finally { klartext.fill(0) }
        prefs.edit().putString(eintrag, PREFIX + Base64.encodeToString(daten, Base64.NO_WRAP)).commit()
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

        fun migrieren(context: Context) {
            for (name in speicher) {
                val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                val ziel = ArchivEinstellungen(context, name)
                prefs.all.forEach { (id, wert) ->
                    if (wert is String && !wert.startsWith(PREFIX) && (name != NAMEN || id.startsWith("name:"))) {
                        ziel.lesen(id)
                    }
                }
            }
        }
    }
}
