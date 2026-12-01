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

    fun passt(art: String, titel: String, text: String): Boolean {
        if (UnterlagenSuche.istAnforderungsschreiben(titel, text)) return false
        val name = SynonymKatalog.normalisieren(titel).replace('_', ' ').replace('-', ' ')
        val kopf = SynonymKatalog.normalisieren(text.lineSequence().take(6).joinToString("\n")).take(800)
        val inhalt = SynonymKatalog.normalisieren(text)
        val aliasImTitel = SynonymKatalog.passt(art, name)
        val aliasImKopf = SynonymKatalog.passt(art, kopf)
        return when (art) {
            "Gehaltsabrechnungen" -> !lohnGegenbelege.containsMatchIn(name) &&
                !lohnGegenbelege.containsMatchIn(kopf) && UnterlagenSuche.istGehaltsabrechnung(titel, text)
            "Einkommensnachweis" -> aliasImTitel || aliasImKopf || passt("Gehaltsabrechnungen", titel, text)
            "Kreditvertrag" -> !kreditGegenbelege.containsMatchIn(name) &&
                (SynonymKatalog.passt(art, name.replace(kreditSammelbegriff, "")) ||
                    SynonymKatalog.passt(art, kopf.replace(kreditSammelbegriff, "")) && !kreditGegenbelege.containsMatchIn(kopf) ||
                    !kreditGegenbelege.containsMatchIn(kopf) && kreditAngaben.count { it.containsMatchIn(inhalt) } == kreditAngaben.size)
            "Kontoauszüge" -> aliasImTitel || aliasImKopf ||
                umsatzTitel.containsMatchIn("$name $kopf") && umsatzMerkmale.count { it in inhalt } >= 3
            else -> aliasImTitel || aliasImKopf || SynonymKatalog.passt(art, inhalt)
        }
    }
}
