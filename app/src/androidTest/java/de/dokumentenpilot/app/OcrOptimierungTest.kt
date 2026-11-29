package de.dokumentenpilot.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OcrOptimierungTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun gemischteMehrseitigePdfUndMessung() {
        val pdf = gemischtePdf()
        val textEbene = PdfTextebene.aeltereAndroidVersionen(context, pdf, 3)
        assertTrue(textEbene[0].orEmpty().contains("Synthetischer Mietvertrag"))
        assertTrue(textEbene[1].orEmpty().isBlank())
        assertTrue(textEbene[2].orEmpty().contains("Synthetische Versicherung"))

        // Compare both paths on the same synthetic input. This is a wall-clock smoke measurement.
        val altStart = SystemClock.elapsedRealtime()
        val alt = OcrHilfe.textAusPdfNurRaster(context, pdf)
        val altMs = SystemClock.elapsedRealtime() - altStart
        val neuStart = SystemClock.elapsedRealtime()
        val fortschritt = mutableListOf<Pair<Int, Int>>()
        val erkannt = OcrHilfe.textAusPdfMitFortschritt(context, pdf) { seite, gesamt -> fortschritt.add(seite to gesamt) }
        val neu = erkannt.text
        assertFalse(erkannt.unvollstaendig)
        val neuMs = SystemClock.elapsedRealtime() - neuStart
        assertTrue(alt.contains("Kontoauszug", ignoreCase = true))
        assertTrue(neu.contains("Kontoauszug", ignoreCase = true))
        assertTrue(neu.indexOf("Mietvertrag") < neu.indexOf("Kontoauszug"))
        assertTrue(neu.indexOf("Kontoauszug") < neu.indexOf("Versicherung"))
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), fortschritt)
        val messung = "Synthetische Misch-PDF (3 Seiten): raster_ms=$altMs optimiert_ms=$neuMs"
        Log.i("DokumentenPilotOCR", messung)
        println(messung)
    }

    @Test fun warteschlangeSpeichertUndEntdoppeltAuftraege() {
        val prefs = context.getSharedPreferences("ocr_warteschlange", android.content.Context.MODE_PRIVATE)
        val alteWerte = prefs.all
        val id = "${UUID.randomUUID()}.dp"
        val anderer = "${UUID.randomUUID()}.dp"
        try {
            prefs.edit().clear().commit()
            val queue = OcrWarteschlange(context)
            val auftrag = OcrWarteschlange.Auftrag(id, "synthetic-folder", false)
            queue.einreihen(listOf(auftrag, auftrag, OcrWarteschlange.Auftrag(anderer, null, false)))
            val neu = OcrWarteschlange(context)
            assertEquals(setOf(id, anderer), neu.auftraege().map { it.id }.toSet())
            neu.nurLaden = true
            assertNull(neu.naechster(false))
            assertNotNull(neu.naechster(true))
            neu.modus = OcrWarteschlange.Modus.MANUELL
            assertNull(neu.naechster(true))
            neu.einreihen(listOf(auftrag.copy(mappe = null, manuell = true)))
            assertEquals(auftrag.copy(manuell = true), neu.naechster(false))
            neu.pausiert = true
            assertNull(neu.naechster(true))
            neu.pausiert = false
            neu.abschliessen(id, fehler = true)
            assertTrue(OcrWarteschlange(context).fehlgeschlagen(id))
            neu.modus = OcrWarteschlange.Modus.AUS
            assertNull(neu.naechster(true))
            neu.verwerfen()
            assertTrue(neu.auftraege().isEmpty())
        } finally {
            val editor = prefs.edit().clear()
            alteWerte.forEach { (key, value) ->
                if (value is Boolean) editor.putBoolean(key, value)
                if (value is String) editor.putString(key, value)
            }
            editor.commit()
        }
    }

    private fun gemischtePdf(): ByteArray {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 36f }
        val zeilen = listOf(
            "Synthetischer Mietvertrag fuer das Beispielhaus",
            "Synthetischer Kontoauszug fuer das Beispielkonto",
            "Synthetische Versicherung fuer das Beispielfahrzeug"
        )
        val pdf = PdfDocument()
        try {
            zeilen.forEachIndexed { index, zeile ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(1100, 480, index + 1).create())
                if (index == 1) {
                    val bitmap = Bitmap.createBitmap(1100, 480, Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(bitmap).apply {
                            drawColor(Color.WHITE)
                            drawText(zeile, 40f, 140f, paint)
                        }
                        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    } finally { bitmap.recycle() }
                } else page.canvas.drawText(zeile, 40f, 140f, paint)
                pdf.finishPage(page)
            }
            return ByteArrayOutputStream().use { out -> pdf.writeTo(out); out.toByteArray() }
        } finally { pdf.close() }
    }
}
