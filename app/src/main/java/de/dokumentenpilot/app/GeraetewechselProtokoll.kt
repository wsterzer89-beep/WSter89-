package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext

internal object GeraetewechselProtokoll {
    private const val VERSION = "DPQR2"
    const val GUELTIG_MS = 120_000L
    const val BYTES = 1024 * 1024
    private const val BLOCK = 16 * 1024
    private val zufall = SecureRandom()

    data class Einladung(val id: String, val transport: FamilienTestEinladungFormat.Einladung) {
        fun qr(): String = "$VERSION|$id|" + FamilienTestEinladungFormat.kodieren(transport)
    }

    private fun zufallsBytes() = ByteArray(32).also(zufall::nextBytes)
    private fun kodieren(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun einladen(host: String, port: Int, pin: String) = Einladung(kodieren(zufallsBytes()),
        FamilienTestEinladungFormat.Einladung(host, port, kodieren(zufallsBytes()), pin))

    fun lesen(qr: String): Einladung? {
        if (qr.length > 220) return null
        val felder = qr.split('|', limit = 3)
        if (felder.size != 3 || felder[0] != VERSION || !Regex("[A-Za-z0-9_-]{43}").matches(felder[1])) return null
        if (kodieren(Base64.getUrlDecoder().decode(felder[1])) != felder[1]) return null
        val transport = FamilienTestEinladungFormat.lesen(felder[2]) ?: return null
        return Einladung(felder[1], transport)
    }

    fun tlsClient(einladung: Einladung): SSLContext = SSLContext.getInstance("TLSv1.3").apply {
        init(null, arrayOf(FamilienTestTls(einladung.transport.fingerprint)), null)
    }

    class Autorisierung(private val jetzt: () -> Long) {
        private val start = jetzt()
        private var verbraucht = false

        @Synchronized fun offen() = !verbraucht && jetzt() - start in 0 until GUELTIG_MS

        @Synchronized fun ausstehendAbgelaufen() = !verbraucht && !offen()

        @Synchronized fun verbrauchen(lokal: Boolean, peer: Boolean): Boolean {
            if (!offen() || !lokal || !peer) return false
            verbraucht = true
            return true
        }
    }

    fun austausch(
        ein: DataInputStream, aus: DataOutputStream, einladung: Einladung,
        autorisierung: Autorisierung?, bestaetigen: (String) -> Boolean,
        aktiv: () -> Unit, fortschritt: (Int) -> Unit,
        daten: ((Boolean, DataInputStream, DataOutputStream) -> Unit)? = null
    ) {
        val quelle = autorisierung != null
        check(autorisierung?.offen() != false)
        val lokal = zufallsBytes()
        // Fixed-size challenges and proof fields, with separate roles and version binding.
        aus.write(lokal)
        aus.flush()
        val remote = ByteArray(32).also(ein::readFully)
        val transport = einladung.transport
        val transcript = "$VERSION|${einladung.id}|${transport.host}|${transport.port}|${transport.fingerprint}|"
            .toByteArray(Charsets.US_ASCII) + (if (quelle) lokal + remote else remote + lokal)
        val geheimnis = Base64.getUrlDecoder().decode(einladung.transport.token)
        fun nachweis(rolle: Int): ByteArray = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(geheimnis, "HmacSHA256"))
            update(rolle.toByte())
            doFinal(transcript)
        }
        try {
            aus.write(nachweis(if (quelle) 1 else 2))
            aus.flush()
            check(MessageDigest.isEqual(ByteArray(32).also(ein::readFully), nachweis(if (quelle) 2 else 1)))
            aktiv()
            val ziffern = (java.nio.ByteBuffer.wrap(nachweis(3)).int.toLong() and 0xffffffffL) % 100_000_000L
            val zugestimmt = bestaetigen(ziffern.toString().padStart(8, '0'))
            aktiv()
            aus.writeBoolean(zugestimmt)
            aus.flush()
            val peer = ein.readUnsignedByte() == 1
            check(zugestimmt && peer)
            if (autorisierung != null) {
                check(autorisierung.verbrauchen(zugestimmt, peer))
                aus.writeByte(1)
                aus.flush()
                if (daten == null) schreiben(aus, ein, aktiv, fortschritt)
                else daten(true, ein, aus)
            } else {
                check(ein.readUnsignedByte() == 1)
                if (daten == null) empfangen(ein, aus, aktiv, fortschritt)
                else daten(false, ein, aus)
            }
        } finally {
            geheimnis.fill(0)
        }
    }

    private fun testblock(index: Int) = ByteArray(BLOCK) { ((it * 31 + index) and 255).toByte() }
    private fun schreiben(aus: DataOutputStream, ein: DataInputStream, aktiv: () -> Unit, fortschritt: (Int) -> Unit) {
        val hash = MessageDigest.getInstance("SHA-256")
        repeat(BYTES / BLOCK) { index ->
            aktiv()
            val daten = testblock(index)
            aus.write(daten)
            hash.update(daten)
            fortschritt((index + 1) * BLOCK)
        }
        aus.write(hash.digest())
        aus.flush()
        check(ein.readUnsignedByte() == 1)
    }

    internal fun empfangen(ein: DataInputStream, aus: DataOutputStream, aktiv: () -> Unit, fortschritt: (Int) -> Unit) {
        val hash = MessageDigest.getInstance("SHA-256")
        val daten = ByteArray(BLOCK)
        repeat(BYTES / BLOCK) { index ->
            aktiv()
            ein.readFully(daten)
            check(MessageDigest.isEqual(daten, testblock(index)))
            hash.update(daten)
            fortschritt((index + 1) * BLOCK)
        }
        check(MessageDigest.isEqual(ByteArray(32).also(ein::readFully), hash.digest()))
        aktiv()
        aus.writeByte(1)
        aus.flush()
    }
}
