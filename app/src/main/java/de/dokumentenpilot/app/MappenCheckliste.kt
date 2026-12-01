package de.dokumentenpilot.app

internal class MappenCheckliste(mappe: UnterlagenMappe, dokumente: List<Pair<String, String>>, texte: Map<String, String> = emptyMap()) {
    data class Punkt(val anforderung: UnterlagenAnforderung, val dokumente: List<Pair<String, String>>,
        val fehlendeMonate: Set<Int>) {
        val benoetigt = (anforderung.anzahl ?: 1).coerceAtLeast(1)
        val monatsAbdeckung = UnterlagenMonate.erwartet(anforderung).size.takeIf { it > 0 }
            ?.minus(fehlendeMonate.size)
        val erfuellt = when {
            monatsAbdeckung != null -> fehlendeMonate.isEmpty()
            anforderung.relativeMonate != null || anforderung.monatVon != null || anforderung.monatBis != null -> false
            else -> dokumente.size >= benoetigt
        }
    }

    private val ids = mappe.dokumentIds.toHashSet()
    private val mappeDokumente = dokumente.filter { it.first in ids }
        .distinctBy { it.first }
    private val nachId = mappeDokumente.toMap()
    val punkte = mappe.checklistenpunkte().map { punkt ->
        val zugeordnet = mappe.manuelleNachweise[punkt.schluessel].orEmpty().distinct()
            .filter { mappe.nachweisErlaubt(punkt.schluessel, it) }
            .mapNotNull { id -> nachId[id]?.let { id to it } }
        val monate = UnterlagenMonate.erwartet(punkt)
        val art = SynonymKatalog.kanonischeArt(punkt.dokumentenart) ?: punkt.dokumentenart
        Punkt(punkt, zugeordnet, if (monate.isEmpty()) emptySet() else monate - zugeordnet.flatMap { (id, titel) ->
            UnterlagenMonate.dokument(art, titel, texte[id].orEmpty())
        }.toSet())
    }
    private val zugeordnet = punkte.flatMap { it.dokumente }.map { it.first }.toHashSet()
    val weitere = mappeDokumente.filterNot { it.first in zugeordnet }
    val erfuellt = punkte.count { it.erfuellt }
    val prozent = if (punkte.isEmpty()) 0 else (100L * erfuellt / punkte.size).toInt()
}
