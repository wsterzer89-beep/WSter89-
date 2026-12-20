package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class GeraetewechselArchivFormatTest {
    @Test fun alteUndNeueSchluesselSowieSchluesselQrBleibenGetrennt() {
        val alt = SicherungFormat.neuerSchluessel()
        val neu = Sicherungsschluessel.neu()
        assertEquals(26, neu.replace("-", "").length)
        assertEquals(alt, Sicherungsschluessel.ausQr(Sicherungsschluessel.qr(alt)))
        val altMitBindestrichen = "-".repeat(17) + "A".repeat(26)
        assertEquals(1, Sicherungsschluessel.version(altMitBindestrichen))
        assertEquals(altMitBindestrichen, Sicherungsschluessel.ausQr(Sicherungsschluessel.qr(altMitBindestrichen)))
        assertEquals(neu, Sicherungsschluessel.ausQr(Sicherungsschluessel.qr(neu.lowercase().replace("-", " "))))
        assertNull(Sicherungsschluessel.ausQr(GeraetewechselProtokoll.einladen("192.168.10.2", 12345, "12".repeat(32)).qr()))
        for ((key, version) in listOf(alt to "DPBACK01", neu to "DPBACK02")) {
            val daten = ByteArrayOutputStream().apply {
                SicherungFormat.Schreiber(this, key).apply {
                    schreiben(SicherungFormat.METADATEN, byteArrayOf(42))
                    beenden()
                }
            }.toByteArray()
            assertEquals(version, daten.copyOf(8).decodeToString())
            val tolerant = if (key == neu) key.lowercase().replace("-", " ") else key
            val leser = SicherungFormat.Leser(daten.inputStream(), tolerant)
            assertArrayEquals(byteArrayOf(42), leser.lesen(SicherungFormat.METADATEN))
            assertEquals(0, leser.lesen(SicherungFormat.ENDE).size)
        }
    }

    @Test fun qrBildSchluesseldateiUndTastaturOeffnenDieselbeSicherung() {
        for (schluessel in listOf(SicherungFormat.neuerSchluessel(), Sicherungsschluessel.neu())) {
            val qr = Sicherungsschluessel.qr(schluessel)
            val gelesen = checkNotNull(GeraetewechselQrLeser.lesen(qrRaster(qr)))
            val datei = (qr + "\n").byteInputStream()
            val pruefling = ByteArrayOutputStream().apply {
                SicherungFormat.Schreiber(this, schluessel).apply {
                    schreiben(SicherungFormat.METADATEN, byteArrayOf(42))
                    beenden()
                }
            }.toByteArray()
            val tastatur = if (Sicherungsschluessel.version(schluessel) == 2)
                schluessel.lowercase().replace("-", " ") else schluessel
            for (key in listOf(tastatur, Sicherungsschluessel.ausQr(gelesen), Sicherungsschluessel.ausDatei(datei))) {
                val leser = SicherungFormat.Leser(pruefling.inputStream(), checkNotNull(key))
                assertArrayEquals(byteArrayOf(42), leser.lesen(SicherungFormat.METADATEN))
                assertEquals(0, leser.lesen(SicherungFormat.ENDE).size)
            }
        }
        assertNull(Sicherungsschluessel.ausDatei(("DPKEY1|" + "A".repeat(4_000)).byteInputStream()))
    }

    @Test fun kameraleserErkenntReproduzierbarenKorpusBeiderSchluesselformate() {
        val zufall = java.util.Random(73317L)
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        repeat(2_048) { i ->
            val bytes = ByteArray(32).also(zufall::nextBytes)
            val schluessel = if (i % 2 == 0) java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            else (0..25).map { stelle ->
                alphabet[if (stelle == 25) zufall.nextInt(8) * 4 else zufall.nextInt(32)]
            }.joinToString("").chunked(5).joinToString("-")
            val qr = Sicherungsschluessel.qr(schluessel)
            assertEquals("Synthetischer Fall $i", qr, GeraetewechselQrLeser.lesen(qrRaster(qr)))
        }
    }

    private fun qrRaster(qr: String): com.google.zxing.PlanarYUVLuminanceSource {
        val seite = 600
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(qr, com.google.zxing.BarcodeFormat.QR_CODE, seite, seite)
        val pixel = ByteArray(seite * seite) { if (matrix[it % seite, it / seite]) 0 else -1 }
        return com.google.zxing.PlanarYUVLuminanceSource(pixel, seite, seite, 0, 0, seite, seite, false)
    }

    @Test fun gerahmterArchivstromAkzeptiertNurVollstaendigeDaten() {
        val key = SicherungFormat.neuerSchluessel()
        val inhalt = ByteArray(150_000) { (it % 256).toByte() }
        val draht = ByteArrayOutputStream().apply {
            val rahmen = GeraetewechselDaten.Ausgabe(DataOutputStream(this)) {}
            SicherungFormat.Schreiber(rahmen, key).apply {
                schreiben(SicherungFormat.PDF, inhalt)
                beenden()
            }
            rahmen.abschliessen()
        }.toByteArray()
        fun lesen(bytes: ByteArray) {
            val rahmen = GeraetewechselDaten.Eingabe(DataInputStream(bytes.inputStream())) {}
            val leser = SicherungFormat.Leser(rahmen, key)
            assertArrayEquals(inhalt, leser.lesen(SicherungFormat.PDF))
            assertEquals(0, leser.lesen(SicherungFormat.ENDE).size)
        }
        lesen(draht)
        assertThrows(Exception::class.java) { lesen(draht.copyOf(draht.size - 1)) }
        val manipuliert = draht.clone().apply { this[70000] = (this[70000].toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) { lesen(manipuliert) }
    }
}
