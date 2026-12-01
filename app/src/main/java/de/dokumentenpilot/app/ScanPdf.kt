package de.dokumentenpilot.app

import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

internal object ScanPdf {
    fun erstellen(anzahl: Int, loeschen: Boolean = false, lesen: (Int) -> ByteArray): ByteArray {
        val pdf = PdfDocument()
        try {
            for (index in 0 until anzahl) {
                val daten = lesen(index)
                try { bildSeite(pdf, index + 1, daten) } finally { if (loeschen) daten.fill(0) }
            }
            return ByteArrayOutputStream().use { pdf.writeTo(it); it.toByteArray() }
        } finally { pdf.close() }
    }

    private fun bildSeite(pdf: PdfDocument, nummer: Int, daten: ByteArray) {
        // Read dimensions first to avoid allocating a full camera-resolution bitmap.
        val grenzen = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(daten, 0, daten.size, grenzen)
        require(grenzen.outWidth in 1..20000 && grenzen.outHeight in 1..20000 &&
            grenzen.outWidth.toLong() * grenzen.outHeight <= 60_000_000 &&
            grenzen.outMimeType in setOf("image/jpeg", "image/png")) { "Bild nicht lesbar" }
        var sample = 1
        while (maxOf(grenzen.outWidth, grenzen.outHeight) / sample >= 3200) {
            sample *= 2
        }
        val optionen = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(
            daten, 0, daten.size, optionen
        ) ?: throw IllegalArgumentException("Bild nicht lesbar")

        val maxSeite = 1600f
        val faktor = minOf(
            maxSeite / bitmap.width,
            maxSeite / bitmap.height,
            1f
        )
        val breite = (bitmap.width * faktor).toInt().coerceAtLeast(1)
        val hoehe = (bitmap.height * faktor).toInt().coerceAtLeast(1)

        try {
            val seite = pdf.startPage(
                PdfDocument.PageInfo.Builder(breite, hoehe, nummer).create()
            )
            val ziel = android.graphics.Rect(
                0, 0, breite, hoehe
            )
            seite.canvas.drawBitmap(bitmap, null, ziel, null)
            pdf.finishPage(seite)
        } finally { bitmap.recycle() }
    }
}
