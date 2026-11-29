package de.dokumentenpilot.app

internal object AutomatischeUnterlagen {
    data class Vorschlag(val id: String, val titel: String, val arten: Set<String>, val inMappe: Boolean)

    fun vorschlagen(
        dokumente: List<Pair<String, String>>, texte: Map<String, String>,
        mappe: UnterlagenMappe, anforderungen: List<UnterlagenAnforderung>,
        gefunden: (Pair<String, String>) -> Unit = {}
    ): List<Vorschlag> {
        val inMappe = mappe.dokumentIds.toSet()
        val treffer = linkedMapOf<String, Vorschlag>()
        for (anforderung in anforderungen) {
            val art = anforderung.dokumentenart
            val bestaetigt = mappe.manuelleNachweise[art].orEmpty().toSet()
            val ausgeschlossen = mappe.ausgeschlosseneNachweise[art].orEmpty().toSet()
            ChecklistenZuordnung.kandidaten(dokumente, texte, anforderung, inMappe, ausgeschlossen, bestaetigt)
                .filter { it.vorschlag }.forEach { kandidat ->
                    val bisher = treffer[kandidat.id]
                    treffer[kandidat.id] = Vorschlag(kandidat.id, kandidat.titel,
                        bisher?.arten.orEmpty() + art, kandidat.inMappe)
                    if (bisher == null && kandidat.id !in bestaetigt) gefunden(kandidat.id to kandidat.titel)
                }
        }
        return treffer.values.mapNotNull { treffer ->
            // Include confirmed matches when determining ambiguity, but don't offer them again.
            if (treffer.arten.all { treffer.id in mappe.manuelleNachweise[it].orEmpty() }) null else treffer
        }.sortedByDescending { it.inMappe }
    }

    fun uebernehmen(mappe: UnterlagenMappe, auswahl: List<Vorschlag>, vorhandeneIds: Set<String>) {
        val aktuelleArten = (mappe.angeforderteUnterlagen + mappe.anforderungen.map { it.dokumentenart }).toSet()
        for (vorschlag in auswahl.distinctBy { it.id }) {
            if (vorschlag.id !in vorhandeneIds) continue
            val arten = vorschlag.arten.filter { it in aktuelleArten && mappe.nachweisErlaubt(it, vorschlag.id) }
            if (arten.isEmpty()) continue
            if (vorschlag.id !in mappe.dokumentIds) mappe.dokumentIds.add(vorschlag.id)
            val eindeutig = vorschlag.arten.singleOrNull()?.takeIf { it in arten } ?: continue
            mappe.nachweiseZuordnen(eindeutig, mappe.manuelleNachweise[eindeutig].orEmpty() + vorschlag.id)
        }
    }
}
