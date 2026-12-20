package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class ExternerImportFormatTest {
    @Test fun manipulierteDateiUndFalscherMimeWerdenAbgelehnt() {
        assertEquals(ExternerImport.Format.PDF, ExternerImport.format("%PDF-1.4\n%%EOF\n".toByteArray()))
        assertTrue(runCatching { ExternerImport.format("%PDF-1.4\n".toByteArray()) }.isFailure)
        assertTrue(runCatching { ExternerImport.format("<html>PDF</html>".toByteArray()) }.isFailure)
        assertFalse(ExternerImport.mimePasst("image/png", ExternerImport.Format.PDF))
        assertTrue(ExternerImport.mimePasst("*/*", ExternerImport.Format.JPEG))
    }

    @Test fun dateinameVerwendetKeineTrennOderSteuerzeichen() {
        assertEquals("Miete 2026.pdf", ExternerImport.dateiname("Miete| 2026\r.JPEG", "Dokument"))
        assertEquals("Dokument.pdf", ExternerImport.dateiname(".PNG", "Dokument"))
    }
    @Test fun bildsignaturHatVorrangVorPdfTextInMetadaten() {
        val bild = java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val original = java.io.ByteArrayOutputStream().apply {
            check(javax.imageio.ImageIO.write(bild, "jpeg", this))
        }.toByteArray()
        val kommentar = "%PDF-1.4 in Metadaten".toByteArray()
        val jpeg = original.copyOfRange(0, 2) +
            byteArrayOf(-1, -2, 0, (kommentar.size + 2).toByte()) + kommentar +
            original.copyOfRange(2, original.size)
        assertNotNull(javax.imageio.ImageIO.read(jpeg.inputStream()))
        assertEquals(ExternerImport.Format.JPEG, ExternerImport.format(jpeg))
        assertEquals(ExternerImport.Format.JPEG, ExternerImport.format(jpeg + byteArrayOf(0, 13, 10)))
        assertThrows(ExternerImport.Ungueltig::class.java) { ExternerImport.format(jpeg + byteArrayOf(42)) }
        assertThrows(ExternerImport.Ungueltig::class.java) { ExternerImport.format(jpeg + ByteArray(65)) }
    }

    @Test fun pngEndmarkeUndMimeParameterWerdenGeprueft() {
        val png = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aA9sAAAAASUVORK5CYII=")
        assertEquals(ExternerImport.Format.PNG, ExternerImport.format(png + byteArrayOf(0, 10)))
        assertThrows(ExternerImport.Ungueltig::class.java) { ExternerImport.format(png.copyOf(png.size - 1)) }
        assertTrue(ExternerImport.mimePasst(" Image/PNG ; charset=binary ", ExternerImport.Format.PNG))
        assertFalse(ExternerImport.mimePasst("image/jpeg; charset=binary", ExternerImport.Format.PNG))
    }

}
