package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class FamilienKopieProviderTest {
    @Test
    fun neueFreigabeEntwertetVorherigenUriUndLoeschtAltenPuffer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = "%PDF-1.4\nSynthetische Familienkopie\n%%EOF".toByteArray()
        val puffer = original.copyOf()
        val uri = FamilienKopieProvider.bereitstellen(context, "Synthetisch.pdf", puffer)
        val gelesen = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertArrayEquals(original, gelesen)

        FamilienKopieProvider.bereitstellen(context, "Zweite.pdf", original.copyOf())
        assertTrue(puffer.all { it == 0.toByte() })
        val fehler = runCatching { context.contentResolver.openInputStream(uri)?.close() }.exceptionOrNull()
        assertTrue(fehler is FileNotFoundException)
    }
}
