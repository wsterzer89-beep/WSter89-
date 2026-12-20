package de.dokumentenpilot.app

import android.os.Build
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.net.ssl.SSLSocket

/** TLS negotiates this capability before the existing identity and Plus checks. */
internal object FamilienTransferProtokoll {
    private const val ALPN = "dokumentenpilot-familienarchiv-100-v1"

    fun anbieten(socket: SSLSocket) {
        if (Build.VERSION.SDK_INT >= 29) socket.sslParameters = socket.sslParameters.apply {
            applicationProtocols = arrayOf(ALPN)
        }
    }

    fun ausgehandelt(socket: SSLSocket): Boolean =
        Build.VERSION.SDK_INT >= 29 && socket.applicationProtocol == ALPN

    /** The negotiated path can refuse for lack of resources before sending any PDF bytes. */
    const val RESSOURCEN_FEHLEN = -1

    fun senden(aus: DataOutputStream, groesse: Int, erlaubt: () -> Unit, quelle: (OutputStream) -> Unit) {
        require(groesse in (FamilienArchivAustausch.MAX_PDF + 1)..FamilienTransferStaging.STREAM_MAX)
        erlaubt()
        val digest = MessageDigest.getInstance("SHA-256")
        var geschrieben = 0
        try {
            quelle(object : OutputStream() {
                override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    require(off >= 0 && len in 0..(groesse - geschrieben) && off <= b.size - len)
                    var position = off
                    while (position < off + len) {
                        erlaubt()
                        val n = minOf(FamilienTransferStaging.BLOCKGROESSE, off + len - position)
                        if (geschrieben == 0) aus.writeInt(groesse)
                        digest.update(b, position, n)
                        aus.write(b, position, n)
                        position += n
                        geschrieben += n
                    }
                }
            })
        } catch (e: FamilienGrossTransfer.RessourcenFehlen) {
            if (geschrieben != 0) throw e
            aus.writeInt(RESSOURCEN_FEHLEN)
            aus.flush()
            return
        }
        check(geschrieben == groesse)
        erlaubt()
        aus.write(digest.digest())
        aus.flush()
    }

    fun hashLesen(ein: DataInputStream): ByteArray = ByteArray(32).also(ein::readFully)
}
