package de.dokumentenpilot.app

import java.security.PublicKey
import java.security.Signature
import java.util.Base64

/** Issuer-signed, device-bound entitlement. The Play purchase token is never shared over WLAN. */
internal object PlusNachweis {
    const val DAUER = 72 * 60 * 60_000L
    const val ERNEUERUNGSFENSTER = 24 * 60 * 60_000L
    const val MAX_ZEICHEN = 2048

    data class Gueltigkeit(val ausgestellt: Long, val ende: Long)

    fun pruefen(wert: String, schluessel: PublicKey, paket: String, geraet: String, jetzt: Long, test: Boolean = false): Gueltigkeit? =
        runCatching {
            require(wert.length in 1..MAX_ZEICHEN)
            val (inhalt, signatur) = wert.split('.').also { require(it.size == 2) }
            val decoder = Base64.getUrlDecoder()
            val daten = decoder.decode(inhalt)
            require(Signature.getInstance("SHA256withECDSA").run {
                initVerify(schluessel)
                update(daten)
                verify(decoder.decode(signatur))
            })
            val (version, app, produkt, peer, start, ablauf) =
                daten.toString(Charsets.US_ASCII).split('|').also { require(it.size == 6) }
                    .let { Teile(it[0], it[1], it[2], it[3], it[4], it[5]) }
            val erwarteteVersion = if (test) "DPPLUS-TEST1" else "DPPLUS1"
            require(version == erwarteteVersion && app == paket && produkt == FamilienLizenz.PLUS_PRODUKT)
            require(peer.matches(Regex("[0-9a-f]{64}")) && peer == geraet)
            val von = start.toLong()
            val bis = ablauf.toLong()
            require(von > 0 && bis > von && bis - von <= DAUER && jetzt in von until bis)
            Gueltigkeit(von, bis)
        }.getOrNull()

    private data class Teile(val version: String, val app: String, val produkt: String,
                            val peer: String, val start: String, val ablauf: String)
}
