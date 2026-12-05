package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class OcrFreigabeTest {
    @Test fun freigabeBindetIdUndMonotoneFrist() {
        val lease = OcrFreigabe(setOf("eins", "zwei"), 1000L, false)
        assertTrue(lease.erlaubt("eins", 999L))
        assertFalse(lease.erlaubt("eins", 1000L))
        assertFalse(lease.erlaubt("neu", 0L))
        val alle = OcrFreigabe(setOf("eins"), null, true)
        assertTrue(alle.erlaubt("eins", Long.MAX_VALUE))
        assertFalse(alle.erlaubt("zwei", 1L))
    }
}
