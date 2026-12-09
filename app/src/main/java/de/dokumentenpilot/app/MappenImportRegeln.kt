package de.dokumentenpilot.app

internal object MappenImportRegeln {
    const val KATEGORIE = "__intern_mappenimport_v1__"

    const val OHNE_KATEGORIE = "__intern_ohne_kategorie_v1__"
    const val OHNE_KATEGORIE_PRIVAT = "__intern_ohne_kategorie_privat_v1__"

    const val NUR_MAPPE = "__intern_nur_mappe_v1__"

    fun nurMappe(kategorie: String?) = kategorie == NUR_MAPPE || kategorie == KATEGORIE

    fun hatKategorie(kategorie: String) = !nurMappe(kategorie) &&
        kategorie != OHNE_KATEGORIE && kategorie != OHNE_KATEGORIE_PRIVAT

    data class Loeschplan(val loeschen: List<Pair<String, String>>, val behalten: List<Pair<String, String>>)

    fun loeschplan(
        mappe: UnterlagenMappe, mappen: List<UnterlagenMappe>, bestand: List<Pair<String, String>>,
        kategorien: Map<String, String>
    ): Loeschplan {
        val weitere = mappen.asSequence().filter { it.id != mappe.id }
            .flatMap { it.dokumentIds.asSequence() }.toHashSet()
        val (loeschen, behalten) = mappe.dokumenteImBestand(bestand).partition { (id, _) ->
            nurMappe(kategorien[id]) && id !in weitere
        }
        return Loeschplan(loeschen, behalten)
    }

    fun nachweise(dokumente: List<Pair<String, String>>, kategorieVon: (String) -> String): List<Pair<String, String>> =
        dokumente.filter { kategorieVon(it.first) != KATEGORIE }

    fun loeschbareIds(
        ids: List<String>,
        referenzen: Set<String>,
        laufendeOcr: Set<String>,
        vorhandeneIds: Set<String>,
        kategorieVon: (String) -> String
    ): List<String> = ids.distinct().filter { id ->
        id in vorhandeneIds && id !in referenzen && id !in laufendeOcr &&
            kategorieVon(id) == KATEGORIE
    }
}
