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
    @Test
    fun abgelaufeneKopieGibtBeidePlaetzeFreiObwohlEmpfaengerOffenBleiben() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val alt = FamilienKopieProvider.bereitstellen(context, "Gross.pdf", ByteArray(1024 * 1024), 500L)
        resolver.openFileDescriptor(alt, "r")!!.use {
            resolver.openFileDescriptor(alt, "r")!!.use {
                android.os.SystemClock.sleep(650L)
                val original = "%PDF-1.4\nSynthetisch\n%%EOF".toByteArray()
                val neu = FamilienKopieProvider.bereitstellen(context, "Neu.pdf", original.copyOf())
                val bis = android.os.SystemClock.elapsedRealtime() + 2_000L
                var stream: java.io.InputStream? = null
                while (stream == null && android.os.SystemClock.elapsedRealtime() < bis) {
                    stream = runCatching { resolver.openInputStream(neu) }.getOrNull()
                    if (stream == null) android.os.SystemClock.sleep(20L)
                }
                assertArrayEquals(original, checkNotNull(stream).use { it.readBytes() })
            }
        }
    }
}
