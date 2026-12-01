package de.dokumentenpilot.app

import java.time.LocalDate
import java.time.YearMonth

internal object KontoAbdeckung {
    private val tagesdatum = """(?:\d{1,2}[./]\d{1,2}[./]20\d{2}|20\d{2}-\d{2}-\d{2})"""
    private val tagesintervall = Regex("""($tagesdatum)\s*(?:bis|to|[-–—])\s*($tagesdatum)""", RegexOption.IGNORE_CASE)
    private val zeitraum = Regex("""(?im)\b(?:auszugszeitraum|buchungszeitraum|zeitraum|kontoauszug\s+(?:vom|für|fuer))\s*[:=]?\s*([^\r\n]{1,120})""")
    private val iban = Regex("""(?im)\b(?:eigene\s+|konto[- ]?)?iban\s*[:=]?\s*([a-z]{2}\d{2}(?:[ \t]*[a-z0-9]){11,30})""")

    fun konto(text: String): String? = iban.findAll(text).take(4)
        .map { it.groupValues[1].filterNot(Char::isWhitespace).uppercase(java.util.Locale.ROOT) }
        .distinct().toList().singleOrNull()

    fun tage(titel: String, text: String, monat: Int): LongRange? {
        val erster = YearMonth.of(monat / 100, monat % 100).atDay(1)
        val letzter = YearMonth.from(erster).atEndOfMonth()
        val fundstelle = (zeitraum.findAll(text).map { it.groupValues[1] } + sequenceOf(titel))
            .mapNotNull(tagesintervall::find).firstOrNull()
        if (fundstelle != null) {
            val von = datum(fundstelle.groupValues[1]) ?: return null
            val bis = datum(fundstelle.groupValues[2]) ?: return null
            return maxOf(von, erster).toEpochDay().rangeTo(minOf(bis, letzter).toEpochDay()).takeUnless { it.isEmpty() }
        }
        // A labelled month or a filename explicitly naming a month is accepted as a monthly statement.
        // An issue date alone never proves coverage.
        val perioden = zeitraum.findAll(text).map { it.groupValues[1] }.joinToString("\n")
        val beschriftung = Regex("""(?im)^\s*auszugsmonat\s*[:=]?\s*(.+)$""").find(text)?.groupValues?.get(1).orEmpty()
        if (monat !in AssistentDatum.kontoauszugsmonate(titel, "$perioden\nAuszugsmonat: $beschriftung")) return null
        return erster.toEpochDay()..letzter.toEpochDay()
    }

    fun vollstaendig(monat: Int, tage: List<LongRange>): Boolean {
        val zeitraum = YearMonth.of(monat / 100, monat % 100)
        var bis = zeitraum.atDay(1).toEpochDay() - 1
        for (teil in tage.sortedBy { it.first }) {
            if (teil.first > bis + 1) return false
            bis = maxOf(bis, teil.last)
        }
        return bis >= zeitraum.atEndOfMonth().toEpochDay()
    }

    private fun datum(wert: String): LocalDate? = runCatching {
        if (wert[4] == '-') LocalDate.parse(wert)
        else wert.split('.', '/').let { LocalDate.of(it[2].toInt(), it[1].toInt(), it[0].toInt()) }
    }.getOrNull()
}
