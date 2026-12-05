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

    internal class Dokument(val id: String, val titel: String, val text: String) {
        val suchtext by lazy(LazyThreadSafetyMode.NONE) { Suchtexte.normal("$titel $text") }
        val woerter by lazy(LazyThreadSafetyMode.NONE) { suchwoerter(suchtext).toSet() }
        val anforderung by lazy(LazyThreadSafetyMode.NONE) {
            UnterlagenSuche.istAnforderungsschreiben(titel, text)
        }
        val rentenausstellung by lazy(LazyThreadSafetyMode.NONE) { AssistentSuche.rentenDatum(titel, text) }
        val steuerjahr by lazy(LazyThreadSafetyMode.NONE) { AssistentSuche.steuerjahr(titel, text) }
        private val merkmale = DokumentKlassifikation.Merkmale(titel, text)
        private val arten = mutableMapOf<String, Boolean>()
        private val zeitraeume = mutableMapOf<String, Set<Int>>()

        fun passt(art: String) = arten.getOrPut(art) {
            merkmale.passt(art) && (DokumentKlassifikation.istRentenArt(art) || !anforderung)
        }

        fun monate(art: String) = zeitraeume.getOrPut(art) { UnterlagenMonate.dokument(art, titel, text) }
    }

    fun kandidaten(
        dokumente: List<Pair<String, String>>, texte: Map<String, String>,
        anforderung: UnterlagenAnforderung, inMappe: Set<String>, ausgeschlossen: Set<String>,
        bestaetigt: Set<String>
    ): List<Kandidat> = kandidaten(profil(dokumente, texte), anforderung, inMappe, ausgeschlossen, bestaetigt)

    fun profil(dokumente: List<Pair<String, String>>, texte: Map<String, String>) =
        dokumente.distinctBy { it.first }.map { (id, titel) -> Dokument(id, titel, texte[id].orEmpty()) }

    fun kandidaten(
        dokumente: List<Dokument>, anforderung: UnterlagenAnforderung, inMappe: Set<String>,
        ausgeschlossen: Set<String>, bestaetigt: Set<String>, nurVorschlaege: Boolean = false
    ): List<Kandidat> {
        val art = anforderung.dokumentenart
        val kanonisch = SynonymKatalog.kanonischeArt(art)
        val artWoerter = suchwoerter(art)
        val namensWoerter = suchwoerter(anforderung.namensFilter.orEmpty())
        val jahr = anforderung.jahr
        val monate = UnterlagenMonate.erwartet(anforderung)
        val ergebnis = dokumente.mapNotNull { dokument ->
            AssistentFortschritt.abbruchPruefen()
            val passt = dokument.id !in ausgeschlossen &&
                if (kanonisch != null) {
                    dokument.passt(kanonisch) || (artWoerter == listOf("versicherungsunterlagen") &&
                        dokument.passt("Versicherungsvertrag"))
                } else artWoerter.isNotEmpty() && !dokument.anforderung &&
                    artWoerter.all { it in dokument.suchtext }
            val vorschlag = passt && when {
                monate.isNotEmpty() -> dokument.monate(kanonisch ?: art).any { it in monate }
                anforderung.relativeMonate != null -> false
                else -> anforderung.monatVon == null && anforderung.monatBis == null
            } && when {
                jahr == null -> true
                kanonisch in setOf("Steuerbescheid", "Steuererklärung", "Lohnsteuerbescheinigung") -> dokument.steuerjahr == jahr
                kanonisch != null && DokumentKlassifikation.istRentenArt(kanonisch) -> dokument.rentenausstellung?.div(100) == jahr
                kanonisch in setOf("Gehaltsabrechnungen", "Kontoauszüge", "Einkommensnachweis") ->
                    dokument.monate(kanonisch ?: art).any { it / 100 == jahr }
                else -> jahr.toString() in dokument.woerter
            } && (namensWoerter.isEmpty() || dokument.woerter.containsAll(namensWoerter))
            if (nurVorschlaege && !vorschlag) null else Kandidat(
                dokument.id, dokument.titel, dokument.id in inMappe, vorschlag,
                if (nurVorschlaege) "" else dokument.suchtext
            )
        }
        return if (nurVorschlaege) ergebnis else ergebnis.sortedWith(
            compareByDescending<Kandidat> { it.id in bestaetigt }
                .thenByDescending { it.vorschlag }
                .thenByDescending { it.inMappe }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.titel }
        )
    }

    private object Suchtexte {
        fun normal(text: String): String = text.lowercase(java.util.Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    }
}
