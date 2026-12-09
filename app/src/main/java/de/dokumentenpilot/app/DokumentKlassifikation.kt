package de.dokumentenpilot.app

internal object DokumentKlassifikation {
    private val rentenarten = setOf("Renteninformation", "Rentenbescheid", "Rentenauskunft")
    internal fun istRentenArt(art: String) = art in rentenarten

    private val kreditAngaben = listOf(
        Regex("""\b(?:darlehensbetrag|nettodarlehensbetrag|kreditbetrag)\b"""),
        Regex("""\b(?:darlehensnehmer|kreditnehmer|darlehensgeber|kreditgeber)\b"""),
        Regex("""\b(?:vertragsnummer|sollzinssatz|tilgungsplan|laufzeit)\b""")
    )
    private val kreditGegenbelege = Regex("""\b(?:kreditangebot|finanzierungsangebot|kreditwerbung|kreditanfrage|vorvertragliche informationen|kreditvergleich|kontoauszug)\b""")
    private val kreditSammelbegriff = Regex("""\b(?:kreditunterlagen|darlehensunterlagen)\b""")
    private val lohnGegenbelege = Regex("""\b(?:lohnsteuerbescheinigung|jahreslohnsteuerbescheinigung|gehaltsvorschau|musterabrechnung)\b""")
    private val umsatzMerkmale = listOf("buchungstag", "wertstellung", "anfangssaldo", "endsaldo", "auszugsnummer", "iban")
    private val umsatzTitel = Regex("""\b(?:kontoumsaetze|umsatzaufstellung|kontoübersicht|kontouebersicht|kontobewegungen|umsatzuebersicht)\b""")

    fun rentenTitelWiderspricht(art: String, titel: String, text: String): Boolean =
        UnterlagenSuche.istAnforderungstitel(titel) || text.lineSequence().filter { it.isNotBlank() }.take(4).any { zeile ->
            val kopf = SynonymKatalog.normalisieren(zeile.take(240)).removePrefix("ihre ").removePrefix("ihr ")
            rentenarten.any { it != art && SynonymKatalog.beginntMit(it, kopf) }
        }

    fun passt(art: String, titel: String, text: String, pruefeAnforderung: Boolean = true): Boolean {
        return Merkmale(titel, text).passt(art) &&
            (istRentenArt(art) || !pruefeAnforderung || !UnterlagenSuche.istAnforderungsschreiben(titel, text))
    }

    class Merkmale(private val titel: String, private val text: String) {
        private val name by lazy(LazyThreadSafetyMode.NONE) {
            SynonymKatalog.normalisieren(titel).replace('_', ' ').replace('-', ' ')
        }
        private val kopf by lazy(LazyThreadSafetyMode.NONE) {
            SynonymKatalog.normalisieren(text.lineSequence().take(6).joinToString("\n")).take(800)
        }
        private val inhalt by lazy(LazyThreadSafetyMode.NONE) { SynonymKatalog.normalisieren(text) }

        private val rentenKopf by lazy(LazyThreadSafetyMode.NONE) {
            text.lineSequence().filter { it.isNotBlank() }.take(4).map { zeile ->
                SynonymKatalog.normalisieren(zeile.take(240)).removePrefix("ihre ").removePrefix("ihr ")
            }.toList()
        }

        private fun rentenNachweis(art: String): Boolean {
            val artImTitel = SynonymKatalog.passtNormalisiert(art, name)
            if (!artImTitel && !SynonymKatalog.passtNormalisiert(art, inhalt)) return false
            if (UnterlagenSuche.istAnforderungstitel(name) ||
                rentenKopf.any(UnterlagenSuche::istAnforderungstitel)) return false
            val gegenarten = rentenarten - art
            fun widerspricht(zeile: String) = gegenarten.any { SynonymKatalog.beginntMit(it, zeile) }
            val dokumentKopf = rentenKopf.firstOrNull { SynonymKatalog.beginntMit(art, it) || widerspricht(it) }
            if (widerspricht(name) || dokumentKopf?.let(::widerspricht) == true) return false
            if (dokumentKopf != null) return true
            if (artImTitel) return !UnterlagenSuche.fordertDokumentenartAn(art, inhalt)
            return !UnterlagenSuche.istAnforderungsschreiben(titel, text)
        }

        fun passt(art: String): Boolean {
            if (istRentenArt(art)) return rentenNachweis(art)
            val aliasImTitel = SynonymKatalog.passtNormalisiert(art, name)
            val aliasImKopf = SynonymKatalog.passtNormalisiert(art, kopf)
            return when (art) {
                "Gehaltsabrechnungen" -> !lohnGegenbelege.containsMatchIn(name) &&
                    !lohnGegenbelege.containsMatchIn(kopf) &&
                    (aliasImTitel || aliasImKopf || UnterlagenSuche.gehaltsMerkmale(inhalt, text))
                "Einkommensnachweis" -> aliasImTitel || aliasImKopf || passt("Gehaltsabrechnungen")
                "Kreditvertrag" -> !kreditGegenbelege.containsMatchIn(name) &&
                    (SynonymKatalog.passtNormalisiert(art, name.replace(kreditSammelbegriff, "")) ||
                        SynonymKatalog.passtNormalisiert(art, kopf.replace(kreditSammelbegriff, "")) && !kreditGegenbelege.containsMatchIn(kopf) ||
                        !kreditGegenbelege.containsMatchIn(kopf) && kreditAngaben.count { it.containsMatchIn(inhalt) } == kreditAngaben.size)
                "Kontoauszüge" -> aliasImTitel || aliasImKopf ||
                    umsatzTitel.containsMatchIn("$name $kopf") && umsatzMerkmale.count { it in inhalt } >= 3
                "Steuerbescheid", "Steuererklärung", "Lohnsteuerbescheinigung" ->
                    aliasImTitel || aliasImKopf
                else -> aliasImTitel || aliasImKopf || SynonymKatalog.passtNormalisiert(art, inhalt)
            }
        }
    }
}
