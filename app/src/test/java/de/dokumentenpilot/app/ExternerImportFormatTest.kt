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
}
