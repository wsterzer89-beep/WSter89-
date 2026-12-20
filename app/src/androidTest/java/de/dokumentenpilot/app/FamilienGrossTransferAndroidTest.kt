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

    @Test fun androidKeystoreGibtGrossesPdfErstNachTagPruefungAus() {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val groesse = 100 * 1024 * 1024
        try {
            FamilienGrossTransfer.speicherPruefen(app, groesse)
        } catch (e: FamilienGrossTransfer.RessourcenFehlen) {
            org.junit.Assume.assumeNoException("Android-Gerät unterschreitet das Transferbudget", e)
        }
        val alias = "dp-family-test-" + java.util.UUID.randomUUID()
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val datei = java.io.File.createTempFile("family100-test-", ".gcm", app.cacheDir)
        try {
            val key = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
                init(android.security.keystore.KeyGenParameterSpec.Builder(alias,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
            }.generateKey()
            SicherungPdf.ablegen(datei, groesse, key, {}) { aus ->
                val block = ByteArray(FamilienTransferStaging.BLOCKGROESSE)
                "%PDF-".toByteArray().copyInto(block)
                repeat(groesse / block.size) { i ->
                    if (i == 1) block.fill(65)
                    if (i == groesse / block.size - 1) "%%EOF".toByteArray().let { it.copyInto(block, block.size - it.size) }
                    aus.write(block)
                }
            }
            var gelesen = 0
            val ausgabe = object : java.io.OutputStream() {
                override fun write(b: Int) = error("Block erwartet")
                override fun write(b: ByteArray, off: Int, len: Int) { gelesen += len }
            }
            SicherungPdf.lesen(datei, groesse, key, {}, ausgabe, authentifiziertVorAusgabe = true)
            assertEquals(groesse, gelesen)
            java.io.RandomAccessFile(datei, "rw").use { file ->
                val position = file.length() - 1
                file.seek(position)
                val byte = file.readUnsignedByte()
                file.seek(position)
                file.writeByte(byte xor 1)
            }
            gelesen = 0
            org.junit.Assert.assertThrows(javax.crypto.AEADBadTagException::class.java) {
                SicherungPdf.lesen(datei, groesse, key, {}, ausgabe, authentifiziertVorAusgabe = true)
            }
            assertEquals(0, gelesen)
        } finally {
            datei.delete()
            keyStore.deleteEntry(alias)
        }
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
