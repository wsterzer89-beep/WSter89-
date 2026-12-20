package de.dokumentenpilot.app

import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GeraetewechselProtokollTest {
    private val qr = GeraetewechselProtokoll.einladen("192.168.10.3", 12345, "ab".repeat(32))

    @Test fun qrValidiertVersionUndPrivatenEndpunkt() {
        assertEquals(qr, GeraetewechselProtokoll.lesen(qr.qr()))
        assertNull(GeraetewechselProtokoll.lesen(qr.qr().replace("DPQR2", "DPQR1")))
        assertNull(GeraetewechselProtokoll.lesen(qr.qr().replace("192.168.10.3", "8.8.8.8")))
    }

    @Test fun erlaubtNurEinmalUndNurInnerhalbDerFrist() {
        var zeit = 100L
        val autorisierung = GeraetewechselProtokoll.Autorisierung { zeit }
        assertFalse(autorisierung.verbrauchen(true, false))
        zeit += 119_999
        val threads = Executors.newFixedThreadPool(4)
        try {
            val ergebnisse = (1..16).map { threads.submit<Boolean> { autorisierung.verbrauchen(true, true) } }
            assertEquals(1, ergebnisse.count { it.get(2, TimeUnit.SECONDS) })
        } finally { threads.shutdownNow() }
        val ablauf = GeraetewechselProtokoll.Autorisierung { zeit }
        zeit += 120_000L
        assertFalse(ablauf.verbrauchen(true, true))
    }

    @Test fun beideGeraeteSehenGleichenCodeUndPruefenDaten() {
        paar(true, qr)
    }

    @Test fun ablehnungOderManipuliertesGeheimnisStopptVorDemDatenstrom() {
        paar(false, qr)
        val anderes = GeraetewechselProtokoll.einladen(qr.transport.host, qr.transport.port, qr.transport.fingerprint)
        paar(true, qr.copy(transport = anderes.transport))
    }

    @Test fun neueVersionBindetBlockformatUndAlteVersionBleibtLesbar() {
        val gross = qr.copy(blockformat = true)
        assertTrue(gross.qr().startsWith("DPQR3|"))
        assertEquals(gross, GeraetewechselProtokoll.lesen(gross.qr()))
        paar(true, gross, gross)
        paar(true, qr, gross)
        paar(true, gross)
    }

    private fun paar(zustimmung: Boolean, clientEinladung: GeraetewechselProtokoll.Einladung,
                     serverEinladung: GeraetewechselProtokoll.Einladung = qr) {
        val codes = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val sollErfolg = zustimmung && clientEinladung == serverEinladung
        val erlaubnis = GeraetewechselProtokoll.Autorisierung { 0 }
        val worker = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { listener ->
                val host = worker.submit<Boolean> {
                    listener.accept().use { socket ->
                        socket.soTimeout = 2_000
                        runCatching { austausch(socket, serverEinladung, erlaubnis, true, codes) }.isSuccess
                    }
                }
                val client = Socket(java.net.InetAddress.getLoopbackAddress(), listener.localPort).use { socket ->
                    socket.soTimeout = 2_000
                    runCatching { austausch(socket, clientEinladung, null, zustimmung, codes) }.isSuccess
                }
                assertEquals(sollErfolg, client)
                assertEquals(sollErfolg, host.get(3, TimeUnit.SECONDS))
                assertEquals(!sollErfolg, erlaubnis.offen())
                if (clientEinladung == serverEinladung) {
                    assertEquals(2, codes.size)
                    assertEquals(1, codes.toSet().size)
                } else assertTrue(codes.isEmpty())
            }
        } finally { worker.shutdownNow() }
    }

    private fun austausch(socket: Socket, e: GeraetewechselProtokoll.Einladung,
                          a: GeraetewechselProtokoll.Autorisierung?, ok: Boolean, codes: MutableCollection<String>) {
        GeraetewechselProtokoll.austausch(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream),
            e, a, { codes.add(it); ok }, {}) { quelle, ein, aus ->
                if (quelle) {
                    aus.writeInt(4711)
                    aus.flush()
                    check(ein.readUnsignedByte() == 1)
                } else {
                    check(ein.readInt() == 4711)
                    aus.writeByte(1)
                    aus.flush()
                }
            }
    }
}
