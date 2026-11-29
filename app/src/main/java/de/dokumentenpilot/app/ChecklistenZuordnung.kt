package de.dokumentenpilot.app

internal object ChecklistenZuordnung {
    data class Kandidat(val id: String, val titel: String, val inMappe: Boolean, val vorschlag: Boolean,
                        private val suche: String) {
        fun passt(woerter: List<String>): Boolean = woerter.all { it in suche }
    }

    private val trennzeichen = Regex("""[^\p{L}\p{N}]+""")
    private val ignorieren = setOf("und", "oder", "der", "die", "das", "von", "fuer", "des", "the", "and", "for")

    fun suchwoerter(text: String) = Suchtexte.normal(text).split(trennzeichen)
        .filter { it.isNotBlank() && it !in ignorieren }

    fun kandidaten(
        dokumente: List<Pair<String, String>>, texte: Map<String, String>,
        anforderung: UnterlagenAnforderung, inMappe: Set<String>, ausgeschlossen: Set<String>,
        bestaetigt: Set<String>
    ): List<Kandidat> {
        val art = anforderung.dokumentenart
        val kanonisch = SynonymKatalog.kanonischeArt(art)
        val artWoerter = suchwoerter(art)
        val namensWoerter = suchwoerter(anforderung.namensFilter.orEmpty())
        val jahr = anforderung.jahr
        return dokumente.distinctBy { it.first }.map { (id, titel) ->
            AssistentFortschritt.abbruchPruefen()
            val text = texte[id].orEmpty()
            val titelSuchtext = Suchtexte.normal(titel)
            val inhaltsSuchtext = Suchtexte.normal(text)
            val passt = if (kanonisch != null) {
                AssistentSuche.passtZurAnforderung(kanonisch, titel, text) ||
                    (artWoerter == listOf("versicherungsunterlagen") &&
                        AssistentSuche.passtZurAnforderung("Versicherungsvertrag", titel, text))
            } else artWoerter.isNotEmpty() &&
                !UnterlagenSuche.istAnforderungsschreiben(titel, text) &&
                artWoerter.all { it in titelSuchtext || it in inhaltsSuchtext }
            val suchtext = "$titelSuchtext $inhaltsSuchtext"
            val zeitraum = if (anforderung.monatVon != null && anforderung.monatBis != null) {
                val monat = when (kanonisch) {
                    "Gehaltsabrechnungen" -> AssistentDatum.abrechnungsmonat(titel, text)
                    "Kontoauszüge" -> AssistentDatum.kontoauszugsmonat(titel, text)
                    else -> AssistentDatum.dokumentMonat(titel, text)
                }
                monat != null && monat in anforderung.monatVon..anforderung.monatBis
            } else true
            val jahrPasst = when {
                jahr == null -> true
                kanonisch == "Steuerbescheid" || kanonisch == "Steuererklärung" ->
                    AssistentSuche.steuerjahr(titel, text) == jahr
                else -> jahr.toString() in suchwoerter(suchtext)
            }
            val namePasst = namensWoerter.isEmpty() || suchwoerter(suchtext).containsAll(namensWoerter)
            Kandidat(id, titel, id in inMappe, id !in ausgeschlossen && passt && zeitraum && jahrPasst &&
                namePasst, suchtext)
        }.sortedWith(compareByDescending<Kandidat> { it.id in bestaetigt }
            .thenByDescending { it.vorschlag }
            .thenByDescending { it.inMappe }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.titel })
    }

    private object Suchtexte {
        fun normal(text: String): String = text.lowercase(java.util.Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    }
}
