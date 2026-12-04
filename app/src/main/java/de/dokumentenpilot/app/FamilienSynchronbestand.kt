package de.dokumentenpilot.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.google.gson.Gson
import java.security.MessageDigest

/** Read-only metadata lease from the most recent complete, authenticated catalogue. */
internal class FamilienSynchronbestand(context: Context) {
    private val app = context.applicationContext
    private val verschluesselt = ArchivEinstellungen(app, "familien_synchronbestand_v1")
    private val vertrauen = FamilienGeraeteVertrauen(app)
    private val gson = Gson()

    data class Stand(val version: Int, val peer: String, val boot: Int, val monoton: Long, val zeit: Long,
                     val dokumente: List<FamilienArchivAustausch.Eintrag>, val kategorien: List<String>)

    fun speichern(peer: String, dokumente: List<FamilienArchivAustausch.Eintrag>, kategorien: List<String>): Boolean =
        synchronized(lock) {
            if (!bestaetigt(peer)) return@synchronized false
            val boot = boot()
            if (boot < 0) return@synchronized false
            runCatching {
                verschluesselt.speichern(schluessel(peer), gson.toJson(Stand(1, peer, boot,
                    SystemClock.elapsedRealtime(), System.currentTimeMillis(), dokumente, kategorien)))
            }.getOrDefault(false)
        }

    fun lesen(peer: String): Stand? = synchronized(lock) {
        if (!bestaetigt(peer)) return@synchronized null
        runCatching {
            val stand = gson.fromJson(verschluesselt.lesen(schluessel(peer)) ?: return@synchronized null, Stand::class.java)
            stand.takeIf {
                it.version == 1 && it.peer == peer && gueltig(it.boot, boot(), it.monoton, SystemClock.elapsedRealtime())
            } ?: run {
                entfernen(peer)
                null
            }
        }.getOrNull()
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
