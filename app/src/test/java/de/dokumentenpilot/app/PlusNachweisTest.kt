package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class PlusNachweisTest {
    private val schluessel = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val app = "de.dokumentenpilot.app.play"
    private val peer = "a".repeat(64)
    private val jetzt = 1_000_000L

    private fun nachweis(start: Long = jetzt, ende: Long = jetzt + PlusNachweis.DAUER,
                         produkt: String = FamilienLizenz.PLUS_PRODUKT,
                         version: String = "DPPLUS1"): String {
        val bytes = "$version|$app|$produkt|$peer|$start|$ende".toByteArray(Charsets.US_ASCII)
        val signatur = Signature.getInstance("SHA256withECDSA").run {
            initSign(schluessel.private)
            update(bytes)
            sign()
        }
        val encoder = Base64.getUrlEncoder().withoutPadding()
        return encoder.encodeToString(bytes) + "." + encoder.encodeToString(signatur)
    }

    @Test fun prueftSignaturGeraetPaketUndProdukt() {
        val wert = nachweis()
        assertNotNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt))
        assertNull(PlusNachweis.pruefen(wert, schluessel.public, app, "b".repeat(64), jetzt))
        assertNull(PlusNachweis.pruefen(wert, schluessel.public, app.removeSuffix(".play"), peer, jetzt))
        assertNull(PlusNachweis.pruefen(nachweis(produkt = "cloud"), schluessel.public, app, peer, jetzt))
        assertNull(PlusNachweis.pruefen(wert.substringBefore('.') + ".AAAA", schluessel.public, app, peer, jetzt))
    }

    @Test fun offlineGrenzenSindEindeutig() {
        val wert = nachweis()
        assertNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt - 1))
        assertNotNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt + PlusNachweis.DAUER - 1))
        assertNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt + PlusNachweis.DAUER))
        assertNull(PlusNachweis.pruefen(nachweis(ende = jetzt + PlusNachweis.DAUER + 1), schluessel.public, app, peer, jetzt))
    }
    @Test fun testNachweiseSchaltenProduktionNichtFrei() {
        val wert = nachweis(version = "DPPLUS-TEST1")
        assertNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt))
        assertNotNull(PlusNachweis.pruefen(wert, schluessel.public, app, peer, jetzt, test = true))
        assertNull(PlusNachweis.pruefen(nachweis(), schluessel.public, app, peer, jetzt, test = true))
    }
}
