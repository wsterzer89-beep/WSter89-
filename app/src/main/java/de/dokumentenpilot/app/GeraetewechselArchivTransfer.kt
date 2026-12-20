package de.dokumentenpilot.app

import java.io.DataInputStream
import java.io.DataOutputStream

/** Archive session after successful DPQR2 or DPQR3 authentication and confirmation. */
internal class GeraetewechselArchivTransfer(
    private val archiv: ArchivSicherung,
    private val ein: DataInputStream,
    private val aus: DataOutputStream,
    private val aktiv: () -> Unit,
    private val blockformat: Boolean = false,
    private val fortschritt: (Int, Int, Long) -> Unit
) {
    private var erledigt = 0
    private var insgesamt = 0
    private var letzterStand = 0L

    private fun bytesFortschritt(bytes: Long) {
        val zeit = System.nanoTime()
        if (insgesamt > 0 && zeit - letzterStand >= 300_000_000L) {
            letzterStand = zeit
            fortschritt(erledigt, insgesamt, bytes)
        }
    }

    private fun dokumentFortschritt(n: Int, gesamt: Int, bytes: Long) {
        erledigt = n
        insgesamt = gesamt
        fortschritt(n, gesamt, bytes)
    }

    fun senden(sprache: String, pruefungAbwarten: () -> Unit) {
        aktiv()
        aus.writeLong(archiv.transferPlatzbedarf(blockformat))
        aus.flush()
        check(ein.readUnsignedByte() == 1)
        aktiv()
        val schluessel = SicherungFormat.neuerSchluessel()
        aus.writeUTF(schluessel)
        aus.flush()
        val strom = GeraetewechselDaten.Ausgabe(aus) { bytes -> aktiv(); bytesFortschritt(bytes) }
        archiv.sichern(strom, schluessel, sprache, transferBlockformat = blockformat) { n, gesamt ->
            aktiv()
            dokumentFortschritt(n, gesamt, strom.bytes)
        }
        strom.abschliessen()
        pruefungAbwarten()
        check(ein.readUnsignedByte() == 2)
        aktiv()
        aus.writeByte(2)
        aus.flush()
        check(ein.readUnsignedByte() == 3)
    }

    fun empfangen(
        platzPruefen: (Long) -> Unit, bestaetigen: (ArchivSicherung.Plan) -> Boolean,
        uebernahmeStartet: () -> Unit, abgeschlossen: (String?) -> Unit
    ) {
        aktiv()
        val platzbedarf = ein.readLong()
        require(platzbedarf >= 0)
        platzPruefen(platzbedarf)
        aus.writeByte(1)
        aus.flush()
        val schluessel = ein.readUTF()
        require(schluessel.matches(Regex("[A-Za-z0-9_-]{43}")))
        val strom = GeraetewechselDaten.Eingabe(ein) { bytes ->
            aktiv()
            platzPruefen(0)
            bytesFortschritt(bytes)
        }
        archiv.vorbereiten(strom, schluessel, geraetewechsel = true, empfangen = { n, gesamt ->
            dokumentFortschritt(n, gesamt, strom.bytes)
        }, transferBlockformat = blockformat) { _, _ -> aktiv() }.use { plan ->
            aktiv()
            check(bestaetigen(plan))
            aktiv()
            aus.writeByte(2)
            aus.flush()
            check(ein.readUnsignedByte() == 2)
            uebernahmeStartet()
            archiv.uebernehmen(plan, { n, gesamt -> fortschritt(n, gesamt, strom.bytes) }, aktiv)
            abgeschlossen(plan.sprache)
            aus.writeByte(3)
            aus.flush()
        }
    }
}
