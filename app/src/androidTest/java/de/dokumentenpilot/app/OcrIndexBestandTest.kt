package de.dokumentenpilot.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OcrIndexBestandTest {
    @Test fun einIndexProVorhandenemDokumentNurBeiGueltigemText() {
        val basis = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "synthetisch-index-${UUID.randomUUID()}"
        val ordner = File(basis.cacheDir, prefix).apply { mkdir() }
        val context = object : ContextWrapper(basis) {
            override fun getFilesDir(): File = ordner
            override fun getSharedPreferences(name: String, mode: Int) = basis.getSharedPreferences("$prefix-$name", mode)
        }
        val queue = OcrWarteschlange(context)
        try {
            val key = ArchivSchluessel.holen(context, erzeugen = true)
            val ids = List(4) { "${UUID.randomUUID()}.dp" }
            val (gut, leer, beschaedigt, verwaist) = ids
            val archiv = File(ordner, "dokumente").apply { mkdir() }
            for (id in ids.take(3)) File(archiv, id).writeBytes(byteArrayOf(1))
            val index = File(ordner, "ocr_index").apply { mkdir() }
            fun schreibe(id: String, text: String) = File(index, "$id.ocr").writeBytes(
                ArchivKryptografie.verschluesseln(text.toByteArray(), key))
            schreibe(gut, "synthetischer Text")
            schreibe(leer, "")
            schreibe(verwaist, "synthetischer verwaister Text")
            File(index, "$beschaedigt.ocr").writeBytes(byteArrayOf(1))
            File(index, "falsche-id.ocr").writeBytes(byteArrayOf(1))
            val katalog = ids.map { it to "Test.pdf" } + (gut to "Umbenannt.pdf")
            val dokumente = OcrIndexBestand.dokumenteVorhanden(context, katalog)
            val stand = OcrIndexBestand.abgleichen(context, dokumente, queue)
            assertEquals(setOf(gut), stand)
            assertEquals(1 to 3, OcrIndexBestand.anzahl(dokumente, stand))
            assertEquals(listOf("$gut.ocr"), index.list().orEmpty().toList())
            assertTrue(queue.keinText(leer))
            assertTrue(queue.fehlgeschlagen(beschaedigt))
            assertEquals(3, archiv.list().orEmpty().size)
            assertEquals("synthetischer Text", OcrIndexBestand.validiertenTextLesen(context, gut, queue))
            queue.einreihen(listOf(OcrWarteschlange.Auftrag(leer, null, true)))
            assertFalse(queue.keinText(leer))
            schreibe(leer, "synthetische manuelle Wiederholung")
            assertEquals(2 to 3, OcrIndexBestand.anzahl(dokumente, OcrIndexBestand.abgleichen(context, dokumente, queue)))
        } finally {
            ordner.deleteRecursively()
            basis.deleteSharedPreferences("$prefix-ocr_warteschlange")
        }
    }
}
