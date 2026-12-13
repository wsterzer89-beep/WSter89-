package de.dokumentenpilot.app

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class SicherungDateiSchreibenTest {
    @Test fun automatischerZeitplanWartetAufDasVorgegebeneIntervall() {
        val tag = 86_400_000L
        for (intervall in listOf(1L, 7L, 30L)) {
            assertFalse(SicherungDateiSchreiben.faellig(intervall.toString(), "$tag", tag * (intervall + 1) - 1))
            assertTrue(SicherungDateiSchreiben.faellig(intervall.toString(), "$tag", tag * (intervall + 1)))
        }
        assertFalse(SicherungDateiSchreiben.faellig("0", null, 31 * tag))
        assertFalse(SicherungDateiSchreiben.faellig("7", "${31 * tag}", 30 * tag))
    }

    @Test fun verschluesselteSicherungsdateiErfordertUnveraenderteRueckleseprobe() {
        val code = Sicherungsschluessel.neu()
        fun schreiben(tamper: Boolean): Long {
            val datei = ByteArrayOutputStream()
            val anzahl = SicherungDateiSchreiben.schreiben({ datei }, {
                datei.toByteArray().apply { if (tamper) this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
                    .inputStream()
            }, { aus ->
                SicherungFormat.Schreiber(aus, code).apply {
                    schreiben(SicherungFormat.METADATEN, byteArrayOf(42))
                    beenden()
                }
            }, { ein ->
                SicherungFormat.Leser(ein, code).apply {
                    assertArrayEquals(byteArrayOf(42), lesen(SicherungFormat.METADATEN))
                    lesen(SicherungFormat.ENDE)
                }
            })
            assertEquals(datei.size().toLong(), anzahl)
            return anzahl
        }
        assertTrue(schreiben(false) > 0)
        assertThrows(SicherungFormat.Fehler::class.java) { schreiben(true) }
    }
}
