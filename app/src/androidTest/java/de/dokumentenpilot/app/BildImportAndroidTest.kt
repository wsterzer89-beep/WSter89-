package de.dokumentenpilot.app

import android.graphics.Bitmap
import android.os.CancellationSignal
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BildImportAndroidTest {
    @Test fun jpegUndPngMitProviderNachlaufWerdenInPdfUmgewandelt() {
        for ((kompression, mime) in listOf(
            Bitmap.CompressFormat.JPEG to "image/jpeg",
            Bitmap.CompressFormat.PNG to "image/png"
        )) {
            val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            val bytes = try {
                ByteArrayOutputStream().apply { check(bitmap.compress(kompression, 90, this)) }.toByteArray()
            } finally { bitmap.recycle() }
            val datei = ExternerImport.pdfAufbereiten(
                ExternerImport.Rohdatei("Synthetisches Bild", "$mime; charset=binary", bytes + byteArrayOf(0, 10)),
                "image/*", CancellationSignal(), "Dokument",
                { bild -> ScanPdf.erstellen(1) { bild } },
                { pdf ->
                    assertEquals(ExternerImport.Format.PDF, ExternerImport.format(pdf))
                    Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                }
            )
            try { assertEquals("Synthetisches Bild.pdf", datei.name) }
            finally { datei.freigeben() }
        }
    }
}
