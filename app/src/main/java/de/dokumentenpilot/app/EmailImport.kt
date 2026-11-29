package de.dokumentenpilot.app

import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale

/** Bounded MIME reader. Its output is text and inert attachment bytes. */
internal object EmailImport {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_TEXT = 120_000
    private const val MAX_TEILE = 40

    fun istEmlMime(mime: String?): Boolean = when (mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)) {
        "message/rfc822", "application/eml", "application/x-eml" -> true
        else -> false
    }

    data class Anhang(val name: String, val daten: ByteArray)
    data class Nachricht(
        val betreff: String?, val absender: String?, val empfaenger: String?, val datum: String?,
        val text: String, val anhaenge: List<Anhang> = emptyList()
    )

    fun eml(daten: ByteArray, htmlZuText: (String) -> String): Nachricht {
        require(daten.size in 1..MAX_BYTES && daten.none { it == 0.toByte() })
        var anzahl = 0
        val anhaenge = mutableListOf<Anhang>()
        var rohtext = ""
        var html = ""
        fun teil(rohdaten: String, tiefe: Int): Map<String, String> {
            require(tiefe <= 5 && ++anzahl <= MAX_TEILE)
            val trennung = rohdaten.indexOf("\n\n")
            require(trennung in 1..32_768)
            val kopf = rohdaten.substring(0, trennung).replace(Regex("\n[ \t]+"), " ")
                .lineSequence().associate { zeile ->
                    val ende = zeile.indexOf(':')
                    require(ende in 1..80)
                    val schluessel = zeile.substring(0, ende).lowercase(Locale.ROOT)
                    require(schluessel.all { it.isLetterOrDigit() || it == '-' })
                    schluessel to zeile.substring(ende + 1).trim()
                }
            val typ = kopf["content-type"].orEmpty().ifBlank { "text/plain" }
            val mime = typ.substringBefore(';').trim().lowercase(Locale.ROOT)
            val inhalt = rohdaten.substring(trennung + 2)
            if (mime.startsWith("multipart/")) {
                val grenze = parameter(typ, "boundary")
                require(grenze != null && grenze.length in 1..70 && grenze.all { it in ' '..'~' })
                val marker = Regex("(?m)^--" + Regex.escape(grenze) + "(--)?[ \\t]*$")
                var start: Int? = null
                var abgeschlossen = false
                for (treffer in marker.findAll(inhalt)) {
                    start?.let { teil(inhalt.substring(it, treffer.range.first).trimEnd('\n'), tiefe + 1) }
                    if (treffer.groupValues[1] == "--") { abgeschlossen = true; break }
                    start = treffer.range.last + 2
                }
                require(start != null && abgeschlossen)
            } else {
                val disposition = kopf["content-disposition"].orEmpty()
                val name = parameter(disposition, "filename") ?: parameter(typ, "name")
                val textTeil = name == null && !disposition.startsWith("attachment", true)
                if (textTeil && (mime == "text/plain" || mime == "text/html")) {
                    val bytes = dekodieren(inhalt, kopf["content-transfer-encoding"])
                    try {
                        val charset = parameter(typ, "charset")?.let(Charset::forName) ?: Charsets.UTF_8
                        val text = bytes.toString(charset).take(MAX_TEXT)
                        if (mime == "text/plain" && rohtext.isBlank()) rohtext = text
                        if (mime == "text/html" && html.isBlank()) html = text
                    } finally { bytes.fill(0) }
                } else if (name != null || disposition.startsWith("attachment", true) ||
                    mime in setOf("application/pdf", "image/jpeg", "image/png")) {
                    require(anhaenge.size < 12)
                    anhaenge += Anhang(kopfWert(name ?: mime.substringAfter('/')) ?: "attachment",
                        dekodieren(inhalt, kopf["content-transfer-encoding"]))
                }
            }
            return kopf
        }
        try {
            val kopf = teil(daten.toString(Charsets.ISO_8859_1).replace("\r\n", "\n"), 0)
            require(listOf("from", "to", "subject", "date", "message-id").any(kopf::containsKey))
            return Nachricht(kopfWert(kopf["subject"]), kopfWert(kopf["from"]), kopfWert(kopf["to"]),
                kopfWert(kopf["date"]), bereinigen(rohtext.ifBlank { htmlZuText(html) }), anhaenge)
        } catch (e: Exception) {
            anhaenge.forEach { it.daten.fill(0) }
            throw e
        }
    }

    private fun parameter(wert: String, name: String): String? =
        Regex("""(?i)(?:^|;)\s*$name\s*=\s*(?:"([^"]*)"|([^;\s]+))""").find(wert)
            ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    private fun kopfWert(wert: String?): String? = wert?.let {
        Regex("""=\?([^? ]+)\?([bBqQ])\?([^?]+)\?=""").replace(it) { treffer ->
            val (charset, code, text) = treffer.destructured
            val bytes = dekodieren(if (code.equals("q", true)) text.replace('_', ' ') else text,
                if (code.equals("q", true)) "quoted-printable" else "base64")
            try { bytes.toString(Charset.forName(charset)) } finally { bytes.fill(0) }
        }.filterNot(Char::isISOControl).take(1000).trim().ifEmpty { null }
    }

    private fun dekodieren(wert: String, code: String?): ByteArray = when (code?.lowercase(Locale.ROOT)) {
        null, "", "7bit", "8bit", "binary" -> wert.toByteArray(Charsets.ISO_8859_1)
        "base64" -> Base64.getDecoder().decode(wert.filterNot { it in " \t\r\n" })
        "quoted-printable" -> {
            val ausgabe = ByteArray(wert.length)
            var position = 0
            var laenge = 0
            try {
                while (position < wert.length) {
                    val zeichen = wert[position++]
                    if (zeichen != '=') ausgabe[laenge++] = zeichen.code.toByte()
                    else if (wert.getOrNull(position) == '\n') position++
                    else {
                        require(position + 1 < wert.length)
                        ausgabe[laenge++] = wert.substring(position, position + 2).toInt(16).toByte()
                        position += 2
                    }
                }
                ausgabe.copyOf(laenge)
            } finally { ausgabe.fill(0) }
        }
        else -> throw IllegalArgumentException()
    }

    fun bereinigen(text: String): String = text.take(MAX_TEXT).filter {
        it == '\n' || it == '\t' || !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt()
    }
}
