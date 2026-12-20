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

    @Test fun scannerPdfOhneProviderMetadatenUndOhneTextIstGueltig() {
        val uri = Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/scan")
        val scan = ExternerImport.laden(context.contentResolver, ExternerImport.Quelle(uri, "application/pdf", scan = true),
            CancellationSignal(), "Synthetischer Scan", { error("Scanner already returned PDF") }) { bytes ->
            assertTrue(bytes.size > ExternerImport.MAX_BYTES)
            val datei = java.io.File.createTempFile("synthetic-scan", ".pdf", context.cacheDir)
            try {
                datei.writeBytes(bytes)
                android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(datei,
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    assertEquals(2, renderer.pageCount)
                    renderer.openPage(0).close()
                }
            } finally { datei.delete() }
            android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
        }
        try {
            assertEquals("Synthetischer Scan.pdf", scan.name)
            assertFalse(PdfTextebene.aeltereAndroidVersionen(context, scan.pdf, 2).values.any { it.isNotBlank() })
        } finally { scan.freigeben() }
    }

    @Test fun scanErgebnisUnterstuetztDirekteUrisUndGeordneteBildseiten() {
        val pdf = Uri.parse("content://scanner/synthetic.pdf")
        val erste = Uri.parse("content://scanner/page-1.jpg")
        val zweite = Uri.parse("content://scanner/page-2.jpg")
        val direkt = ExternerImport.scanQuelle(null, pdf, emptyList(), context.packageName)
        assertEquals(pdf, direkt.uri)
        assertTrue(direkt.scan)
        val bilder = ExternerImport.scanQuelle(null, null, listOf(erste, zweite), context.packageName)
        assertEquals(listOf(erste, zweite), bilder.seiten)
        assertEquals("image/jpeg", bilder.mime)
        val bevorzugt = ExternerImport.scanQuelle(pdf, null, listOf(erste), context.packageName)
        assertEquals(pdf, bevorzugt.uri)
        assertEquals("application/pdf", bevorzugt.mime)
        assertTrue(runCatching {
            ExternerImport.scanQuelle(null, Uri.parse("file:///synthetic.pdf"), emptyList(), context.packageName)
        }.isFailure)
    }

    @Test fun scannerClipSeitenBleibenGeordnetUndHabenVorrangVorEinzelbild() {
        val erste = Uri.parse("content://scanner/page-1.jpg")
        val zweite = Uri.parse("content://scanner/page-2.jpg")
        val empfangen = ExternerImport.scanQuelle(null, erste, emptyList(), context.packageName,
            listOf(erste, zweite), 2)
        assertEquals(listOf(erste, zweite), empfangen.seiten)
        assertEquals(2, empfangen.erwarteteSeiten)
        assertTrue(runCatching { ExternerImport.scanQuelle(null, erste, emptyList(), context.packageName,
            listOf(erste, zweite), 3) }.isFailure)
    }

    @Test fun unlesbaresScannerPdfFaelltAufEinOderMehrereJpegSeitenZurueck() {
        for (anzahl in listOf(1, 2, 3, 5)) {
            val pfade = (1..anzahl).map { seite ->
                val bitmap = android.graphics.Bitmap.createBitmap(100 + seite, 80, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                val jpeg = java.io.ByteArrayOutputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it)
                    it.toByteArray()
                }
                bitmap.recycle()
                TemporaerePdfFreigabe.erstellen(context, "pdf_vorschau", "synthetic-page-$seite.jpg", jpeg)
                    .also { pfad ->
                        if (seite == 1) android.media.ExifInterface(pfad.path).apply {
                            setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6")
                            saveAttributes()
                        }
                    }
            }
            try {
                val bilder = pfade.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }
                val quelle = ExternerImport.Quelle(Uri.parse("content://synthetic-missing/pdf"), "application/pdf",
                    scan = true, seiten = bilder)
                val datei = ExternerImport.laden(context.contentResolver, quelle, CancellationSignal(), "Synthetischer Scan",
                    { error("Scanner pages use one combined PDF") }, { seiten, signal ->
                        ScanPdf.erstellen(seiten.size, loeschen = true, exif = true) { index ->
                            ExternerImport.rohdaten(context.contentResolver,
                                ExternerImport.Quelle(seiten[index], "image/jpeg", scan = true), signal).daten
                        }
                    }) { pdf ->
                    val datei = java.io.File.createTempFile("synthetic-pages", ".pdf", context.cacheDir)
                    try {
                        datei.writeBytes(pdf)
                        android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(datei,
                            android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                            assertEquals(anzahl, renderer.pageCount)
                            for (position in 0 until anzahl) renderer.openPage(position).use {
                                assertEquals(if (position == 0) 80 else 101 + position, it.width)
                                assertEquals(if (position == 0) 101 else 80, it.height)
                            }
                        }
                    } finally { datei.delete() }
                    android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
                }
                datei.freigeben()
            } finally { pfade.forEach { it.delete() } }
        }
    }

    @Test fun scannerDateiUriGiltAusschliesslichFuerTypisierteSdkErgebnisseImSdkCache() {
        val cache = context.cacheDir
        val wurzel = java.io.File(cache, "mlkit_docscan_ui_client").apply { mkdirs() }
        val pdf = Uri.fromFile(java.io.File(wurzel, "synthetic.pdf"))
        val bild = Uri.fromFile(java.io.File(wurzel, "synthetic.jpg"))
        assertTrue(runCatching { ExternerImport.scanQuelle(pdf, null, emptyList(), context.packageName,
            erwarteteSeiten = 1) }.isFailure)
        assertEquals(pdf, ExternerImport.scanQuelle(pdf, null, listOf(bild), context.packageName,
            erwarteteSeiten = 1, gmsCache = cache).uri)
        assertTrue(runCatching { ExternerImport.scanQuelle(null, pdf, emptyList(), context.packageName,
            gmsCache = cache) }.isFailure)
        val fremd = Uri.fromFile(java.io.File(cache, "outside.pdf"))
        assertTrue(runCatching { ExternerImport.scanQuelle(fremd, null, emptyList(), context.packageName,
            erwarteteSeiten = 1, gmsCache = cache) }.isFailure)
        val content = Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import/pdf")
        val intent = Intent().setData(content).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertTrue(intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0)
        val quelle = ExternerImport.scanQuelle(content, intent.data, emptyList(), context.packageName)
        assertEquals(content, quelle.uri)
    }

    @Test fun scannerContentUriLaesstSichMitNurTemporaererLesefreigabeUebernehmen() {
        val dispatcher = Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-import")
        val uri = Uri.parse("content://de.dokumentenpilot.app.test.synthetischer-privatimport/pdf")
        val resolver = context.contentResolver
        assertTrue(runCatching { resolver.openInputStream(uri)?.close() }.isFailure)
        resolver.call(dispatcher, "grantSyntheticPdf", null, null)
        try {
            val quelle = ExternerImport.scanQuelle(uri, null, emptyList(), context.packageName)
            val datei = ExternerImport.laden(resolver, quelle, CancellationSignal(), "Synthetischer Scan",
                { error("Expected PDF") }) { bytes ->
                assertTrue(bytes.copyOf(5).toString(Charsets.US_ASCII) == "%PDF-")
                android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            }
            datei.freigeben()
            assertFalse(resolver.persistedUriPermissions.any { it.uri == uri })
        } finally { resolver.call(dispatcher, "revokeSyntheticPdf", null, null) }
        assertTrue(runCatching { resolver.openInputStream(uri)?.close() }.isFailure)
    }

    @Test fun scanPufferKannEinmalGeoeffnetWerdenUndDiagnoseEnthaeltKeineAusnahmedetails() {
        val original = ByteArray(150_000) { (it % 127).toByte() }
        val kopie = original.copyOf()
        val gepuffert = ScanUebergabe.Versiegelt.erstellen(ExternerImport.Datei("fixture", "Synthetisch", original,
            android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)))
        assertTrue(original.all { it == 0.toByte() })
        val geoeffnet = gepuffert.oeffnen {
            assertArrayEquals(kopie, it)
            android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        }
        geoeffnet.freigeben()
        assertTrue(runCatching { gepuffert.oeffnen { error("must not reopen") } }.isFailure)
        val diagnose = ScanDiagnose("test", 35, "OK", 3, true).apply { phase = ScanDiagnose.Phase.URI }
        val bericht = diagnose.bericht(SecurityException("content://private/example"))
        assertTrue(bericht.contains("DP-SCAN-03") && bericht.contains("SecurityException"))
        assertFalse(bericht.contains("content://"))
    }

    @Test fun scanAbbruchUnterbrichtVersiegelungUndOeffnenVorDerVorschau() {
        fun datei(bytes: ByteArray) = ExternerImport.Datei("fixture", "Synthetisch", bytes,
            android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
        val signal = CancellationSignal()
        val eingang = ByteArray(150_000) { 42 }
        var pruefungen = 0
        val abbruchBeimSchreiben = runCatching {
            ScanUebergabe.Versiegelt.erstellen(datei(eingang)) {
                if (++pruefungen == 3) signal.cancel()
                signal.throwIfCanceled()
            }
        }
        assertTrue(abbruchBeimSchreiben.exceptionOrNull() is android.os.OperationCanceledException)
        assertTrue(eingang.all { it == 0.toByte() })

        val versiegelt = ScanUebergabe.Versiegelt.erstellen(datei(ByteArray(150_000) { 7 }))
        pruefungen = 0
        val abbruchBeimLesen = runCatching {
            versiegelt.oeffnen({
                if (++pruefungen == 3) throw android.os.OperationCanceledException()
            }) { error("Vorschau darf bei Abbruch nicht erzeugt werden") }
        }
        assertTrue(abbruchBeimLesen.exceptionOrNull() is android.os.OperationCanceledException)
        assertTrue(runCatching { versiegelt.oeffnen { error("Abgebrochene Übergabe") } }.isFailure)
    }

    @Test fun emlUndReinerTextWerdenNichtMehrAlsDokumentimportAngeboten() {
        for (typ in listOf("message/rfc822", "text/plain")) {
            val senden = Intent(Intent.ACTION_SEND).setType(typ).setPackage(context.packageName)
            assertNull(context.packageManager.resolveActivity(senden, 0))
            assertTrue(runCatching { ExternerImport.quellen(senden, emptySet()) }.isFailure)
        }
    }

    @Test fun lesbarerSynthetischerProviderLiefertPdfUndLaesstQuelleUnveraendert() {
        val bytes = checkNotNull(FamilienTestPdf.erstellen("demo-1"))
        val pfad = TemporaerePdfFreigabe.erstellen(context, "pdf_vorschau", "import-synthetisch.pdf", bytes.copyOf())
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
                    abgebrochen, "Dokument", { error("Canceled") }, pdfVorschau = { error("Canceled") })
            }.exceptionOrNull() is android.os.OperationCanceledException)
        } finally {
            pfad.delete()
        }
    }
    @Test fun abgelaufeneFreigabeKannNichtErneutGeoeffnetWerden() {
        val bytes = "%PDF-1.4\nSynthetische Daten".toByteArray()
        val pfad = TemporaerePdfFreigabe.erstellen(context, "pdf_versand", "zeit.pdf", bytes, dauerMs = 250)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pfad)
        android.os.SystemClock.sleep(350)
        assertTrue(runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.isFailure)
        assertTrue(bytes.all { it == 0.toByte() })
    }
}
