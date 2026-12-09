package de.dokumentenpilot.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Read-only metadata lease from the most recent complete, authenticated catalogue. */
internal class FamilienSynchronbestand(
    context: Context, private val vertrauen: FamilienGeraeteVertrauen = FamilienGeraeteVertrauen(context)
) {
    private val app = context.applicationContext
    private val verschluesselt = ArchivEinstellungen(app, "familien_synchronbestand_v1")

    data class Stand(val version: Int, val peer: String, val boot: Int, val monoton: Long, val zeit: Long,
                     val dokumente: List<FamilienArchivAustausch.Eintrag>, val kategorien: List<String>)

    fun speichern(peer: String, dokumente: List<FamilienArchivAustausch.Eintrag>, kategorien: List<String>): Boolean =
        synchronized(lock) {
            if (!bestaetigt(peer)) return@synchronized false
            val boot = boot()
            if (boot < 0) return@synchronized false
            runCatching {
                verschluesselt.speichern(schluessel(peer), kodieren(Stand(1, peer, boot,
                    SystemClock.elapsedRealtime(), System.currentTimeMillis(), dokumente, kategorien)))
            }.getOrDefault(false)
        }

    fun lesen(peer: String): Stand? = synchronized(lock) {
        if (!bestaetigt(peer)) return@synchronized null
        runCatching {
            val stand = dekodieren(verschluesselt.lesen(schluessel(peer)) ?: return@synchronized null)
            stand.takeIf {
                it.version == 1 && it.peer == peer && gueltig(it.boot, boot(), it.monoton, SystemClock.elapsedRealtime())
            } ?: run {
                entfernen(peer)
                null
            }
        }.getOrNull()
    }

    private fun kodieren(stand: Stand): String {
        val liste = JSONArray()
        stand.dokumente.forEach { doc ->
            liste.put(JSONObject().put("id", doc.id).put("titel", doc.titel)
                .put("suche", doc.suchbar).put("assistent", doc.assistent).put("umbenennen", doc.umbenennbar)
                .put("ziele", JSONArray(doc.zielKategorien)).put("kategorie", doc.quellKategorie)
                .put("loeschen", doc.loeschbar).put("mappen", JSONArray(doc.mappen))
                .put("sichtbar", doc.kategorieSichtbar).put("kopien", JSONArray(doc.kopien.map { it.name })))
        }
        return JSONObject().put("v", stand.version).put("peer", stand.peer).put("boot", stand.boot)
            .put("monoton", stand.monoton).put("zeit", stand.zeit)
            .put("dokumente", liste).put("kategorien", JSONArray(stand.kategorien)).toString()
    }

    private fun dekodieren(text: String): Stand {
        val json = JSONObject(text)
        val liste = json.getJSONArray("dokumente")
        fun strings(array: JSONArray) = List(array.length()) { array.getString(it) }
        val dokumente = List(liste.length()) {
            val doc = liste.getJSONObject(it)
            FamilienArchivAustausch.Eintrag(doc.getString("id"), doc.getString("titel"),
                doc.getBoolean("suche"), doc.getBoolean("assistent"), doc.getBoolean("umbenennen"),
                strings(doc.getJSONArray("ziele")), doc.getString("kategorie"), doc.getBoolean("loeschen"),
                strings(doc.getJSONArray("mappen")), doc.getBoolean("sichtbar"),
                strings(doc.getJSONArray("kopien")).map(FamilienArchivAustausch.Kopie::valueOf).toSet())
        }
        return Stand(json.getInt("v"), json.getString("peer"), json.getInt("boot"), json.getLong("monoton"),
            json.getLong("zeit"), dokumente, strings(json.getJSONArray("kategorien")))
    }

    fun entfernen(peer: String) = synchronized(lock) {
        runCatching { verschluesselt.speichern(schluessel(peer), null) }.getOrDefault(false)
    }

    private fun bestaetigt(peer: String) = vertrauen.status(peer) == FamilienGeraeteVertrauen.Status.BESTAETIGT
    private fun boot() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)

    companion object {
        const val ANZEIGEDAUER = 60 * 60_000L
        private val lock = Any()
        internal fun gueltig(boot: Int, aktuell: Int, gespeichert: Long, jetzt: Long): Boolean =
            boot >= 0 && boot == aktuell && gespeichert >= 0 && jetzt >= gespeichert && jetzt - gespeichert < ANZEIGEDAUER

        private fun schluessel(peer: String) = MessageDigest.getInstance("SHA-256")
            .digest("FamilienSynchronbestand:$peer".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
