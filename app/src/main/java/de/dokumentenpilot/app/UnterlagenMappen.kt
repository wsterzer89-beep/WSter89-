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
    val ausgeschlosseneNachweise: MutableMap<String, MutableList<String>> = mutableMapOf()
) {
    fun nachweisEntfernen(art: String, id: String) {
        manuelleNachweise[art]?.removeAll { it == id }
        val liste = ausgeschlosseneNachweise.getOrPut(art) { mutableListOf() }
        if (id !in liste) liste.add(id)
    }
    fun nachweiseZuordnen(art: String, ids: List<String>) {
        manuelleNachweise[art] = ids.distinct().toMutableList()
        ausgeschlosseneNachweise[art]?.removeAll { it in ids }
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

    fun laden(): MutableList<UnterlagenMappe> {
        val text = ArchivMetadaten.lesen(context, ArchivMetadaten.MAPPEN) { lesen(it) } ?: return mutableListOf()
        return lesen(text)
    }

    private fun lesen(text: String): MutableList<UnterlagenMappe> {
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
                            namensFilter = eintrag.optString("namensFilter").takeUnless { eintrag.isNull("namensFilter") || it.isBlank() }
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
            ergebnis.add(
                UnterlagenMappe(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    dokumentIds = ids,
                    angeforderteUnterlagen = unterlagen,
                    anforderungen = anforderungen,
                    manuelleNachweise = manuell,
                    ausgeschlosseneNachweise = ausgeschlossen
                )
            )
        }

        return ergebnis
    }

    fun speichern(mappen: List<UnterlagenMappe>) = synchronized(schreibSperre) {
        val array = JSONArray()

        mappen.forEach { mappe ->
            val obj = JSONObject()
            obj.put("id", mappe.id)
            obj.put("name", mappe.name)
            obj.put("dokumentIds", JSONArray(mappe.dokumentIds))
            obj.put("angeforderteUnterlagen", JSONArray(mappe.angeforderteUnterlagen))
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
                    })
                }
            })
            obj.put("manuelleNachweise", JSONObject().apply {
                mappe.manuelleNachweise.forEach { (art, ids) -> put(art, JSONArray(ids)) }
            })
            obj.put("ausgeschlosseneNachweise", JSONObject().apply {
                mappe.ausgeschlosseneNachweise.forEach { (art, ids) -> put(art, JSONArray(ids)) }
            })
            array.put(obj)
        }

        ArchivMetadaten.speichern(context, ArchivMetadaten.MAPPEN, array.toString())
    }

    fun neueMappe(name: String): UnterlagenMappe {
        return UnterlagenMappe(
            UUID.randomUUID().toString(),
            name,
            mutableListOf()
        )
    }
}
