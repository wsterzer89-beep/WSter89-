package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test

class FamilienHintergrundLaufzeitTest {
    private var minuten = 0L
    private val laufzeit = FamilienHintergrundLaufzeit { minuten * 60_000 }

    @Test fun alleDauernBeginnenErstBeiAktivierung() {
        val erwartungen = listOf(0L, 30L, 60L, 240L, 720L, null)
        FamilienFreigabedauer.entries.zip(erwartungen).forEach { (dauer, erwartet) ->
            assertEquals(0L, laufzeit.rest(dauer.name))
            laufzeit.aktivieren(dauer.name, dauer)
            assertEquals(erwartet?.times(60_000), laufzeit.rest(dauer.name))
        }
        minuten = 800
        assertEquals(listOf(FamilienFreigabedauer.UNBEGRENZT.name), laufzeit.aktive { true })
        assertNull(laufzeit.rest(FamilienFreigabedauer.UNBEGRENZT.name))
    }

    @Test fun gekoppelteGeraeteHabenUnabhaengigeBeginnUndEndzeiten() {
        laufzeit.aktivieren("a", FamilienFreigabedauer.MINUTEN_30)
        minuten = 10
        laufzeit.aktivieren("b", FamilienFreigabedauer.STUNDE)
        laufzeit.aktivieren("c", FamilienFreigabedauer.UNBEGRENZT)
        minuten = 30
        assertEquals(listOf("b", "c"), laufzeit.aktive { true })
        assertEquals(40 * 60_000L, laufzeit.rest("b"))
        laufzeit.beenden("c")
        assertEquals(listOf("b"), laufzeit.aktive { true })
        laufzeit.alleBeenden()
        assertTrue(laufzeit.aktive { true }.isEmpty())
    }

    @Test fun aenderungNutztUrspruenglichenStartUndReaktiviertKeineAbgelaufeneFreigabe() {
        laufzeit.aktivieren("a", FamilienFreigabedauer.STUNDE)
        minuten = 35
        laufzeit.aendern("a", FamilienFreigabedauer.STUNDEN_4)
        assertEquals(205 * 60_000L, laufzeit.rest("a"))
        laufzeit.aendern("a", FamilienFreigabedauer.MINUTEN_30)
        assertEquals(0L, laufzeit.rest("a"))
        laufzeit.aendern("a", FamilienFreigabedauer.UNBEGRENZT)
        assertEquals(0L, laufzeit.rest("a"))
        laufzeit.aktivieren("a", FamilienFreigabedauer.MINUTEN_30)
        minuten = 65
        laufzeit.aendern("a", FamilienFreigabedauer.UNBEGRENZT)
        assertEquals(0L, laufzeit.rest("a"))
    }

    @Test fun wlanUnterbrechungPausiertNichtDieFristUndBeendenBetrifftNurDenEigentuemer() {
        val gegenrichtung = FamilienHintergrundLaufzeit { minuten * 60_000 }
        laufzeit.aktivieren("a", FamilienFreigabedauer.STUNDE)
        laufzeit.aktivieren("b", FamilienFreigabedauer.STUNDEN_4)
        gegenrichtung.aktivieren("owner", FamilienFreigabedauer.STUNDEN_12)
        assertEquals(0L, laufzeit.rest("c"))
        val staendigeFreigaben = setOf("a", "b", "c")
        fun anfragen(wlan: Boolean) = staendigeFreigaben.filter { wlan && laufzeit.rest(it) != 0L }
        assertEquals(listOf("a", "b"), anfragen(true))
        assertTrue(anfragen(false).isEmpty())
        minuten = 60
        assertEquals(listOf("b"), anfragen(true))
        assertEquals(180L * 60_000, laufzeit.rest("b"))
        laufzeit.alleBeenden()
        assertTrue(anfragen(true).isEmpty())
        assertEquals(660L * 60_000, gegenrichtung.rest("owner"))
        assertEquals(setOf("a", "b", "c"), staendigeFreigaben)
    }

    @Test fun widerrufStopptEineLaufendeNormalePdfUebertragung() {
        val id = "fca27388-6161-4c35-a4c0-701bee636cf7.dp"
        val pdf = ByteArray(3 * 1024 * 1024)
        "%PDF-".toByteArray().copyInto(pdf)
        laufzeit.aktivieren("a", FamilienFreigabedauer.STUNDE)
        laufzeit.aktivieren("b", FamilienFreigabedauer.STUNDEN_4)
        var datenBloecke = 0
        val ausgabe = java.io.DataOutputStream(object : java.io.OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len >= 1024 * 1024) {
                    datenBloecke++
                    laufzeit.beenden("a")
                }
            }
        })
        val anfrage = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply { writeByte(0); writeUTF(id) }
        }.toByteArray()
        val archiv = FamilienArchivAustausch(
            katalog = { listOf(FamilienArchivAustausch.Eintrag(id, "Synthetisch", true, false)) },
            lesen = { _, _, liefern -> runCatching { liefern(pdf) }.isSuccess },
            darfAnsehen = { _, _ -> true },
            auswaehlen = { _, _, _, _ -> null },
            empfangen = { _, _, _ -> }
        )
        assertFalse(archiv.senden("a", java.io.DataInputStream(anfrage.inputStream()), ausgabe,
            { laufzeit.rest("a") != 0L }) {})
        assertEquals(1, datenBloecke)
        assertEquals(4L * 60L * 60_000, laufzeit.rest("b"))
    }

    @Test fun kopplungswiderrufUndProzessneustartVerwerfenAktivierungen() {
        laufzeit.aktivieren("a", FamilienFreigabedauer.UNBEGRENZT)
        assertTrue(laufzeit.aktive { false }.isEmpty())
        assertEquals(0L, laufzeit.rest("a"))
        val nachNeustart = FamilienHintergrundLaufzeit { 0L }
        assertEquals(0L, nachNeustart.rest("a"))
    }
}
