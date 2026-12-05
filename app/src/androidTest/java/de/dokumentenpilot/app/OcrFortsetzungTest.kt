package de.dokumentenpilot.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrFortsetzungTest {
    private val basis = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun nachUnterbrechungWerdenNurFehlendeSeitenAnalysiert() {
        val dateien = kotlin.io.path.createTempDirectory(basis.cacheDir.toPath(), "ocr_resume").toFile()
        val context = object : ContextWrapper(basis) {
            override fun getFilesDir(): File = dateien
        }
        val id = "${UUID.randomUUID()}.dp"
        val pdf = ByteArrayOutputStream().use { out ->
            val dokument = PdfDocument()
            try {
                val paint = Paint().apply { textSize = 24f }
                for (index in 1..4) {
                    val seite = dokument.startPage(PdfDocument.PageInfo.Builder(800, 500, index).create())
                    if (index == 3) {
                        val bild = android.graphics.Bitmap.createBitmap(800, 500, android.graphics.Bitmap.Config.ARGB_8888)
                        try {
                            android.graphics.Canvas(bild).apply {
                                drawColor(android.graphics.Color.WHITE)
                                drawText("Synthetischer Nachweis fuer die Verarbeitung Seite $index", 20f, 70f, paint)
                            }
                            seite.canvas.drawBitmap(bild, 0f, 0f, null)
                        } finally { bild.recycle() }
                    } else seite.canvas.drawText("Synthetischer Nachweis fuer die Verarbeitung Seite $index", 20f, 70f, paint)
                    dokument.finishPage(seite)
                }
                dokument.writeTo(out)
            } finally {
                dokument.close()
            }
            out.toByteArray()
        }
        try {
            val key = ArchivSchluessel.holen(context, erzeugen = true)
            val stand = OcrZwischenstand(context, id, key, pdf)
            val ersterLauf = mutableListOf<Int>()
            val gestoppt = runCatching {
                OcrHilfe.textAusPdfFortsetzen(context, pdf, stand,
                    verarbeiten = { seite, _ -> ersterLauf.add(seite) },
                    vorSpeichern = {}, gespeichert = { seite, _ -> if (seite == 2) throw InterruptedException() })
            }.exceptionOrNull()
            assertTrue(gestoppt is InterruptedException)
            assertEquals(listOf(1, 2), ersterLauf)
            val cipher = OcrZwischenstand.ordner(context, id).resolve("2.gcm").readBytes()
            assertFalse(cipher.toString(Charsets.UTF_8).contains("Synthetischer"))
            val wieder = OcrZwischenstand(context, id, key, pdf.copyOf())
            val weitere = mutableListOf<Int>()
            val resultat = OcrHilfe.textAusPdfFortsetzen(context, pdf, wieder,
                verarbeiten = { seite, _ -> weitere.add(seite) }, vorSpeichern = {}, gespeichert = { _, _ -> })
            assertEquals(listOf(3, 4), weitere)
            assertTrue(resultat.text.contains("Seite 1"))
            assertTrue(resultat.text.contains("Seite 4"))
            val andereVersion = OcrZwischenstand(context, id, key, pdf + 0.toByte())
            assertNull(andereVersion.lesen(1, 4))
            assertNull(wieder.lesen(1, 5))
            Log.i("DokumentenPilotOCR", "Fortsetzung: gespeichert=2 erneut_verarbeitet=3,4 bildseite=3")
        } finally { dateien.deleteRecursively() }
    }

    @Test fun messungKatalogMit10Bis1000VerschluesseltenKategorien() {
        val prefix = "ocr-perf-${UUID.randomUUID()}-"
        val context = object : ContextWrapper(basis) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = basis.getSharedPreferences(prefix + name, mode)
        }
        val prefs = context.getSharedPreferences(ArchivEinstellungen.KATEGORIEN, Context.MODE_PRIVATE)
        val speicher = ArchivEinstellungen(context, ArchivEinstellungen.KATEGORIEN)
        try {
            for (anzahl in listOf(10, 100, 500, 1000)) {
                val ids = (1..anzahl).map { "synthetic-$it" }
                val editor = prefs.edit().clear()
                ids.forEach { editor.putString(it, "Synthetische Kategorie") }
                check(editor.commit())
                ArchivEinstellungen.migrieren(context)
                val altStart = SystemClock.elapsedRealtimeNanos()
                val altCpuStart = Debug.threadCpuTimeNanos()
                val alt = ids.associateWith { speicher.lesen(it) }
                val altCpuMs = (Debug.threadCpuTimeNanos() - altCpuStart) / 1_000_000
                val altMs = (SystemClock.elapsedRealtimeNanos() - altStart) / 1_000_000
                val neuStart = SystemClock.elapsedRealtimeNanos()
                val neuCpuStart = Debug.threadCpuTimeNanos()
                val neu = speicher.alleLesen()
                val neuCpuMs = (Debug.threadCpuTimeNanos() - neuCpuStart) / 1_000_000
                val neuMs = (SystemClock.elapsedRealtimeNanos() - neuStart) / 1_000_000
                assertEquals(alt, neu)
                Log.i("DokumentenPilotOCR", "Kategorie n=$anzahl einzeln_ms=$altMs gesammelt_ms=$neuMs einzeln_cpu_ms=$altCpuMs gesammelt_cpu_ms=$neuCpuMs")
            }
        } finally { basis.deleteSharedPreferences(prefix + ArchivEinstellungen.KATEGORIEN) }
    }
}
