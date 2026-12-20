package de.dokumentenpilot.app

import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** Blocking pilot transport; invoke only on a worker thread after explicit user consent. */
internal object FamilienTestVerbindung {
    fun verbinden(einladung: FamilienTestEinladungFormat.Einladung, scope: FamilienTestLebenszyklus, bindung: FamilienTestWlan.Bindung, archiv: Boolean = false, stand: (String) -> Unit = {}): SSLSocket = verbindenIntern(einladung, scope, bindung, archiv, stand)

    @androidx.annotation.VisibleForTesting(otherwise = androidx.annotation.VisibleForTesting.NONE)
    fun nurTransporttest(einladung: FamilienTestEinladungFormat.Einladung, scope: FamilienTestLebenszyklus): SSLSocket = verbindenIntern(einladung, scope, null)

    private fun verbindenIntern(einladung: FamilienTestEinladungFormat.Einladung, scope: FamilienTestLebenszyklus, bindung: FamilienTestWlan.Bindung?, archiv: Boolean = false, stand: (String) -> Unit = {}): SSLSocket {
        // Revalidate even when the caller constructed the data class directly.
        FamilienTestEinladungFormat.kodieren(einladung)
        val context = SSLContext.getInstance("TLSv1.3")
        context.init(null, arrayOf(FamilienTestTls(einladung.fingerprint)), null)
        val raw = scope.registrieren(Socket())
        var tls: SSLSocket? = null
        var phase = "CLIENT_WLAN"
        try {
            stand("WLAN")
            bindung?.peerPruefen(java.net.InetAddress.getByName(einladung.host))
            bindung?.netz?.bindSocket(raw)
            phase = "CLIENT_TCP"
            stand("TCP")
            raw.connect(InetSocketAddress(einladung.host, einladung.port), 5000)
            FamilienWlanDiagnose.ereignis("CLIENT_TCP_OK")
            phase = "CLIENT_TLS"
            stand("TLS")
            raw.soTimeout = 5000
            val socket = context.socketFactory.createSocket(raw, einladung.host, einladung.port, true) as SSLSocket
            tls = socket
            scope.registrieren(socket)
            socket.useClientMode = true
            socket.enabledProtocols = arrayOf("TLSv1.3")
            socket.soTimeout = 5000
            if (archiv) FamilienTransferProtokoll.anbieten(socket)
            socket.startHandshake()
            check(socket.session.protocol == "TLSv1.3")
            bindung?.pruefen()
            FamilienWlanDiagnose.ereignis("CLIENT_TLS_OK")
            return socket
        } catch (e: Exception) {
            FamilienWlanDiagnose.ereignis(phase + "_FEHLER")
            runCatching { tls?.close() }
            runCatching { raw.close() }
            throw e
        }
    }
}
