package com.tesla.aaprojection.server

import android.os.Build
import com.tesla.aaprojection.domain.model.EndpointCategory
import com.tesla.aaprojection.domain.model.NetworkEndpoint
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Discovers active IPv4 network interfaces on the device, classifies whether Tesla's browser
 * will allow reaching each IP, and enforces local/hotspot client filtering for Ktor.
 */
object NetworkAddressResolver {

    private val hotspotInterfacePrefixes = listOf("ap", "wlan1", "wlan2", "swlan", "softap", "rndis", "usb")
    private val wifiHotspotOnlyPrefixes = listOf("ap", "wlan1", "wlan2", "swlan", "softap")
    private val cellularInterfacePrefixes = listOf("rmnet", "ccmni", "pdp", "wwan")
    private val ignoredInterfacePrefixes = listOf("tap", "ppp", "dummy")

    fun isAndroidVpnIngressFiltered(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 35

    fun resolveEndpoints(port: Int, useHttps: Boolean = false): List<NetworkEndpoint> {
        val scheme = if (useHttps) "https" else "http"
        val discovered = mutableListOf<NetworkEndpoint>()

        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull()
            ?: return emptyList()

        for (iface in interfaces) {
            val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
            if (!isUp) continue

            val name = iface.name.orEmpty()
            if (ignoredInterfacePrefixes.any { name.startsWith(it, ignoreCase = true) }) continue
            val addresses = iface.inetAddresses?.toList().orEmpty()
            for (addr in addresses) {
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val isTun = name.startsWith("tun", ignoreCase = true)
                if (addr.isLinkLocalAddress && !isTun) continue
                val hostIp = addr.hostAddress ?: continue
                if (isTun && isRfc1918Private(hostIp)) {
                    continue
                }

                val isHotspot = hotspotInterfacePrefixes.any { prefix ->
                    name.startsWith(prefix, ignoreCase = true)
                } || hostIp.startsWith("192.168.43.") || hostIp.startsWith("192.168.49.")

                discovered.add(
                    NetworkEndpoint(
                        interfaceName = name,
                        ipAddress = hostIp,
                        url = "$scheme://$hostIp:$port",
                        isHotspotLikely = isHotspot,
                        category = classifyIpv4(name, hostIp)
                    )
                )
            }
        }

        return sortEndpoints(discovered, isAndroidVpnIngressFiltered())
    }

    fun isLinkLocalIpv4(ip: String): Boolean {
        val o = parseIpv4Octets(ip) ?: return false
        return o[0] == 169 && o[1] == 254
    }

    fun sortEndpoints(
        endpoints: List<NetworkEndpoint>,
        vpnIngressFiltered: Boolean = isAndroidVpnIngressFiltered()
    ): List<NetworkEndpoint> {
        fun categoryRank(ep: NetworkEndpoint): Int = if (vpnIngressFiltered) {
            when {
                ep.category == EndpointCategory.VIRTUAL_TUNNEL && isLinkLocalIpv4(ep.ipAddress) -> 0
                ep.category == EndpointCategory.CARRIER_PUBLIC -> 0
                ep.category == EndpointCategory.PRIVATE_LAN -> 1
                else -> 2
            }
        } else {
            when (ep.category) {
                EndpointCategory.VIRTUAL_TUNNEL -> 0
                EndpointCategory.CARRIER_PUBLIC -> 1
                EndpointCategory.PRIVATE_LAN -> 2
            }
        }

        return endpoints.sortedWith(
            compareBy<NetworkEndpoint> { categoryRank(it) }
                .thenByDescending { it.category == EndpointCategory.VIRTUAL_TUNNEL && isLinkLocalIpv4(it.ipAddress) }
                .thenByDescending { isCellularInterface(it.interfaceName) }
                .thenByDescending { it.isHotspotLikely }
                .thenBy { it.interfaceName }
                .thenBy { it.ipAddress }
        )
    }

    fun findBestCarrierPublicEndpoint(endpoints: List<NetworkEndpoint>): NetworkEndpoint? {
        return endpoints
            .filter { it.category == EndpointCategory.CARRIER_PUBLIC }
            .sortedWith(
                compareByDescending<NetworkEndpoint> { isCellularInterface(it.interfaceName) }
                    .thenBy { it.interfaceName }
                    .thenBy { it.ipAddress }
            )
            .firstOrNull()
    }

    fun findBestHotspotEndpoint(endpoints: List<NetworkEndpoint>): NetworkEndpoint? {
        return endpoints
            .filter { it.isHotspotLikely }
            .sortedWith(
                compareBy<NetworkEndpoint> { it.interfaceName }
                    .thenBy { it.ipAddress }
            )
            .firstOrNull()
    }

    fun isWifiHotspotInterfaceActive(): Boolean {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull()
            ?: return false
        for (iface in interfaces) {
            val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
            if (!isUp) continue
            val name = iface.name.orEmpty()
            val hasIpv4 = iface.inetAddresses?.toList().orEmpty().any { addr ->
                addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress
            }
            if (!hasIpv4) continue
            if (wifiHotspotOnlyPrefixes.any { name.startsWith(it, ignoreCase = true) }) {
                return true
            }
            val ips = iface.inetAddresses?.toList().orEmpty().mapNotNull { it.hostAddress }
            if (ips.any { it.startsWith("192.168.43.") || it.startsWith("192.168.49.") }) {
                return true
            }
        }
        return false
    }

    private fun isCellularInterface(interfaceName: String): Boolean =
        cellularInterfacePrefixes.any { interfaceName.startsWith(it, ignoreCase = true) }

    fun parseIpv4Octets(ip: String): IntArray? {
        val trimmed = ip.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    fun isRfc1918Private(ip: String): Boolean {
        val o = parseIpv4Octets(ip) ?: return false
        return o[0] == 10 ||
            (o[0] == 172 && o[1] in 16..31) ||
            (o[0] == 192 && o[1] == 168)
    }

    fun classifyIpv4(interfaceName: String, ipAddress: String): EndpointCategory {
        if (interfaceName.startsWith("tun", ignoreCase = true) && !isRfc1918Private(ipAddress)) {
            return EndpointCategory.VIRTUAL_TUNNEL
        }
        if (!isRfc1918Private(ipAddress)) {
            return EndpointCategory.CARRIER_PUBLIC
        }
        return EndpointCategory.PRIVATE_LAN
    }

    fun isAllowedLocalClient(rawRemoteAddress: String, ownDeviceIps: Set<String> = emptySet()): Boolean {
        var normalized = rawRemoteAddress.trim()
            .removePrefix("[")
            .removeSuffix("]")
        val zoneIdx = normalized.indexOf('%')
        if (zoneIdx >= 0) {
            normalized = normalized.substring(0, zoneIdx)
        }
        if (normalized.startsWith("::ffff:", ignoreCase = true)) {
            normalized = normalized.substring(7)
        }
        if (normalized.isEmpty()) return false

        if (normalized == "::1") return true
        if (normalized.contains(':')) {
            val lower = normalized.lowercase()
            return lower.startsWith("fe80:") || lower.startsWith("fc") || lower.startsWith("fd")
        }

        if (normalized in ownDeviceIps) return true

        val o = parseIpv4Octets(normalized) ?: return false
        return when {
            o[0] == 127 -> true // Loopback
            o[0] == 10 -> true // RFC 1918 10/8
            o[0] == 172 && o[1] in 16..31 -> true // RFC 1918 172.16/12
            o[0] == 192 && o[1] == 168 -> true // RFC 1918 192.168/16
            o[0] == 169 && o[1] == 254 -> true // Link-local
            o[0] == 100 && o[1] in 64..127 -> true // CGNAT 100.64/10
            o[0] == 198 && (o[1] == 18 || o[1] == 19) -> true // Benchmarking 198.18/15
            o[0] == 192 && o[1] == 0 && o[2] == 2 -> true // TEST-NET-1
            o[0] == 198 && o[1] == 51 && o[2] == 100 -> true // TEST-NET-2
            o[0] == 203 && o[1] == 0 && o[2] == 113 -> true // TEST-NET-3
            else -> false
        }
    }
}
