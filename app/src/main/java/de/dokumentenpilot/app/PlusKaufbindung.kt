package de.dokumentenpilot.app

import java.security.MessageDigest
import java.util.Base64

internal object PlusKaufbindung {
    data class Konto(val subjekt: String, val idToken: String) {
        val kaufkennung get() = hash("DPPLUS-ACCOUNT1|$subjekt")
    }

    data class Anfrage(val zeit: Long, val hash: String, val signatur: String)

    fun hash(wert: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(wert.toByteArray(Charsets.US_ASCII))
    )

    fun vorbereiten(token: String, konto: Konto, paket: String, geraet: FamilienGeraeteIdentitaet): Anfrage {
        val zeit = System.currentTimeMillis()
        val tokenHash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.US_ASCII))
        val signatur = geraet.signiere(
            ("DPPLUS-ANFRAGE1|$zeit|" + Base64.getEncoder().encodeToString(tokenHash)).toByteArray(Charsets.US_ASCII)
        )
        val inhalt = "DPPLUS-INTEGRITY1|$paket|${FamilienLizenz.PLUS_PRODUKT}|$zeit|" +
            "${hash(token)}|${geraet.fingerprint}|${hash(konto.idToken)}"
        return Anfrage(zeit, hash(inhalt), Base64.getEncoder().encodeToString(signatur))
    }
}
