package de.dokumentenpilot.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Archive policy for each verified peer and local owner. */
internal class FamilienArchivFreigaben(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("familien_archiv_regeln_v1", Context.MODE_PRIVATE)
    private val verschluesselt = ArchivEinstellungen(context, ArchivEinstellungen.FAMILIE)
    private val trust = FamilienGeraeteVertrauen(context)
    data class Regeln(
        val freigaben: List<FamilienBerechtigungen.Freigabe>, val privat: Set<String>,
        val privateMappen: Set<String>, val privateKategorien: Set<String>
    ) {
        // Keep the two-argument constructor for the upgrade fixture running on the older APK.
        constructor(freigaben: List<FamilienBerechtigungen.Freigabe>, privat: Set<String>) :
            this(freigaben, privat, emptySet(), emptySet())

        fun ausgeschlossen(doc: FamilienBerechtigungen.Dokument): Boolean =
            doc.id in privat || doc.kategorie in privateKategorien || doc.mappenIds.any { it in privateMappen }

        fun ausschluss(bereich: FamilienBerechtigungen.Bereich, id: String, entziehen: Boolean): Regeln {
            fun aktualisieren(ids: Set<String>) = if (entziehen) ids + id else ids - id
            return when (bereich) {
                FamilienBerechtigungen.Bereich.DOKUMENT -> copy(privat = aktualisieren(privat))
                FamilienBerechtigungen.Bereich.MAPPE -> copy(privateMappen = aktualisieren(privateMappen))
                FamilienBerechtigungen.Bereich.KATEGORIE -> copy(privateKategorien = aktualisieren(privateKategorien))
                FamilienBerechtigungen.Bereich.GESAMTES_ARCHIV -> if (entziehen) copy(freigaben = emptyList()) else this
            }
        }
    }

    fun speichern(owner: String, peer: String, regeln: Regeln,
                  katalog: List<FamilienBerechtigungen.Dokument>): Boolean = synchronized(lock) {
        val bisher = lesen(owner, peer) ?: return@synchronized false
        if (trust.status(peer) != FamilienGeraeteVertrauen.Status.BESTAETIGT ||
            owner == peer || owner.isBlank() || regeln.freigaben.size > 1000 ||
            regeln.freigaben.distinctBy { it.bereich to it.bereichId }.size != regeln.freigaben.size ||
            !regeln.freigaben.all { it in bisher.freigaben || FamilienArchivRegeln.validieren(owner, peer, it, katalog) } ||
            regeln.privateMappen.size > 1000 || regeln.privateKategorien.size > 1000 ||
            (regeln.privateMappen + regeln.privateKategorien).any { it.isBlank() || it.length > 200 || it.any(Char::isISOControl) } ||
            !(regeln.privat - bisher.privat).all { id -> katalog.any { it.id == id && it.eigentuemerId == owner } }) return@synchronized false
        schreiben(owner, peer, regeln)
    }

    fun dokumentEntfernen(owner: String, peer: String, id: String): Boolean = synchronized(lock) {
        val bisher = lesen(owner, peer) ?: return@synchronized false
        val neu = bisher.copy(privat = bisher.privat - id, freigaben = bisher.freigaben
            .filterNot { it.bereich == FamilienBerechtigungen.Bereich.DOKUMENT && it.bereichId == id }
            .map { it.copy(dokumentIdsBeiFreigabe = it.dokumentIdsBeiFreigabe - id) })
        neu == bisher || schreiben(owner, peer, neu)
    }

    fun mappeEntfernen(owner: String, peer: String, id: String): Boolean = synchronized(lock) {
        val bisher = lesen(owner, peer) ?: return@synchronized false
        val neu = bisher.copy(privateMappen = bisher.privateMappen - id, freigaben = bisher.freigaben
            .filterNot { it.bereich == FamilienBerechtigungen.Bereich.MAPPE && it.bereichId == id })
        neu == bisher || schreiben(owner, peer, neu)
    }

    private fun schreiben(owner: String, peer: String, regeln: Regeln): Boolean =
        runCatching {
            val array = JSONArray()
            regeln.freigaben.forEach { r ->
                array.put(JSONObject().put("scope", r.bereich.name).put("id", r.bereichId)
                    .put("actions", JSONArray(r.erlaubteAktionen.map { it.name }))
                    .put("snapshot", JSONArray(r.dokumentIdsBeiFreigabe.toList()))
                    .put("auto", r.neueDokumenteAutomatisch))
            }
            verschluesselt.speichern(peer, JSONObject().put("owner", owner).put("rules", array)
                .put("private", JSONArray(regeln.privat.toList()))
                .put("privateFolders", JSONArray(regeln.privateMappen.toList()))
                .put("privateCategories", JSONArray(regeln.privateKategorien.toList())).toString())
        }.getOrDefault(false)

    fun lesen(owner: String, peer: String): Regeln? = synchronized(lock) {
        if (trust.status(peer) != FamilienGeraeteVertrauen.Status.BESTAETIGT || owner == peer || owner.isBlank()) return@synchronized null
        runCatching {
            val json = JSONObject(verschluesselt.lesen(peer) ?: return@synchronized Regeln(emptyList(), emptySet()))
            if (json.getString("owner") != owner) return@synchronized null
            val array = json.getJSONArray("rules")
            require(array.length() <= 1000)
            val rules = (0 until array.length()).map { i ->
                val r = array.getJSONObject(i)
                val actions = strings(r.getJSONArray("actions")).map { FamilienBerechtigungen.Aktion.valueOf(it) }.toSet()
                require(actions.isNotEmpty() && FamilienArchivRegeln.aktionen.containsAll(actions))
                FamilienBerechtigungen.Freigabe(peer, FamilienBerechtigungen.Bereich.valueOf(r.getString("scope")),
                    r.getString("id"), actions, strings(r.getJSONArray("snapshot")), r.getBoolean("auto"),
                    archivEigentuemerId = owner)
            }
            Regeln(rules, strings(json.getJSONArray("private")),
                json.optJSONArray("privateFolders")?.let(::strings).orEmpty(),
                json.optJSONArray("privateCategories")?.let(::strings).orEmpty())
        }.getOrNull()
    }

    fun entfernen(peer: String): Boolean = synchronized(lock) {
        runCatching { prefs.edit().remove(peer).commit() }.getOrDefault(false)
    }

    private fun strings(a: JSONArray): Set<String> = (0 until a.length()).map { a.getString(it) }.toSet()
    companion object { private val lock = Any() }
}
