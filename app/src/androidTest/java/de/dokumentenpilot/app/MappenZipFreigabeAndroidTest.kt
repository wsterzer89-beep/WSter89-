package de.dokumentenpilot.app

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.FileNotFoundException

class MappenZipFreigabeAndroidTest {
    @Test fun zipKannNurWaehrendExpliziterFreigabeGelesenWerden() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val datei = TemporaerePdfFreigabe.neueDatei(app, "zip_versand", "Test.zip")
        val daten = byteArrayOf(80, 75, 5, 6)
        try {
            datei.writeBytes(daten)
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", datei)
            assertThrows(FileNotFoundException::class.java) {
                app.contentResolver.openInputStream(uri)?.close()
            }
            TemporaerePdfFreigabe.freigeben(app, datei)
            assertArrayEquals(daten, app.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            assertThrows(FileNotFoundException::class.java) {
                app.contentResolver.openOutputStream(uri)?.close()
            }
            TemporaerePdfFreigabe.verwerfen(app, datei)
            assertFalse(datei.exists())
            assertThrows(FileNotFoundException::class.java) {
                app.contentResolver.openInputStream(uri)?.close()
            }
        } finally {
            TemporaerePdfFreigabe.verwerfen(app, datei)
        }
    }
}
