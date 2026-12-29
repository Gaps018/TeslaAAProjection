package com.tesla.aaprojection.domain.model

enum class VideoSourceMode {
    TEST_PATTERN,
    ANDROID_AUTO_AAP
}

enum class NightModeSetting {
    AUTO_TESLA,
    DAY,
    NIGHT
}

enum class EndpointCategory {
    VIRTUAL_TUNNEL,
    CARRIER_PUBLIC,
    PRIVATE_LAN
}

enum class ConnectionMode {
    HYBRID_LOCAL_FIRST,
    CLOUDFLARE_DDNS_LOCAL,
    REVERSE_RELAY,
    LEGACY_VPN_TUNNEL
}

enum class SyncHealth {
    IDLE,
    SYNCING,
    CONNECTED,
    WARNING,
    ERROR
}

enum class ActiveCarTransport {
    DISCONNECTED,
    LOCAL_WIFI_ZERO_DATA,
    RELAY_MOBILE_DATA,
    BOTH
}

data class CertificateMetadata(
    val subjectCn: String,
    val issuer: String,
    val expiresAtMs: Long,
    val daysRemaining: Int,
    val isUserImported: Boolean,
    val isBundledAsset: Boolean,
    val dnsNames: List<String> = emptyList()
) {
    val isTrustedPublicCert: Boolean
        get() = isUserImported || isBundledAsset

    fun coversHost(host: String): Boolean {
        val target = host.trim().trimEnd('.').lowercase()
        if (target.isEmpty()) return false
        val candidates = if (dnsNames.isNotEmpty()) {
            dnsNames.map { it.trim().trimEnd('.').lowercase() }
        } else {
            listOf(subjectCn.trim().trimEnd('.').lowercase())
        }
        return candidates.any { pattern ->
            if (pattern == target) {
                true
            } else if (pattern.startsWith("*.")) {
                val suffix = pattern.substring(1)
                target.endsWith(suffix) &&
                    target.length > suffix.length &&
                    !target.substring(0, target.length - suffix.length).contains('.')
            } else {
                false
            }
        }
    }
}

data class PendingPairRequest(
    val requestId: String,
    val verifyCode: String,
    val label: String,
    val location: String,
    val expiresAtMs: Long
)

data class PairedViewerDevice(
    val id: String,
    val label: String,
    val location: String,
    val createdAtMs: Long,
    val lastSeenAtMs: Long
)

/**
 * Represents a reachable local endpoint where the vehicle or test browser can load the web client.
 */
data class NetworkEndpoint(
    val interfaceName: String,
    val ipAddress: String,
    val url: String,
    val isHotspotLikely: Boolean,
    val category: EndpointCategory = EndpointCategory.PRIVATE_LAN
) {
    val isTeslaReachable: Boolean
        get() = category != EndpointCategory.PRIVATE_LAN
}

/**
 * Immutable state describing the live projection server, AAP link, virtual IP tunnel status, and H.264 stream.
 */
data class ProjectionState(
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val videoSourceMode: VideoSourceMode = VideoSourceMode.ANDROID_AUTO_AAP,
    val audioRoutingMode: AudioRoutingMode = AudioRoutingMode.BROWSER_WEBSOCKET,
    val nightModeSetting: NightModeSetting = NightModeSetting.AUTO_TESLA,
    val isNightModeActive: Boolean = false,
    val aapConnectionStatus: String = "Desconectado",
    val serverPort: Int = DEFAULT_HTTP_PORT,
    val httpsPort: Int = DEFAULT_HTTPS_PORT,
    val customDomain: String = DEFAULT_DOMAIN,
    val virtualTunnelIp: String = DEFAULT_VIRTUAL_TUNNEL_IP,
    val autoStartVpnWithProjection: Boolean = true,
    val connectionMode: ConnectionMode = ConnectionMode.HYBRID_LOCAL_FIRST,
    val cloudflareApiToken: String = "",
    val cloudflareZoneId: String = "",
    val cloudflareAutoSync: Boolean = true,
    val ddnsStatus: String = "Sin configurar",
    val ddnsHealth: SyncHealth = SyncHealth.IDLE,
    val ddnsSyncedIp: String? = null,
    val relayServerUrl: String = DEFAULT_RELAY_URL,
    val relayAuthToken: String = "",
    val relayViewerPin: String = "",
    val relayRoomId: String = "",
    val relayRoomSecret: String = "",
    val relayPairCode: String? = null,
    val relayPairCodeExpiresAtMs: Long = 0L,
    val pendingPairRequests: List<PendingPairRequest> = emptyList(),
    val pairedViewerDevices: List<PairedViewerDevice> = emptyList(),
    val relayStatus: String = "Desconectado",
    val relayHealth: SyncHealth = SyncHealth.IDLE,
    val isRelayConnected: Boolean = false,
    val localClientsOnly: Boolean = true,
    val videoResolution: VideoResolutionPreset = VideoResolutionPreset.HD_720P,
    val targetFps: Int = 60,
    val displayDpi: Int = VideoStreamConfig.DEFAULT_DPI,
    val microphoneEnabled: Boolean = false,
    val isMicRecording: Boolean = false,
    val certificateInfo: CertificateMetadata? = null,
    val isVpnActive: Boolean = false,
    val isHotspotActive: Boolean = false,
    val autoStartOnBluetooth: Boolean = true,
    val autoStopOnBluetoothDisconnect: Boolean = true,
    val targetBluetoothFilter: String = "",
    val pairedBluetoothDevices: List<String> = emptyList(),
    val endpoints: List<NetworkEndpoint> = emptyList(),
    val connectedVideoClients: Int = 0,
    val localVideoClients: Int = 0,
    val relayVideoClients: Int = 0,
    val connectedAudioClients: Int = 0,
    val connectedInputClients: Int = 0,
    val encodedFramesCount: Long = 0L,
    val currentFps: Float = 0f,
    val currentBitrateKbps: Int = 0,
    val streamConfig: VideoStreamConfig = VideoStreamConfig(),
    val lastTouchEvent: TouchEventPayload? = null,
    val lastMediaKeyCommand: String? = null,
    val statusMessage: String = "Listo para iniciar el servidor de proyección",
    val lastError: String? = null,
    val autoSwitchToLocal: Boolean = true,
    val certAutoRenewEnabled: Boolean = true,
    val certRenewalHealth: SyncHealth = SyncHealth.IDLE,
    val certRenewalStatus: String = "",
    val autoManageAaHeadUnit: Boolean = true,
    val autoManageHotspot: Boolean = true,
    val isAccessibilityServiceEnabled: Boolean = false,
    val headUnitAutomationStatus: String = ""
) {
    val isDirectVpnMode: Boolean
        get() = connectionMode == ConnectionMode.LEGACY_VPN_TUNNEL

    val isLocalMethodEnabled: Boolean
        get() = connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST ||
            connectionMode == ConnectionMode.CLOUDFLARE_DDNS_LOCAL

    val isRelayMethodEnabled: Boolean
        get() = connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST ||
            connectionMode == ConnectionMode.REVERSE_RELAY

    val isHubConfigured: Boolean
        get() {
            val cleanUrl = relayServerUrl.trim()
            return cleanUrl.isNotEmpty() &&
                !cleanUrl.contains("example.com", ignoreCase = true) &&
                relayAuthToken.trim().isNotEmpty()
        }

    val activeCarTransport: ActiveCarTransport
        get() = when {
            localVideoClients > 0 && relayVideoClients > 0 -> ActiveCarTransport.BOTH
            localVideoClients > 0 -> ActiveCarTransport.LOCAL_WIFI_ZERO_DATA
            relayVideoClients > 0 -> ActiveCarTransport.RELAY_MOBILE_DATA
            else -> ActiveCarTransport.DISCONNECTED
        }

    companion object {
        const val DEFAULT_HTTP_PORT = 8080
        const val DEFAULT_HTTPS_PORT = 8443
        const val DEFAULT_DOMAIN = "local.example.com"
        const val DEFAULT_VIRTUAL_TUNNEL_IP = "169.254.18.1"
        const val DEFAULT_RELAY_URL = ""

        fun resolveModeFromToggles(localEnabled: Boolean, relayEnabled: Boolean): ConnectionMode = when {
            localEnabled && relayEnabled -> ConnectionMode.HYBRID_LOCAL_FIRST
            localEnabled && !relayEnabled -> ConnectionMode.CLOUDFLARE_DDNS_LOCAL
            else -> ConnectionMode.REVERSE_RELAY
        }
    }
}
