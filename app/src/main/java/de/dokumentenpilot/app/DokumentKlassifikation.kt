package de.dokumentenpilot.app

internal object DokumentKlassifikation {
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

    fun passt(art: String, titel: String, text: String, pruefeAnforderung: Boolean = true): Boolean {
        if (pruefeAnforderung && UnterlagenSuche.istAnforderungsschreiben(titel, text)) return false
        return Merkmale(titel, text).passt(art)
    }

    class Merkmale(private val titel: String, private val text: String) {
        private val name by lazy(LazyThreadSafetyMode.NONE) {
            SynonymKatalog.normalisieren(titel).replace('_', ' ').replace('-', ' ')
        }
        private val kopf by lazy(LazyThreadSafetyMode.NONE) {
            SynonymKatalog.normalisieren(text.lineSequence().take(6).joinToString("\n")).take(800)
        }
        private val inhalt by lazy(LazyThreadSafetyMode.NONE) { SynonymKatalog.normalisieren(text) }

        fun passt(art: String): Boolean {
            val aliasImTitel = SynonymKatalog.passtNormalisiert(art, name)
            val aliasImKopf = SynonymKatalog.passtNormalisiert(art, kopf)
            return when (art) {
                "Gehaltsabrechnungen" -> !lohnGegenbelege.containsMatchIn(name) &&
                    !lohnGegenbelege.containsMatchIn(kopf) && UnterlagenSuche.istGehaltsabrechnung(titel, text, pruefeAnforderung = false)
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
