package de.dokumentenpilot.app

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

internal object PlusPreisAnzeige {
    fun preis(playPreis: String?, sprache: Locale): String {
        if (!playPreis.isNullOrBlank()) return playPreis
        return NumberFormat.getCurrencyInstance(sprache).apply {
            currency = Currency.getInstance("EUR")
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(BigDecimal("3.99"))
    }
}
