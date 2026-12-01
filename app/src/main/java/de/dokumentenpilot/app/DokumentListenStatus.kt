package de.dokumentenpilot.app

internal object DokumentListenStatus {
    enum class Ocr(val label: Int, private val hell: Int, private val dunkel: Int) {
        VERFUEGBAR(R.string.ocr_available, 0xFF21643F.toInt(), 0xFF83DEA2.toInt()),
        LAEUFT(R.string.ocr_running, 0xFF006B68.toInt(), 0xFF65E2DF.toInt()),
        AUSSTEHEND(R.string.ocr_pending, 0xFF4A5C6D.toInt(), 0xFFB6C7D8.toInt()),
        TEILWEISE(R.string.ocr_partial, 0xFF9B4600.toInt(), 0xFFFFB870.toInt()),
        KEIN_TEXT(R.string.ocr_no_text, 0xFF4A5C6D.toInt(), 0xFFB6C7D8.toInt()),
        FEHLER(R.string.ocr_failed, 0xFFA32232.toInt(), 0xFFFFA5AB.toInt()),
        AUS(R.string.ocr_status_disabled, 0xFF4A5C6D.toInt(), 0xFFB6C7D8.toInt()),
        INDEX_LAEDT(R.string.ocr_loading, 0xFF006B68.toInt(), 0xFF65E2DF.toInt());

        fun farbe(nacht: Boolean) = if (nacht) dunkel else hell
    }

    fun ocr(text: Boolean, teilweise: Boolean, laedt: Boolean, laeuft: Boolean, fehler: Boolean, aus: Boolean, keinText: Boolean = false): Ocr =
        when {
            text && teilweise -> Ocr.TEILWEISE
            text -> Ocr.VERFUEGBAR
            laeuft -> Ocr.LAEUFT
            fehler -> Ocr.FEHLER
            keinText -> Ocr.KEIN_TEXT
            aus -> Ocr.AUS
            laedt -> Ocr.INDEX_LAEDT
            else -> Ocr.AUSSTEHEND
        }

    fun kategorieZeigen(kategorie: String, ausgewaehlteKategorie: String?): Boolean =
        kategorie.isNotBlank() && kategorie != ausgewaehlteKategorie
}
