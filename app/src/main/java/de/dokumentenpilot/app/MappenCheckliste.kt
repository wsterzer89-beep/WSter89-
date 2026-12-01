package de.dokumentenpilot.app

internal class MappenCheckliste(mappe: UnterlagenMappe, dokumente: List<Pair<String, String>>) {
    data class Punkt(val anforderung: UnterlagenAnforderung, val dokumente: List<Pair<String, String>>) {
        val benoetigt = (anforderung.anzahl ?: 1).coerceAtLeast(1)
        val erfuellt = dokumente.size >= benoetigt
    }

    private val ids = mappe.dokumentIds.toHashSet()
    private val mappeDokumente = dokumente.filter { it.first in ids }
        .distinctBy { it.first }
    private val nachId = mappeDokumente.toMap()
    val punkte = mappe.checklistenpunkte().map { punkt ->
        Punkt(punkt, mappe.manuelleNachweise[punkt.schluessel].orEmpty().distinct()
            .filter { mappe.nachweisErlaubt(punkt.schluessel, it) }
            .mapNotNull { id -> nachId[id]?.let { id to it } })
    }
    private val zugeordnet = punkte.flatMap { it.dokumente }.map { it.first }.toHashSet()
    val weitere = mappeDokumente.filterNot { it.first in zugeordnet }
    val erfuellt = punkte.count { it.erfuellt }
    val prozent = if (punkte.isEmpty()) 0 else (100L * erfuellt / punkte.size).toInt()
}
