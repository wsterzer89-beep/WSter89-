package de.dokumentenpilot.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class UnterlagenMappe(
    val id: String,
    val name: String,
    val dokumentIds: MutableList<String>,
    val angeforderteUnterlagen: MutableList<String> = mutableListOf(),
    val anforderungen: MutableList<UnterlagenAnforderung> = mutableListOf(),
    val manuelleNachweise: MutableMap<String, MutableList<String>> = mutableMapOf(),
    val ausgeschlosseneNachweise: MutableMap<String, MutableList<String>> = mutableMapOf(),
    val entferntePunkte: MutableSet<String> = mutableSetOf(),
    val anforderungsmappe: Boolean = false,
    val offeneNachweise: MutableMap<String, MutableList<String>> = mutableMapOf(),
    val anforderungsQuelle: String? = null,
    val archivTexteOffen: Boolean = false
) {
    fun dokumenteImBestand(bestand: List<Pair<String, String>>) =
        dokumentIds.toHashSet().let { ids -> bestand.filter { it.first in ids }.distinctBy { it.first } }

    fun dokumentEntfernen(id: String): Boolean {
        var geaendert = dokumentIds.removeAll { it == id }
        for (nachweise in listOf(manuelleNachweise, ausgeschlosseneNachweise, offeneNachweise)) {
            nachweise.values.forEach { if (it.removeAll { nachweis -> nachweis == id }) geaendert = true }
        }
        return geaendert
    }

    fun checklistenpunkte(): List<UnterlagenAnforderung> {
        val punkte = anforderungen + angeforderteUnterlagen.map { UnterlagenAnforderung(it, null, false) }
        return punkte.distinctBy { it.schluessel }.filter { it.schluessel !in entferntePunkte }
            .map { if (!anforderungsmappe && it.dokumentenart == "Gehaltsabrechnungen" && it.anzahl == null)
                it.copy(anzahl = 3, neuesteZuerst = true) else it }
    }

    fun punktSpeichern(punkt: UnterlagenAnforderung, position: Int) {
        val liste = checklistenpunkte().filterNot { it.schluessel == punkt.schluessel }.toMutableList()
        liste.add(position.coerceIn(0, liste.size), punkt)
        anforderungen.clear()
        anforderungen.addAll(liste)
    }

    fun punktEntfernen(punkt: UnterlagenAnforderung) {
        anforderungen.removeAll { it.schluessel == punkt.schluessel }
        if (punkt.id == null) angeforderteUnterlagen.removeAll { it == punkt.dokumentenart }
        entferntePunkte.add(punkt.schluessel)
        manuelleNachweise.remove(punkt.schluessel)
        ausgeschlosseneNachweise.remove(punkt.schluessel)
        offeneNachweise.remove(punkt.schluessel)
    }

    fun nachweisHinzufuegen(punkt: String, id: String, ersetzen: String? = null): Boolean {
        if (checklistenpunkte().none { it.schluessel == punkt } || id == ersetzen) return false
        if (ersetzen != null) {
            if (ersetzen !in manuelleNachweise[punkt].orEmpty()) return false
            nachweisEntfernen(punkt, ersetzen)
        }
        if (id !in dokumentIds) dokumentIds.add(id)
        nachweiseZuordnen(punkt, manuelleNachweise[punkt].orEmpty() + id)
        return true
    }

    fun nachweisEntfernen(art: String, id: String) {
        manuelleNachweise[art]?.removeAll { it == id }
        offeneNachweise[art]?.removeAll { it == id }
        val liste = ausgeschlosseneNachweise.getOrPut(art) { mutableListOf() }
        if (id !in liste) liste.add(id)
    }
    fun nachweiseZuordnen(art: String, ids: List<String>) {
        manuelleNachweise[art] = ids.distinct().toMutableList()
        ausgeschlosseneNachweise[art]?.removeAll { it in ids }
        offeneNachweise[art]?.removeAll { it in ids }
    }
    fun nachweisErlaubt(art: String, id: String) = id !in ausgeschlosseneNachweise[art].orEmpty()
}

class UnterlagenMappen(private val context: Context) {
    private companion object {
        val schreibSperre = Any()
    }

    fun aendern(id: String, aktion: (UnterlagenMappe) -> Unit): UnterlagenMappe? = synchronized(schreibSperre) {
        val mappen = laden()
        val mappe = mappen.find { it.id == id } ?: return@synchronized null
        aktion(mappe)
        speichern(mappen)
        mappe
    }

    internal fun ergebnisSpeichern(erwartet: UnterlagenMappe, ergebnis: UnterlagenMappe, pruefen: () -> Boolean): Boolean =
        synchronized(schreibSperre) {
            val mappen = laden()
            val index = mappen.indexOfFirst { it.id == erwartet.id }
            if (index < 0 || mappen[index] != erwartet || !pruefen()) return@synchronized false
            if (ergebnis != erwartet) {
                mappen[index] = ergebnis
                speichern(mappen)
            }
            true
        }

    fun importZuordnen(id: String, aktion: (UnterlagenMappe) -> Unit, nachSpeichern: () -> Unit): Boolean =
        synchronized(schreibSperre) {
            if (aendern(id, aktion) == null) return@synchronized false
            nachSpeichern()
            true
        }

    fun dokumentEntfernen(id: String) = synchronized(schreibSperre) {
        val mappen = laden()
        if (mappen.map { it.dokumentEntfernen(id) }.any { it }) speichern(mappen)
    }

    fun mappeEntfernen(id: String, vorher: (UnterlagenMappe, List<UnterlagenMappe>) -> Boolean) = synchronized(schreibSperre) {
        val mappen = laden()
        val mappe = mappen.single { it.id == id }
        if (!vorher(mappe, mappen)) return@synchronized
        mappen.remove(mappe)
        speichern(mappen)
    }

    fun laden(): MutableList<UnterlagenMappe> {
        val text = ArchivMetadaten.lesen(context, ArchivMetadaten.MAPPEN) { lesen(it) } ?: return mutableListOf()
        return lesen(text)
    }

    internal fun lesen(text: String): MutableList<UnterlagenMappe> {
        val ergebnis = mutableListOf<UnterlagenMappe>()
        val array = JSONArray(text)
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)

            val ids = mutableListOf<String>()
            val dokumente = obj.getJSONArray("dokumentIds")
            for (j in 0 until dokumente.length()) {
                ids.add(dokumente.getString(j))
            }

            val unterlagen = mutableListOf<String>()
            val liste = obj.optJSONArray("angeforderteUnterlagen")
            if (liste != null) {
                for (k in 0 until liste.length()) {
                    unterlagen.add(liste.getString(k))
                }
            }

            val anforderungen = mutableListOf<UnterlagenAnforderung>()
            val gespeicherte = obj.optJSONArray("anforderungen")

            if (gespeicherte != null) {
                for (k in 0 until gespeicherte.length()) {
                    val eintrag = gespeicherte.optJSONObject(k)
                        ?: continue

                    val art = eintrag.optString("dokumentenart")
                    if (art.isBlank()) continue

                    anforderungen.add(
                        UnterlagenAnforderung(
                            dokumentenart = art,
                            anzahl = if (eintrag.isNull("anzahl")) {
                                null
                            } else {
                                eintrag.optInt("anzahl").takeIf { it > 0 }
                            },
                            neuesteZuerst =
                                eintrag.optBoolean("neuesteZuerst", false),
                            jahr = if (eintrag.isNull("jahr")) {
                                null
                            } else {
                                eintrag.optInt("jahr").takeIf {
                                    it in 2000..2099
                                }
                            },
                            monatVon = eintrag.optInt("monatVon").takeIf { it / 100 in 2000..2099 && it % 100 in 1..12 },
                            monatBis = eintrag.optInt("monatBis").takeIf { it / 100 in 2000..2099 && it % 100 in 1..12 },
                            namensFilter = eintrag.optString("namensFilter").takeUnless { eintrag.isNull("namensFilter") || it.isBlank() },
                            id = eintrag.optString("id").takeIf { !eintrag.isNull("id") && it.isNotBlank() },
                            titel = eintrag.optString("titel").takeIf { !eintrag.isNull("titel") && it.isNotBlank() },
                            beschreibung = eintrag.optString("beschreibung").takeIf { !eintrag.isNull("beschreibung") && it.isNotBlank() },
                            mehrerePersonen = eintrag.optBoolean("mehrerePersonen"),
                            pflicht = eintrag.optBoolean("pflicht", true),
                            relativeMonate = eintrag.optInt("relativeMonate").takeIf { it in 1..24 },
                            ersatzBezugsdatum = eintrag.optBoolean("ersatzBezugsdatum")
                        )
                    )
                }
            }

            val manuell = mutableMapOf<String, MutableList<String>>()
            obj.optJSONObject("manuelleNachweise")?.let { daten ->
                daten.keys().forEach { art ->
                    val liste = daten.optJSONArray(art) ?: return@forEach
                    manuell[art] = MutableList(liste.length()) { liste.getString(it) }
                }
            }
            val ausgeschlossen = mutableMapOf<String, MutableList<String>>()
            obj.optJSONObject("ausgeschlosseneNachweise")?.let { daten ->
                daten.keys().forEach { art ->
                    val liste = daten.optJSONArray(art) ?: return@forEach
                    ausgeschlossen[art] = MutableList(liste.length()) { liste.getString(it) }
                }
            }
            val offen = mutableMapOf<String, MutableList<String>>()
            obj.optJSONObject("offeneNachweise")?.let { daten ->
                daten.keys().forEach { art ->
                    val liste = daten.optJSONArray(art) ?: return@forEach
                    offen[art] = MutableList(liste.length()) { liste.getString(it) }
                }
            }
            ergebnis.add(
                UnterlagenMappe(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    dokumentIds = ids,
                    angeforderteUnterlagen = unterlagen,
                    anforderungen = anforderungen,
                    manuelleNachweise = manuell,
                    ausgeschlosseneNachweise = ausgeschlossen,
                    offeneNachweise = offen,
                    anforderungsQuelle = obj.optString("anforderungsQuelle").takeIf { it.isNotBlank() },
                    archivTexteOffen = obj.optBoolean("archivTexteOffen"),
                    anforderungsmappe = obj.optBoolean("anforderungsmappe"),
                    entferntePunkte = obj.optJSONArray("entferntePunkte")?.let { array ->
                        (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }.toMutableSet()
                    } ?: mutableSetOf()
                )
            )
        }

        return ergebnis
    }

    fun speichern(mappen: List<UnterlagenMappe>) = synchronized(schreibSperre) {
        ArchivMetadaten.speichern(context, ArchivMetadaten.MAPPEN, kodieren(mappen))
    }

    internal fun kodieren(mappen: List<UnterlagenMappe>): String {
        val array = JSONArray()

        mappen.forEach { mappe ->
            val obj = JSONObject()
            obj.put("id", mappe.id)
            obj.put("name", mappe.name)
            obj.put("dokumentIds", JSONArray(mappe.dokumentIds))
            obj.put("angeforderteUnterlagen", JSONArray(mappe.angeforderteUnterlagen))
            obj.put("anforderungsmappe", mappe.anforderungsmappe)
            mappe.anforderungsQuelle?.let { obj.put("anforderungsQuelle", it) }
            if (mappe.archivTexteOffen) obj.put("archivTexteOffen", true)
            obj.put("entferntePunkte", JSONArray(mappe.entferntePunkte))
            obj.put("anforderungen", JSONArray().apply {
                mappe.anforderungen.forEach { anforderung ->
                    put(JSONObject().apply {
                        put("dokumentenart", anforderung.dokumentenart)
                        put("anzahl", anforderung.anzahl ?: JSONObject.NULL)
                        put("neuesteZuerst", anforderung.neuesteZuerst)
                        put("jahr", anforderung.jahr ?: JSONObject.NULL)
                        put("monatVon", anforderung.monatVon ?: JSONObject.NULL)
                        put("monatBis", anforderung.monatBis ?: JSONObject.NULL)
                        put("namensFilter", anforderung.namensFilter ?: JSONObject.NULL)
                        put("id", anforderung.id ?: JSONObject.NULL)
                        put("titel", anforderung.titel ?: JSONObject.NULL)
                        put("beschreibung", anforderung.beschreibung ?: JSONObject.NULL)
                        put("mehrerePersonen", anforderung.mehrerePersonen)
                        put("pflicht", anforderung.pflicht)
                        put("relativeMonate", anforderung.relativeMonate ?: JSONObject.NULL)
                        put("ersatzBezugsdatum", anforderung.ersatzBezugsdatum)
                    })
                }
            })
            obj.put("manuelleNachweise", JSONObject().apply {
                mappe.manuelleNachweise.forEach { (art, ids) -> put(art, JSONArray(ids)) }
            })
            obj.put("ausgeschlosseneNachweise", JSONObject().apply {
                mappe.ausgeschlosseneNachweise.forEach { (art, ids) -> put(art, JSONArray(ids)) }
            })
            if (mappe.offeneNachweise.isNotEmpty()) obj.put("offeneNachweise", JSONObject().apply {
                mappe.offeneNachweise.forEach { (art, ids) -> put(art, JSONArray(ids)) }
            })
            array.put(obj)
        }

        return array.toString()
    }

    fun neueMappe(name: String): UnterlagenMappe {
        return UnterlagenMappe(
            UUID.randomUUID().toString(),
            name,
            mutableListOf()
        )
    }
}
