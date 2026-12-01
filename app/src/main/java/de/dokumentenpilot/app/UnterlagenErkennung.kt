package de.dokumentenpilot.app


data class UnterlagenAnforderung(
    val dokumentenart: String,
    val anzahl: Int?,
    val neuesteZuerst: Boolean,
    val jahr: Int? = null,
    val monatVon: Int? = null,
    val monatBis: Int? = null,
    val namensFilter: String? = null,
    val id: String? = null,
    val titel: String? = null,
    val beschreibung: String? = null,
    val pflicht: Boolean = true,
    val relativeMonate: Int? = null,
    val ersatzBezugsdatum: Boolean = false,
    val mehrerePersonen: Boolean = false
) {
    val schluessel: String get() = id ?: dokumentenart
    val anzeigeTitel: String get() = titel ?: dokumentenart
}

object UnterlagenErkennung {

    internal val gehaltsbegriffe: List<String> =
        SynonymKatalog.familien.getValue("Gehaltsabrechnungen").toList()

    internal fun ocrTextNormalisieren(text: String): String =
        SynonymKatalog.normalisieren(text)

    internal val zahlen = mapOf(
        "ein" to 1, "eine" to 1, "einen" to 1,
        "zwei" to 2, "drei" to 3, "vier" to 4,
        "fünf" to 5, "fuenf" to 5, "sechs" to 6, "sieben" to 7,
        "acht" to 8, "neun" to 9, "zehn" to 10,
        "elf" to 11, "zwölf" to 12, "zwoelf" to 12
    )

    private val zahl = """(?:\d{1,2}|${zahlen.keys.joinToString("|")})"""
    private val mengeDavor = Regex(
        """\b(?:(?:die\s+)?letzten?\s+)?($zahl)\b(?:\s+[^\s\d]+){0,2}\s*$"""
    )
    private val mengeDanach = Regex(
        """\b(?:der\s+)?letzten?\s+($zahl)\s+(?:monate?n?|jahre?n?|wochen?|dokumente?|nachweise?|auszüge?|abrechnungen?)\b"""
    )

    // Explizite Mengen in Klammern oder nach dem Dokumentnamen.
    // Monatsangaben werden nur als Anzahl bei monatlichen Gehaltsnachweisen verwendet.
    private val periodenZahlen = buildMap<String, Int> {
        zahlen.forEach { (wort, wert) -> put(ocrTextNormalisieren(wort), wert) }
        listOf(
            "one two three four five six seven eight nine ten",
            "un deux trois quatre cinq six sept huit neuf dix",
            "uno dos tres cuatro cinco seis siete ocho nueve diez",
            "jeden dwa trzy cztery pięć sześć siedem osiem dziewięć dziesięć",
            "один два три четыре пять шесть семь восемь девять десять",
            "bir iki üç dört beş altı yedi sekiz dokuz on",
            "один два три чотири п’ять шість сім вісім дев’ять десять",
            "واحد اثنان ثلاثة أربعة خمسة ستة سبعة ثمانية تسعة عشرة"
        ).forEach { reihe ->
            reihe.split(' ').forEachIndexed { index, wort ->
                put(ocrTextNormalisieren(wort), index + 1)
            }
        }
    }
    private val periodenZahl = """(?:\d{1,2}|${periodenZahlen.keys.joinToString("|") { Regex.escape(it) }})"""
    private fun periodenAnzahl(treffer: MatchResult?): Int? =
        treffer?.groupValues?.get(1)?.let { it.toIntOrNull() ?: periodenZahlen[it] }

    private val monatsMenge = Regex(
        """(?<![\p{L}\p{N}])($periodenZahl)\s+(?:monate?n?|months?|mois|meses|miesiące|miesięcy|месяц(?:а|ев)?|ay|місяц(?:і|ів|ь)|أشهر|شهور)(?!\p{L})"""
    )

    private val jahresMenge = Regex(
        """(?<![\p{L}\p{N}])($periodenZahl)\s+(?:jahre?n?|years?|ans|années|años|lat|lata|года|лет|yıl|роки|років|سنوات|أعوام)(?!\p{L})"""
    )

    private val jahresliste = Regex("""^\s*[:(-]?\s*((?:20\d{2}\s*(?:,\s*|und\s+|and\s+))+20\d{2})\b""")
    private val jahrZahl = Regex("""20\d{2}""")
    private val jahresRelativ = Regex("""\b(?:des\s+)?(?:letzten|vorigen|vergangenen)\s+jahres\b""")
    private val monatMitRelativjahr = Regex("""^\s*(?:fuer\s+|vom?\s+)?([\p{L}.]+)\s+(?:des\s+)?(?:letzten|vorigen|vergangenen)\s+jahres\b""")
    private val personNachArt = Regex("""^\s*(?:fuer|von)\s+([\p{L}][\p{L} .'-]{1,65})$""")
    private val rentenSuchname = Regex("""^[\p{L}][\p{L} '’-]{1,65}(?:\.pdf)?$""")
    private val rentenZusatzWoerter = Regex(
        """\b(?:aktuell\p{L}*|ein|einreichen|bitte|auch|noch|erforderlich|benoetigt|nachreichen|vorlegen|von|fuer|beide\p{L}*|letzte\p{L}*|vorhanden|fehlt|fehlen|optional|spaeter|jahr\p{L}*|und|oder)\b"""
    )
    private val beidePersonen = Regex("""\b(?:von ihnen beiden|von beiden personen|(?:fuer |fur )?beide[nr]? (?:antragsteller|personen))\b""")

    internal fun schreibenErkennen(text: String, ersatzBezug: java.time.YearMonth): List<UnterlagenAnforderung> {
        val abschnitte = listenabschnitte(text)
        if (abschnitte.isEmpty()) return anforderungenErkennen(text, ersatzBezug)
        val bezug = UnterlagenMonate.bezug(text)
        val bereits = mutableSetOf<String>()
        return abschnitte.flatMap { original ->
            val normal = ocrTextNormalisieren(original)
            val nichtPflicht = bedingteUnterlagen.containsMatchIn(normal) || spaetereUnterlagen.containsMatchIn(normal)
            val abschnitt = if (bezug == null) original else
                "Datum: 01.${bezug.monthValue}.${bezug.year}\n$original"
            anforderungenErkennen(abschnitt, ersatzBezug).map { anforderung ->
                val basis = anforderung.schluessel
                val id = if (bereits.add(basis)) anforderung.id else {
                    val signatur = "$basis:${anforderung.jahr}:${anforderung.monatVon}:${anforderung.monatBis}:${anforderung.anzahl}:${anforderung.namensFilter}"
                    if (!bereits.add(signatur)) return@map null
                    signatur
                }
                anforderung.copy(id = id, pflicht = anforderung.pflicht && !nichtPflicht)
            }.filterNotNull()
        }
    }

    fun anforderungenErkennen(text: String, ersatzBezug: java.time.YearMonth? = null): List<UnterlagenAnforderung> {
        val schreibdatum = UnterlagenMonate.bezug(text)
        val bezug = schreibdatum ?: ersatzBezug?.takeUnless {
            Regex("""(?im)^\s*(?:schreibdatum|datum|stand)\s*[:=]?\s*\d""").containsMatchIn(text.take(2000))
        }
        val inhalt = ocrTextNormalisieren(text).replace(Regex("""\b(?:mind|min)\.\s*"""), "mindestens ")
        val fundstellen = SynonymKatalog.fundstellen(inhalt).distinctBy { it.first }
        val trennzeichen = Regex("""[;•]|[.!?](?:\s|$)""")

        return fundstellen.flatMap { (art, fundstelle) ->
            val position = fundstelle.first
            val vorherigesEnde = fundstellen.map { it.second.last }
                .filter { it < position }.maxOrNull()?.plus(1) ?: 0
            val naechsterAnfang = fundstellen.map { it.second.first }
                .filter { it > position }.minOrNull() ?: inhalt.length

            val davor = inhalt.substring(maxOf(vorherigesEnde, position - 90), position)
                .split(trennzeichen).last().replace(Regex("""\s+"""), " ")
            val danach = inhalt.substring(
                fundstelle.last + 1, minOf(naechsterAnfang, fundstelle.last + 141)
            ).split(trennzeichen, limit = 2).first().replace(Regex("""\s+"""), " ")
            val treffer = mengeDavor.find(davor)
            val zahlwort = treffer?.groupValues?.get(1)
            val anzahlDavor = zahlwort?.toIntOrNull() ?: zahlen[zahlwort]
            val mengenNachher = mengeDanach.find(danach)
            val nachherWort = mengenNachher?.groupValues?.get(1)
            val anzahlNachher = nachherWort?.toIntOrNull() ?: zahlen[nachherWort]
            val monatsAnzahl = if (art in setOf("Gehaltsabrechnungen", "Kontoauszüge", "Einkommensnachweis"))
                periodenAnzahl(monatsMenge.find(danach)) else null
            val jahresAnzahl = if (art in setOf("Steuererklärung", "Steuerbescheid", "Jahresabschluss"))
                periodenAnzahl(jahresMenge.find(danach)) else null
            val anzahl = (anzahlNachher ?: monatsAnzahl ?: jahresAnzahl ?: anzahlDavor)?.takeIf { it in 1..24 }
            val neueste = mengenNachher != null || monatsAnzahl != null || jahresAnzahl != null ||
                treffer?.let { Regex("""\bletzten?\b""").containsMatchIn(it.value) } == true

            val jahresTreffer = Regex(
                """(?i)\b(?:aus|für|fuer|von|im|jahr|steuerjahr|veranlagungsjahr)\s+(?:dem\s+|das\s+)?(?:jahr\s+|steuerjahr\s+|veranlagungsjahr\s+)?(?<jahr>20\d{2})\b"""
            ).find(danach)

            val relativ = monatsAnzahl?.takeIf { it in 1..24 && Regex("""\b(?:letzten?|vergangenen?|last|past)\b""").containsMatchIn(danach) }
            val monatRelativ = monatMitRelativjahr.find(danach)?.groupValues?.get(1)
                ?.let(AssistentDatum::monatOhneJahr)
            val ausdruecklich = MonatsZeitraum.erkennen(danach)
                ?: if (bezug != null && monatRelativ != null) {
                    val schluessel = (bezug.year - 1) * 100 + monatRelativ
                    schluessel..schluessel
                } else null
            val zeitraum = ausdruecklich
                ?: if (bezug != null && relativ != null) UnterlagenMonate.letzte(relativ, bezug) else null
            val aktuell = Regex("""\b(?:aktuelle[nrms]?|aktuellste[nrms]?|letzte[nrms]?|neueste[nrms]?|latest|most recent)\b""")
                .let { it.containsMatchIn(davor.takeLast(28)) || it.containsMatchIn(danach.take(32)) }
            val kalenderjahr = jahresTreffer?.groups?.get("jahr")?.value?.toIntOrNull()
                ?: Regex("""^\s*[:(-]?\s*(20\d{2})\b""").find(danach)?.groupValues?.get(1)?.toIntOrNull()
            val monate = zeitraum?.let { UnterlagenMonate.bereich(it.first, it.last).size }
            val jahre = if (art in setOf("Steuerbescheid", "Steuererklärung", "Lohnsteuerbescheinigung")) {
                jahresliste.find(danach)?.groupValues?.get(1)?.let { jahresangabe ->
                    jahrZahl.findAll(jahresangabe).map { it.value.toInt() }.distinct().toList()
                }.orEmpty()
            } else emptyList()
            val anforderung = UnterlagenAnforderung(
                dokumentenart = art,
                anzahl = monate?.takeIf { it > 0 } ?: anzahl,
                neuesteZuerst = neueste || aktuell,
                jahr = if (zeitraum == null && relativ == null) kalenderjahr else null,
                relativeMonate = relativ ?: if (monatRelativ != null && bezug == null) 1 else null,
                ersatzBezugsdatum = schreibdatum == null && bezug != null &&
                    (relativ != null && ausdruecklich == null || monatRelativ != null && jahresRelativ.containsMatchIn(danach)),
                monatVon = zeitraum?.first,
                monatBis = zeitraum?.last,
                namensFilter = Regex("""\b(?:person|arbeitgeber|kontoinhaber|arbeitnehmer|bank|kreditgeber|vertragsinhaber)\s*[:=]\s*["„]([^"“”]{2,100})["“”]""")
                    .findAll(danach).map { it.groupValues[1].trim() }.joinToString(" ").ifBlank {
                        if (art in setOf("Renteninformation", "Rentenbescheid") &&
                            !beidePersonen.containsMatchIn(danach)) {
                            val zusatz = danach.trim()
                            personNachArt.matchEntire(zusatz)?.groupValues?.get(1)?.trim()
                                ?: zusatz.removeSuffix(".pdf").takeIf {
                                    davor.isBlank() && rentenSuchname.matches(zusatz) &&
                                        !rentenZusatzWoerter.containsMatchIn(zusatz)
                                }
                        } else null
                    },
                mehrerePersonen = beidePersonen.containsMatchIn(davor + " " + danach),
                pflicht = !Regex("""\b(?:optional|gegebenenfalls|ggf|falls|sofern|bei bedarf|folgt spaeter|if applicable)\b""")
                    .containsMatchIn(davor.takeLast(28) + " " + danach.take(75))
            )
            if (jahre.isEmpty()) listOf(anforderung)
            else jahre.map { jahr -> anforderung.copy(jahr = jahr, anzahl = 1,
                id = "$art:$jahr", titel = "$art $jahr") }
        }
    }

    data class Listenpunkt(
        val original: String,
        val anforderungen: List<UnterlagenAnforderung>,
        val bedingt: Boolean,
        val spaeter: Boolean,
        val alternative: Boolean = false
    )

    private fun listenmarker(muster: String): Regex =
        Regex("""(?<![\p{L}\p{M}\p{N}_])(?:$muster)(?![\p{L}\p{M}\p{N}_])""")

    fun alternativeErfuellt(punkt: Listenpunkt, trefferAnzahl: (UnterlagenAnforderung) -> Int): Boolean =
        einfacheAlternative(punkt) && punkt.anforderungen.any {
            trefferAnzahl(it) >= (it.anzahl ?: 1)
        }

    // Eindeutige UND-Gruppen innerhalb einer ODER-Alternative.
    // Keine Interpretation von Klammern, Mengen oder unbekannten Zusätzen.
    fun alternativeGruppen(punkt: Listenpunkt): List<List<UnterlagenAnforderung>>? {
        if (!punkt.alternative || punkt.bedingt || punkt.spaeter) return null
        val normal = ocrTextNormalisieren(punkt.original)
        // An ODER separator inside a recognized document alias is not a logical operator.
        val fundstellen = SynonymKatalog.fundstellen(normal).map { it.second }
        val trenner = Regex("""\s+(?:oder|or|ou|o|lub|albo|или|veya|або|أو)\s+""")
        val grenzen = trenner.findAll(normal).filter { match ->
            fundstellen.none { range -> match.range.first >= range.first && match.range.last <= range.last }
        }.toList()
        val gruppen = buildList {
            var start = 0
            for (grenze in grenzen) {
                add(normal.substring(start, grenze.range.first))
                start = grenze.range.last + 1
            }
            add(normal.substring(start))
        }
        if (gruppen.size < 2) return null
        val ergebnis = gruppen.map { gruppe ->
            run {
                val aliasBereiche = SynonymKatalog.fundstellen(gruppe).map { it.second }
                val und = Regex("""\s+(?:(?:und|and|et|y|i|и|ve|і|та)\s+|و\s*)""")
                buildList {
                    var start = 0
                    for (match in und.findAll(gruppe)) {
                        if (aliasBereiche.any { match.range.first >= it.first && match.range.last <= it.last }) {
                            continue
                        }
                        add(gruppe.substring(start, match.range.first))
                        start = match.range.last + 1
                    }
                    add(gruppe.substring(start))
                }
            }.map { teil ->
                val arten = SynonymKatalog.familien.filterValues { aliases ->
                    aliases.any { ocrTextNormalisieren(it) == teil.trim() }
                }.keys
                val art = arten.singleOrNull() ?: return null
                punkt.anforderungen.singleOrNull { it.dokumentenart == art }
                    ?: anforderungenErkennen(teil.trim()).singleOrNull { it.dokumentenart == art }
                    ?: return null
            }
        }
        if (!ergebnis.flatten().map { it.dokumentenart }.toSet().containsAll(punkt.anforderungen.map { it.dokumentenart })) return null
        return ergebnis
    }

    fun alternativeGruppenErfuellt(punkt: Listenpunkt, trefferAnzahl: (UnterlagenAnforderung) -> Int): Boolean =
        alternativeGruppen(punkt)?.any { gruppe ->
            gruppe.all { trefferAnzahl(it) >= (it.anzahl ?: 1) }
        } == true

    // Nur eindeutige reine Oder-Alternativen ohne weitere Bedingungen automatisch bewerten.
    fun einfacheAlternative(punkt: Listenpunkt): Boolean {
        if (!punkt.alternative || punkt.bedingt || punkt.spaeter || punkt.anforderungen.size < 2) return false
        val normal = ocrTextNormalisieren(punkt.original)
        val teile = normal.split(Regex("""\s+(?:oder|or|ou|o|lub|albo|или|veya|або|أو)\s+"""))
        if (teile.size != punkt.anforderungen.size) return false
        return teile.zip(punkt.anforderungen).all { (teil, anforderung) ->
            // Keine zusätzlichen unbekannten Anforderungen oder gemischten Verknüpfungen.
            SynonymKatalog.familien.getValue(anforderung.dokumentenart).any {
                ocrTextNormalisieren(it) == teil.trim()
            }
        }
    }

    // Nur explizit strukturierte Listen; freie Suchanfragen bleiben unverändert.
    private fun listenabschnitte(text: String): List<String> {
        val marker = Regex("""^\s*(?:[•●▪☐☑□✓✔]\s*|(?:[–-]|\d{1,2}[.)])\s+)""")
        val spaltentrenner = Regex("""(?:\t+| {3,})(?=[•●▪☐☑□✓✔]|\d{1,2}[.)]\s)""")
        val punkte = mutableListOf<StringBuilder>()
        var aktuell: StringBuilder? = null
        for (zeile in text.lineSequence().flatMap { spaltentrenner.splitToSequence(it) }) {
            if (marker.containsMatchIn(zeile)) {
                aktuell = StringBuilder(zeile.replaceFirst(marker, "").trim())
                punkte.add(aktuell)
            } else if (zeile.isBlank()) {
                // OCR kann innerhalb eines Listenpunkts leere Blocktrenner erzeugen.
                // Ein eingerückter Folgeabsatz darf den Punkt fortsetzen.
                aktuell?.append("\n")
            } else {
                if (aktuell?.endsWith("\n") == true && zeile.firstOrNull()?.isWhitespace() != true) {
                    aktuell = null
                } else {
                    aktuell?.append("\n")?.append(zeile.trim())
                }
            }
        }
        return if (punkte.size < 2) emptyList() else punkte.map { it.toString().trim() }.filter { it.isNotBlank() }
    }

    private val bedingteUnterlagen = listenmarker("""ggf|gegebenenfalls|falls|bei bedarf|bei bestandsobjekten|if applicable|if required|si nécessaire|le cas échéant|si procede|si es necesario|w razie potrzeby|jeśli dotyczy|при необходимости|если применимо|gerektiğinde|varsa|за потреби|якщо застосовно|عند الحاجة|إن وجد""")
    private val spaetereUnterlagen = listenmarker("""folgt spaeter|wird nachgereicht|to follow|provided later|à fournir ultérieurement|sera fourni ultérieurement|se entregará más adelante|pendiente de entrega|zostanie dostarczone później|будет предоставлено позже|daha sonra sunulacak|буде надано пізніше|سيقدم لاحقًا|يقدم لاحقا""")
    private val alternativeUnterlagen = listenmarker("""alternativ|oder|alternatively|or|ou|o|lub|albo|или|veya|або|أو""")

    fun listenpunkteErkennen(text: String): List<Listenpunkt> =
        listenabschnitte(text).map { original ->
            val normal = ocrTextNormalisieren(original)
            val punkt = Listenpunkt(original, anforderungenErkennen(original),
                bedingteUnterlagen.containsMatchIn(normal), spaetereUnterlagen.containsMatchIn(normal),
                alternativeUnterlagen.containsMatchIn(normal))
            val gruppen = alternativeGruppen(punkt)
            if (gruppen == null) punkt else punkt.copy(anforderungen = gruppen.flatten().distinctBy { it.dokumentenart })
        }

    fun angeforderteUnterlagen(text: String): List<String> {
        val inhalt = ocrTextNormalisieren(text)
        return SynonymKatalog.erkannteArten(inhalt)
    }

    fun passtZuUnterlage(unterlage: String, text: String): Boolean {
        // Gleiche Begriffsfamilien für Anforderung und vorhandenes Dokument.
        // Verhindert, dass nur die ersten sieben Arten Synonyme besitzen.
        return SynonymKatalog.passt(unterlage, text)
    }

}
