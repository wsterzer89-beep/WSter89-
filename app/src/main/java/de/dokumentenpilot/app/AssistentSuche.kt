package de.dokumentenpilot.app

object AssistentSuche {

    private fun abbruchPruefen() = AssistentFortschritt.abbruchPruefen()

    private val steuerKontext = Regex(
        """(?i)(?:veranlagungszeitraum|veranlagungsjahr|steuerjahr|einkommensteuer\s+f(?:ü|ue)r|f(?:ü|ue)r\s+das\s+jahr)\s*[:=-]?\s*(20\d{2})(?!\d)"""
    )
    private val steuerTitel = Regex(
        """(?i)(?:einkommensteuerbescheid|steuerbescheid|steuererkl(?:ä|ae)rung)\s*[:=-]?\s*(20\d{2})(?!\d)"""
    )
    private val jahrImTitel = Regex("""(?<!\d)(20\d{2})(?!\d)""")

    internal fun steuerjahr(titel: String, text: String): Int? {
        val imInhalt = steuerKontext.findAll(text).map { it.groupValues[1].toInt() }.distinct().toList()
        if (imInhalt.isNotEmpty()) return imInhalt.singleOrNull()
        val inUeberschrift = steuerTitel.findAll(text).map { it.groupValues[1].toInt() }.distinct().toList()
        if (inUeberschrift.isNotEmpty()) return inUeberschrift.singleOrNull()
        val titelNormal = titel.replace('_', ' ').replace('-', ' ')
        steuerKontext.findAll(titelNormal).map { it.groupValues[1].toInt() }.distinct().toList().let {
            if (it.isNotEmpty()) return it.singleOrNull()
        }
        return jahrImTitel.findAll(titel).map { it.groupValues[1].toInt() }.distinct().singleOrNull()
    }

    private fun monatsSchluessel(
        art: String,
        dateiname: String,
        ocr: String
    ): String? {
        val monat = when (art) {
            "Gehaltsabrechnungen" -> AssistentDatum.abrechnungsmonat(dateiname, ocr)
            "Kontoauszüge" -> AssistentDatum.kontoauszugsmonat(dateiname, ocr)
            else -> null
        } ?: return null
        if (art != "Kontoauszüge") return monat.toString()

        // Zwei Konten mit Auszügen desselben Monats sind nicht identisch.
        // Ohne Kontenmetadaten bewusst konservativ auf Monatsbasis deduplizieren.
        val iban = Regex("""(?i)\bDE\d{2}(?:[\s-]?\d{4}){5}\b""")
            .find(ocr)?.value?.replace(Regex("""[^\p{L}\d]"""), "")?.uppercase()
        val auszug = Regex(
            """(?i)\b(?:auszugsnummer|auszug\s*(?:nr\.?|nummer))\s*[:#-]?\s*(\d{1,5})\b"""
        ).find(ocr)?.groupValues?.get(1)
        return "${monat}|${iban ?: "unbekannt"}|${auszug ?: "unbekannt"}"
    }

    private val rentenPerson = Regex("""(?im)^\s*(?:versicherte person|versicherte[rn]?|name)\s*[:=]\s*([\p{L}][\p{L} .'-]{2,65})$""")
    private val titelPerson = Regex("""^[\p{L}][\p{L} .'-]{2,65}$""")

    internal fun aktuelleRentenProPerson(
        dokumente: List<Pair<String, String>>, texte: Map<String, String>, art: String,
        unklar: MutableSet<String>? = null
    ): List<Pair<String, String>> {
        val nachPerson = dokumente.mapNotNull { dokument ->
            val text = texte[dokument.first].orEmpty()
            val name = suchtext(dokument.second)
            val alias = SynonymKatalog.fundstellen(name).firstOrNull { it.first == art }?.second
            val namensRest = alias?.let { name.substring(it.last + 1).replace(jahrImTitel, "").trim() }
            val person = rentenPerson.find(text)?.groupValues?.get(1)
                ?: namensRest?.takeIf(titelPerson::matches) ?: run {
                    unklar?.add(dokument.first)
                    return@mapNotNull null
                }
            val datum = rentenDatum(dokument.second, text)
            Triple(suchtext(person), datum, dokument)
        }.groupBy { it.first }
        if (nachPerson.size > 2) {
            unklar?.addAll(dokumente.map { it.first })
            return emptyList()
        }
        return nachPerson.values.mapNotNull { belege ->
            val eindeutig = when {
                belege.size == 1 -> belege.single()
                belege.any { it.second == null } -> null
                else -> {
                    val neuestes = belege.maxOf { checkNotNull(it.second) }
                    belege.singleOrNull { it.second == neuestes }
                }
            }
            if (eindeutig == null) unklar?.addAll(belege.map { it.third.first })
            eindeutig?.third
        }
    }

    private val rentenDatumsfeld = Regex(
        """(?im)^\h*(?:datum|ausstellungsdatum|erstellt am|stand(?: der information)?)\h*[:=]?\h*([^\r\n]{1,60})"""
    )

    private fun rentenDatum(titel: String, text: String): Int? {
        val ausstellung = rentenDatumsfeld.findAll(text).mapNotNull { feld ->
            AssistentDatum.datumAusText(feld.groupValues[1])
        }.distinct().toList()
        if (ausstellung.isNotEmpty()) return ausstellung.singleOrNull()
        val titelJahr = jahrImTitel.findAll(titel).map { it.value.toInt() }.distinct().singleOrNull() ?: return null
        return AssistentDatum.datumAusText(titel) ?: titelJahr * 100
    }

    fun unterlagenZusammenstellen(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        anforderungen: List<UnterlagenAnforderung>,
        anforderungsschreiben: MutableMap<String, Boolean> = mutableMapOf(),
        erkannteArten: MutableMap<String, Set<String>> = mutableMapOf(),
        geprueft: (Pair<String, String>) -> Unit = {},
        kandidat: (Pair<String, String>) -> Unit = {},
        unklareRenten: MutableSet<String>? = null
    ): List<Pair<String, String>> {
        val ergebnis = mutableListOf<Pair<String, String>>()
        val verwendeteIds = mutableSetOf<String>()

        val eindeutigeDokumente = dokumente.distinctBy { it.first }
        val merkmale = mutableMapOf<String, DokumentKlassifikation.Merkmale>()
        val klassifikation = mutableMapOf<Pair<String, String>, Boolean>()
        for (anforderung in anforderungen) {
            val art = SynonymKatalog.kanonischeArt(anforderung.dokumentenart) ?: anforderung.dokumentenart
            val namensWoerter = anforderung.namensFilter?.let(ChecklistenZuordnung::suchwoerter)
            val istGehaltsabrechnung = art == "Gehaltsabrechnungen"
            val neuesteZuerst = anforderung.neuesteZuerst || istGehaltsabrechnung
            val istMonatsdokument = istGehaltsabrechnung ||
                art == "Kontoauszüge"
            val kandidaten = eindeutigeDokumente.filter { dokument ->
                abbruchPruefen()
                try {
                    val ocr = ocrTexte[dokument.first] ?: ""

                    val istAnforderung = !DokumentKlassifikation.istRentenArt(art) && anforderungsschreiben.getOrPut(dokument.first) {
                        UnterlagenSuche.istAnforderungsschreiben(dokument.second, ocr)
                    }
                    if (istAnforderung) return@filter false
                    val passt = klassifikation.getOrPut(dokument.first to art) {
                        merkmale.getOrPut(dokument.first) {
                            DokumentKlassifikation.Merkmale(dokument.second, ocr)
                        }.passt(art)
                    }
                    if (!passt) return@filter false

                    val passtZumJahr = if (anforderung.jahr == null) {
                        true
                    } else if (
                        !istMonatsdokument &&
                        art != "Steuerbescheid" &&
                       art != "Steuererklärung"
                    ) {
                        AssistentDatum.dokumentMonat(dokument.second, ocr)?.div(100) == anforderung.jahr
                    } else if (
                        (art == "Steuerbescheid" ||
                                                   art == "Steuererklärung")
                    ) {
                        steuerjahr(dokument.second, ocr) == anforderung.jahr
                    } else {
                        val monat = if (
                            art == "Gehaltsabrechnungen"
                        ) {
                            AssistentDatum.abrechnungsmonat(
                                dokument.second, ocr
                            )
                        } else {
                            AssistentDatum.kontoauszugsmonat(
                                dokument.second, ocr
                            )
                        }

                        monat != null &&
                            monat / 100 == anforderung.jahr
                    }

                    val passtZumZeitraum = if (anforderung.monatVon == null || anforderung.monatBis == null) {
                        true
                    } else {
                        val monat = when (art) {
                            "Gehaltsabrechnungen" -> AssistentDatum.abrechnungsmonat(dokument.second, ocr)
                            "Kontoauszüge" -> AssistentDatum.kontoauszugsmonat(dokument.second, ocr)
                            else -> AssistentDatum.dokumentMonat(dokument.second, ocr)
                        }
                        monat != null && monat in anforderung.monatVon..anforderung.monatBis
                    }
                    val passtZumNamen = namensWoerter == null || (namensWoerter.isNotEmpty() &&
                        ChecklistenZuordnung.suchwoerter(dokument.second + " " + ocr).containsAll(namensWoerter))
                    passtZumJahr && passtZumZeitraum && passtZumNamen
                } finally { geprueft(dokument) }
            }

            fun monatVon(dokument: Pair<String, String>): Int? {
                val ocr = ocrTexte[dokument.first] ?: ""
                return when (art) {
                    "Gehaltsabrechnungen" -> AssistentDatum.abrechnungsmonat(dokument.second, ocr)
                    "Kontoauszüge" -> AssistentDatum.kontoauszugsmonat(dokument.second, ocr)
                    "Renteninformation", "Rentenbescheid" -> rentenDatum(dokument.second, ocr)
                    else -> AssistentDatum.dokumentMonat(dokument.second, ocr)
                }
            }
            val sortiert = if (neuesteZuerst) {
                kandidaten.sortedByDescending { monatVon(it) ?: 0 }
            } else kandidaten

            val ausgewaehlt = if (neuesteZuerst && istMonatsdokument) {
                val monate = mutableSetOf<String>()
                val mitMonat = sortiert.filter { dokument ->
                    val schluessel = monatsSchluessel(
                        art,
                        dokument.second,
                        ocrTexte[dokument.first].orEmpty()
                    )
                    schluessel != null && monate.add(schluessel)
                }
                // Für Kontoauszüge ohne erkannten Monat bei der bisherigen Vorauswahl bleiben.
                if (mitMonat.isEmpty() && !istGehaltsabrechnung) sortiert else mitMonat
            } else sortiert

            val nachPerson = if (anforderung.mehrerePersonen && DokumentKlassifikation.istRentenArt(art)) {
                val unklar = mutableSetOf<String>()
                val eindeutig = aktuelleRentenProPerson(ausgewaehlt, ocrTexte, art, unklar)
                unklareRenten?.addAll(unklar)
                eindeutig + ausgewaehlt.filter { it.first in unklar }
            } else null
            val begrenzt = nachPerson?.let { belege ->
                anforderung.anzahl?.let { belege.take(it.coerceAtLeast(0)) } ?: belege
            } ?: anforderung.anzahl?.let {
                ausgewaehlt.take(it.coerceAtLeast(0))
            } ?: if (neuesteZuerst && !istMonatsdokument && anforderung.monatVon == null) {
                ausgewaehlt.take(1)
            } else ausgewaehlt

            for (dokument in begrenzt) {
                abbruchPruefen()
                kandidat(dokument)
                if (verwendeteIds.add(dokument.first)) {
                    ergebnis.add(dokument)
                }
            }
        }

        return ergebnis
    }


    fun fehlendeUnterlagen(
        inhalt: List<Pair<String, String>>,
        archiv: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        anforderung: UnterlagenAnforderung,
        anforderungsschreiben: MutableMap<String, Boolean> = mutableMapOf(),
        erkannteArten: MutableMap<String, Set<String>> = mutableMapOf(),
        geprueft: (Pair<String, String>) -> Unit = {},
        kandidat: (Pair<String, String>) -> Unit = {}
    ): List<Pair<String, String>> {
        val vorhanden = unterlagenZusammenstellen(inhalt, ocrTexte, listOf(anforderung), anforderungsschreiben, erkannteArten, geprueft)
        val anzahl = anforderung.anzahl?.minus(vorhanden.size)
        if (anzahl != null && anzahl <= 0) return emptyList()

        val vorhandeneIds = inhalt.map { it.first }.toSet()
        val vorhandeneSchluessel = if (anforderung.neuesteZuerst ||
            anforderung.dokumentenart == "Gehaltsabrechnungen"
        ) vorhanden.mapNotNull { dokument ->
            monatsSchluessel(
                anforderung.dokumentenart,
                dokument.second,
                ocrTexte[dokument.first].orEmpty()
            )
        }.toSet() else emptySet()
        return unterlagenZusammenstellen(
            archiv.filter { dokument ->
                dokument.first !in vorhandeneIds && (vorhandeneSchluessel.isEmpty() || monatsSchluessel(
                    anforderung.dokumentenart,
                    dokument.second,
                    ocrTexte[dokument.first].orEmpty()
                ) !in vorhandeneSchluessel)
            },
            ocrTexte,
            listOf(anforderung.copy(anzahl = anzahl)), anforderungsschreiben, erkannteArten, geprueft, kandidat
        )
    }

    fun dokumenteNachTypFinden(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        dokumentTyp: String
    ): List<Pair<String, String>> {
        return dokumente.filter { dokument ->
            val dateiname = dokument.second
            val ocrText = ocrTexte[dokument.first] ?: ""
            DokumentTypErkennung.erkennen(
                "$dateiname\n$ocrText"
            ) == dokumentTyp
        }
    }


    fun gehaltsabrechnungenFinden(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>
    ): List<Pair<String, String>> {
        return dokumente.filter { dokument ->
            UnterlagenSuche.istGehaltsabrechnung(
                dokument.second,
                ocrTexte[dokument.first] ?: ""
            )
        }.sortedWith(
            compareByDescending<Pair<String, String>> { dokument ->
                AssistentDatum.abrechnungsmonat(
                    dokument.second,
                    ocrTexte[dokument.first] ?: ""
                ) ?: 0
            }
        )
    }

    fun neuesteUnterschiedlicheAbrechnungen(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        anzahl: Int
    ): List<Pair<String, String>> {
        return unterlagenZusammenstellen(
            dokumente, ocrTexte,
            listOf(UnterlagenAnforderung("Gehaltsabrechnungen", anzahl, true))
        )
    }

    fun passtZurAnforderung(art: String, name: String, ocr: String): Boolean =
        DokumentKlassifikation.passt(art, name, ocr)

    fun ocrSuchePasst(name: String, ocr: String, suche: String): Boolean =
        Suchanfrage(suche).passt(name, ocr)

    internal class Suchanfrage(suche: String) {
        private val anfrage = suchtext(suche)
        private val woerter = ChecklistenZuordnung.suchwoerter(anfrage)
        private val art = SynonymKatalog.erkannteArten(suche).singleOrNull()
        private val nurArt = art != null && SynonymKatalog.kanonischeArt(suche) == art
        private val anforderung = if (art != null && !nurArt)
            UnterlagenErkennung.anforderungenErkennen(suche).singleOrNull() else null
        private val monate = anforderung?.let(UnterlagenMonate::erwartet).orEmpty()
        private val einzelmonat = if (anforderung != null) AssistentDatum.datumAusText(suche) else null
        private val monatswort = if (anforderung != null) AssistentDatum.monatOhneJahr(suche) else null
        private val jahr = anforderung?.jahr?.takeIf { art == "Steuerbescheid" || art == "Steuererklärung" }

        fun titelPasst(name: String): Boolean = anfrage.isNotEmpty() && anfrage in suchtext(name)

        fun passt(name: String, ocr: String): Boolean {
            if (anfrage.isEmpty()) return false
            if (titelPasst(name)) return true
            return restPasst(name, ocr)
        }

        fun restPasst(name: String, ocr: String): Boolean {
            if (art != null) {
                if (nurArt) return passtZurAnforderung(art, name, ocr)
                if (monate.isNotEmpty() || einzelmonat != null || monatswort != null || jahr != null) {
                    if (!passtZurAnforderung(art, name, ocr)) return false
                    if (jahr != null) return steuerjahr(name, ocr) == jahr
                    val abdeckung = UnterlagenMonate.dokument(art, name, ocr)
                    return when {
                        monate.isNotEmpty() -> abdeckung.any { it in monate }
                        einzelmonat != null -> einzelmonat in abdeckung
                        else -> abdeckung.any { it % 100 == monatswort }
                    }
                }
            }
            val index = "${suchtext(name)} ${suchtext(ocr)}"
            if (anfrage in index) return true
            val indexWoerter = ChecklistenZuordnung.suchwoerter(index).toSet()
            return woerter.isNotEmpty() && woerter.all { gesucht ->
                gesucht in indexWoerter || gesucht.length >= 6 && gesucht.all(Char::isLetter) &&
                    indexWoerter.any { kandidat -> einfacheAbweichung(gesucht, kandidat) }
            }
        }
    }

    private val dateiendung = Regex("""(?i)\.(?:pdf|jpe?g|png)$""")
    private val titelTrenner = Regex("""[\s_-]+""")
    private fun suchtext(text: String): String = SynonymKatalog.normalisieren(
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
    ).replace(dateiendung, "").replace(titelTrenner, " ").trim()

    private fun einfacheAbweichung(suche: String, wort: String): Boolean {
        if (kotlin.math.abs(suche.length - wort.length) > 1 || wort.firstOrNull() != suche.first()) return false
        val kurz = if (suche.length <= wort.length) suche else wort
        val lang = if (suche.length <= wort.length) wort else suche
        val index = kurz.indices.firstOrNull { kurz[it] != lang[it] } ?: return true
        if (lang.length != kurz.length) return kurz.substring(index) == lang.substring(index + 1)
        if (kurz.substring(index + 1) == lang.substring(index + 1)) return true
        return index + 1 < kurz.length && kurz[index] == lang[index + 1] && kurz[index + 1] == lang[index] &&
            kurz.substring(index + 2) == lang.substring(index + 2)
    }

    fun assistentTreffer(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        anfrage: AssistentAnfrage,
        geprueft: (Pair<String, String>) -> Unit = {},
        kandidat: (Pair<String, String>) -> Unit = {},
        unklareRenten: MutableSet<String>? = null
    ): List<Pair<String, String>> {
        val erkannteAnforderungen = UnterlagenErkennung.anforderungenErkennen(anfrage.beschreibung)
        if (erkannteAnforderungen.isNotEmpty()) {
            // Jede Dokumentenart besitzt ihre eigene Mengen- und Jahresangabe.
            val angepasst = erkannteAnforderungen.map { anforderung ->
                if (erkannteAnforderungen.size == 1 &&
                    anforderung.dokumentenart == anfrage.dokumentTyp
                ) anforderung.copy(
                    anzahl = anforderung.anzahl ?: anfrage.anzahl,
                    neuesteZuerst = anforderung.neuesteZuerst ||
                        Regex("""\b(?:letzte|letzten|neueste|neuesten)\b""")
                            .containsMatchIn(anfrage.beschreibung.lowercase())
                ) else anforderung
            }
            return unterlagenZusammenstellen(dokumente, ocrTexte, angepasst, geprueft = geprueft, kandidat = kandidat,
                unklareRenten = unklareRenten)
        }
        val treffer = freieSuche(dokumente, ocrTexte, anfrage.beschreibung, geprueft, kandidat)
        return anfrage.anzahl?.let { treffer.take(it.coerceAtLeast(0)) } ?: treffer
    }

    fun freieSuche(
        dokumente: List<Pair<String, String>>,
        ocrTexte: Map<String, String>,
        suchanfrage: String,
        geprueft: (Pair<String, String>) -> Unit = {},
        kandidat: (Pair<String, String>) -> Unit = {}
    ): List<Pair<String, String>> {
        val ignorieren = setOf(
            "zeige", "zeig", "mir", "meine", "meinen", "mein",
            "suche", "finde", "bitte", "die", "der", "das",
            "den", "dem", "von", "vom", "aus", "für", "alle", "letzten", "neueste", "neuesten",
            "letzte", "dokumente", "unterlagen", "dokument"
        )

        val woerter = UnterlagenErkennung.ocrTextNormalisieren(suchanfrage)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 && it !in ignorieren }

        if (woerter.isEmpty()) return emptyList()

        val gehaltsbegriffe = UnterlagenErkennung.gehaltsbegriffe
        val suchtGehaltsabrechnungen = woerter.any { it in gehaltsbegriffe }

        if (suchtGehaltsabrechnungen) {
            val menge = UnterlagenErkennung.anforderungenErkennen(suchanfrage)
                .firstOrNull { it.dokumentenart == "Gehaltsabrechnungen" }
                ?: return emptyList()
            val restlicheWoerter = woerter.filterNot { wort ->
                wort in gehaltsbegriffe ||
                    (menge.anzahl != null && (
                        UnterlagenErkennung.zahlen[wort] == menge.anzahl ||
                            wort in setOf("monate", "monaten", "monat")
                    ))
            }
            return dokumente.filter { dokument ->
                abbruchPruefen()
                val name = dokument.second
                val ocrText = ocrTexte[dokument.first] ?: ""
                val inhalt = UnterlagenErkennung.ocrTextNormalisieren("$name $ocrText")

                (UnterlagenSuche.istGehaltsabrechnung(
                    name, ocrText
                ) && restlicheWoerter.all { wort -> inhalt.contains(wort) }).also { geprueft(dokument) }
            }.sortedByDescending { dokument ->
                AssistentDatum.abrechnungsmonat(
                    dokument.second,
                    ocrTexte[dokument.first] ?: ""
                ) ?: 0
            }
        }

        val synonymGruppen = woerter.map { wort ->
            DokumentTypErkennung.suchSynonyme(wort).map(::suchtext)
        }
        val allgemeineTypen = DokumentTypErkennung.passendeTypen(suchanfrage) -
            setOf("RECHNUNG", "VERTRAG", "BESCHEID")
        val typTreffer = mutableListOf<Pair<String, String>>()
        val treffer = dokumente.mapNotNull { dokument ->
            abbruchPruefen()
            val titel = suchtext(dokument.second)
            val index = "$titel ${suchtext(ocrTexte[dokument.first].orEmpty())}"
            val passt = synonymGruppen.all { gruppe -> gruppe.any { it in index } }
            geprueft(dokument)
            if (!passt) return@mapNotNull null
            if (allgemeineTypen.isNotEmpty() &&
                DokumentTypErkennung.passendeTypen(index).any { it in allgemeineTypen }
            ) typTreffer.add(dokument)
            dokument to woerter.count { it in titel }
        }
        val auswahl = if (typTreffer.isNotEmpty()) typTreffer else treffer.sortedByDescending { it.second }.map { it.first }
        auswahl.forEach(kandidat)
        return auswahl
    }

}
