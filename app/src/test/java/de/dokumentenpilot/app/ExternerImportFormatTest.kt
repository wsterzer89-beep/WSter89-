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
        // Synthetisches 2 × 2 Pixel JPEG für die JVM- und Android-Gradle-Testumgebung.
        val original = java.util.Base64.getDecoder().decode(
            "/9j/4AAQSkZJRgABAgAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcp" +
            "LDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIy" +
            "MjIyMjIyMjIyMjIyMjL/wAARCAACAAIDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAA" +
            "AgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6" +
            "Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXG" +
            "x8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREA" +
            "AgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5" +
            "OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPE" +
            "xcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD5/ooooA//2Q=="
        )
        val kommentar = "%PDF-1.4 in Metadaten".toByteArray()
        val jpeg = original.copyOfRange(0, 2) +
            byteArrayOf(-1, -2, 0, (kommentar.size + 2).toByte()) + kommentar +
            original.copyOfRange(2, original.size)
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
