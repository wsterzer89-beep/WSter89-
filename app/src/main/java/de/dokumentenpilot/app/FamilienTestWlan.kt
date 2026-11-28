package de.dokumentenpilot.app

import android.content.Context
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.LinkProperties
import java.net.Inet4Address

internal object FamilienTestWlan {
    internal fun unveraendert(gleichesNetz: Boolean, wlan: Boolean, vpn: Boolean, ursprungsIp: String, aktuelleIp: String?): Boolean =
        gleichesNetz && wlan && !vpn && ursprungsIp == aktuelleIp

    data class Zugangspunkt(val ssid: String, val bssid: String, val sicherheit: Int, val profil: Int)

    internal fun wiederaufnahme(gleichesNetz: Boolean, ursprung: Zugangspunkt?, aktuell: Zugangspunkt?): Boolean =
        if (ursprung == null || aktuell == null) gleichesNetz else ursprung == aktuell

    @Suppress("DEPRECATION")
    fun zugangspunkt(context: Context, bindung: Bindung): Zugangspunkt? {
        if (Build.VERSION.SDK_INT < 31 || !bindung.gueltig()) return null
        val info = context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo ?: return null
        val ip = info.ipAddress
        val infoIp = (0..3).joinToString(".") { ((ip ushr (it * 8)) and 0xff).toString() }
        if (infoIp != bindung.ip) return null
        val ssid = info.ssid ?: return null
        val bssid = info.bssid?.lowercase() ?: return null
        val sicherheit = info.currentSecurityType
        if (ssid == WifiManager.UNKNOWN_SSID || info.networkId < 0 ||
            !bssid.matches(Regex("([0-9a-f]{2}:){5}[0-9a-f]{2}")) ||
            bssid in setOf("02:00:00:00:00:00", "00:00:00:00:00:00") ||
            sicherheit !in setOf(WifiInfo.SECURITY_TYPE_PSK, WifiInfo.SECURITY_TYPE_SAE,
                WifiInfo.SECURITY_TYPE_EAP, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE,
                WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT) || !bindung.gueltig()) return null
        return Zugangspunkt(ssid, bssid, sicherheit, info.networkId)
    }

    fun adresse(cm: ConnectivityManager, netz: Network): String? {
        val caps = cm.getNetworkCapabilities(netz) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null
        return cm.getLinkProperties(netz)?.linkAddresses?.map { it.address }
            ?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }

    class Bindung(val cm: ConnectivityManager, val netz: Network, val ip: String) {
        fun gueltig(): Boolean {
            val caps = cm.getNetworkCapabilities(netz)
            return unveraendert(cm.activeNetwork == netz,
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true, ip, adresse(cm, netz))
        }
        fun pruefen() { check(gueltig()) { "WLAN gewechselt" } }
        fun peerPruefen(peer: java.net.InetAddress) {
            pruefen()
            require(peer is Inet4Address && peer.isSiteLocalAddress && peer.hostAddress != ip)
            val links = cm.getLinkProperties(netz) ?: error("WLAN verloren")
            require(links.routes.any { (it.gateway == null || it.gateway?.isAnyLocalAddress == true) && it.matches(peer) }) { "Gegenstelle nicht direkt im WLAN" }
            pruefen()
        }
    }

    fun erfassen(cm: ConnectivityManager): Bindung {
        val netz = cm.activeNetwork ?: error("Kein WLAN")
        return Bindung(cm, netz, adresse(cm, netz) ?: error("Kein privates WLAN"))
    }

    fun beobachten(bindung: Bindung, pilot: FamilienTestPilot): AutoCloseable {
        val (cm, netz, ip) = Triple(bindung.cm, bindung.netz, bindung.ip)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { if (network == netz) pilot.close() }
            override fun onAvailable(network: Network) { if (network != netz) pilot.close() }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (network == netz && (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN))) pilot.close()
            }
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                if (network == netz && (properties.linkAddresses.none { it.address.hostAddress == ip } || !bindung.gueltig())) pilot.close()
            }
        }
        cm.registerDefaultNetworkCallback(callback)
        if (!bindung.gueltig()) pilot.close()
        return AutoCloseable { cm.unregisterNetworkCallback(callback) }
    }
}
