package de.dokumentenpilot.app

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

internal object DokumentDuplikate {
    enum class Art { IDENTISCH, TITEL, MOEGLICH }
    data class TextMerkmal(val hash: String, val aehnlichkeit: Long, val zahlen: String)
    data class Vergleich(val hash: String, val quelle: String? = null, val text: TextMerkmal? = null)

    private val kopie = Regex("""(?:\s*\(\s*\d{1,3}\s*\)$|[\s_-]+(?:kopie|copy)(?:[\s_-]+\d{1,3})?$|^\s*(?:kopie von|copy of)\s+)""")
    private val wort = Regex("""[\p{L}\p{N}]+""")
    private val endung = Regex("""\.(?:pdf|jpe?g|png|eml)$""")

    fun titel(wert: String): String {
        val ohneEndung = Normalizer.normalize(wert.lowercase(Locale.ROOT), Normalizer.Form.NFKC).trim().replace(endung, "")
        val ohneKopie = generateSequence(ohneEndung) { titel -> titel.replace(kopie, " ").trim().takeIf { it != titel } }.last()
        return wort.findAll(ohneKopie).joinToString(" ") { it.value }
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    fun text(wert: String): TextMerkmal? {
        val token = wort.findAll(Normalizer.normalize(wert.lowercase(Locale.ROOT), Normalizer.Form.NFKC))
            .take(20_000).map { it.value }.toList()
        if (token.size < 12) return null
        val stimmen = IntArray(64)
        for (gruppe in token.windowed(3)) {
            var hash = -3750763034362895579L
            for (zeichen in gruppe.joinToString(" ")) hash = (hash xor zeichen.code.toLong()) * 1099511628211L
            for (i in stimmen.indices) stimmen[i] += if (hash and (1L shl i) != 0L) 1 else -1
        }
        val bits = stimmen.indices.fold(0L) { wert, i -> if (stimmen[i] > 0) wert or (1L shl i) else wert }
        val zahlen = token.filter { it.any(Char::isDigit) }.distinct().sorted().joinToString(" ")
        fun digest(s: String): String {
            val bytes = s.toByteArray()
            return try { sha256(bytes) } finally { bytes.fill(0) }
        }
        return TextMerkmal(digest(token.joinToString(" ")), bits, digest(zahlen))
    }

    fun art(eingang: Vergleich, vorhanden: Vergleich, gleicherTitel: Boolean): Art? = when {
        eingang.hash == vorhanden.hash || eingang.quelle != null && eingang.quelle == vorhanden.quelle -> Art.IDENTISCH
        gleicherTitel -> Art.TITEL
        aehnlich(eingang.text, vorhanden.text) -> Art.MOEGLICH
        else -> null
    }

    private fun aehnlich(a: TextMerkmal?, b: TextMerkmal?): Boolean =
        a != null && b != null && (a.hash == b.hash || a.zahlen == b.zahlen &&
            java.lang.Long.bitCount(a.aehnlichkeit xor b.aehnlichkeit) <= 4)
}
