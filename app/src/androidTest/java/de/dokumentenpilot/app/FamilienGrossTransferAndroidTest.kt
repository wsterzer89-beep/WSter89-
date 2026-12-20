package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class FamilienGrossTransferAndroidTest {
    @Test fun tlsWaehltBlockpfadNurWennBeideSeitenIhnAnbieten() {
        pruefen(serverNeu = true, clientNeu = true)
        pruefen(serverNeu = true, clientNeu = false)
        pruefen(serverNeu = false, clientNeu = true)
    }

    private fun pruefen(serverNeu: Boolean, clientNeu: Boolean) {
        val loopback = InetAddress.getLoopbackAddress()
        val worker = Executors.newSingleThreadExecutor()
        try {
            FamilienTestIdentitaet.erstellen(10).use { serverId ->
                val listener = serverId.context.serverSocketFactory.createServerSocket(0, 1, loopback) as SSLServerSocket
                listener.use {
                    listener.soTimeout = 5_000
                    val server = worker.submit<Boolean> {
                        (listener.accept() as SSLSocket).use { peer ->
                            peer.soTimeout = 5_000
                            peer.enabledProtocols = arrayOf("TLSv1.3")
                            if (serverNeu) FamilienTransferProtokoll.anbieten(peer)
                            peer.startHandshake()
                            FamilienTransferProtokoll.ausgehandelt(peer)
                        }
                    }
                    val client = SSLContext.getInstance("TLSv1.3").apply {
                        init(null, arrayOf(FamilienTestTls(serverId.fingerprint)), null)
                    }
                    (client.socketFactory.createSocket(loopback, listener.localPort) as SSLSocket).use { peer ->
                        peer.soTimeout = 5_000
                        peer.enabledProtocols = arrayOf("TLSv1.3")
                        if (clientNeu) FamilienTransferProtokoll.anbieten(peer)
                        peer.startHandshake()
                        assertEquals(serverNeu && clientNeu, FamilienTransferProtokoll.ausgehandelt(peer))
                        assertEquals(serverNeu && clientNeu, server.get(6, TimeUnit.SECONDS))
                    }
                }
            }
        } finally { worker.shutdownNow() }
    }
}
