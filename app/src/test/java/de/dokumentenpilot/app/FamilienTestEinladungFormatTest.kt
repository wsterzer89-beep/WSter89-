package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class FamilienTestEinladungFormatTest {
    @Test fun familienQrLiefertGenauDieAuthentifizierteEinladung() {
        val einladung = FamilienTestEinladungFormat.Einladung("192.168.10.3", 54321, "A".repeat(43), "f".repeat(64))
        val seite = 600
        val matrix = FamilienTestEinladungFormat.qrMatrix(FamilienTestEinladungFormat.kodieren(einladung), seite)
        val pixel = IntArray(seite * seite) { if (matrix[it % seite, it / seite]) 0xff000000.toInt() else -1 }
        val luminanz = com.google.zxing.RGBLuminanceSource(seite, seite, pixel)
        val bild = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(luminanz))
        val code = com.google.zxing.qrcode.QRCodeReader().decode(bild).text
        assertEquals(einladung, FamilienTestEinladungFormat.lesen(code))
        assertNull(GeraetewechselProtokoll.lesen(code))
        assertNull(FamilienTestEinladungFormat.lesen(
            GeraetewechselProtokoll.einladen("192.168.10.3", 54321, "f".repeat(64)).qr()
        ))
    }

    @Test fun format() {
        val e = FamilienTestEinladungFormat.Einladung("192.168.1.10", 8443, "A".repeat(43), "a".repeat(64))
        val text = FamilienTestEinladungFormat.kodieren(e)
        assertEquals(e, FamilienTestEinladungFormat.lesen(text))
        for (falsch in listOf(text.replace("DPF1", "DPF2"), text.replace("192.168.1.10", "8.8.8.8"),
            text.replace("192.168.1.10", "localhost"), text.replace("8443", "0"), text + "|extra",
            text.replace("a".repeat(64), "x".repeat(64)), "x".repeat(161))) {
            assertNull(FamilienTestEinladungFormat.lesen(falsch))
        }
    }
}
