package de.dokumentenpilot.app

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

internal object GeraetewechselQrLeser {
    fun lesen(quelle: LuminanceSource): String? {
        versuchen(quelle)?.let { return it }

        // ZXing's location detection can depend on the orientation of the same QR raster.
        val breite = quelle.width
        val hoehe = quelle.height
        if (breite.toLong() * hoehe !in 1..MAX_RETRY_PIXEL) return null
        val original = quelle.matrix
        val gedreht = ByteArray(breite * hoehe)
        try {
            for (y in 0 until hoehe) {
                for (x in 0 until breite) {
                    gedreht[(breite - 1 - x) * hoehe + y] = original[y * breite + x]
                }
            }
            versuchen(PlanarYUVLuminanceSource(gedreht, hoehe, breite, 0, 0, hoehe, breite, false))?.let { return it }
            for (position in gedreht.indices) gedreht[position] = original[gedreht.lastIndex - position]
            return versuchen(PlanarYUVLuminanceSource(gedreht, breite, hoehe, 0, 0, breite, hoehe, false))
        } finally {
            gedreht.fill(0)
        }
    }

    private fun versuchen(quelle: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(quelle))).text
    } catch (_: ReaderException) {
        null
    }

    private const val MAX_RETRY_PIXEL = 2_500_000L
}
