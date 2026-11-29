package de.dokumentenpilot.app

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArchivMetadatenTest {
    @Test fun migrationWiederholtKeineArbeitUndVerwirftKeineAltdatenBeiFehler() {
        val basis = InstrumentationRegistry.getInstrumentation().targetContext
        val ordner = kotlin.io.path.createTempDirectory(basis.cacheDir.toPath(), "metadaten").toFile()
        val context = object : ContextWrapper(basis) {
            override fun getFilesDir(): File = ordner
        }
        val bestand = ArchivMetadaten.TITEL
        val alt = ordner.resolve(bestand.alt)
        val neu = ordner.resolve(bestand.verschluesselt)
        val text = "Synthetischer Titel"
        try {
            alt.writeText(text)
            assertEquals(text, ArchivMetadaten.lesen(context, bestand) {})
            assertFalse(alt.exists())
            val anfang = neu.readBytes()
            assertEquals(text, ArchivMetadaten.lesen(context, bestand) {})
            assertArrayEquals(anfang, neu.readBytes())

            val beschaedigt = anfang.copyOf()
            beschaedigt[beschaedigt.lastIndex] = (beschaedigt.last().toInt() xor 1).toByte()
            neu.writeBytes(beschaedigt)
            alt.writeText(text)
            assertTrue(runCatching { ArchivMetadaten.lesen(context, bestand) {} }.isFailure)
            assertEquals(text, alt.readText())
            assertArrayEquals(beschaedigt, neu.readBytes())
        } finally { ordner.deleteRecursively() }
    }
}
