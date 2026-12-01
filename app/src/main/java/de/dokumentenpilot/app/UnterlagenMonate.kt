package de.dokumentenpilot.app

import java.time.YearMonth

internal object UnterlagenMonate {
    fun bereich(von: Int, bis: Int): Set<Int> {
        val start = YearMonth.of(von / 100, von % 100)
        val ende = YearMonth.of(bis / 100, bis % 100)
        val abstand = java.time.temporal.ChronoUnit.MONTHS.between(start, ende)
        return if (abstand in 0..119) (0..abstand).map { schluessel(start.plusMonths(it)) }.toSet() else emptySet()
    }

    private fun schluessel(monat: YearMonth) = monat.year * 100 + monat.monthValue

    fun erwartet(punkt: UnterlagenAnforderung): Set<Int> =
        if (punkt.monatVon != null && punkt.monatBis != null) bereich(punkt.monatVon, punkt.monatBis)
        else emptySet()

    fun dokument(art: String, titel: String, text: String): Set<Int> = when (art) {
        "Gehaltsabrechnungen", "Einkommensnachweis" -> setOfNotNull(AssistentDatum.abrechnungsmonat(titel, text))
        "Kontoauszüge" -> AssistentDatum.kontoauszugsmonate(titel, text)
        else -> setOfNotNull(AssistentDatum.dokumentMonat(titel, text))
    }

    fun letzte(anzahl: Int, bezug: YearMonth): IntRange =
        schluessel(bezug.minusMonths(anzahl.toLong()))..schluessel(bezug.minusMonths(1))

    fun bezug(text: String): YearMonth? {
        val datum = Regex("""(?im)^(?:\s*(?:schreibdatum|datum|stand)\s*[:=]?\s*|[^\r\n]{1,45},\s*(?:den\s+)?)(\d{1,2})[./](\d{1,2})[./](20\d{2})\b""")
        return datum.findAll(text.take(2000)).mapNotNull { match ->
            val (tag, monat, jahr) = match.destructured
            runCatching { java.time.LocalDate.of(jahr.toInt(), monat.toInt(), tag.toInt()).let(YearMonth::from) }.getOrNull()
        }.distinct().toList().singleOrNull()
    }
}
