package de.dokumentenpilot.app

import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExternerImportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pdf = Uri.parse("content://sender.synthetic/one")
    private val bild = Uri.parse("content://sender.synthetic/two")

    @Test fun manifestUndQuellenUnterstuetzenSendenMehrfachUndOeffnen() {
        val einzel = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, pdf)
        val mehrfach = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(pdf, bild, pdf))
        val oeffnen = Intent(Intent.ACTION_VIEW).setDataAndType(bild, "image/png")
        val einladung = Intent(Intent.ACTION_VIEW, Uri.parse("dokumentenpilot://familie/einladung/TEST"))
        for (intent in listOf(einzel, mehrfach, oeffnen, einladung)) {
            assertNotNull(context.packageManager.resolveActivity(intent.setPackage(context.packageName), 0))
        }
        assertEquals(listOf(pdf), ExternerImport.quellen(einzel, emptySet()).map { it.uri })
        assertEquals(listOf(pdf, bild), ExternerImport.quellen(mehrfach, emptySet()).map { it.uri })
        assertEquals(listOf(bild), ExternerImport.quellen(oeffnen, emptySet()).map { it.uri })
        assertFalse(ExternerImport.istDateiIntent(einladung))
        assertTrue(runCatching { ExternerImport.quellen(einzel, setOf("sender.synthetic")) }.isFailure)
        assertTrue(runCatching {
            ExternerImport.quellen(einzel.putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///test.pdf")), emptySet())
        }.isFailure)
    }

    @Test fun lesbarerSynthetischerProviderLiefertPdfUndLaesstQuelleUnveraendert() {
        val pfad = File(File(context.cacheDir, "pdf_vorschau").apply { mkdirs() }, "import-synthetisch.pdf")
        val bytes = checkNotNull(FamilienTestPdf.erstellen("demo-1"))
        pfad.writeBytes(bytes)
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pfad)
            val datei = ExternerImport.laden(context.contentResolver, ExternerImport.Quelle(uri, "application/pdf"),
                CancellationSignal(), "Dokument", { error("No image conversion") }) {
                android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
            }
            try {
                assertEquals("import-synthetisch.pdf", datei.name)
                assertArrayEquals(bytes, datei.pdf)
                assertArrayEquals(bytes, pfad.readBytes())
            } finally {
                datei.freigeben()
            }
            val abgebrochen = CancellationSignal().apply { cancel() }
            assertTrue(runCatching {
                ExternerImport.laden(context.contentResolver, ExternerImport.Quelle(uri, "application/pdf"),
                    abgebrochen, "Dokument", { error("Canceled") }, { error("Canceled") })
            }.exceptionOrNull() is android.os.OperationCanceledException)
        } finally {
            pfad.delete()
        }
    }
}
