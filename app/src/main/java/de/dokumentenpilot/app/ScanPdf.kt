package de.dokumentenpilot.app

import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

internal object ScanPdf {
    fun erstellen(anzahl: Int, loeschen: Boolean = false, exif: Boolean = false, lesen: (Int) -> ByteArray): ByteArray {
        val pdf = PdfDocument()
        try {
            for (index in 0 until anzahl) {
                val daten = lesen(index)
                try { bildSeite(pdf, index + 1, daten, exif) } finally { if (loeschen) daten.fill(0) }
            }
            return ByteArrayOutputStream().use { pdf.writeTo(it); it.toByteArray() }
        } finally { pdf.close() }
    }

    private fun bildSeite(pdf: PdfDocument, nummer: Int, daten: ByteArray, exif: Boolean) {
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
            val transformation = if (exif && grenzen.outMimeType == "image/jpeg") ausrichtung(daten) else Matrix()
            val zielRechteck = RectF(0f, 0f, breite.toFloat(), hoehe.toFloat())
            val seitenFormat = RectF(zielRechteck)
            transformation.mapRect(seitenFormat)
            transformation.postTranslate(-seitenFormat.left, -seitenFormat.top)
            val seite = pdf.startPage(PdfDocument.PageInfo.Builder(
                kotlin.math.round(seitenFormat.width()).toInt(), kotlin.math.round(seitenFormat.height()).toInt(), nummer
            ).create())
            seite.canvas.concat(transformation)
            val ziel = android.graphics.Rect(
                0, 0, breite, hoehe
            )
            seite.canvas.drawBitmap(bitmap, null, ziel, null)
            pdf.finishPage(seite)
        } finally { bitmap.recycle() }
    }
    private fun ausrichtung(daten: ByteArray): Matrix {
        val exif = try {
            ByteArrayInputStream(daten).use { ExifInterface(it) }
        } catch (_: java.io.IOException) { return Matrix() }
        val orientierung = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        return Matrix().apply {
            if (orientierung == ExifInterface.ORIENTATION_FLIP_VERTICAL) setScale(1f, -1f)
            else if (orientierung in setOf(ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                    ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE)) setScale(-1f, 1f)
            val grad = when (orientierung) {
                ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSVERSE -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSPOSE -> 270f
                else -> 0f
            }
            postRotate(grad)
        }
    }
}
