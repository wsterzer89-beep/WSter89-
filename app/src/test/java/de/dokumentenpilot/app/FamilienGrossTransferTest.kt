package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FamilienGrossTransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val id = "00000000-0000-0000-0000-000000000001.dp"

    @Test fun hundertMiBUeberSocketMitArchivBerechtigungUndHash() {
        val n = 100 * 1024 * 1024
        val dokument = FamilienArchivAustausch.Eintrag(id, "Synthetisch", false, false,
            kopien = setOf(FamilienArchivAustausch.Kopie.UEBERNEHMEN))
        val host = FamilienArchivAustausch(
            katalog = { listOf(dokument) }, lesen = { _, _, _ -> error("Legacy path") },
            darfAnsehen = { _, _ -> true }, auswaehlen = { _, _, _, _ -> null },
            empfangen = { _, _, _ -> },
            darfKopie = { _, _, kopie -> kopie == FamilienArchivAustausch.Kopie.UEBERNEHMEN },
            blockQuelle = { _, _ -> FamilienArchivAustausch.BlockPdf(n) { aktiv, aus ->
                val block = ByteArray(FamilienTransferStaging.BLOCKGROESSE)
                "%PDF-".toByteArray().copyInto(block)
                repeat(n / block.size) { i ->
                    aktiv()
                    if (i == 1) block.fill(0)
                    aus.write(block)
                }
            } }
        )
        var empfangen = 0
        val client = FamilienArchivAustausch(
            katalog = { error("Client") }, lesen = { _, _, _ -> error("Client") },
            darfAnsehen = { _, _ -> false },
            auswaehlen = { _, dokumente, _, _ ->
                assertTrue(dokumente.single().blockKopie)
                FamilienArchivAustausch.Anfrage(id, kopie = FamilienArchivAustausch.Kopie.UEBERNEHMEN)
            }, empfangen = { _, _, _ -> error("Legacy path") },
            blockEmpfangen = { entry, _, ein, groesse, aktiv, verbunden ->
                assertEquals(id, entry.id)
                assertEquals(n, groesse)
                FamilienTransferStaging.empfangenMitNachweis(temp.root, ein, n,
                    { FamilienTransferProtokoll.hashLesen(ein) }, { check(aktiv()) }, {}).use { staging ->
                    assertTrue(verbunden())
                    staging.ausgeben(object : OutputStream() {
                        override fun write(b: Int) = error("Block erwartet")
                        override fun write(b: ByteArray, off: Int, len: Int) { empfangen += len }
                    }) { check(aktiv()) }
                }
            })
        val worker = Executors.newSingleThreadExecutor()
        try {
            val loopback = InetAddress.getLoopbackAddress()
            ServerSocket(0, 1, loopback).use { server ->
                val sender = worker.submit<Boolean> {
                    server.accept().use { socket ->
                        host.senden("peer", DataInputStream(socket.getInputStream()),
                            DataOutputStream(socket.getOutputStream()), { true },
                            metadaten = true, erweiterungen = true, blocktransfer = true) { socket.soTimeout = it }
                    }
                }
                Socket(loopback, server.localPort).use { socket ->
                    socket.soTimeout = 30_000
                    assertTrue(client.empfangen("peer", DataInputStream(socket.getInputStream()),
                        DataOutputStream(socket.getOutputStream()), { true },
                        metadaten = true, erweiterungen = true, blocktransfer = true) { socket.soTimeout = it })
                }
                assertTrue(sender.get(30, TimeUnit.SECONDS))
            }
        } finally { worker.shutdownNow() }
        assertFalse(client.weiterAnzeigen())
        assertEquals(n, empfangen)
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun falscherNachweisOderFehlenderSpeicherHinterlaesstKeinenTeilbestand() {
        val n = 21 * 1024 * 1024
        val ausgabe = java.io.ByteArrayOutputStream()
        FamilienTransferProtokoll.senden(DataOutputStream(ausgabe), n, {}) {
            throw FamilienGrossTransfer.RessourcenFehlen()
        }
        assertEquals(FamilienTransferProtokoll.RESSOURCEN_FEHLEN,
            DataInputStream(ausgabe.toByteArray().inputStream()).use { it.readInt() })

        val pdf = "%PDF-synthetisch".toByteArray()
        assertThrows(IllegalArgumentException::class.java) {
            FamilienTransferStaging.empfangenMitNachweis(temp.root, pdf.inputStream(), pdf.size,
                { ByteArray(32) }, {}, {})
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun empfangBleibtVorErstemBlockGueltigAberPublikationBrauchtInteraktivesArchiv() {
        var zeit = 100L
        val job = FamilienGrossTransfer.Empfang { zeit }
        zeit += 15_000
        assertEquals(285_000L, job.restzeit())
        assertFalse(job.darfEmpfangen(verbunden = true, dienstAktiv = false))
        assertTrue(job.darfEmpfangen(verbunden = true, dienstAktiv = true))
        assertFalse(job.darfUebernehmen(archivAktiv = false, verbunden = true, dienstAktiv = true))
        assertFalse(job.darfUebernehmen(archivAktiv = true, verbunden = false, dienstAktiv = true))
        assertTrue(job.darfUebernehmen(archivAktiv = true, verbunden = true, dienstAktiv = true))
        job.abbrechen()
        assertFalse(job.darfUebernehmen(archivAktiv = true, verbunden = true, dienstAktiv = true))
    }

    @Test fun nurErfassteBloeckeVerlaengernBisZurAbsolutenFrist() {
        var zeit = 100L
        val job = FamilienGrossTransfer.Empfang { zeit }
        repeat(3) {
            zeit += 4 * 60_000
            job.blockEmpfangen()
            assertTrue(job.aktiv())
        }
        assertEquals(3 * 60_000L, job.restzeit())
        zeit += 3 * 60_000
        assertFalse(job.aktiv())
        assertThrows(IllegalStateException::class.java) { job.blockEmpfangen() }
        val untätig = FamilienGrossTransfer.Empfang { zeit }
        zeit += 5 * 60_000
        assertFalse(untätig.aktiv())
    }

    @Test fun speichergrenzeUndEmpfangsfristSindFailClosed() {
        val bedarf = FamilienGrossTransfer.budget(100 * 1024 * 1024)
        assertTrue(FamilienGrossTransfer.reicht(bedarf, 0, bedarf, bedarf))
        assertFalse(FamilienGrossTransfer.reicht(bedarf, 1, bedarf, bedarf))
        assertFalse(FamilienGrossTransfer.reicht(bedarf, 0, bedarf - 1, bedarf))
        var zeit = 10L
        val ablauf = FamilienGrossTransfer.Empfang { zeit }
        assertTrue(ablauf.aktiv())
        zeit += FamilienGrossTransfer.EMPFANG_MS
        assertFalse(ablauf.aktiv())
        val widerrufen = FamilienGrossTransfer.Empfang { zeit }
        widerrufen.abbrechen()
        assertFalse(widerrufen.aktiv())
    }
}
