package de.dokumentenpilot.app

internal class MappenCheckliste(mappe: UnterlagenMappe, dokumente: List<Pair<String, String>>, texte: Map<String, String> = emptyMap()) {
    data class Punkt(val anforderung: UnterlagenAnforderung, val dokumente: List<Pair<String, String>>,
        val fehlendeMonate: Set<Int>, val nachweiseProPerson: Map<String, Set<Int>> = emptyMap(),
        val unterschiedlicheMonate: Int? = null, val zweiRentenNachweise: Boolean = false) {
        val benoetigt = (anforderung.anzahl ?: 1).coerceAtLeast(1)
        val monatsAbdeckung = UnterlagenMonate.erwartet(anforderung).size.takeIf { it > 0 }
            ?.minus(fehlendeMonate.size)
        val erfuellt = when {
            anforderung.mehrerePersonen -> zweiRentenNachweise || nachweiseProPerson.size == 2 &&
                nachweiseProPerson.values.all { monate ->
                    val erwartet = UnterlagenMonate.erwartet(anforderung)
                    if (erwartet.isNotEmpty()) monate.containsAll(erwartet)
                    else anforderung.relativeMonate == null && monate.size >= benoetigt
                }
            monatsAbdeckung != null -> fehlendeMonate.isEmpty()
            anforderung.relativeMonate != null || anforderung.monatVon != null || anforderung.monatBis != null -> false
            else -> (unterschiedlicheMonate ?: dokumente.size) >= benoetigt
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
        val lohn = art in setOf("Gehaltsabrechnungen", "Einkommensnachweis")
        val nachweiseProPerson = if (lohn) zugeordnet.mapNotNull { (id, titel) ->
            val text = texte[id].orEmpty()
            UnterlagenSuche.abrechnungPerson(text)?.let { it to UnterlagenMonate.dokument(art, titel, text) }
        }.groupBy({ it.first }, { it.second }).mapValues { (_, werte) -> werte.flatten().toSet() } else emptyMap()
        val abgedeckt = when {
            punkt.mehrerePersonen -> if (nachweiseProPerson.size == 2)
                nachweiseProPerson.values.reduce { links, rechts -> links intersect rechts }
            else emptySet()
            monate.isEmpty() -> emptySet()
            art == "Kontoauszüge" -> {
                val konten = zugeordnet.mapNotNull { KontoAbdeckung.konto(texte[it.first].orEmpty()) }.distinct()
                if (konten.size > 1) emptySet()
                else monate.filter { monat ->
                    KontoAbdeckung.vollstaendig(monat, zugeordnet.mapNotNull { (id, titel) ->
                        KontoAbdeckung.tage(titel, texte[id].orEmpty(), monat)
                    })
                }.toSet()
            }
            art == "Gehaltsabrechnungen" && zugeordnet.mapNotNull {
                UnterlagenSuche.abrechnungPerson(texte[it.first].orEmpty())
            }.distinct().size > 1 -> emptySet()
            else -> zugeordnet.flatMap { (id, titel) ->
                UnterlagenMonate.dokument(art, titel, texte[id].orEmpty())
            }.toSet()
        }
        val gemesseneMonate = if (lohn && (punkt.anzahl ?: 1) > 1) {
            if (nachweiseProPerson.size > 1) 0 else zugeordnet.flatMap { (id, titel) ->
                UnterlagenMonate.dokument(art, titel, texte[id].orEmpty())
            }.toSet().size
        } else null
        val zweiRentenNachweise = punkt.mehrerePersonen && art in setOf("Renteninformation", "Rentenbescheid") &&
            AssistentSuche.aktuelleRentenProPerson(zugeordnet, texte, art).size == 2
        Punkt(punkt, zugeordnet, monate - abgedeckt, nachweiseProPerson, gemesseneMonate, zweiRentenNachweise)
    }
    private val zugeordnet = punkte.flatMap { it.dokumente }.map { it.first }.toHashSet()
    val weitere = mappeDokumente.filterNot { it.first in zugeordnet }
    val erfuellt = punkte.count { it.erfuellt }
    val prozent = when {
        punkte.isEmpty() -> 0
        punkte.none { it.monatsAbdeckung != null } -> (100L * erfuellt / punkte.size).toInt()
        else -> kotlin.math.round(100.0 * punkte.sumOf { punkt ->
            val abdeckung = punkt.monatsAbdeckung
            if (abdeckung != null) abdeckung.toDouble() / UnterlagenMonate.erwartet(punkt.anforderung).size
            else if (punkt.erfuellt) 1.0 else 0.0
        } / punkte.size).toInt()
    }
}
