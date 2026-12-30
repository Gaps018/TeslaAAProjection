package com.tesla.aaprojection.server.service

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.TeslaProjectionApp
import com.tesla.aaprojection.aap.AapLoopbackSession
import com.tesla.aaprojection.automation.HeadUnitAccessibilityService
import com.tesla.aaprojection.automation.ProjectionPreferences
import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.contract.VideoFrameSource
import com.tesla.aaprojection.domain.model.AudioRoutingMode
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.NetworkEndpoint
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.PendingPairRequest
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.SyncHealth
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.VideoResolutionPreset
import com.tesla.aaprojection.domain.model.VideoSourceMode
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import com.tesla.aaprojection.media.TestPatternH264Generator
import com.tesla.aaprojection.server.AcmeCertificateRenewer
import com.tesla.aaprojection.server.CloudflareDdnsClient
import com.tesla.aaprojection.server.KtorProjectionServer
import com.tesla.aaprojection.server.ManagedHubClient
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.server.RelayWireCodec
import com.tesla.aaprojection.server.ReverseRelayClient
import com.tesla.aaprojection.server.WireProtocol
import com.tesla.aaprojection.ui.MainActivity
import com.tesla.aaprojection.vpn.TeslaDnsVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the active H.264 source ([TestPatternH264Generator] or
 * [AapLoopbackSession]) and the embedded Ktor Netty HTTP/HTTPS WebSocket server.
 */
class ProjectionForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudflareDdnsClient = CloudflareDdnsClient()
    private val managedHubClient = ManagedHubClient()
    private val acmeRenewer = AcmeCertificateRenewer(cloudflareClient = cloudflareDdnsClient)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var activeVideoSource: VideoFrameSource? = null
    @Volatile
    private var activeTouchSink: TouchInputSink? = null
    @Volatile
    private var lastBrowserNightMode: Boolean? = null
    private var ktorServer: KtorProjectionServer? = null
    private var relayClient: ReverseRelayClient? = null
    private var activeRelayUrl: String? = null
    private var activeRelayToken: String? = null
    @Volatile
    private var localSessionToken: String = ""
    private var endpointMonitorJob: Job? = null
    private var ddnsSyncJob: Job? = null
    private var certRenewJob: Job? = null
    private var aaReadyObserverJob: Job? = null
    private var idleAutoStopJob: Job? = null
    @Volatile
    private var startedByBluetooth: Boolean = false
    @Volatile
    private var hasEverHadBrowserClient: Boolean = false
    @Volatile
    private var lastSyncedCarrierIp: String? = null
    @Volatile
    private var lastSyncedDomain: String? = null
    @Volatile
    private var lastManagedCertCheckMs: Long = 0L
    @Volatile
    private var lastNotificationSummary: String? = null

    @Volatile
    private var localVideoClients = 0
    @Volatile
    private var localInputClients = 0
    @Volatile
    private var localAudioClients = 0
    @Volatile
    private var relayVideoClients = 0
    @Volatile
    private var relayInputClients = 0
    @Volatile
    private var relayAudioClients = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val fromUi = intent.getBooleanExtra(EXTRA_LAUNCHED_FROM_UI, false)
                stopProjectionAndSelf(fromUi = fromUi)
                return START_NOT_STICKY
            }

            ACTION_REFRESH_NETWORK -> {
                refreshEndpoints()
                return START_STICKY
            }

            ACTION_SWITCH_SOURCE -> {
                val modeName = intent.getStringExtra(EXTRA_SOURCE_MODE)
                val targetMode = modeName?.let { runCatching { VideoSourceMode.valueOf(it) }.getOrNull() }
                if (targetMode != null) {
                    switchActiveSource(targetMode)
                }
                return START_STICKY
            }

            ACTION_SWITCH_AUDIO_MODE -> {
                val modeName = intent.getStringExtra(EXTRA_AUDIO_MODE)
                val targetMode = modeName?.let { runCatching { AudioRoutingMode.valueOf(it) }.getOrNull() }
                if (targetMode != null) {
                    switchAudioMode(targetMode)
                }
                return START_STICKY
            }

            ACTION_SET_NIGHT_MODE -> {
                val settingName = intent.getStringExtra(EXTRA_NIGHT_MODE)
                val setting = settingName?.let { runCatching { NightModeSetting.valueOf(it) }.getOrNull() }
                if (setting != null) {
                    val app = application as TeslaProjectionApp
                    app.container.updateState { it.copy(nightModeSetting = setting) }
                    applyEffectiveNightMode()
                }
                return START_STICKY
            }

            ACTION_RELOAD_PIPELINE -> {
                val app = application as TeslaProjectionApp
                val state = app.container.projectionState.value
                if (state.isRunning) {
                    startForegroundNotification(buildNotificationSummary(state, state.endpoints))
                    restartActivePipeline()
                }
                return START_STICKY
            }

            ACTION_RESTART_SERVER -> {
                restartKtorServer()
                return START_STICKY
            }

            ACTION_SYNC_DDNS -> {
                val app = application as TeslaProjectionApp
                val state = app.container.projectionState.value
                if (state.isRunning) {
                    val endpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort)
                    val hotspotActive = NetworkAddressResolver.isWifiHotspotInterfaceActive()
                    app.container.updateState { it.copy(endpoints = endpoints, isHotspotActive = hotspotActive) }
                    scheduleDdnsSyncIfNeeded(endpoints, force = true)
                }
                return START_STICKY
            }

            ACTION_RECONFIGURE_CONNECTION -> {
                val app = application as TeslaProjectionApp
                val state = app.container.projectionState.value
                if (state.isRunning) {
                    applyConnectionModeConfiguration(forceDdnsSync = true)
                    val refreshed = app.container.projectionState.value
                    startForegroundNotification(buildNotificationSummary(refreshed, refreshed.endpoints))
                }
                return START_STICKY
            }

            ACTION_PAIR_RESPONSE -> {
                val reqId = intent.getStringExtra(EXTRA_PAIR_REQUEST_ID).orEmpty().trim()
                val approve = intent.getBooleanExtra(EXTRA_PAIR_APPROVE, false)
                if (reqId.isNotEmpty()) {
                    handlePairDecision(reqId, approve)
                }
                return START_STICKY
            }

            ACTION_REVOKE_DEVICE -> {
                val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty().trim()
                if (deviceId.isNotEmpty()) {
                    relayClient?.revokeDevice(deviceId)
                }
                return START_STICKY
            }

            ACTION_REVOKE_ALL_DEVICES -> {
                relayClient?.revokeAllDevices()
                return START_STICKY
            }

            ACTION_ROTATE_PAIR_CODE,
            ACTION_OPEN_PAIR_WINDOW -> {
                relayClient?.openPairWindow()
                return START_STICKY
            }

            ACTION_CLOSE_PAIR_WINDOW -> {
                relayClient?.closePairWindow()
                val app = application as TeslaProjectionApp
                app.container.updateState {
                    it.copy(
                        relayPairCode = null,
                        relayPairCodeExpiresAtMs = 0L,
                        pendingPairRequests = emptyList()
                    )
                }
                return START_STICKY
            }

            ACTION_START, null -> {
                val fromUi = intent?.getBooleanExtra(EXTRA_LAUNCHED_FROM_UI, false) == true
                val launchedByBt = intent?.getBooleanExtra(EXTRA_LAUNCHED_BY_BLUETOOTH, false) == true
                startForegroundNotification("Iniciando servidor HTTP/HTTPS y WebSockets...")
                startProjection(fromUi = fromUi, launchedByBluetooth = launchedByBt)
                return START_STICKY
            }

            else -> return START_STICKY
        }
    }

    override fun onDestroy() {
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startProjection(fromUi: Boolean = false, launchedByBluetooth: Boolean = false) {
        val app = application as TeslaProjectionApp
        val container = app.container
        val currentState = container.projectionState.value
        if (currentState.isRunning || currentState.isStarting) {
            return
        }
        startedByBluetooth = launchedByBluetooth && !fromUi
        hasEverHadBrowserClient = false
        idleAutoStopJob?.cancel()
        idleAutoStopJob = null

        val startAa = currentState.videoSourceMode == VideoSourceMode.ANDROID_AUTO_AAP &&
            currentState.autoManageAaHeadUnit
        val enableHotspot = currentState.autoManageHotspot
        HeadUnitAccessibilityService.isAapSessionActiveProvider = {
            val aap = activeVideoSource as? AapLoopbackSession
            aap != null && AapLoopbackSession.isPhaseActive(aap.phase.value)
        }
        aaReadyObserverJob?.cancel()
        aaReadyObserverJob = serviceScope.launch {
            HeadUnitAccessibilityService.aaHeadUnitReadySeq
                .drop(1)
                .collect {
                    (activeVideoSource as? AapLoopbackSession)?.nudgeReconnect()
                }
        }
        if ((enableHotspot || startAa) &&
            HeadUnitAccessibilityService.isServiceEnabled(applicationContext)
        ) {
            HeadUnitAccessibilityService.requestConnectSequence(
                context = applicationContext,
                enableHotspot = enableHotspot,
                startAaHeadUnit = startAa,
                returnToApp = fromUi
            )
        }

        container.updateState {
            it.copy(
                isStarting = true,
                lastError = null,
                statusMessage = "Inicializando fuente H.264 y servidor Ktor Netty..."
            )
        }

        acquireLowLatencyLocks()
        localSessionToken = RelayWireCodec.generateSecureToken(24)

        if (currentState.connectionMode == ConnectionMode.LEGACY_VPN_TUNNEL &&
            currentState.autoStartVpnWithProjection &&
            VpnService.prepare(this) == null &&
            !currentState.isVpnActive
        ) {
            runCatching {
                TeslaDnsVpnService.start(applicationContext, currentState.virtualTunnelIp)
            }
        }

        serviceScope.launch {
            try {
                val initialNight = resolveEffectiveNightMode(currentState.nightModeSetting)
                container.updateState { it.copy(isNightModeActive = initialNight) }
                val (source, sink) = createSourceAndSink(
                    state = currentState,
                    initialNightMode = initialNight
                )
                activeVideoSource = source
                activeTouchSink = sink
                source.start()

                val server = createKtorServer(app, source, sink)
                ktorServer = server
                server.start()

                val endpoints = NetworkAddressResolver.resolveEndpoints(currentState.serverPort)
                val hotspotActive = NetworkAddressResolver.isWifiHotspotInterfaceActive()
                container.updateState {
                    it.copy(
                        isRunning = true,
                        isStarting = false,
                        endpoints = endpoints,
                        isHotspotActive = hotspotActive,
                        streamConfig = container.streamHub.streamConfig.value,
                        statusMessage = "Servidor activo (HTTP :${currentState.serverPort} / HTTPS :${currentState.httpsPort})"
                    )
                }
                applyConnectionModeConfiguration(forceDdnsSync = true)
                val updatedState = container.projectionState.value
                startForegroundNotification(buildNotificationSummary(updatedState, endpoints))

                startEndpointMonitorLoop()
                if (startedByBluetooth) {
                    scheduleIdleAutoStopWatchdog()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                cleanupResources()
                container.updateState {
                    it.copy(
                        isRunning = false,
                        isStarting = false,
                        lastError = t.message ?: "Error al arrancar el servidor de proyección",
                        statusMessage = "Error al iniciar"
                    )
                }
                stopSelf()
            }
        }
    }

    private fun handleMediaKeyEvent(app: TeslaProjectionApp, keyName: String) {
        app.container.updateState { state ->
            state.copy(lastMediaKeyCommand = keyName.uppercase())
        }
    }

    private fun handleNightModeEvent(
        app: TeslaProjectionApp,
        browserDark: Boolean?,
        overrideMode: String?
    ): Pair<String, Boolean> {
        if (browserDark != null) {
            lastBrowserNightMode = browserDark
        }
        if (overrideMode != null) {
            val resolved = WireProtocol.resolveNightModeSetting(overrideMode)
            if (resolved != null) {
                ProjectionPreferences.saveNightModeSetting(applicationContext, resolved)
                app.container.updateState { state -> state.copy(nightModeSetting = resolved) }
            }
        }
        val effective = applyEffectiveNightMode()
        return WireProtocol.nightModeWireName(app.container.projectionState.value.nightModeSetting) to effective
    }

    private fun publishMergedClientCounts(app: TeslaProjectionApp) {
        val totalBrowserClients = localVideoClients + relayVideoClients + localInputClients + relayInputClients
        if (totalBrowserClients > 0) {
            hasEverHadBrowserClient = true
            idleAutoStopJob?.cancel()
            idleAutoStopJob = null
        }
        app.container.updateState { state ->
            state.copy(
                connectedVideoClients = localVideoClients + relayVideoClients,
                localVideoClients = localVideoClients,
                relayVideoClients = relayVideoClients,
                connectedInputClients = localInputClients + relayInputClients,
                connectedAudioClients = localAudioClients + relayAudioClients
            )
        }
        val latest = app.container.projectionState.value
        if (latest.isRunning) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.notify(
                    NOTIFICATION_ID,
                    buildForegroundNotification(buildNotificationSummary(latest, latest.endpoints))
                )
            }
        }
    }

    private fun createKtorServer(
        app: TeslaProjectionApp,
        source: VideoFrameSource,
        sink: TouchInputSink
    ): KtorProjectionServer {
        val container = app.container
        val cfgState = container.projectionState.value
        return KtorProjectionServer(
            context = applicationContext,
            streamHub = container.streamHub,
            audioStreamHub = container.audioStreamHub,
            videoFrameSource = source,
            touchInputSink = sink,
            httpPort = cfgState.serverPort,
            httpsPort = cfgState.httpsPort,
            customDomain = cfgState.customDomain,
            localClientsOnlyProvider = { container.projectionState.value.localClientsOnly },
            ownDeviceIpsProvider = {
                val st = container.projectionState.value
                st.endpoints.map { it.ipAddress }.toSet() + st.virtualTunnelIp.trim()
            },
            onTlsMetadataLoaded = { meta ->
                container.updateState { state -> state.copy(certificateInfo = meta) }
                pushLocalHintToRelay(app)
            },
            onClientCountChanged = { vClients, iClients, aClients ->
                localVideoClients = vClients
                localInputClients = iClients
                localAudioClients = aClients
                publishMergedClientCounts(app)
            },
            onMediaKeyReceived = { keyName -> handleMediaKeyEvent(app, keyName) },
            onNightModeMessage = { browserDark, overrideMode ->
                handleNightModeEvent(app, browserDark, overrideMode)
            },
            onViewportChanged = { vw, vh ->
                ProjectionPreferences.saveLastBrowserViewport(applicationContext, vw, vh)
                app.container.updateState { s -> s.copy(streamConfig = app.container.streamHub.streamConfig.value) }
            },
            allowedCorsOriginsProvider = {
                RelayWireCodec.extractOrigin(container.projectionState.value.relayServerUrl)
                    ?.let { setOf(it) }
                    ?: emptySet()
            },
            localAccessTokenProvider = { localSessionToken }
        )
    }

    private fun pushLocalHintToRelay(app: TeslaProjectionApp) {
        val state = app.container.projectionState.value
        if (state.connectionMode != ConnectionMode.HYBRID_LOCAL_FIRST) {
            relayClient?.updateLocalHint(null, null)
            return
        }
        val localDomain = state.customDomain.trim().trimEnd('.').lowercase()
        val relayHost = RelayWireCodec.normalizeRelayPhoneUri(state.relayServerUrl)?.host?.lowercase()
        val cert = state.certificateInfo
        val domainValid = localDomain.isNotEmpty() && (relayHost == null || localDomain != relayHost)
        val certReady = cert != null && cert.isTrustedPublicCert && cert.coversHost(localDomain)
        val ddnsReady = state.ddnsHealth == SyncHealth.CONNECTED && !state.ddnsSyncedIp.isNullOrBlank()
        val token = localSessionToken.trim()

        if (domainValid && certReady && ddnsReady && token.isNotEmpty()) {
            relayClient?.updateLocalHint(
                httpsUrl = "https://$localDomain:${state.httpsPort}",
                token = token,
                autoSwitch = state.autoSwitchToLocal
            )
        } else {
            relayClient?.updateLocalHint(null, null)
        }
    }

    private fun scheduleAutoCertRenewalIfNeeded() {
        val app = application as? TeslaProjectionApp ?: return
        val state = app.container.projectionState.value
        val needsCheckMode = state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST ||
            state.connectionMode == ConnectionMode.CLOUDFLARE_DDNS_LOCAL
        if (!needsCheckMode || !state.certAutoRenewEnabled || state.cloudflareApiToken.isBlank()) return
        if (certRenewJob?.isActive == true) return
        certRenewJob = serviceScope.launch {
            val result = app.container.renewCertificateIfNeeded(
                context = applicationContext,
                ddnsClient = cloudflareDdnsClient,
                renewer = acmeRenewer,
                force = false
            )
            if (result?.isSuccess == true && app.container.projectionState.value.isRunning) {
                restartKtorServer()
            }
        }
    }

    private fun canUseManagedHub(state: ProjectionState): Boolean =
        state.relayServerUrl.isNotBlank() &&
            state.relayAuthToken.isNotBlank() &&
            state.relayRoomId.isNotBlank() &&
            state.relayRoomSecret.isNotBlank()

    private fun applyConnectionModeConfiguration(forceDdnsSync: Boolean) {
        val app = application as? TeslaProjectionApp ?: return
        val state = app.container.projectionState.value
        val hasDnsSyncPath = state.cloudflareApiToken.isNotBlank() || canUseManagedHub(state)
        when (state.connectionMode) {
            ConnectionMode.HYBRID_LOCAL_FIRST -> {
                ensureRelayClientStarted(app, state)
                if (hasDnsSyncPath && (state.cloudflareAutoSync || forceDdnsSync)) {
                    scheduleDdnsSyncIfNeeded(state.endpoints, force = forceDdnsSync)
                }
                pushLocalHintToRelay(app)
                scheduleAutoCertRenewalIfNeeded()
            }

            ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> {
                stopRelayClient(app)
                if (state.cloudflareAutoSync || forceDdnsSync) {
                    scheduleDdnsSyncIfNeeded(state.endpoints, force = forceDdnsSync)
                }
                scheduleAutoCertRenewalIfNeeded()
            }

            ConnectionMode.REVERSE_RELAY -> {
                ddnsSyncJob?.cancel()
                ddnsSyncJob = null
                relayClient?.updateLocalHint(null, null)
                ensureRelayClientStarted(app, state)
            }

            ConnectionMode.LEGACY_VPN_TUNNEL -> {
                stopRelayClient(app)
                ddnsSyncJob?.cancel()
                ddnsSyncJob = null
                if (state.autoStartVpnWithProjection &&
                    VpnService.prepare(this) == null &&
                    !state.isVpnActive
                ) {
                    runCatching {
                        TeslaDnsVpnService.start(applicationContext, state.virtualTunnelIp)
                    }
                }
            }
        }
    }

    private fun ensureRelayClientStarted(app: TeslaProjectionApp, state: ProjectionState) {
        val cleanUrl = state.relayServerUrl.trim()
        val cleanToken = state.relayAuthToken.trim()
        if (cleanToken.isEmpty()) {
            stopRelayClient(app)
            app.container.updateState {
                it.copy(
                    isRelayConnected = false,
                    relayHealth = SyncHealth.WARNING,
                    relayStatus = "Falta el token secreto del Relay"
                )
            }
            return
        }

        if (relayClient != null && activeRelayUrl == cleanUrl && activeRelayToken == cleanToken) {
            return
        }

        stopRelayClient(app)
        val source = activeVideoSource ?: return
        val sink = activeTouchSink ?: return

        val client = ReverseRelayClient(
            streamHub = app.container.streamHub,
            audioStreamHub = app.container.audioStreamHub,
            videoFrameSource = source,
            touchInputSink = sink,
            relayBaseUrl = cleanUrl,
            authToken = cleanToken,
            roomId = state.relayRoomId,
            roomSecret = state.relayRoomSecret,
            onStatusChanged = { connected, health, statusText ->
                app.container.updateState { s ->
                    s.copy(
                        isRelayConnected = connected,
                        relayHealth = health,
                        relayStatus = statusText
                    )
                }
                if (connected) {
                    pushLocalHintToRelay(app)
                }
                val latest = app.container.projectionState.value
                if (latest.isRunning) {
                    startForegroundNotification(buildNotificationSummary(latest, latest.endpoints))
                }
            },
            onClientCountChanged = { vClients, iClients, aClients ->
                relayVideoClients = vClients
                relayInputClients = iClients
                relayAudioClients = aClients
                publishMergedClientCounts(app)
            },
            onMediaKeyReceived = { keyName -> handleMediaKeyEvent(app, keyName) },
            onNightModeMessage = { browserDark, overrideMode ->
                handleNightModeEvent(app, browserDark, overrideMode)
            },
            onViewportChanged = { vw, vh ->
                ProjectionPreferences.saveLastBrowserViewport(applicationContext, vw, vh)
                app.container.updateState { s -> s.copy(streamConfig = app.container.streamHub.streamConfig.value) }
            },
            onPairCodeChanged = { pairCode, expiresAtMs ->
                app.container.updateState { s ->
                    s.copy(
                        relayPairCode = pairCode,
                        relayPairCodeExpiresAtMs = if (pairCode != null) expiresAtMs else 0L
                    )
                }
            },
            onPairRequestReceived = { _ ->
                // Zero-trust on-demand pairing: ignore any unsolicited push requests.
                app.container.updateState { s -> s.copy(pendingPairRequests = emptyList()) }
            },
            onPairRequestResolved = { reqId ->
                dismissPairingNotification(reqId)
                app.container.updateState { s ->
                    s.copy(pendingPairRequests = s.pendingPairRequests.filterNot { it.requestId == reqId })
                }
            },
            onPairedDevicesChanged = { devices ->
                app.container.updateState { s -> s.copy(pairedViewerDevices = devices) }
            }
        )

        relayClient = client
        activeRelayUrl = cleanUrl
        activeRelayToken = cleanToken
        client.start()
        pushLocalHintToRelay(app)
    }

    private fun stopRelayClient(app: TeslaProjectionApp) {
        val existing = relayClient
        relayClient = null
        activeRelayUrl = null
        activeRelayToken = null
        relayVideoClients = 0
        relayInputClients = 0
        relayAudioClients = 0
        publishMergedClientCounts(app)
        app.container.updateState {
            it.copy(
                relayPairCode = null,
                relayPairCodeExpiresAtMs = 0L,
                pendingPairRequests = emptyList()
            )
        }
        if (existing != null) {
            serviceScope.launch {
                runCatching { existing.stop() }
            }
        } else {
            app.container.updateState {
                it.copy(
                    isRelayConnected = false,
                    relayHealth = SyncHealth.IDLE,
                    relayStatus = "Desconectado"
                )
            }
        }
    }

    private fun scheduleDdnsSyncIfNeeded(endpoints: List<NetworkEndpoint>, force: Boolean) {
        val app = application as? TeslaProjectionApp ?: return
        val state = app.container.projectionState.value
        val ddnsEnabledMode = state.connectionMode == ConnectionMode.CLOUDFLARE_DDNS_LOCAL ||
            state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST
        if (!ddnsEnabledMode && !force) return

        val useManagedHub = state.cloudflareApiToken.isBlank() && canUseManagedHub(state)
        val carrier = NetworkAddressResolver.findBestCarrierPublicEndpoint(endpoints)
        val certMissingOrMismatch = state.certificateInfo == null ||
            !state.certificateInfo.isTrustedPublicCert ||
            !state.certificateInfo.coversHost(state.customDomain)
        val managedCertRetryDue = useManagedHub && certMissingOrMismatch &&
            (System.currentTimeMillis() - lastManagedCertCheckMs) >= 15_000L

        if (!force) {
            if (carrier == null) {
                lastSyncedCarrierIp = null
                if (state.cloudflareApiToken.isNotBlank() || useManagedHub) {
                    app.container.updateState {
                        it.copy(
                            ddnsHealth = SyncHealth.WARNING,
                            ddnsStatus = "Sin IP pública móvil: activa 4G/5G (o desactiva Wi-Fi casa)"
                        )
                    }
                }
                pushLocalHintToRelay(app)
                return
            }
            if (carrier.ipAddress == lastSyncedCarrierIp &&
                state.customDomain == lastSyncedDomain &&
                !managedCertRetryDue
            ) {
                pushLocalHintToRelay(app)
                return
            }
            if (ddnsSyncJob?.isActive == true) {
                return
            }
        } else {
            ddnsSyncJob?.cancel()
        }

        ddnsSyncJob = serviceScope.launch {
            if (useManagedHub) {
                lastManagedCertCheckMs = System.currentTimeMillis()
                val outcome = app.container.syncManagedHubLocal(
                    context = applicationContext,
                    hubClient = managedHubClient,
                    endpoints = endpoints
                )
                if (outcome?.success == true) {
                    lastSyncedCarrierIp = outcome.syncedIp ?: carrier?.ipAddress
                    lastSyncedDomain = outcome.domain ?: app.container.projectionState.value.customDomain
                    if (outcome.certUpdated && app.container.projectionState.value.isRunning) {
                        restartKtorServer()
                    }
                } else if (carrier == null) {
                    lastSyncedCarrierIp = null
                }
            } else {
                val domainAtStart = app.container.projectionState.value.customDomain
                val result = app.container.syncCarrierDnsRecord(
                    context = applicationContext,
                    client = cloudflareDdnsClient,
                    endpoints = endpoints
                )
                if (result?.success == true) {
                    lastSyncedCarrierIp = result.syncedIp ?: carrier?.ipAddress
                    lastSyncedDomain = domainAtStart
                } else if (carrier == null) {
                    lastSyncedCarrierIp = null
                }
            }
            pushLocalHintToRelay(app)
            val updated = app.container.projectionState.value
            if (updated.isRunning) {
                startForegroundNotification(buildNotificationSummary(updated, updated.endpoints))
            }
        }
    }

    private fun restartKtorServer() {
        val app = application as? TeslaProjectionApp ?: return
        val container = app.container
        if (!container.projectionState.value.isRunning) return

        serviceScope.launch {
            val source = activeVideoSource ?: return@launch
            val sink = activeTouchSink ?: return@launch
            val oldServer = ktorServer
            ktorServer = null
            runCatching { oldServer?.stop() }

            val newServer = createKtorServer(app, source, sink)
            ktorServer = newServer
            runCatching { newServer.start() }.onFailure { err ->
                container.updateState { it.copy(lastError = "Error al reiniciar HTTPS: ${err.message}") }
            }
        }
    }

    private fun switchActiveSource(targetMode: VideoSourceMode) {
        val app = application as TeslaProjectionApp
        val container = app.container
        container.updateState { it.copy(videoSourceMode = targetMode) }
        restartActivePipeline()
    }

    private fun switchAudioMode(targetMode: AudioRoutingMode) {
        val app = application as TeslaProjectionApp
        val container = app.container
        container.updateState { it.copy(audioRoutingMode = targetMode) }
        restartActivePipeline()
    }

    private fun restartActivePipeline() {
        val app = application as TeslaProjectionApp
        val container = app.container
        val currentState = container.projectionState.value
        if (!currentState.isRunning) return

        serviceScope.launch {
            runCatching { activeVideoSource?.stop() }
            val effectiveNight = resolveEffectiveNightMode(currentState.nightModeSetting)
            val (newSource, newSink) = createSourceAndSink(
                state = currentState,
                initialNightMode = effectiveNight
            )
            activeVideoSource = newSource
            activeTouchSink = newSink
            ktorServer?.swapMediaPipeline(newSource, newSink)
            relayClient?.swapMediaPipeline(newSource, newSink)
            newSource.start()
        }
    }

    private fun isPhoneInDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun resolveEffectiveNightMode(setting: NightModeSetting): Boolean = when (setting) {
        NightModeSetting.DAY -> false
        NightModeSetting.NIGHT -> true
        NightModeSetting.AUTO_TESLA -> lastBrowserNightMode ?: isPhoneInDarkMode()
    }

    private fun applyEffectiveNightMode(): Boolean {
        val app = application as? TeslaProjectionApp ?: return false
        val effective = resolveEffectiveNightMode(app.container.projectionState.value.nightModeSetting)
        app.container.updateState { it.copy(isNightModeActive = effective) }
        activeTouchSink?.onNightModeChanged(effective)
        return effective
    }

    private fun buildVideoStreamConfig(state: ProjectionState): VideoStreamConfig {
        val effectiveResolution = if (state.isDirectVpnMode &&
            state.videoResolution == VideoResolutionPreset.FHD_1080P
        ) {
            VideoResolutionPreset.HD_720P
        } else {
            state.videoResolution
        }
        val effectiveFps = if (state.isDirectVpnMode) state.targetFps.coerceAtMost(30) else state.targetFps
        val bitrate = when (effectiveResolution) {
            VideoResolutionPreset.FHD_1080P -> if (effectiveFps >= 60) 8_000_000 else 6_000_000
            VideoResolutionPreset.HD_720P -> if (effectiveFps >= 60) 4_000_000 else 3_000_000
            VideoResolutionPreset.SD_480P -> 2_000_000
        }
        val (marginW, marginH) = ProjectionPreferences.loadLastBrowserViewport(applicationContext)
            ?.let { (vw, vh) ->
                VideoStreamConfig.computeViewportMargins(
                    codecWidth = effectiveResolution.width,
                    codecHeight = effectiveResolution.height,
                    viewportWidth = vw,
                    viewportHeight = vh
                )
            } ?: (0 to 0)
        return VideoStreamConfig(
            width = effectiveResolution.width,
            height = effectiveResolution.height,
            fps = effectiveFps,
            bitrateBps = bitrate,
            dpi = state.displayDpi,
            marginWidth = marginW,
            marginHeight = marginH
        )
    }

    private fun createSourceAndSink(
        state: ProjectionState,
        initialNightMode: Boolean
    ): Pair<VideoFrameSource, TouchInputSink> {
        val app = application as TeslaProjectionApp
        val container = app.container
        val streamConfig = buildVideoStreamConfig(state)

        val statsCallback: (Long, Float, Int) -> Unit = { frames, fps, bitrateKbps ->
            container.updateState { s ->
                s.copy(
                    encodedFramesCount = frames,
                    currentFps = fps,
                    currentBitrateKbps = bitrateKbps,
                    streamConfig = container.streamHub.streamConfig.value
                )
            }
        }
        val touchCallback: (TouchEventPayload) -> Unit = { touch ->
            container.updateState { s ->
                s.copy(lastTouchEvent = touch)
            }
        }

        return when (state.videoSourceMode) {
            VideoSourceMode.TEST_PATTERN -> {
                container.updateState {
                    it.copy(
                        aapConnectionStatus = "Modo prueba (MediaCodec local)",
                        isMicRecording = false
                    )
                }
                val generator = TestPatternH264Generator(
                    streamHub = container.streamHub,
                    config = streamConfig,
                    onStatsUpdated = statsCallback,
                    onTouchReceived = touchCallback
                )
                generator to generator
            }

            VideoSourceMode.ANDROID_AUTO_AAP -> {
                val aapSession = AapLoopbackSession(
                    context = applicationContext,
                    streamHub = container.streamHub,
                    config = streamConfig,
                    audioStreamHub = container.audioStreamHub,
                    includeMediaAudioSinks = state.audioRoutingMode == AudioRoutingMode.BROWSER_WEBSOCKET,
                    microphoneEnabled = state.microphoneEnabled,
                    initialNightMode = initialNightMode,
                    onStatusChanged = { aapStatus ->
                        container.updateState { it.copy(aapConnectionStatus = aapStatus) }
                    },
                    onStatsUpdated = statsCallback,
                    onTouchReceived = touchCallback,
                    onMicRecordingChanged = { recording ->
                        container.updateState { it.copy(isMicRecording = recording) }
                    },
                    isHeadUnitStarting = { HeadUnitAccessibilityService.isStartingAaHeadUnitNow() }
                )
                aapSession to aapSession
            }
        }
    }

    private fun startEndpointMonitorLoop() {
        endpointMonitorJob?.cancel()
        endpointMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(4000L)
                refreshEndpoints()
            }
        }
    }

    private fun refreshEndpoints() {
        val app = application as? TeslaProjectionApp ?: return
        val state = app.container.projectionState.value
        val endpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort)
        val hotspotActive = NetworkAddressResolver.isWifiHotspotInterfaceActive()
        app.container.updateState { it.copy(endpoints = endpoints, isHotspotActive = hotspotActive) }
        if (state.isRunning &&
            (state.connectionMode == ConnectionMode.CLOUDFLARE_DDNS_LOCAL ||
                state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST) &&
            state.cloudflareAutoSync &&
            (state.cloudflareApiToken.isNotBlank() || canUseManagedHub(state))
        ) {
            scheduleDdnsSyncIfNeeded(endpoints, force = false)
        }
        val latest = app.container.projectionState.value
        if (latest.isRunning) {
            val summary = buildNotificationSummary(latest, endpoints)
            if (summary != lastNotificationSummary) {
                startForegroundNotification(summary)
            }
        }
    }

    private fun buildNotificationSummary(state: ProjectionState, endpoints: List<NetworkEndpoint>): String {
        val domain = state.customDomain.trim().ifBlank { ProjectionState.DEFAULT_DOMAIN }
        return when (state.connectionMode) {
            ConnectionMode.HYBRID_LOCAL_FIRST -> {
                val viewerUrl = RelayWireCodec.buildViewerUrl(state.relayServerUrl, state.relayViewerPin)
                    .ifBlank { ProjectionState.DEFAULT_RELAY_URL }
                when {
                    state.localVideoClients > 0 -> "Local 0 MB • $viewerUrl"
                    state.relayVideoClients > 0 -> "Relay (Datos) • $viewerUrl"
                    else -> "Híbrido listo • $viewerUrl"
                }
            }

            ConnectionMode.REVERSE_RELAY -> {
                val viewerUrl = RelayWireCodec.buildViewerUrl(state.relayServerUrl, state.relayViewerPin)
                    .ifBlank { "https://$domain" }
                val prefix = if (state.isRelayConnected) "Relay conectado" else state.relayStatus
                "$prefix • $viewerUrl"
            }

            ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> {
                val carrierIp = NetworkAddressResolver.findBestCarrierPublicEndpoint(endpoints)?.ipAddress
                if (carrierIp != null) {
                    "Activo ($carrierIp) • https://$domain:${state.httpsPort}"
                } else {
                    "Activo • https://$domain:${state.httpsPort}"
                }
            }

            ConnectionMode.LEGACY_VPN_TUNNEL -> {
                val vip = state.virtualTunnelIp.trim().ifBlank { ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP }
                "Local Directo (0 MB) • http://$vip:${state.serverPort}"
            }
        }
    }

    private fun stopProjectionAndSelf(fromUi: Boolean = false) {
        serviceScope.launch {
            val app = application as? TeslaProjectionApp
            val state = app?.container?.projectionState?.value
            val stopAa = state?.videoSourceMode == VideoSourceMode.ANDROID_AUTO_AAP &&
                state.autoManageAaHeadUnit
            val disableHotspot = state?.autoManageHotspot == true
            val canAutomate = (stopAa || disableHotspot) &&
                HeadUnitAccessibilityService.isServiceEnabled(applicationContext)

            cleanupResources()
            if (canAutomate) {
                delay(400L)
                HeadUnitAccessibilityService.requestDisconnectSequence(
                    context = applicationContext,
                    stopAaHeadUnit = stopAa,
                    disableHotspot = disableHotspot,
                    returnToApp = fromUi
                )
            }
            ServiceCompat.stopForeground(this@ProjectionForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun scheduleIdleAutoStopWatchdog() {
        idleAutoStopJob?.cancel()
        idleAutoStopJob = serviceScope.launch {
            delay(BT_IDLE_NO_BROWSER_TIMEOUT_MS)
            val app = application as? TeslaProjectionApp ?: return@launch
            val state = app.container.projectionState.value
            val activeClients = localVideoClients + relayVideoClients + localInputClients + relayInputClients
            if (shouldTriggerIdleAutoStop(
                    startedByBluetooth = startedByBluetooth,
                    isRunning = state.isRunning,
                    activeBrowserClients = activeClients,
                    hasEverHadBrowserClient = hasEverHadBrowserClient
                )
            ) {
                app.container.updateState {
                    it.copy(statusMessage = "Detenido automáticamente (sin navegador del Tesla en 3 min)")
                }
                stopProjectionAndSelf()
            }
        }
    }

    private fun cleanupResources() {
        endpointMonitorJob?.cancel()
        endpointMonitorJob = null
        ddnsSyncJob?.cancel()
        ddnsSyncJob = null
        certRenewJob?.cancel()
        certRenewJob = null
        aaReadyObserverJob?.cancel()
        aaReadyObserverJob = null
        idleAutoStopJob?.cancel()
        idleAutoStopJob = null
        startedByBluetooth = false
        hasEverHadBrowserClient = false
        HeadUnitAccessibilityService.isAapSessionActiveProvider = { false }
        lastSyncedCarrierIp = null
        lastSyncedDomain = null
        lastNotificationSummary = null

        val serverToStop = ktorServer
        ktorServer = null
        val relayToStop = relayClient
        relayClient = null
        activeRelayUrl = null
        activeRelayToken = null
        localSessionToken = ""
        localVideoClients = 0
        localInputClients = 0
        localAudioClients = 0
        relayVideoClients = 0
        relayInputClients = 0
        relayAudioClients = 0

        val sourceToStop = activeVideoSource
        activeVideoSource = null
        activeTouchSink = null

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { relayToStop?.stop() }
            runCatching { serverToStop?.stop() }
            runCatching { sourceToStop?.stop() }
        }

        releaseLowLatencyLocks()

        val app = application as? TeslaProjectionApp
        if (app?.container?.projectionState?.value?.isVpnActive == true) {
            runCatching { TeslaDnsVpnService.stop(applicationContext) }
        }
        app?.container?.updateState {
            it.copy(
                isRunning = false,
                isStarting = false,
                isMicRecording = false,
                isRelayConnected = false,
                relayPairCode = null,
                relayPairCodeExpiresAtMs = 0L,
                pendingPairRequests = emptyList(),
                relayHealth = SyncHealth.IDLE,
                relayStatus = "Desconectado",
                connectedVideoClients = 0,
                localVideoClients = 0,
                relayVideoClients = 0,
                connectedAudioClients = 0,
                connectedInputClients = 0,
                currentFps = 0f,
                currentBitrateKbps = 0,
                aapConnectionStatus = "Desconectado",
                statusMessage = "Servidor detenido"
            )
        }
    }

    private fun buildForegroundNotification(contentText: String): android.app.Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ProjectionForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, TeslaProjectionApp.PROJECTION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Tesla AA Projection")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_media_pause, "Detener", stopIntent)
            .build()
    }

    private fun startForegroundNotification(contentText: String) {
        lastNotificationSummary = contentText
        val notification = buildForegroundNotification(contentText)

        val state = (application as? TeslaProjectionApp)?.container?.projectionState?.value
        val hasRecordPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var serviceTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            state?.microphoneEnabled == true &&
            hasRecordPermission
        ) {
            serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceTypes)
    }

    private fun handlePairDecision(requestId: String, approve: Boolean) {
        dismissPairingNotification(requestId)
        val app = application as? TeslaProjectionApp
        app?.container?.updateState { s ->
            s.copy(pendingPairRequests = s.pendingPairRequests.filterNot { it.requestId == requestId })
        }
        relayClient?.respondToPairRequest(requestId, approve)
    }

    private fun pairingNotificationId(requestId: String): Int =
        4200 + (requestId.hashCode() and 0x7FFF)

    private fun dismissPairingNotification(requestId: String) {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(pairingNotificationId(requestId))
        }
    }

    private fun postPairingRequestNotification(req: PendingPairRequest) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val notifId = pairingNotificationId(req.requestId)
        val openAppIntent = PendingIntent.getActivity(
            this,
            notifId,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val approveIntent = PendingIntent.getService(
            this,
            notifId + 1,
            Intent(this, ProjectionForegroundService::class.java).apply {
                action = ACTION_PAIR_RESPONSE
                putExtra(EXTRA_PAIR_REQUEST_ID, req.requestId)
                putExtra(EXTRA_PAIR_APPROVE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val denyIntent = PendingIntent.getService(
            this,
            notifId + 2,
            Intent(this, ProjectionForegroundService::class.java).apply {
                action = ACTION_PAIR_RESPONSE
                putExtra(EXTRA_PAIR_REQUEST_ID, req.requestId)
                putExtra(EXTRA_PAIR_APPROVE, false)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val locSuffix = req.location.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val bodyText = "${req.label}$locSuffix solicita acceso. Código en pantalla: ${req.verifyCode}"

        val notification = NotificationCompat.Builder(this, TeslaProjectionApp.PAIRING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("¿Permitir acceso a ${req.label}?")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(90_000L)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_input_add, "Permitir (${req.verifyCode})", approveIntent)
            .addAction(android.R.drawable.ic_delete, "Rechazar", denyIntent)
            .build()

        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(notifId, notification)
        }
    }

    private fun acquireLowLatencyLocks() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "TeslaAAProjection::ProjectionWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (wifiLock == null) {
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager.createWifiLock(lockMode, "TeslaAAProjection::LowLatencyWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLowLatencyLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null

        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    companion object {
        const val ACTION_START = "com.tesla.aaprojection.action.START_PROJECTION"
        const val ACTION_STOP = "com.tesla.aaprojection.action.STOP_PROJECTION"
        const val ACTION_REFRESH_NETWORK = "com.tesla.aaprojection.action.REFRESH_NETWORK"
        const val ACTION_SWITCH_SOURCE = "com.tesla.aaprojection.action.SWITCH_SOURCE"
        const val ACTION_SWITCH_AUDIO_MODE = "com.tesla.aaprojection.action.SWITCH_AUDIO_MODE"
        const val ACTION_SET_NIGHT_MODE = "com.tesla.aaprojection.action.SET_NIGHT_MODE"
        const val ACTION_RELOAD_PIPELINE = "com.tesla.aaprojection.action.RELOAD_PIPELINE"
        const val ACTION_RESTART_SERVER = "com.tesla.aaprojection.action.RESTART_SERVER"
        const val ACTION_SYNC_DDNS = "com.tesla.aaprojection.action.SYNC_DDNS"
        const val ACTION_RECONFIGURE_CONNECTION = "com.tesla.aaprojection.action.RECONFIGURE_CONNECTION"
        const val ACTION_PAIR_RESPONSE = "com.tesla.aaprojection.action.PAIR_RESPONSE"
        const val ACTION_REVOKE_DEVICE = "com.tesla.aaprojection.action.REVOKE_DEVICE"
        const val ACTION_REVOKE_ALL_DEVICES = "com.tesla.aaprojection.action.REVOKE_ALL_DEVICES"
        const val ACTION_ROTATE_PAIR_CODE = "com.tesla.aaprojection.action.ROTATE_PAIR_CODE"
        const val ACTION_OPEN_PAIR_WINDOW = "com.tesla.aaprojection.action.OPEN_PAIR_WINDOW"
        const val ACTION_CLOSE_PAIR_WINDOW = "com.tesla.aaprojection.action.CLOSE_PAIR_WINDOW"
        const val EXTRA_SOURCE_MODE = "extra_source_mode"
        const val EXTRA_AUDIO_MODE = "extra_audio_mode"
        const val EXTRA_NIGHT_MODE = "extra_night_mode"
        const val EXTRA_PAIR_REQUEST_ID = "extra_pair_request_id"
        const val EXTRA_PAIR_APPROVE = "extra_pair_approve"
        const val EXTRA_DEVICE_ID = "extra_device_id"
        const val EXTRA_LAUNCHED_FROM_UI = "extra_launched_from_ui"
        const val EXTRA_LAUNCHED_BY_BLUETOOTH = "extra_launched_by_bluetooth"
        const val BT_IDLE_NO_BROWSER_TIMEOUT_MS = 3L * 60L * 1000L
        private const val NOTIFICATION_ID = 4101

        fun shouldTriggerIdleAutoStop(
            startedByBluetooth: Boolean,
            isRunning: Boolean,
            activeBrowserClients: Int,
            hasEverHadBrowserClient: Boolean
        ): Boolean = startedByBluetooth && isRunning && activeBrowserClients <= 0 && !hasEverHadBrowserClient

        fun start(
            context: Context,
            fromUi: Boolean = false,
            launchedByBluetooth: Boolean = false
        ) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LAUNCHED_FROM_UI, fromUi)
                putExtra(EXTRA_LAUNCHED_BY_BLUETOOTH, launchedByBluetooth)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context, fromUi: Boolean = false) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_LAUNCHED_FROM_UI, fromUi)
            }
            context.startService(intent)
        }

        fun switchSource(context: Context, mode: VideoSourceMode) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_SWITCH_SOURCE
                putExtra(EXTRA_SOURCE_MODE, mode.name)
            }
            context.startService(intent)
        }

        fun switchAudioMode(context: Context, mode: AudioRoutingMode) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_SWITCH_AUDIO_MODE
                putExtra(EXTRA_AUDIO_MODE, mode.name)
            }
            context.startService(intent)
        }

        fun setNightMode(context: Context, setting: NightModeSetting) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_SET_NIGHT_MODE
                putExtra(EXTRA_NIGHT_MODE, setting.name)
            }
            context.startService(intent)
        }

        fun reloadPipeline(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_RELOAD_PIPELINE
            }
            context.startService(intent)
        }

        fun restartServer(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_RESTART_SERVER
            }
            context.startService(intent)
        }

        fun syncDdnsNow(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_SYNC_DDNS
            }
            context.startService(intent)
        }

        fun reconfigureConnection(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_RECONFIGURE_CONNECTION
            }
            context.startService(intent)
        }

        fun respondToPairRequest(context: Context, requestId: String, approve: Boolean) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_PAIR_RESPONSE
                putExtra(EXTRA_PAIR_REQUEST_ID, requestId)
                putExtra(EXTRA_PAIR_APPROVE, approve)
            }
            context.startService(intent)
        }

        fun revokePairedDevice(context: Context, deviceId: String) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_REVOKE_DEVICE
                putExtra(EXTRA_DEVICE_ID, deviceId)
            }
            context.startService(intent)
        }

        fun revokeAllPairedDevices(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_REVOKE_ALL_DEVICES
            }
            context.startService(intent)
        }

        fun rotatePairCode(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_ROTATE_PAIR_CODE
            }
            context.startService(intent)
        }

        fun openPairWindow(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_OPEN_PAIR_WINDOW
            }
            context.startService(intent)
        }

        fun closePairWindow(context: Context) {
            val intent = Intent(context, ProjectionForegroundService::class.java).apply {
                action = ACTION_CLOSE_PAIR_WINDOW
            }
            context.startService(intent)
        }
    }
}
