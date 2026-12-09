package de.dokumentenpilot.app

internal object AutomatischeUnterlagen {
    data class Vorschlag(val id: String, val titel: String, val arten: Set<String>, val inMappe: Boolean,
        val deckung: Map<String, Set<Int>> = emptyMap(), val datum: Int? = null)

    fun vorschlagen(
        dokumente: List<Pair<String, String>>, texte: Map<String, String>,
        mappe: UnterlagenMappe, anforderungen: List<UnterlagenAnforderung>,
        gefunden: (Pair<String, String>) -> Unit = {}
    ): List<Vorschlag> {
        return vorschlagen(ChecklistenZuordnung.profil(dokumente, texte), mappe, anforderungen, gefunden)
    }

    internal fun vorschlagen(
        profile: List<ChecklistenZuordnung.Dokument>, mappe: UnterlagenMappe,
        anforderungen: List<UnterlagenAnforderung>, gefunden: (Pair<String, String>) -> Unit = {}
    ): List<Vorschlag> {
        val inMappe = mappe.dokumentIds.toSet()
        val nachId = profile.associateBy { it.id }
        val treffer = linkedMapOf<String, Vorschlag>()
        for (anforderung in anforderungen) {
            val art = anforderung.schluessel
            val bestaetigt = mappe.manuelleNachweise[art].orEmpty().toSet()
            val ausgeschlossen = mappe.ausgeschlosseneNachweise[art].orEmpty().toSet()
            ChecklistenZuordnung.kandidaten(profile, anforderung, inMappe, ausgeschlossen, bestaetigt, nurVorschlaege = true)
                .forEach { kandidat ->
                    val bisher = treffer[kandidat.id]
                    treffer[kandidat.id] = Vorschlag(kandidat.id, kandidat.titel,
                        bisher?.arten.orEmpty() + art, kandidat.inMappe,
                        bisher?.deckung.orEmpty() + (art to nachId.getValue(kandidat.id).monate(
                            SynonymKatalog.kanonischeArt(anforderung.dokumentenart) ?: anforderung.dokumentenart)),
                        (when {
                            anforderung.dokumentenart == "Steuerbescheid" -> nachId.getValue(kandidat.id).steuerjahr
                            DokumentKlassifikation.istRentenArt(anforderung.dokumentenart) ->
                                nachId.getValue(kandidat.id).rentenausstellung
                            else -> null
                        }) ?: bisher?.datum)
                    if (bisher == null && kandidat.id !in bestaetigt) gefunden(kandidat.id to kandidat.titel)
                }
        }
        return treffer.values.mapNotNull { treffer ->
            // Include confirmed matches when determining ambiguity, but don't offer them again.
            if (treffer.arten.all { treffer.id in mappe.manuelleNachweise[it].orEmpty() }) null else treffer
        }.sortedWith(compareByDescending<Vorschlag> { it.inMappe }.thenBy { it.id })
    }

    fun eindeutigeZuordnungen(
        mappe: UnterlagenMappe, vorschlaege: List<Vorschlag>, vorhandeneIds: Set<String>,
        titel: Map<String, String> = emptyMap(), texte: Map<String, String> = emptyMap()
    ): List<Vorschlag> {
        val jePunkt = vorschlaege.filter { it.id in vorhandeneIds }
            .flatMap { vorschlag -> vorschlag.arten.map { it to vorschlag } }
            .groupBy({ it.first }, { it.second })
        return mappe.checklistenpunkte().flatMap { punkt ->
            val belegt = mappe.manuelleNachweise[punkt.schluessel].orEmpty().filter {
                it in vorhandeneIds && mappe.nachweisErlaubt(punkt.schluessel, it)
            }.toSet()
            val freiePlaetze = ((punkt.anzahl ?: 1) - belegt.size).coerceAtLeast(0)
            val verfuegbar = jePunkt[punkt.schluessel].orEmpty().filter {
                it.id !in belegt && mappe.nachweisErlaubt(punkt.schluessel, it.id)
            }.distinctBy { it.id }
            val monate = UnterlagenMonate.erwartet(punkt)
            val art = SynonymKatalog.kanonischeArt(punkt.dokumentenart) ?: punkt.dokumentenart
            val rentenArt = DokumentKlassifikation.istRentenArt(art)
            if (punkt.mehrerePersonen && rentenArt) {
                val belege = belegt.mapNotNull { id -> titel[id]?.let { id to it } } +
                    verfuegbar.filter { it.arten.size == 1 }.map { it.id to it.titel }
                val ids = AssistentSuche.aktuelleRentenProPerson(belege, texte, art).mapTo(hashSetOf()) { it.first }
                return@flatMap verfuegbar.filter { it.id in ids }
            }
            if (!punkt.mehrerePersonen && (mappe.anforderungsmappe || rentenArt || art == "Energieausweis") &&
                punkt.anzahl == null && !punkt.neuesteZuerst &&
                punkt.namensFilter == null && punkt.jahr == null && punkt.relativeMonate == null && monate.isEmpty()
            ) return@flatMap verfuegbar.filter { it.arten.size == 1 }
            if (punkt.mehrerePersonen) {
                if (art !in setOf("Gehaltsabrechnungen", "Einkommensnachweis")) return@flatMap emptyList()
                val personen = (belegt + verfuegbar.map { it.id }).mapNotNull { id ->
                    UnterlagenSuche.abrechnungPerson(texte[id].orEmpty())?.let { it to id }
                }.groupBy({ it.first }, { it.second })
                if (personen.size > 2 || punkt.relativeMonate != null && monate.isEmpty()) return@flatMap emptyList()
                return@flatMap personen.values.flatMap { ids ->
                    val bereits = ids.filter { it in belegt }.flatMap { id ->
                        UnterlagenMonate.dokument(art, titel[id].orEmpty(), texte[id].orEmpty())
                    }.toSet()
                    val nachMonat = verfuegbar.filter { it.id in ids && it.arten.size == 1 }.flatMap { kandidat ->
                        kandidat.deckung[punkt.schluessel].orEmpty().map { it to kandidat }
                    }.groupBy({ it.first }, { it.second })
                    val gesucht = if (monate.isNotEmpty()) monate else
                        (nachMonat.keys + bereits).sortedDescending().take(punkt.anzahl ?: 1)
                    (gesucht - bereits).mapNotNull { nachMonat[it]?.singleOrNull() }
                }.distinctBy { it.id }
            }
            if (art in setOf("Gehaltsabrechnungen", "Einkommensnachweis") && punkt.namensFilter.isNullOrBlank()) {
                val personen = (belegt + verfuegbar.map { it.id }).mapNotNull { id ->
                    UnterlagenSuche.abrechnungPerson(texte[id].orEmpty())
                }.distinct()
                if (personen.size > 1) return@flatMap emptyList()
            }
            if (monate.isNotEmpty() && art == "Kontoauszüge") {
                val ids = belegt + verfuegbar.map { it.id }
                val konten = ids.mapNotNull { KontoAbdeckung.konto(texte[it].orEmpty()) }.distinct()
                if (konten.size > 1) return@flatMap emptyList()
                return@flatMap monate.flatMap { monat ->
                    val bestehend = belegt.mapNotNull { id ->
                        KontoAbdeckung.tage(titel[id].orEmpty(), texte[id].orEmpty(), monat)
                    }
                    val kandidaten = verfuegbar.filter { it.arten.size == 1 }.mapNotNull { kandidat ->
                        KontoAbdeckung.tage(kandidat.titel, texte[kandidat.id].orEmpty(), monat)?.let { kandidat to it }
                    }
                    kandidaten.filterIndexed { index, (_, bereich) ->
                        val andere = bestehend + kandidaten.filterIndexed { position, _ -> position != index }.map { it.second }
                        bereich.any { tag -> andere.none { tag in it } }
                    }.map { it.first }
                }.distinctBy { it.id }
            }
            if (monate.isNotEmpty()) {
                val bereits = belegt.flatMap { id ->
                    UnterlagenMonate.dokument(art, titel[id].orEmpty(), texte[id].orEmpty())
                }.toSet()
                return@flatMap (monate - bereits).mapNotNull { monat ->
                    verfuegbar.filter { monat in it.deckung[punkt.schluessel].orEmpty() }
                        .singleOrNull()?.takeIf { it.arten.size == 1 }
                }.distinctBy { it.id }
            }
            if (punkt.relativeMonate != null) return@flatMap emptyList()
            if (art in setOf("Gehaltsabrechnungen", "Kontoauszüge", "Einkommensnachweis") && (punkt.anzahl ?: 1) > 1) {
                val alteMonate = belegt.flatMap { id ->
                    UnterlagenMonate.dokument(art, titel[id].orEmpty(), texte[id].orEmpty())
                }.toSet()
                val nachMonat = verfuegbar.flatMap { kandidat ->
                    kandidat.deckung[punkt.schluessel].orEmpty().filterNot { it in alteMonate }.map { it to kandidat }
                }.groupBy({ it.first }, { it.second })
                val sortiert = nachMonat.toSortedMap(compareByDescending { it }).values
                if (!punkt.neuesteZuerst && sortiert.size > freiePlaetze) return@flatMap emptyList()
                return@flatMap sortiert.take(freiePlaetze).mapNotNull {
                    it.singleOrNull()?.takeIf { kandidat -> kandidat.arten.size == 1 }
                }.distinctBy { it.id }
            }
            if (punkt.neuesteZuerst && freiePlaetze == 1 && verfuegbar.isNotEmpty()) {
                val datiert = verfuegbar.mapNotNull { kandidat ->
                    val datum = kandidat.datum ?: kandidat.deckung[punkt.schluessel]?.maxOrNull()
                    datum?.let { it to kandidat }
                }
                val neuestes = datiert.maxOfOrNull { it.first }
                if (datiert.size == verfuegbar.size) {
                    return@flatMap listOfNotNull(datiert.filter { it.first == neuestes }
                        .singleOrNull()?.second?.takeIf { it.arten.size == 1 })
                }
            }
            // Competing documents and candidates spanning several checklist items need a user choice.
            if (verfuegbar.size <= freiePlaetze) verfuegbar.filter { it.arten.size == 1 } else emptyList()
        }
    }

    fun uebernehmen(mappe: UnterlagenMappe, auswahl: List<Vorschlag>, vorhandeneIds: Set<String>) {
        val aktuelleArten = mappe.checklistenpunkte().map { it.schluessel }.toSet()
        for (vorschlag in auswahl.distinctBy { it.id to it.arten }) {
            if (vorschlag.id !in vorhandeneIds) continue
            val arten = vorschlag.arten.filter { it in aktuelleArten && mappe.nachweisErlaubt(it, vorschlag.id) }
            if (arten.isEmpty()) continue
            if (vorschlag.id !in mappe.dokumentIds) mappe.dokumentIds.add(vorschlag.id)
            val eindeutig = vorschlag.arten.singleOrNull()?.takeIf { it in arten } ?: continue
            mappe.nachweiseZuordnen(eindeutig, mappe.manuelleNachweise[eindeutig].orEmpty() + vorschlag.id)
        }
    }
}
