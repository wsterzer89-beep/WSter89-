package de.dokumentenpilot.app

import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object Sicherungsschluessel {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val QR_PREFIX = "DPKEY1|"
    private val zufall = SecureRandom()

    fun neu(): String {
        val bytes = ByteArray(16).also(zufall::nextBytes)
        return try {
            var puffer = 0
            var bits = 0
            buildString {
                for (byte in bytes) {
                    puffer = (puffer shl 8) or (byte.toInt() and 255)
                    bits += 8
                    while (bits >= 5) {
                        bits -= 5
                        append(ALPHABET[(puffer ushr bits) and 31])
                    }
                }
                append(ALPHABET[(puffer shl (5 - bits)) and 31])
            }.chunked(5).joinToString("-")
        } finally { bytes.fill(0) }
    }

    private fun kompakt(code: String): String = code.filterNot { it == '-' || it.isWhitespace() }
        .uppercase(Locale.ROOT)

    fun version(code: String): Int {
        val wort = code.trim()
        // A legacy Base64url key may contain hyphens as actual key material.
        if (wort.matches(Regex("[A-Za-z0-9_-]{43}=?"))) return 1
        return if (wort.length <= 64 && kompakt(wort).length == 26) 2 else 1
    }

    fun ableiten(code: String, version: Int, salz: ByteArray): SecretKeySpec {
        val bytes = when (version) {
            1 -> Base64.getUrlDecoder().decode(code.trim()).also { require(it.size == 32) }
            2 -> kurzLesen(code)
            else -> error("Unbekannte Schlüsselversion")
        }
        try {
            if (version == 1) return SecretKeySpec(bytes, "AES")
            // HKDF-SHA-256 (RFC 5869), a single output block for AES-256.
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(salz, "HmacSHA256"))
            val prk = mac.doFinal(bytes)
            try {
                mac.init(SecretKeySpec(prk, "HmacSHA256"))
                mac.update("DokumentenPilot DPBACK02 AES-256-GCM".toByteArray(Charsets.US_ASCII))
                val key = mac.doFinal(byteArrayOf(1))
                try { return SecretKeySpec(key, "AES") } finally { key.fill(0) }
            } finally { prk.fill(0) }
        } finally { bytes.fill(0) }
    }

    private fun kurzLesen(code: String): ByteArray {
        require(code.length <= 64)
        val wert = kompakt(code)
        require(wert.length == 26 && wert.all { it in ALPHABET })
        require(ALPHABET.indexOf(wert.last()) and 3 == 0)
        var puffer = 0
        var bits = 0
        var index = 0
        return ByteArray(16).also { bytes ->
            for (zeichen in wert) {
                puffer = (puffer shl 5) or ALPHABET.indexOf(zeichen)
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    bytes[index++] = (puffer ushr bits).toByte()
                }
            }
        }
    }

    fun qr(code: String): String = QR_PREFIX + geprueft(code)

    fun ausQr(qr: String): String? = if (qr.length <= 80 && qr.startsWith(QR_PREFIX))
        runCatching { geprueft(qr.removePrefix(QR_PREFIX)) }.getOrNull() else null

    fun ausDatei(ein: java.io.InputStream): String? {
        val text = buildString {
            repeat(81) {
                val zeichen = ein.read()
                if (zeichen < 0) return@buildString
                append(zeichen.toChar())
            }
        }
        if (text.length > 80) return null
        return ausQr(text.trim())
    }

    private fun geprueft(code: String): String {
        val v = version(code)
        ableiten(code, v, ByteArray(16))
        return if (v == 2) kompakt(code).chunked(5).joinToString("-") else code.trim()
    }
}
