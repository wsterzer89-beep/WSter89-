package de.dokumentenpilot.app

object UnterlagenSuche {

    private val anforderungsTitel = Regex(
        """\b(?:anforderungsschreiben|unterlagenanforderung|checkliste|(?:angeforderte|benötigte|benoetigte|einzureichende)\s+unterlagen|unterlagen\s+nachreichen)\b"""
    )
    private val anforderungsText = Regex(
        """\b(?:folgende\s+unterlagen|einzureichen|(?:reichen|senden|schicken|legen|übermitteln|uebermitteln)\s+sie|bitte\s+(?:um|nachreichen)|(?:benötig|benoetig)(?:en|t)\s+(?:wir|sie))\b"""
    )
    private val gehaltsbegriffe = Regex(
        """(?<!\p{L})(?:${UnterlagenErkennung.gehaltsbegriffe.joinToString("|")})(?!\p{L})"""
    )
    private val anforderungsFormulierung = Regex(
        """${gehaltsbegriffe.pattern}\s+(?:(?:aus\s+)?(?:den|der)\s+letzten\s+|(?:einzureichen|nachzureichen)\b)"""
    )
    private val satzende = Regex("""[.!?](?:\s|$)""")
    private val geldbetrag = """(?<!\d)(?:\d{1,3}(?:[. ]\d{3})+|\d+)[,.]\d{2}(?!\d)"""
    private val brutto = Regex(
        """\b(?:gesamt[ -]?brutto|steuer[ -]?brutto|brutto(?:[ -]?(?:gehalt|verdienst|bezüge))?)\s*[:=]?\s*(?:eur\s*)?$geldbetrag"""
    )
    private val netto = Regex(
        """\b(?:netto(?:[ -]?(?:verdienst|gehalt|auszahlung|bezug|entgelt))?|auszahlungs[ -]?betrag)\s*[:=]?\s*(?:eur\s*)?$geldbetrag"""
    )

    private val lohnMerkmal = Regex(
        """\b(?:steuer[ -]?brutto|brutto[ -]?(?:gehalt|verdienst|bezüge)|netto[ -]?(?:gehalt|verdienst|auszahlung|bezug|entgelt))\b"""
    )

    fun abrechnungPerson(text: String): String? =
        Regex("""(?im)^\s*(?:arbeitnehmer(?:in)?|mitarbeiter(?:in)?|beschaeftigte[rn]?|employee)\s*[:=]\s*([^\r\n]{3,70})""")
            .findAll(text).map { ChecklistenZuordnung.suchwoerter(it.groupValues[1]).joinToString(" ") }
            .filter { it.isNotBlank() }.distinct().toList().singleOrNull()

    internal fun istAnforderungstitel(titel: String): Boolean {
        val name = UnterlagenErkennung.ocrTextNormalisieren(titel).replace('_', ' ').replace('-', ' ')
        return anforderungsTitel.containsMatchIn(name) || name.startsWith("anforderung ")
    }

    private val ausdruecklicheAnforderung = Regex(
        """\b(?:reichen|senden|schicken|legen|uebermitteln)\s+sie\b|\b(?:einzureichen|nachzureichen|vorzulegen)\b"""
    )

    internal fun fordertDokumentenartAn(art: String, text: String): Boolean =
        text.splitToSequence(satzende).any { satz ->
            ausdruecklicheAnforderung.containsMatchIn(satz) && SynonymKatalog.passt(art, satz)
        }

    fun istAnforderungsschreiben(dokumentName: String, erkannterText: String): Boolean {
        val name = UnterlagenErkennung.ocrTextNormalisieren(dokumentName).replace('_', ' ')
        val text = UnterlagenErkennung.ocrTextNormalisieren(erkannterText)
        if (anforderungsTitel.containsMatchIn(name)) return true
        if (text.lineSequence().take(6).any { anforderungsTitel.containsMatchIn(it) }) return true
        if (anforderungsFormulierung.containsMatchIn(text) ||
            (name.startsWith("anforderung ") && SynonymKatalog.erkannteArten(name).isNotEmpty())
        ) return true

        return anforderungsText.findAll(text).any { treffer ->
            val rest = text.substring(treffer.range.first).take(280)
            val ende = satzende.find(rest)?.range?.first ?: rest.length
            val abschnitt = rest.take(ende)
            UnterlagenErkennung.angeforderteUnterlagen(abschnitt).isNotEmpty() ||
                treffer.value.matches(Regex("""folgende\s+unterlagen"""))
        }
    }

    fun istGehaltsabrechnung(dokumentName: String, erkannterText: String, pruefeAnforderung: Boolean = true): Boolean {
        if (pruefeAnforderung && istAnforderungsschreiben(dokumentName, erkannterText)) return false

        val text = UnterlagenErkennung.ocrTextNormalisieren(erkannterText)
        val name = UnterlagenErkennung.ocrTextNormalisieren(dokumentName)
        if (SynonymKatalog.passt("Gehaltsabrechnungen", name) ||
            SynonymKatalog.passt("Gehaltsabrechnungen", text.lineSequence().take(6).joinToString(" "))) {
            return true
        }

        return gehaltsMerkmale(text)
    }

    internal fun gehaltsMerkmale(text: String, datumsText: String = text): Boolean {
        val hatBrutto = brutto.containsMatchIn(text)
        val hatNetto = netto.containsMatchIn(text)
        if (!hatBrutto && !hatNetto) return false
        return (hatBrutto && hatNetto && lohnMerkmal.containsMatchIn(text)) ||
            AssistentDatum.abrechnungsmonat("", datumsText) != null
    }
}
