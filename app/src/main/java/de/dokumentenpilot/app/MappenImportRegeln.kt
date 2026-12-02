package de.dokumentenpilot.app

internal object MappenImportRegeln {
    const val KATEGORIE = "__intern_mappenimport_v1__"

    const val OHNE_KATEGORIE = "__intern_ohne_kategorie_v1__"
    const val OHNE_KATEGORIE_PRIVAT = "__intern_ohne_kategorie_privat_v1__"

    fun hatKategorie(kategorie: String) = kategorie !in setOf(KATEGORIE, OHNE_KATEGORIE, OHNE_KATEGORIE_PRIVAT)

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
