package de.dokumentenpilot.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Read-only metadata from the most recent complete, authenticated catalogue. */
internal class FamilienSynchronbestand(
    context: Context, private val vertrauen: FamilienGeraeteVertrauen = FamilienGeraeteVertrauen(context)
) {
    private val app = context.applicationContext
    private val verschluesselt = ArchivEinstellungen(app, "familien_synchronbestand_v1")

    data class Dokument(val titel: String, val kategorie: String, val mappen: List<String>)
    data class Stand(val zeit: Long, val dokumente: List<Dokument>)

    fun speichern(peer: String, dokumente: List<FamilienArchivAustausch.Eintrag>,
                  sitzungAktiv: () -> Boolean = { true }): Boolean = synchronized(lock) {
        if (!sitzungAktiv() || !autorisiert(peer) || !vollstaendig(dokumente)) return@synchronized false
        runCatching {
            val liste = JSONArray()
            dokumente.forEach { doc ->
                liste.put(JSONObject().put("titel", doc.titel)
                    .put("kategorie", if (doc.kategorieSichtbar) doc.quellKategorie else "")
                    .put("mappen", JSONArray(doc.mappen)))
            }
            val json = JSONObject().put("v", 2).put("peer", peer)
                .put("owner", FamilienGeraeteIdentitaet.laden().fingerprint)
                .put("zeit", System.currentTimeMillis()).put("dokumente", liste)
            val text = json.toString()
            if (!sitzungAktiv() || !autorisiert(peer)) return@synchronized false
            val gespeichert = verschluesselt.speichern(schluessel(peer), text)
            if (gespeichert && !autorisiert(peer)) {
                entfernen(peer)
                return@synchronized false
            }
            gespeichert
        }.getOrDefault(false)
    }

    fun lesen(peer: String): Stand? = synchronized(lock) {
        if (!autorisiert(peer)) return@synchronized null
        runCatching {
            val json = JSONObject(verschluesselt.lesen(schluessel(peer)) ?: return@synchronized null)
            if (!passt(json.getInt("v"), json.getString("peer"), peer,
                    json.optString("owner"), FamilienGeraeteIdentitaet.laden().fingerprint)) {
                entfernen(peer)
                return@synchronized null
            }
            val liste = json.getJSONArray("dokumente")
            require(liste.length() <= FamilienArchivAustausch.MAX_EINTRAEGE)
            val stand = Stand(json.getLong("zeit"), List(liste.length()) { index ->
                val doc = liste.getJSONObject(index)
                val mappen = doc.getJSONArray("mappen")
                require(mappen.length() <= FamilienArchivAustausch.MAX_KATEGORIEN)
                Dokument(doc.getString("titel"), doc.getString("kategorie"),
                    List(mappen.length()) { mappen.getString(it) })
            })
            stand.takeIf { autorisiert(peer) }
        }.getOrNull()
    }

    fun autorisiert(peer: String): Boolean =
        vertrauen.status(peer) == FamilienGeraeteVertrauen.Status.BESTAETIGT &&
            runCatching { FamilienLizenz.erlaubt(app) }.getOrDefault(false)

    fun entfernen(peer: String) = synchronized(lock) {
        runCatching { verschluesselt.speichern(schluessel(peer), null) }.getOrDefault(false)
    }

    companion object {
        private val lock = Any()

        internal fun vollstaendig(dokumente: List<FamilienArchivAustausch.Eintrag>): Boolean =
            dokumente.size <= FamilienArchivAustausch.MAX_EINTRAEGE &&
                dokumente.map { it.id }.distinct().size == dokumente.size &&
                dokumente.all { doc ->
                    FamilienArchivAustausch.gueltig(doc.id) &&
                        doc.titel.length <= FamilienArchivAustausch.MAX_TITEL &&
                        doc.mappen.size <= FamilienArchivAustausch.MAX_KATEGORIEN
                }

        internal fun passt(version: Int, gespeichertPeer: String, peer: String,
                           gespeichertOwner: String, owner: String): Boolean =
            version == 2 && gespeichertPeer == peer && gespeichertOwner.isNotBlank() && gespeichertOwner == owner

        private fun schluessel(peer: String) = MessageDigest.getInstance("SHA-256")
            .digest("FamilienSynchronbestand:$peer".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
