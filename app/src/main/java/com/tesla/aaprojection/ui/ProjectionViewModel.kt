package com.tesla.aaprojection.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tesla.aaprojection.BuildConfig
import com.tesla.aaprojection.TeslaProjectionApp
import com.tesla.aaprojection.automation.HeadUnitAccessibilityService
import com.tesla.aaprojection.automation.ProjectionPreferences
import com.tesla.aaprojection.automation.TeslaBluetoothReceiver
import com.tesla.aaprojection.domain.model.AudioRoutingMode
import com.tesla.aaprojection.domain.model.CertificateMetadata
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.VideoResolutionPreset
import com.tesla.aaprojection.domain.model.VideoSourceMode
import com.tesla.aaprojection.server.AcmeCertificateRenewer
import com.tesla.aaprojection.server.CloudflareDdnsClient
import com.tesla.aaprojection.server.ManagedHubClient
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.server.RelayWireCodec
import com.tesla.aaprojection.server.TlsCertificateManager
import com.tesla.aaprojection.server.service.ProjectionForegroundService
import com.tesla.aaprojection.vpn.TeslaDnsVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class ProjectionViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TeslaProjectionApp
    private val ddnsClient = CloudflareDdnsClient()
    private val managedHubClient = ManagedHubClient()
    val uiState: StateFlow<ProjectionState> = app.container.projectionState

    init {
        refreshEndpoints()
        refreshPairedBluetoothDevices()
        refreshCertificateMetadata()
        refreshAccessibilityStatus()
    }

    fun startProjection() {
        ProjectionForegroundService.start(app.applicationContext, fromUi = true)
    }

    fun refreshAccessibilityStatus() {
        val enabled = HeadUnitAccessibilityService.isServiceEnabled(app.applicationContext)
        app.container.updateState { it.copy(isAccessibilityServiceEnabled = enabled) }
    }

    fun setAutoManageAaHeadUnit(enabled: Boolean) {
        ProjectionPreferences.saveAutoManageAaHeadUnit(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoManageAaHeadUnit = enabled) }
    }

    fun setAutoManageHotspot(enabled: Boolean) {
        ProjectionPreferences.saveAutoManageHotspot(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoManageHotspot = enabled) }
    }

    fun triggerStartAaHeadUnitNow() {
        HeadUnitAccessibilityService.requestStart(app.applicationContext, returnToApp = true)
    }

    fun triggerStopAaHeadUnitNow() {
        HeadUnitAccessibilityService.requestStop(app.applicationContext, returnToApp = true)
    }

    fun triggerEnableHotspotNow() {
        HeadUnitAccessibilityService.requestEnableHotspot(app.applicationContext, returnToApp = true)
    }

    fun triggerDisableHotspotNow() {
        HeadUnitAccessibilityService.requestDisableHotspot(app.applicationContext, returnToApp = true)
    }

    fun stopProjection() {
        ProjectionForegroundService.stop(app.applicationContext, fromUi = true)
    }

    fun selectVideoSource(mode: VideoSourceMode) {
        ProjectionPreferences.saveVideoSourceMode(app.applicationContext, mode)
        app.container.updateState { it.copy(videoSourceMode = mode) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.switchSource(app.applicationContext, mode)
        }
    }

    fun selectAudioRoutingMode(mode: AudioRoutingMode) {
        ProjectionPreferences.saveAudioRoutingMode(app.applicationContext, mode)
        app.container.updateState { it.copy(audioRoutingMode = mode) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.switchAudioMode(app.applicationContext, mode)
        }
    }

    fun selectNightModeSetting(setting: NightModeSetting) {
        ProjectionPreferences.saveNightModeSetting(app.applicationContext, setting)
        app.container.updateState { state ->
            val previewNight = when (setting) {
                NightModeSetting.DAY -> false
                NightModeSetting.NIGHT -> true
                NightModeSetting.AUTO_TESLA -> state.isNightModeActive
            }
            state.copy(nightModeSetting = setting, isNightModeActive = previewNight)
        }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.setNightMode(app.applicationContext, setting)
        }
    }

    fun selectVideoResolution(preset: VideoResolutionPreset) {
        ProjectionPreferences.saveVideoResolution(app.applicationContext, preset)
        app.container.updateState { it.copy(videoResolution = preset) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.reloadPipeline(app.applicationContext)
        }
    }

    fun selectTargetFps(fps: Int) {
        val validFps = if (fps <= 30) 30 else 60
        ProjectionPreferences.saveTargetFps(app.applicationContext, validFps)
        app.container.updateState { it.copy(targetFps = validFps) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.reloadPipeline(app.applicationContext)
        }
    }

    fun selectDisplayDpi(dpi: Int) {
        val clamped = dpi.coerceIn(100, 320)
        ProjectionPreferences.saveDisplayDpi(app.applicationContext, clamped)
        app.container.updateState { it.copy(displayDpi = clamped) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.reloadPipeline(app.applicationContext)
        }
    }

    fun setMicrophoneEnabled(enabled: Boolean) {
        ProjectionPreferences.saveMicrophoneEnabled(app.applicationContext, enabled)
        app.container.updateState { it.copy(microphoneEnabled = enabled) }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.reloadPipeline(app.applicationContext)
        }
    }

    fun updateCustomDomain(domain: String) {
        ProjectionPreferences.saveCustomDomain(app.applicationContext, domain)
        app.container.updateState { it.copy(customDomain = domain) }
        refreshCertificateMetadata()
    }

    fun updateVirtualTunnelIp(ip: String) {
        val cleaned = ip.trim()
        ProjectionPreferences.saveVirtualTunnelIp(app.applicationContext, cleaned)
        app.container.updateState { it.copy(virtualTunnelIp = cleaned) }
        if (uiState.value.isVpnActive && TeslaDnsVpnService.isUsableTunnelIp(cleaned)) {
            TeslaDnsVpnService.start(app.applicationContext, cleaned)
        }
    }

    fun setAutoStartVpnWithProjection(enabled: Boolean) {
        ProjectionPreferences.saveAutoStartVpnWithProjection(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoStartVpnWithProjection = enabled) }
    }

    fun setLocalClientsOnly(enabled: Boolean) {
        ProjectionPreferences.saveLocalClientsOnly(app.applicationContext, enabled)
        app.container.updateState { it.copy(localClientsOnly = enabled) }
    }

    fun selectConnectionMode(mode: ConnectionMode) {
        ProjectionPreferences.saveConnectionMode(app.applicationContext, mode)
        app.container.updateState { it.copy(connectionMode = mode) }
        if (mode != ConnectionMode.LEGACY_VPN_TUNNEL && uiState.value.isVpnActive) {
            stopVpnDns()
        }
        if (uiState.value.isRunning) {
            ProjectionForegroundService.reconfigureConnection(app.applicationContext)
        }
    }

    fun setLocalMethodEnabled(enabled: Boolean) {
        val currentRelay = uiState.value.isRelayMethodEnabled
        val nextRelay = if (!enabled && !currentRelay) true else currentRelay
        selectConnectionMode(ProjectionState.resolveModeFromToggles(enabled, nextRelay))
    }

    fun setRelayMethodEnabled(enabled: Boolean) {
        val currentLocal = uiState.value.isLocalMethodEnabled
        val nextLocal = if (!enabled && !currentLocal) true else currentLocal
        selectConnectionMode(ProjectionState.resolveModeFromToggles(nextLocal, enabled))
    }

    fun setAutoSwitchToLocal(enabled: Boolean) {
        ProjectionPreferences.saveAutoSwitchToLocal(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoSwitchToLocal = enabled) }
        if (uiState.value.isRunning && uiState.value.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST) {
            ProjectionForegroundService.reconfigureConnection(app.applicationContext)
        }
    }

    fun setCertAutoRenewEnabled(enabled: Boolean) {
        ProjectionPreferences.saveCertAutoRenewEnabled(app.applicationContext, enabled)
        app.container.updateState { it.copy(certAutoRenewEnabled = enabled) }
    }

    fun renewCertificateNow() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = app.container.renewCertificateIfNeeded(
                    context = app.applicationContext,
                    ddnsClient = ddnsClient,
                    renewer = AcmeCertificateRenewer(cloudflareClient = ddnsClient),
                    force = true
                )
                if (result?.isSuccess == true && uiState.value.isRunning) {
                    ProjectionForegroundService.restartServer(app.applicationContext)
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun updateCloudflareApiToken(token: String) {
        val cleaned = token.trim()
        ProjectionPreferences.saveCloudflareApiToken(app.applicationContext, cleaned)
        app.container.updateState { it.copy(cloudflareApiToken = cleaned) }
    }

    fun updateCloudflareZoneId(zoneId: String) {
        val cleaned = zoneId.trim()
        ProjectionPreferences.saveCloudflareZoneId(app.applicationContext, cleaned)
        app.container.updateState { it.copy(cloudflareZoneId = cleaned) }
    }

    fun setCloudflareAutoSync(enabled: Boolean) {
        ProjectionPreferences.saveCloudflareAutoSync(app.applicationContext, enabled)
        app.container.updateState { it.copy(cloudflareAutoSync = enabled) }
    }

    fun syncCloudflareDdnsNow() {
        val state = uiState.value
        if (state.isRunning) {
            ProjectionForegroundService.syncDdnsNow(app.applicationContext)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val freshEndpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort)
                app.container.updateState { it.copy(endpoints = freshEndpoints) }
                if (state.cloudflareApiToken.isBlank() &&
                    state.relayServerUrl.isNotBlank() &&
                    state.relayAuthToken.isNotBlank()
                ) {
                    app.container.syncManagedHubLocal(app.applicationContext, managedHubClient, freshEndpoints)
                } else {
                    app.container.syncCarrierDnsRecord(app.applicationContext, ddnsClient, freshEndpoints)
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun updateRelayServerUrl(url: String) {
        ProjectionPreferences.saveRelayServerUrl(app.applicationContext, url)
        app.container.updateState { it.copy(relayServerUrl = url) }
    }

    fun updateRelayAuthToken(token: String) {
        val cleaned = token.trim()
        ProjectionPreferences.saveRelayAuthToken(app.applicationContext, cleaned)
        app.container.updateState { it.copy(relayAuthToken = cleaned) }
    }

    fun updateRelayViewerPin(pin: String) {
        val cleaned = pin.trim()
        ProjectionPreferences.saveRelayViewerPin(app.applicationContext, cleaned)
        app.container.updateState { it.copy(relayViewerPin = cleaned) }
    }

    fun generateRelayAuthToken(): String {
        val token = RelayWireCodec.generateSecureToken(24)
        updateRelayAuthToken(token)
        val mode = uiState.value.connectionMode
        if (uiState.value.isRunning && (mode == ConnectionMode.REVERSE_RELAY || mode == ConnectionMode.HYBRID_LOCAL_FIRST)) {
            ProjectionForegroundService.reconfigureConnection(app.applicationContext)
        }
        return token
    }

    suspend fun testHubConnection(rawUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = ManagedHubClient.normalizeHubBaseUrl(rawUrl)
            ?: return@withContext Result.failure(
                IllegalArgumentException("URL inválida (usa https://tesla.tudominio.com)")
            )
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$baseUrl/api/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?.trim()
                .orEmpty()
            if (code == 200 && body.equals("ok", ignoreCase = true)) {
                Result.success("Hub accesible: $baseUrl")
            } else {
                val snippet = body.take(80)
                Result.failure(
                    IllegalStateException("HTTP $code${if (snippet.isNotEmpty()) " ($snippet)" else ""}")
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(e.message ?: "No se pudo conectar con $baseUrl", e)
            )
        } finally {
            conn?.disconnect()
        }
    }

    fun applyRelayConfig() {
        val current = uiState.value
        val normalizedUrl = current.relayServerUrl.trim().let { raw ->
            if (raw.isEmpty()) "" else (ManagedHubClient.normalizeHubBaseUrl(raw) ?: raw)
        }
        val cleanToken = current.relayAuthToken.trim()
        val cleanPin = current.relayViewerPin.trim()

        ProjectionPreferences.saveRelayServerUrl(app.applicationContext, normalizedUrl)
        ProjectionPreferences.saveRelayAuthToken(app.applicationContext, cleanToken)
        ProjectionPreferences.saveRelayViewerPin(app.applicationContext, cleanPin)

        val shouldSwitchToHybrid = normalizedUrl.isNotEmpty() &&
            cleanToken.isNotEmpty() &&
            !current.isRelayMethodEnabled
        if (shouldSwitchToHybrid) {
            ProjectionPreferences.saveConnectionMode(app.applicationContext, ConnectionMode.HYBRID_LOCAL_FIRST)
        }

        app.container.updateState {
            it.copy(
                relayServerUrl = normalizedUrl,
                relayAuthToken = cleanToken,
                relayViewerPin = cleanPin,
                connectionMode = if (shouldSwitchToHybrid) ConnectionMode.HYBRID_LOCAL_FIRST else it.connectionMode
            )
        }

        if (current.isRunning) {
            ProjectionForegroundService.reconfigureConnection(app.applicationContext)
        }
    }

    fun respondToPairRequest(requestId: String, approve: Boolean) {
        ProjectionForegroundService.respondToPairRequest(app.applicationContext, requestId, approve)
    }

    fun revokePairedDevice(deviceId: String) {
        ProjectionForegroundService.revokePairedDevice(app.applicationContext, deviceId)
    }

    fun revokeAllPairedDevices() {
        ProjectionForegroundService.revokeAllPairedDevices(app.applicationContext)
    }

    fun rotatePairCode() {
        ProjectionForegroundService.rotatePairCode(app.applicationContext)
    }

    fun openPairWindow() {
        ProjectionForegroundService.openPairWindow(app.applicationContext)
    }

    fun closePairWindow() {
        ProjectionForegroundService.closePairWindow(app.applicationContext)
    }

    fun restoreDefaultRelayToken(): Boolean {
        val defaultToken = BuildConfig.DEFAULT_RELAY_TOKEN.trim()
        if (defaultToken.isEmpty()) return false
        val defaultUrl = BuildConfig.DEFAULT_RELAY_URL.trim().ifBlank { ProjectionState.DEFAULT_RELAY_URL }
        ProjectionPreferences.saveRelayServerUrl(app.applicationContext, defaultUrl)
        ProjectionPreferences.saveRelayAuthToken(app.applicationContext, defaultToken)
        app.container.updateState {
            it.copy(
                relayServerUrl = defaultUrl,
                relayAuthToken = defaultToken
            )
        }
        val mode = uiState.value.connectionMode
        if (uiState.value.isRunning && (mode == ConnectionMode.REVERSE_RELAY || mode == ConnectionMode.HYBRID_LOCAL_FIRST)) {
            ProjectionForegroundService.reconfigureConnection(app.applicationContext)
        }
        return true
    }

    fun refreshCertificateMetadata() {
        val meta = TlsCertificateManager(app.applicationContext)
            .inspectActiveCertificateMetadata(uiState.value.customDomain)
        app.container.updateState { it.copy(certificateInfo = meta) }
    }

    fun importPkcs12Certificate(bytes: ByteArray, password: String): Result<CertificateMetadata> {
        val result = TlsCertificateManager(app.applicationContext).importPkcs12Bytes(bytes, password)
        result.onSuccess { meta ->
            app.container.updateState { it.copy(certificateInfo = meta) }
            if (uiState.value.isRunning) {
                ProjectionForegroundService.restartServer(app.applicationContext)
            }
        }
        return result
    }

    fun resetBundledCertificate() {
        TlsCertificateManager(app.applicationContext).clearImportedCertificate()
        refreshCertificateMetadata()
        if (uiState.value.isRunning) {
            ProjectionForegroundService.restartServer(app.applicationContext)
        }
    }

    fun setAutoStartOnBluetooth(enabled: Boolean) {
        ProjectionPreferences.saveAutoStartOnBluetooth(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoStartOnBluetooth = enabled) }
    }

    fun setAutoStopOnBluetoothDisconnect(enabled: Boolean) {
        ProjectionPreferences.saveAutoStopOnBluetoothDisconnect(app.applicationContext, enabled)
        app.container.updateState { it.copy(autoStopOnBluetoothDisconnect = enabled) }
    }

    fun setTargetBluetoothFilter(filter: String) {
        val cleaned = filter.trim()
        ProjectionPreferences.saveTargetBluetoothFilter(app.applicationContext, cleaned)
        app.container.updateState { it.copy(targetBluetoothFilter = cleaned) }
    }

    fun refreshPairedBluetoothDevices() {
        val ctx = app.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            app.container.updateState { it.copy(pairedBluetoothDevices = emptyList()) }
            return
        }
        val names = runCatching {
            val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.bondedDevices
                .orEmpty()
                .mapNotNull { device ->
                    val name = runCatching { device.name?.trim() }.getOrNull()
                        ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val deviceClass = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
                    val rank = when {
                        TeslaBluetoothReceiver.isTeslaDeviceName(name) -> 0
                        TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(deviceClass) -> 1
                        else -> 2
                    }
                    rank to name
                }
                .distinctBy { it.second.lowercase() }
                .sortedWith(compareBy<Pair<Int, String>>({ it.first }, { it.second.lowercase() }))
                .map { it.second }
        }.getOrDefault(emptyList())
        app.container.updateState { it.copy(pairedBluetoothDevices = names) }
    }

    fun startVpnDns() {
        val state = uiState.value
        val ip = state.virtualTunnelIp.trim().ifBlank { ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP }
        TeslaDnsVpnService.start(
            context = app.applicationContext,
            virtualIp = ip
        )
    }

    fun stopVpnDns() {
        TeslaDnsVpnService.stop(app.applicationContext)
    }

    fun refreshHotspotStatus() {
        val active = NetworkAddressResolver.isWifiHotspotInterfaceActive()
        app.container.updateState { it.copy(isHotspotActive = active) }
    }

    fun refreshEndpoints() {
        val port = uiState.value.serverPort
        val endpoints = NetworkAddressResolver.resolveEndpoints(port)
        val hotspotActive = NetworkAddressResolver.isWifiHotspotInterfaceActive()
        app.container.updateState { it.copy(endpoints = endpoints, isHotspotActive = hotspotActive) }
        if (uiState.value.isRunning) {
            val intent = Intent(app.applicationContext, ProjectionForegroundService::class.java).apply {
                action = ProjectionForegroundService.ACTION_REFRESH_NETWORK
            }
            app.applicationContext.startService(intent)
        }
    }
}
