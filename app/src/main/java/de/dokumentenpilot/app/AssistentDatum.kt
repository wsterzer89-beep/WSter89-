package de.dokumentenpilot.app

object AssistentDatum {

    private val monate = mapOf(
        "januar" to 1, "jan" to 1,
        "februar" to 2, "feb" to 2,
        "märz" to 3, "maerz" to 3, "mrz" to 3, "mär" to 3,
        "april" to 4, "apr" to 4,
        "mai" to 5,
        "juni" to 6, "jun" to 6,
        "juli" to 7, "jul" to 7,
        "august" to 8, "aug" to 8,
        "september" to 9, "sept" to 9, "sep" to 9,
        "oktober" to 10, "okt" to 10,
        "november" to 11, "nov" to 11,
        "dezember" to 12, "dez" to 12
    )

    internal fun monatOhneJahr(text: String): Int? =
        ChecklistenZuordnung.suchwoerter(text).mapNotNull(monate::get).distinct().singleOrNull()

    internal fun datumAusText(text: String): Int? {
        val klein = text.lowercase(java.util.Locale.ROOT).replace('_', ' ')
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")

        Regex("""(?<!\d)(20\d{2})(0[1-9]|1[0-2])(?!\d)""").find(klein)?.let {
            return it.value.toInt()
        }

        val vollesDatum = Regex(
            """\b(0?[1-9]|[12]\d|3[01])[./-](0?[1-9]|1[0-2])[./-](20\d{2})\b"""
        )
        vollesDatum.find(klein)?.let {
            return it.groupValues[3].toInt() * 100 +
                it.groupValues[2].toInt()
        }


        val jahrMonat = Regex("""\b(20\d{2})[-./ ](0?[1-9]|1[0-2])\b""")
        jahrMonat.find(klein)?.let {
            return it.groupValues[1].toInt() * 100 +
                it.groupValues[2].toInt()
        }

        val monatJahr = Regex("""\b(0?[1-9]|1[0-2])[-./ ](20\d{2})\b""")
        monatJahr.find(klein)?.let {
            return it.groupValues[2].toInt() * 100 +
                it.groupValues[1].toInt()
        }

        for ((name, monat) in monate) {
            val regex = Regex("""\b${Regex.escape(name)}[\s.-]+(20\d{2})\b""")
            regex.find(klein)?.let {
                return it.groupValues[1].toInt() * 100 + monat
            }
        }
        return null
    }

    fun dokumentMonat(
        dateiname: String,
        ocrText: String
    ): Int? {
        val kennzeichnungen = Regex(
            """(?:abrechnungsmonat|abrechnungszeitraum|abrechnungsperiode|auszugsdatum|auszugszeitraum|kontoauszug\s+(?:für|vom)|rechnungsdatum|belegdatum|datum)\s*[:-]?\s*([^\n\r]{0,60})""",
            RegexOption.IGNORE_CASE
        )

        for (treffer in kennzeichnungen.findAll(ocrText)) {
            val erkannt = datumAusText(treffer.groupValues[1])
            if (erkannt != null) return erkannt
        }

        return datumAusText(dateiname)
    }

    fun abrechnungsmonat(
        dateiname: String,
        ocrText: String
    ): Int? {
        val text = ocrText.replace(Regex("""(?<=\p{L})-\h*\R\s*(?=\p{L})"""), "")
            .lineSequence().joinToString("\n", transform = UnterlagenErkennung::ocrTextNormalisieren)
        // OCR legt die Zeitangabe häufig in die Folgezeile; Kopfzeilen
        // nicht als Abrechnungsmonat fehlinterpretieren.
        val zeilen = text.replace(
            Regex("""(abrechnungsmonat|abrechnungszeitraum|abrechnungsperiode|lohnmonat|bezugsmonat)\s*[:=-]?\s*\R\s*"""),
            "$1 "
        )
        val zeitraum = Regex(
            """\b(?:abrechnungsmonat|abrechnungszeitraum|abrechnungsperiode|lohnmonat|bezugsmonat)\s*[:=-]?\s*([^\r\n]{1,60})"""
        )
        val titel = Regex(
            """\b(?:(?:gehalts|lohn|entgelt|verdienst|bezüge|bezuege)abrechnung|bezügemitteilung|bezuegemitteilung)\b\s*(?:(?:für|fuer)\s+)?[:=-]?\s*([\p{L}\d][^\r\n]{0,59})"""
        )

        for (muster in listOf(zeitraum, titel)) {
            for (treffer in muster.findAll(zeilen)) {
                val angabe = treffer.groupValues[1]
                if (muster == titel &&
                    !angabe.first().isDigit() &&
                    angabe.takeWhile { it.isLetter() } !in monate
                ) continue
                val monat = datumAusText(angabe)
                if (monat != null) return monat
            }
        }

        // Gehaltsabrechnungen ohne explizite Periodenkennung kommen
        // häufig mit OCR-Zeilenumbruch nach dem Titel.
        val einfacherTitel = Regex(
            """\b(?:(?:gehalts|lohn|entgelt|verdienst|bezüge|bezuege)abrechnung|bezügemitteilung|bezuegemitteilung)\b\s*(?:(?:für|fuer)\s+)?([\p{L}\d][^\r\n]{0,45})"""
        )
        einfacherTitel.findAll(zeilen).forEach { treffer ->
            val periodentext = treffer.groupValues[1].trim()
            if (!Regex("""^(?:auszahlungsdatum|zahltag|rechnungsdatum)\b""")
                    .containsMatchIn(periodentext)) {
                datumAusText(periodentext)?.let { return it }
            }
        }
        return datumAusText(dateiname)
    }

    fun kontoauszugsmonate(dateiname: String, ocrText: String): Set<Int> {
        val perioden = Regex("""(?im)\b(?:auszugszeitraum|buchungszeitraum|zeitraum|kontoauszug\s+(?:vom|für|fuer))\s*[:=]?\s*([^\r\n]{1,100})""")
        val zeilen = perioden.findAll(ocrText).map { it.groupValues[1] }.toList() + dateiname.replace('_', ' ')
        for (zeile in zeilen) {
            MonatsZeitraum.erkennen(zeile)?.takeUnless { it.isEmpty() }?.let {
                return UnterlagenMonate.bereich(it.first, it.last)
            }
            val grenzen = zeile.split(Regex("""\s+(?:bis|to|[-–—])\s+"""), limit = 2)
            if (grenzen.size == 2) {
                val von = datumAusText(grenzen[0])
                val bis = datumAusText(grenzen[1])
                if (von != null && bis != null) return UnterlagenMonate.bereich(von, bis)
            }
        }
        return setOfNotNull(kontoauszugsmonat(dateiname, ocrText))
    }

    fun kontoauszugsmonat(
        dateiname: String,
        ocrText: String
    ): Int? {
        val zeitraum = Regex(
            """(?i)(?:auszugszeitraum|kontoauszug\s+für|kontoauszug\s+vom|kontoauszug\s+monat|auszugsmonat)\s*[:-]?\s*([^\n\r]{0,80})"""
        )

        for (treffer in zeitraum.findAll(ocrText)) {
            val erkannt = datumAusText(treffer.groupValues[1])
            if (erkannt != null) return erkannt
        }

        val auszugImDateinamen = datumAusText(dateiname)
        if (auszugImDateinamen != null) return auszugImDateinamen

        val auszugsdatum = Regex(
            """(?i)\bauszugsdatum\s*[:-]?\s*([^\n\r]{0,60})"""
        )

        for (treffer in auszugsdatum.findAll(ocrText)) {
            val erkannt = datumAusText(treffer.groupValues[1])
            if (erkannt != null) return erkannt
        }

        return null
    }
}
