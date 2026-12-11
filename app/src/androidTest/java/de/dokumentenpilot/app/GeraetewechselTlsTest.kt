package de.dokumentenpilot.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

@RunWith(AndroidJUnit4::class)
class GeraetewechselTlsTest {
    @Test fun qrPinAuthentifiziertNurDasEinmalzertifikat() {
        FamilienTestIdentitaet.erstellen(3).use { identitaet ->
            val qr = GeraetewechselProtokoll.einladen("192.168.10.3", 12345, identitaet.fingerprint)
            val client = GeraetewechselProtokoll.tlsClient(checkNotNull(GeraetewechselProtokoll.lesen(qr.qr())))
            val wrongQr = qr.copy(transport = qr.transport.copy(fingerprint = "0".repeat(64)))
            val wrong = GeraetewechselProtokoll.tlsClient(wrongQr)
            val executor = Executors.newSingleThreadExecutor()
            try {
                (identitaet.context.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()) as javax.net.ssl.SSLServerSocket).use { listener ->
                    listener.soTimeout = 5_000
                    listener.enabledProtocols = arrayOf("TLSv1.3")
                    val server = executor.submit<List<Boolean>> {
                        (1..2).map {
                            (listener.accept() as SSLSocket).use { peer ->
                                peer.soTimeout = 5_000
                                runCatching { peer.startHandshake(); peer.inputStream.read() == 1 }.getOrDefault(false)
                            }
                        }
                    }
                    val result = listOf(client, wrong).map { tls ->
                        (tls.socketFactory.createSocket(InetAddress.getLoopbackAddress(), listener.localPort) as SSLSocket).use { socket ->
                            socket.enabledProtocols = arrayOf("TLSv1.3")
                            socket.soTimeout = 5_000
                            runCatching {
                                socket.startHandshake()
                                socket.outputStream.write(1)
                                socket.outputStream.flush()
                            }
                        }
                    }
                    assertTrue(result[0].isSuccess)
                    val fehler = result[1].exceptionOrNull()
                    assertTrue(generateSequence(fehler) { it.cause }.any { it is CertificateException })
                    assertEquals(listOf(true, false), server.get(10, TimeUnit.SECONDS))
                }
            } finally { executor.shutdownNow() }
        }
    }
}
