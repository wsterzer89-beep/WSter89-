package de.dokumentenpilot.app

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class ArchivPdfDeskriptorAndroidTest {
    @Test fun seekUeberBlockgrenzeOhnePdfKlartextdatei() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val datei = File.createTempFile("block-pdf-", ".gcm", app.cacheDir)
        try {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val block = ByteArray(ArchivPdfBloecke.BLOCK)
            ArchivPdfBloecke.schreiben(datei, block.size + 2, key, {}) { aus ->
                block[block.lastIndex] = 7
                aus.write(block)
                aus.write(byteArrayOf(8, 9))
            }
            val fd = ArchivPdfDeskriptor.oeffnen(app, datei, key) {}
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { ein ->
                Os.lseek(fd.fileDescriptor, (block.size - 1).toLong(), OsConstants.SEEK_SET)
                val bytes = ByteArray(3)
                java.io.DataInputStream(ein).readFully(bytes)
                assertArrayEquals(byteArrayOf(7, 8, 9), bytes)
            }
        } finally { datei.delete() }
    }
}
