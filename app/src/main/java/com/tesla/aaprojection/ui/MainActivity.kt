package com.tesla.aaprojection.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tesla.aaprojection.BuildConfig
import com.tesla.aaprojection.R
import com.tesla.aaprojection.automation.PermissionAction
import com.tesla.aaprojection.automation.PermissionCheckItem
import com.tesla.aaprojection.automation.PermissionStatusChecker
import com.tesla.aaprojection.domain.model.ActiveCarTransport
import com.tesla.aaprojection.domain.model.AudioRoutingMode
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.PairedViewerDevice
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.SyncHealth
import com.tesla.aaprojection.domain.model.VideoResolutionPreset
import com.tesla.aaprojection.domain.model.VideoSourceMode
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.server.RelayWireCodec
import com.tesla.aaprojection.ui.components.CockpitUrlDock
import com.tesla.aaprojection.ui.components.IgnitionDialButton
import com.tesla.aaprojection.ui.components.LiveLedDot
import com.tesla.aaprojection.ui.components.ModeDropdownPill
import com.tesla.aaprojection.ui.components.PermissionsStripCard
import com.tesla.aaprojection.ui.components.QuickActionTile
import com.tesla.aaprojection.ui.components.TeslaBottomBar
import com.tesla.aaprojection.ui.components.TeslaCockpitBackground
import com.tesla.aaprojection.ui.components.TeslaCompactChip
import com.tesla.aaprojection.ui.components.TeslaGroupedCard
import com.tesla.aaprojection.ui.components.TeslaSectionHeader
import com.tesla.aaprojection.ui.components.TeslaSegmentedSelector
import com.tesla.aaprojection.ui.components.TeslaSettingSwitchRow
import com.tesla.aaprojection.ui.theme.TeslaProjectionTheme
import com.tesla.aaprojection.ui.theme.TeslaSemanticColors
import com.tesla.aaprojection.vpn.TeslaDnsVpnService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DashboardTab(val label: String) {
    HOME("Inicio"),
    SETTINGS("Ajustes"),
    GUIDE("Guía")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            TeslaProjectionTheme {
                ProjectionDashboardScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectionDashboardScreen(
    viewModel: ProjectionViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableStateOf(DashboardTab.HOME) }

    val cleanDomain = state.customDomain.trim().ifBlank { ProjectionState.DEFAULT_DOMAIN }
    val localHttpsUrl = "https://$cleanDomain:${state.httpsPort}"
    val directVirtualIp = state.virtualTunnelIp.trim().ifBlank { ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP }
    val directVpnUrl = "http://$directVirtualIp:${state.serverPort}"
    val relayViewerUrl = RelayWireCodec.buildViewerUrl(
        state.relayServerUrl,
        state.relayViewerPin
    ).ifBlank { ProjectionState.DEFAULT_RELAY_URL }
    val primaryUrl = when (state.connectionMode) {
        ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> localHttpsUrl
        ConnectionMode.LEGACY_VPN_TUNNEL -> directVpnUrl
        ConnectionMode.HYBRID_LOCAL_FIRST,
        ConnectionMode.REVERSE_RELAY -> relayViewerUrl
    }

    var permissionRefreshKey by remember { mutableStateOf(0) }
    val permissionItems = remember(
        permissionRefreshKey,
        state.connectionMode,
        state.virtualTunnelIp,
        state.isVpnActive,
        state.autoStartOnBluetooth,
        state.autoStopOnBluetoothDisconnect,
        state.autoManageAaHeadUnit,
        state.autoManageHotspot,
        state.microphoneEnabled,
        state.isAccessibilityServiceEnabled
    ) {
        PermissionStatusChecker.inspectPermissions(context, state)
    }
    val hasVpnConflict = permissionItems.any { it.id == "vpn_conflict" && !it.isGranted }
    val isVpnPermMissing = permissionItems.any { it.id == "vpn_local" && !it.isGranted }

    val carrierEndpoint = NetworkAddressResolver.findBestCarrierPublicEndpoint(state.endpoints)
    val relayHost = RelayWireCodec.normalizeRelayPhoneUri(state.relayServerUrl)?.host ?: cleanDomain
    val localReadiness = computeLocalMethodReadiness(state, cleanDomain, carrierEndpoint?.ipAddress)

    val (primarySubtitle, primarySubtitleColor) = when (state.connectionMode) {
        ConnectionMode.HYBRID_LOCAL_FIRST -> when {
            state.localVideoClients > 0 ->
                "Local Wi-Fi · 0 MB datos" to TeslaSemanticColors.signalGreen
            state.relayVideoClients > 0 ->
                "Relay activo · Usa datos" to TeslaSemanticColors.warning
            localReadiness.isReady && state.isRelayConnected ->
                "Local 0 MB listo · Respaldo Relay" to TeslaSemanticColors.signalGreen
            state.isRelayConnected ->
                "Hub listo · Abre en el Tesla" to TeslaSemanticColors.accentCobaltLight
            state.relayHealth == SyncHealth.SYNCING ->
                "Conectando con $relayHost..." to TeslaSemanticColors.accentCobaltLight
            state.relayHealth == SyncHealth.WARNING ->
                state.relayStatus to TeslaSemanticColors.warning
            state.relayHealth == SyncHealth.ERROR ->
                state.relayStatus to TeslaSemanticColors.crimson
            !state.isHubConfigured ->
                "Configura URL y Token arriba" to TeslaSemanticColors.warning
            else ->
                "Listo · Toca para copiar" to TeslaSemanticColors.textMuted
        }

        ConnectionMode.REVERSE_RELAY -> when (state.relayHealth) {
            SyncHealth.CONNECTED -> "Relay listo · Abre en el Tesla" to TeslaSemanticColors.signalGreen
            SyncHealth.SYNCING -> "Conectando con $relayHost..." to TeslaSemanticColors.accentCobaltLight
            SyncHealth.WARNING -> state.relayStatus to TeslaSemanticColors.warning
            SyncHealth.ERROR -> state.relayStatus to TeslaSemanticColors.crimson
            SyncHealth.IDLE -> if (!state.isHubConfigured) {
                "Configura URL y Token arriba" to TeslaSemanticColors.warning
            } else {
                "Solo Relay · Toca para copiar" to TeslaSemanticColors.textMuted
            }
        }

        ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> when {
            localReadiness.isReady ->
                "Local 0 MB · ${state.ddnsSyncedIp ?: carrierEndpoint?.ipAddress}" to TeslaSemanticColors.signalGreen
            state.ddnsHealth == SyncHealth.SYNCING ->
                "Sincronizando IP local..." to TeslaSemanticColors.accentCobaltLight
            else ->
                (localReadiness.blockerSummary ?: "Activa 4G/5G para Local 0 MB") to TeslaSemanticColors.warning
        }

        ConnectionMode.LEGACY_VPN_TUNNEL -> when {
            hasVpnConflict ->
                "Otra VPN activa · Desconéctala" to TeslaSemanticColors.crimson
            isVpnPermMissing ->
                "VPN local pendiente" to TeslaSemanticColors.warning
            state.isRunning && !state.isHotspotActive ->
                "Enciende el Hotspot para conectar el Tesla" to TeslaSemanticColors.warning
            state.isRunning && state.isVpnActive ->
                "VPN local activa · 0 MB datos" to TeslaSemanticColors.signalGreen
            else ->
                "Sin servidor · 0 MB datos" to TeslaSemanticColors.textMuted
        }
    }

    val isConnectedToCar = state.isRunning && state.connectedVideoClients > 0

    var hasBtConnectPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var pendingStartAfterVpn by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permissionRefreshKey++
        if (pendingStartAfterVpn) {
            pendingStartAfterVpn = false
            viewModel.startProjection()
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        permissionRefreshKey++
        val shouldStart = pendingStartAfterVpn
        pendingStartAfterVpn = false
        if (res.resultCode == Activity.RESULT_OK) {
            uiScope.launch { snackbarHostState.showSnackbar("Permiso VPN local concedido") }
            if (shouldStart) {
                viewModel.startProjection()
            }
        } else {
            uiScope.launch {
                snackbarHostState.showSnackbar("Permiso VPN cancelado")
            }
        }
    }

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBtConnectPermission = granted
        permissionRefreshKey++
        viewModel.refreshPairedBluetoothDevices()
        if (!granted) {
            uiScope.launch {
                snackbarHostState.showSnackbar("Permiso Bluetooth denegado")
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionRefreshKey++
        if (granted) {
            viewModel.setMicrophoneEnabled(true)
        } else {
            viewModel.setMicrophoneEnabled(false)
            uiScope.launch {
                snackbarHostState.showSnackbar("Permiso de micrófono denegado")
            }
        }
    }

    val onStartClicked: () -> Unit = {
        val prepIntent = if (state.isDirectVpnMode) {
            runCatching { VpnService.prepare(context) }.getOrNull()
        } else null
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        when {
            state.isDirectVpnMode && hasVpnConflict -> {
                uiScope.launch {
                    snackbarHostState.showSnackbar("Desconecta tu otra VPN o cambia a Hub Docker")
                }
            }
            prepIntent != null -> {
                pendingStartAfterVpn = true
                vpnPermissionLauncher.launch(prepIntent)
            }
            needsNotif -> {
                pendingStartAfterVpn = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> {
                viewModel.startProjection()
            }
        }
    }

    val onToggleMicrophone: (Boolean) -> Unit = { enabled ->
        if (enabled) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                viewModel.setMicrophoneEnabled(true)
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            viewModel.setMicrophoneEnabled(false)
        }
    }

    val onCopyUrl: (String) -> Unit = { url ->
        clipboard.setText(AnnotatedString(url))
        uiScope.launch { snackbarHostState.showSnackbar("Copiado: $url") }
    }

    val onOpenPreview: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            uiScope.launch { snackbarHostState.showSnackbar("No se pudo abrir el navegador") }
        }
    }

    val onOpenHotspotSettings: () -> Unit = {
        val opened = runCatching {
            context.startActivity(Intent("android.settings.TETHER_SETTINGS"))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                true
            }.getOrDefault(false)
        }
        if (!opened) {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Ajustes de Hotspot Wi-Fi")
            }
        }
    }

    val onOpenBatterySettings: () -> Unit = {
        val opened = runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
                true
            }.getOrDefault(false)
        }
        if (!opened) {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Optimización de batería")
            }
        }
    }

    val onOpenAndroidAutoSettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent("com.google.android.projection.gearhead.SETTINGS"))
        }.onFailure {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Ajustes de Android Auto")
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAccessibilityStatus()
                viewModel.refreshHotspotStatus()
                hasBtConnectPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
                permissionRefreshKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != DashboardTab.HOME) return@LaunchedEffect
        while (true) {
            viewModel.refreshHotspotStatus()
            delay(4_000L)
        }
    }

    val onOpenVpnSettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        }.onFailure {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Ajustes de VPN")
            }
        }
    }

    val onOpenAccessibilitySettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Ajustes de Accesibilidad")
            }
        }
    }

    val onPermissionAction: (PermissionAction) -> Unit = { action ->
        when (action) {
            PermissionAction.REQUEST_VPN -> {
                val prepIntent = runCatching { VpnService.prepare(context) }.getOrNull()
                if (prepIntent != null) {
                    pendingStartAfterVpn = false
                    vpnPermissionLauncher.launch(prepIntent)
                } else {
                    permissionRefreshKey++
                    uiScope.launch { snackbarHostState.showSnackbar("Permiso VPN ya concedido") }
                }
            }
            PermissionAction.OPEN_VPN_SETTINGS -> onOpenVpnSettings()
            PermissionAction.REQUEST_NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pendingStartAfterVpn = false
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionAction.OPEN_BATTERY_SETTINGS -> onOpenBatterySettings()
            PermissionAction.REQUEST_BLUETOOTH -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }
            PermissionAction.OPEN_ACCESSIBILITY_SETTINGS -> onOpenAccessibilitySettings()
            PermissionAction.REQUEST_MICROPHONE -> {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val onSelectDirectMode: () -> Unit = {
        viewModel.selectConnectionMode(ConnectionMode.LEGACY_VPN_TUNNEL)
        if (state.targetFps >= 60) {
            viewModel.selectTargetFps(30)
            uiScope.launch {
                snackbarHostState.showSnackbar("Modo Directo · 30 FPS (óptimo WASM)")
            }
        }
        permissionRefreshKey++
        if (state.isRunning) {
            val prepIntent = runCatching { VpnService.prepare(context) }.getOrNull()
            if (prepIntent != null) {
                pendingStartAfterVpn = false
                vpnPermissionLauncher.launch(prepIntent)
            }
        }
    }

    val onSelectHubMode: () -> Unit = {
        viewModel.selectConnectionMode(ConnectionMode.HYBRID_LOCAL_FIRST)
        if (state.targetFps <= 30) {
            viewModel.selectTargetFps(60)
        }
        permissionRefreshKey++
    }

    val onOpenAppInfoSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
            )
        }.onFailure {
            uiScope.launch {
                snackbarHostState.showSnackbar("No se pudo abrir Información de la aplicación")
            }
        }
    }

    val bottomNavItems = remember {
        DashboardTab.entries.map { tab ->
            val icon = when (tab) {
                DashboardTab.HOME -> Icons.Default.Home
                DashboardTab.SETTINGS -> Icons.Default.Tune
                DashboardTab.GUIDE -> Icons.AutoMirrored.Filled.MenuBook
            }
            tab.label to icon
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        TeslaCockpitBackground(
            isRunning = state.isRunning,
            isConnectedToCar = isConnectedToCar
        )
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = TeslaSemanticColors.navBar.copy(alpha = 0.88f)
                    ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_background),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize()
                            )
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "Tesla AA Icon",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Text(
                            text = "Tesla AA",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp
                            ),
                            color = TeslaSemanticColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    ModeDropdownPill(
                        isDirectVpnMode = state.isDirectVpnMode,
                        onSelectDirectMode = onSelectDirectMode,
                        onSelectHubMode = onSelectHubMode
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    LiveLedDot(
                        isRunning = state.isRunning,
                        isConnectedToCar = isConnectedToCar,
                        modifier = Modifier.padding(end = 14.dp)
                    )
                }
            )
        },
        bottomBar = {
            TeslaBottomBar(
                selectedIndex = DashboardTab.entries.indexOf(selectedTab),
                items = bottomNavItems,
                onSelect = { index -> selectedTab = DashboardTab.entries[index] }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Crossfade(
                targetState = selectedTab,
                animationSpec = tween(durationMillis = 180),
                label = "TabCrossfade"
            ) { tab ->
                when (tab) {
                    DashboardTab.HOME -> HomeTabContent(
                        state = state,
                        primaryUrl = primaryUrl,
                        localReadiness = localReadiness,
                        primarySubtitle = primarySubtitle,
                        primarySubtitleColor = primarySubtitleColor,
                        permissionItems = permissionItems,
                        onPermissionAction = onPermissionAction,
                        onStart = onStartClicked,
                        onStop = viewModel::stopProjection,
                        onCopyUrl = onCopyUrl,
                        onOpenPreview = onOpenPreview,
                        onOpenHotspotSettings = onOpenHotspotSettings,
                        onOpenAndroidAutoSettings = onOpenAndroidAutoSettings,
                        onOpenPairWindow = {
                            viewModel.openPairWindow()
                            selectedTab = DashboardTab.HOME
                        },
                        onClosePairWindow = { viewModel.closePairWindow() },
                        onEnableLocalMethod = { viewModel.setLocalMethodEnabled(true) },
                        onEnableRelayMethod = { viewModel.setRelayMethodEnabled(true) },
                        onEnableAutoSwitchToLocal = { viewModel.setAutoSwitchToLocal(true) },
                        onRelayUrlChanged = viewModel::updateRelayServerUrl,
                        onRelayTokenChanged = viewModel::updateRelayAuthToken,
                        onTestHubConnection = viewModel::testHubConnection,
                        onApplyRelayConfig = {
                            viewModel.applyRelayConfig()
                            uiScope.launch {
                                snackbarHostState.showSnackbar("Configuración del Hub guardada")
                            }
                        }
                    )

                    DashboardTab.SETTINGS -> SettingsTabContent(
                        state = state,
                        carrierIp = carrierEndpoint?.ipAddress,
                        directVpnUrl = directVpnUrl,
                        permissionItems = permissionItems,
                        hasBtConnectPermission = hasBtConnectPermission,
                        onPermissionAction = onPermissionAction,
                        onCopyUrl = onCopyUrl,
                        onTestHubConnection = viewModel::testHubConnection,
                        onToggleLocalMethod = viewModel::setLocalMethodEnabled,
                        onToggleRelayMethod = viewModel::setRelayMethodEnabled,
                        onToggleAutoSwitchToLocal = viewModel::setAutoSwitchToLocal,
                        onSelectResolution = viewModel::selectVideoResolution,
                        onSelectFps = viewModel::selectTargetFps,
                        onSelectDpi = viewModel::selectDisplayDpi,
                        onSelectNightMode = viewModel::selectNightModeSetting,
                        onToggleMicrophone = onToggleMicrophone,
                        onSelectAudioMode = viewModel::selectAudioRoutingMode,
                        onToggleAutoStart = viewModel::setAutoStartOnBluetooth,
                        onToggleAutoStop = viewModel::setAutoStopOnBluetoothDisconnect,
                        onSelectBluetoothFilter = viewModel::setTargetBluetoothFilter,
                        onRequestBluetoothPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                        },
                        onToggleAutoManageAaHeadUnit = viewModel::setAutoManageAaHeadUnit,
                        onToggleAutoManageHotspot = viewModel::setAutoManageHotspot,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onOpenAppInfoSettings = onOpenAppInfoSettings,
                        onTestStartAaHeadUnit = viewModel::triggerStartAaHeadUnitNow,
                        onTestStopAaHeadUnit = viewModel::triggerStopAaHeadUnitNow,
                        onTestEnableHotspot = viewModel::triggerEnableHotspotNow,
                        onTestDisableHotspot = viewModel::triggerDisableHotspotNow,
                        onRevokeDevice = { deviceId ->
                            viewModel.revokePairedDevice(deviceId)
                            uiScope.launch {
                                snackbarHostState.showSnackbar("Dispositivo revocado")
                            }
                        },
                        onRevokeAllDevices = {
                            viewModel.revokeAllPairedDevices()
                            uiScope.launch {
                                snackbarHostState.showSnackbar("Todos los dispositivos han sido revocados")
                            }
                        },
                        onOpenPairWindow = {
                            viewModel.openPairWindow()
                            selectedTab = DashboardTab.HOME
                        },
                        onClosePairWindow = { viewModel.closePairWindow() },
                        onOpenBatterySettings = onOpenBatterySettings,
                        onSyncHubNow = viewModel::syncCloudflareDdnsNow,
                        onSelectVideoMode = viewModel::selectVideoSource,
                        onToggleLocalOnly = viewModel::setLocalClientsOnly,
                        onRelayUrlChanged = viewModel::updateRelayServerUrl,
                        onRelayTokenChanged = viewModel::updateRelayAuthToken,
                        onRestoreDefaultRelayToken = {
                            if (viewModel.restoreDefaultRelayToken()) {
                                uiScope.launch {
                                    snackbarHostState.showSnackbar("Token integrado restaurado")
                                }
                            }
                        },
                        onApplyRelayConfig = {
                            viewModel.applyRelayConfig()
                            uiScope.launch {
                                snackbarHostState.showSnackbar(
                                    if (state.isRunning) "Configuración aplicada" else "Configuración guardada"
                                )
                            }
                        }
                    )

                    DashboardTab.GUIDE -> GuideTabContent(
                        isDirectVpnMode = state.isDirectVpnMode,
                        primaryUrl = primaryUrl,
                        onCopyUrl = onCopyUrl,
                        onOpenHotspotSettings = onOpenHotspotSettings,
                        onOpenAndroidAutoSettings = onOpenAndroidAutoSettings
                    )
                }
            }
        }
    }
    }
}

private data class LocalMethodReadiness(
    val isReady: Boolean,
    val certCoversLocal: Boolean,
    val ddnsReady: Boolean,
    val blockerSummary: String?
)

private fun computeLocalMethodReadiness(
    state: ProjectionState,
    cleanDomain: String,
    carrierIp: String?
): LocalMethodReadiness {
    val hasManagedHub = state.relayServerUrl.isNotBlank() &&
        state.relayAuthToken.isNotBlank() &&
        state.relayRoomId.isNotBlank() &&
        state.relayRoomSecret.isNotBlank()
    val hasCredentials = state.cloudflareApiToken.isNotBlank() || hasManagedHub
    val cert = state.certificateInfo
    val certCoversLocal = cert != null && cert.isTrustedPublicCert && cert.coversHost(cleanDomain)
    val ddnsReady = state.ddnsHealth == SyncHealth.CONNECTED && !state.ddnsSyncedIp.isNullOrBlank()
    val blocker = when {
        !hasCredentials -> "Falta configurar el Hub en Ajustes"
        carrierIp == null -> "Activa 4G/5G para Local 0 MB"
        !ddnsReady -> "Sincronizando IP local..."
        !certCoversLocal -> "Esperando certificado TLS..."
        else -> null
    }
    return LocalMethodReadiness(
        isReady = blocker == null,
        certCoversLocal = certCoversLocal,
        ddnsReady = ddnsReady,
        blockerSummary = blocker
    )
}

@Composable
private fun HomeTabContent(
    state: ProjectionState,
    primaryUrl: String,
    localReadiness: LocalMethodReadiness,
    primarySubtitle: String,
    primarySubtitleColor: Color,
    permissionItems: List<PermissionCheckItem>,
    onPermissionAction: (PermissionAction) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCopyUrl: (String) -> Unit,
    onOpenPreview: (String) -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onOpenAndroidAutoSettings: () -> Unit,
    onOpenPairWindow: () -> Unit,
    onClosePairWindow: () -> Unit,
    onEnableLocalMethod: () -> Unit,
    onEnableRelayMethod: () -> Unit,
    onEnableAutoSwitchToLocal: () -> Unit,
    onRelayUrlChanged: (String) -> Unit,
    onRelayTokenChanged: (String) -> Unit,
    onTestHubConnection: suspend (String) -> Result<String>,
    onApplyRelayConfig: () -> Unit
) {
    val scrollState = rememberScrollState()
    val relayEnabledMode = state.connectionMode == ConnectionMode.REVERSE_RELAY ||
        state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST
    val isConnectedToCar = state.isRunning && state.connectedVideoClients > 0

    val dialStatusLabel = when {
        state.isStarting -> "Iniciando..."
        !state.isRunning -> "Listo"
        state.activeCarTransport == ActiveCarTransport.LOCAL_WIFI_ZERO_DATA -> "Local 0 MB"
        state.activeCarTransport == ActiveCarTransport.RELAY_MOBILE_DATA -> "Relay (Datos)"
        state.activeCarTransport == ActiveCarTransport.BOTH -> "Conectado"
        else -> "Esperando Tesla"
    }

    val (quickActionLabel, quickActionCallback) = when {
        state.isDirectVpnMode -> null to null
        !state.isRelayMethodEnabled && !localReadiness.isReady ->
            "Activar Relay" to onEnableRelayMethod
        !state.isLocalMethodEnabled && localReadiness.isReady ->
            "Activar 0 MB" to onEnableLocalMethod
        state.activeCarTransport == ActiveCarTransport.RELAY_MOBILE_DATA &&
            state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST &&
            localReadiness.isReady &&
            !state.autoSwitchToLocal ->
            "Cambio auto a Local" to onEnableAutoSwitchToLocal
        else -> null to null
    }

    LaunchedEffect(state.relayPairCode) {
        if (relayEnabledMode && !state.relayPairCode.isNullOrBlank()) {
            scrollState.animateScrollTo(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PermissionsStripCard(
            items = permissionItems,
            showOnlyMissing = true,
            onAction = onPermissionAction,
            initiallyExpanded = false
        )

        if (!state.isDirectVpnMode && !state.isHubConfigured) {
            HubQuickSetupCard(
                state = state,
                initiallyExpanded = true,
                onRelayUrlChanged = onRelayUrlChanged,
                onRelayTokenChanged = onRelayTokenChanged,
                onTestHubConnection = onTestHubConnection,
                onApplyRelayConfig = onApplyRelayConfig
            )
        }

        if (relayEnabledMode && !state.relayPairCode.isNullOrBlank()) {
            ActivePairWindowCard(
                code = state.relayPairCode,
                expiresAtMs = state.relayPairCodeExpiresAtMs,
                primaryUrl = primaryUrl,
                onCancel = onClosePairWindow,
                onNewCode = onOpenPairWindow
            )
        }

        state.lastError?.let { errorMsg ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = TeslaSemanticColors.dangerContainer,
                border = BorderStroke(1.dp, TeslaSemanticColors.crimson.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = TeslaSemanticColors.crimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaSemanticColors.onDangerContainer
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        IgnitionDialButton(
            isRunning = state.isRunning,
            isStarting = state.isStarting,
            isConnectedToCar = isConnectedToCar,
            statusLabel = dialStatusLabel,
            onStart = onStart,
            onStop = onStop
        )

        if (state.isRunning && (state.connectedVideoClients > 0 || state.isMicRecording)) {
            val parts = buildList {
                if (state.connectedVideoClients > 0) {
                    add("${state.currentFps.toInt()} fps")
                    add("${state.currentBitrateKbps} kbps")
                }
                if (state.isMicRecording) {
                    add("Mic")
                }
            }
            Text(
                text = parts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                ),
                color = TeslaSemanticColors.textSecondary
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        val showPreview = state.isRunning && primaryUrl.isNotBlank() &&
            (state.isDirectVpnMode || state.isHubConfigured)
        CockpitUrlDock(
            url = if (!state.isDirectVpnMode && !state.isHubConfigured) "" else primaryUrl,
            statusText = primarySubtitle,
            statusColor = primarySubtitleColor,
            canPairCar = relayEnabledMode && state.isRelayConnected && state.relayPairCode.isNullOrBlank(),
            onCopyUrl = onCopyUrl,
            onOpenPairWindow = onOpenPairWindow,
            quickActionLabel = quickActionLabel,
            onQuickAction = quickActionCallback,
            previewLabel = if (showPreview) "Vista previa" else null,
            onOpenPreview = if (showPreview) ({ onOpenPreview(primaryUrl) }) else null
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val hotspotAuto = state.isAccessibilityServiceEnabled && state.autoManageHotspot
            val aaAuto = state.isAccessibilityServiceEnabled && state.autoManageAaHeadUnit
            val hotspotLabel = when {
                state.isHotspotActive -> "Activo"
                hotspotAuto -> "Auto · Off"
                else -> "Apagado"
            }
            val hotspotAccent = if (state.isHotspotActive) {
                TeslaSemanticColors.signalGreen
            } else {
                TeslaSemanticColors.warning
            }
            QuickActionTile(
                icon = Icons.Default.WifiTethering,
                title = "Hotspot",
                value = hotspotLabel,
                isActive = true,
                accentColor = hotspotAccent,
                onClick = onOpenHotspotSettings,
                modifier = Modifier.weight(1f)
            )
            QuickActionTile(
                icon = Icons.Default.Settings,
                title = "Android Auto",
                value = when {
                    state.connectedVideoClients > 0 -> "Conectado"
                    aaAuto -> "Auto"
                    else -> "Manual"
                },
                isActive = state.connectedVideoClients > 0 || aaAuto,
                onClick = onOpenAndroidAutoSettings,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun GuideTabContent(
    isDirectVpnMode: Boolean,
    primaryUrl: String,
    onCopyUrl: (String) -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onOpenAndroidAutoSettings: () -> Unit
) {
    val steps = if (isDirectVpnMode) {
        listOf(
            GuideStepSpec(
                number = 1,
                title = "Servidor Android Auto",
                description = "Activa Ajustes de desarrollador (10 toques en Versión) o usa Accesibilidad.",
                actionLabel = "Abrir Android Auto",
                onAction = onOpenAndroidAutoSettings
            ),
            GuideStepSpec(
                number = 2,
                title = "Hotspot Wi-Fi",
                description = "Conecta el Tesla al Wi-Fi del móvil con «Permanecer conectado en marcha».",
                actionLabel = "Abrir Hotspot",
                onAction = onOpenHotspotSettings
            ),
            GuideStepSpec(
                number = 3,
                title = "Abrir en el Tesla",
                description = "Pulsa Iniciar y guarda $primaryUrl en los favoritos del coche (0 MB).",
                actionLabel = "Copiar URL",
                onAction = { onCopyUrl(primaryUrl) }
            )
        )
    } else {
        listOf(
            GuideStepSpec(
                number = 1,
                title = "Hub Docker y Android Auto",
                description = "Configura URL y Token en Ajustes y habilita el modo desarrollador en AA.",
                actionLabel = "Abrir Android Auto",
                onAction = onOpenAndroidAutoSettings
            ),
            GuideStepSpec(
                number = 2,
                title = "Hotspot Wi-Fi (0 MB)",
                description = "Enlaza el Tesla a tu Hotspot con «Permanecer conectado en marcha» y Bluetooth.",
                actionLabel = "Abrir Hotspot",
                onAction = onOpenHotspotSettings
            ),
            GuideStepSpec(
                number = 3,
                title = "Vincular navegador",
                description = "Abre $primaryUrl en el Tesla, pulsa «Vincular coche» e introduce el código.",
                actionLabel = "Copiar URL",
                onAction = { onCopyUrl(primaryUrl) }
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TeslaSectionHeader(
            title = if (isDirectVpnMode) "Guía · Modo Directo" else "Guía · Hub Docker"
        )

        TeslaGroupedCard {
            steps.forEachIndexed { index, step ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = TeslaSemanticColors.borderSubtle
                    )
                }
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(TeslaSemanticColors.accentCobaltContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${step.number}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = TeslaSemanticColors.accentCobaltLight
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = TeslaSemanticColors.textPrimary
                            )
                            Text(
                                text = step.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = TeslaSemanticColors.textSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = step.onAction,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Text(
                                text = step.actionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = TeslaSemanticColors.textPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

private data class GuideStepSpec(
    val number: Int,
    val title: String,
    val description: String,
    val actionLabel: String,
    val onAction: () -> Unit
)

@Composable
private fun SettingsTabContent(
    state: ProjectionState,
    carrierIp: String?,
    directVpnUrl: String,
    permissionItems: List<PermissionCheckItem>,
    hasBtConnectPermission: Boolean,
    onPermissionAction: (PermissionAction) -> Unit,
    onCopyUrl: (String) -> Unit,
    onTestHubConnection: suspend (String) -> Result<String>,
    onToggleLocalMethod: (Boolean) -> Unit,
    onToggleRelayMethod: (Boolean) -> Unit,
    onToggleAutoSwitchToLocal: (Boolean) -> Unit,
    onSelectResolution: (VideoResolutionPreset) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectDpi: (Int) -> Unit,
    onSelectNightMode: (NightModeSetting) -> Unit,
    onToggleMicrophone: (Boolean) -> Unit,
    onSelectAudioMode: (AudioRoutingMode) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onToggleAutoStop: (Boolean) -> Unit,
    onSelectBluetoothFilter: (String) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onToggleAutoManageAaHeadUnit: (Boolean) -> Unit,
    onToggleAutoManageHotspot: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onTestStartAaHeadUnit: () -> Unit,
    onTestStopAaHeadUnit: () -> Unit,
    onTestEnableHotspot: () -> Unit,
    onTestDisableHotspot: () -> Unit,
    onRevokeDevice: (String) -> Unit,
    onRevokeAllDevices: () -> Unit,
    onOpenPairWindow: () -> Unit,
    onClosePairWindow: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSyncHubNow: () -> Unit,
    onSelectVideoMode: (VideoSourceMode) -> Unit,
    onToggleLocalOnly: (Boolean) -> Unit,
    onRelayUrlChanged: (String) -> Unit,
    onRelayTokenChanged: (String) -> Unit,
    onRestoreDefaultRelayToken: () -> Unit,
    onApplyRelayConfig: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TeslaSectionHeader("Permisos")
        PermissionsStripCard(
            items = permissionItems,
            showOnlyMissing = false,
            onAction = onPermissionAction
        )

        TeslaSectionHeader("Conexión")
        if (state.isDirectVpnMode) {
            DirectVpnModeCard(
                state = state,
                directVpnUrl = directVpnUrl,
                onToggleLocalOnly = onToggleLocalOnly,
                onCopyUrl = onCopyUrl
            )
        } else {
            HubQuickSetupCard(
                state = state,
                initiallyExpanded = !state.isHubConfigured,
                onRelayUrlChanged = onRelayUrlChanged,
                onRelayTokenChanged = onRelayTokenChanged,
                onTestHubConnection = onTestHubConnection,
                onApplyRelayConfig = onApplyRelayConfig
            )
            Spacer(modifier = Modifier.height(2.dp))
            ConnectionPreferencesCard(
                state = state,
                onToggleLocalMethod = onToggleLocalMethod,
                onToggleRelayMethod = onToggleRelayMethod,
                onToggleAutoSwitchToLocal = onToggleAutoSwitchToLocal
            )
        }

        TeslaSectionHeader("Pantalla y audio")
        DisplayAndAudioCard(
            state = state,
            onSelectResolution = onSelectResolution,
            onSelectFps = onSelectFps,
            onSelectDpi = onSelectDpi,
            onSelectNightMode = onSelectNightMode,
            onSelectAudioMode = onSelectAudioMode,
            onToggleMicrophone = onToggleMicrophone
        )

        TeslaSectionHeader("Automatización")
        AutomationCard(
            state = state,
            hasBtConnectPermission = hasBtConnectPermission,
            onToggleAutoStart = onToggleAutoStart,
            onToggleAutoStop = onToggleAutoStop,
            onSelectBluetoothFilter = onSelectBluetoothFilter,
            onRequestBluetoothPermission = onRequestBluetoothPermission,
            onToggleAutoManageAa = onToggleAutoManageAaHeadUnit,
            onToggleAutoManageHotspot = onToggleAutoManageHotspot,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onOpenAppInfoSettings = onOpenAppInfoSettings,
            onTestStartAa = onTestStartAaHeadUnit,
            onTestStopAa = onTestStopAaHeadUnit,
            onTestEnableHotspot = onTestEnableHotspot,
            onTestDisableHotspot = onTestDisableHotspot
        )

        if (!state.isDirectVpnMode) {
            TeslaSectionHeader("Coches autorizados")
            AuthorizedDevicesCard(
                state = state,
                onRevokeDevice = onRevokeDevice,
                onRevokeAllDevices = onRevokeAllDevices,
                onOpenPairWindow = onOpenPairWindow,
                onClosePairWindow = onClosePairWindow
            )
        }

        TeslaSectionHeader("Sistema y avanzado")
        TeslaGroupedCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable(onClick = onOpenBatterySettings)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = TeslaSemanticColors.accentCobaltLight,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Batería sin restricciones",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TeslaSemanticColors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TeslaSemanticColors.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AdvancedDiagnosticsCard(
            state = state,
            carrierIp = carrierIp,
            onSyncHubNow = onSyncHubNow,
            onSelectVideoMode = onSelectVideoMode,
            onToggleLocalOnly = onToggleLocalOnly,
            onRelayUrlChanged = onRelayUrlChanged,
            onRelayTokenChanged = onRelayTokenChanged,
            onRestoreDefaultRelayToken = onRestoreDefaultRelayToken,
            onApplyRelayConfig = onApplyRelayConfig
        )

        Spacer(modifier = Modifier.height(96.dp))
    }
}

@Composable
private fun DirectVpnModeCard(
    state: ProjectionState,
    directVpnUrl: String,
    onToggleLocalOnly: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit
) {
    TeslaGroupedCard {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TeslaSemanticColors.surfaceTrack)
                    .clickable { onCopyUrl(directVpnUrl) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = directVpnUrl,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = TeslaSemanticColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.isVpnActive) "VPN local activa" else "En espera",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isVpnActive) {
                            TeslaSemanticColors.signalGreen
                        } else {
                            TeslaSemanticColors.textMuted
                        }
                    )
                }
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copiar URL",
                    tint = TeslaSemanticColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            TeslaSettingSwitchRow(
                title = "Solo Wi-Fi local",
                checked = state.localClientsOnly,
                onCheckedChange = onToggleLocalOnly
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HubQuickSetupCard(
    state: ProjectionState,
    initiallyExpanded: Boolean,
    onRelayUrlChanged: (String) -> Unit,
    onRelayTokenChanged: (String) -> Unit,
    onTestHubConnection: suspend (String) -> Result<String>,
    onApplyRelayConfig: () -> Unit
) {
    var expanded by rememberSaveable(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val configuredHost = remember(state.relayServerUrl) {
        RelayWireCodec.normalizeRelayPhoneUri(state.relayServerUrl)?.host
            ?: state.relayServerUrl.trim()
    }

    TeslaGroupedCard(
        borderColor = if (!state.isHubConfigured) {
            TeslaSemanticColors.warning.copy(alpha = 0.55f)
        } else {
            TeslaSemanticColors.hairlineBorder
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Hub,
                    contentDescription = null,
                    tint = if (state.isHubConfigured) {
                        TeslaSemanticColors.accentCobaltLight
                    } else {
                        TeslaSemanticColors.warning
                    },
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.isHubConfigured) "Hub Docker" else "Configurar Hub Docker",
                        style = MaterialTheme.typography.titleSmall,
                        color = TeslaSemanticColors.textPrimary
                    )
                    Text(
                        text = if (state.isHubConfigured) {
                            configuredHost.ifBlank { state.relayServerUrl }
                        } else {
                            "URL HTTPS y RELAY_TOKEN"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaSemanticColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Contraer" else "Expandir",
                    tint = TeslaSemanticColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.relayServerUrl,
                        onValueChange = {
                            testMessage = null
                            onRelayUrlChanged(it)
                        },
                        label = { Text("URL HTTPS del Hub") },
                        placeholder = { Text("https://tesla.tudominio.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.relayAuthToken,
                        onValueChange = {
                            testMessage = null
                            onRelayTokenChanged(it)
                        },
                        label = { Text("RELAY_TOKEN") },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showToken) "Ocultar token" else "Mostrar token"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    testMessage?.let { msg ->
                        val ok = testOk == true
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = if (ok) {
                                TeslaSemanticColors.signalGreenContainer
                            } else {
                                TeslaSemanticColors.dangerContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (ok) TeslaSemanticColors.signalGreen else TeslaSemanticColors.crimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ok) {
                                        TeslaSemanticColors.onSignalGreen
                                    } else {
                                        TeslaSemanticColors.onDangerContainer
                                    }
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isTesting = true
                                    val result = onTestHubConnection(state.relayServerUrl)
                                    isTesting = false
                                    result.onSuccess { successMsg ->
                                        testOk = true
                                        testMessage = successMsg
                                    }.onFailure { err ->
                                        testOk = false
                                        testMessage = err.message ?: "Error al conectar"
                                    }
                                }
                            },
                            enabled = !isTesting && state.relayServerUrl.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (isTesting) "Probando..." else "Probar")
                        }

                        Button(
                            onClick = {
                                onApplyRelayConfig()
                                if (state.relayServerUrl.isNotBlank() && state.relayAuthToken.isNotBlank()) {
                                    expanded = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TeslaSemanticColors.accentCobalt,
                                contentColor = TeslaSemanticColors.textPrimary
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                        ) {
                            Text("Guardar")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionPreferencesCard(
    state: ProjectionState,
    onToggleLocalMethod: (Boolean) -> Unit,
    onToggleRelayMethod: (Boolean) -> Unit,
    onToggleAutoSwitchToLocal: (Boolean) -> Unit
) {
    TeslaGroupedCard {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            TeslaSettingSwitchRow(
                title = "Local Wi-Fi (0 MB)",
                checked = state.isLocalMethodEnabled,
                onCheckedChange = onToggleLocalMethod
            )
            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)
            TeslaSettingSwitchRow(
                title = "Respaldo Relay",
                subtitle = "Usa datos móviles si no hay Hotspot",
                checked = state.isRelayMethodEnabled,
                onCheckedChange = onToggleRelayMethod
            )
            if (state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST) {
                HorizontalDivider(color = TeslaSemanticColors.borderSubtle)
                TeslaSettingSwitchRow(
                    title = "Cambio auto a Local",
                    checked = state.autoSwitchToLocal,
                    onCheckedChange = onToggleAutoSwitchToLocal
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplayAndAudioCard(
    state: ProjectionState,
    onSelectResolution: (VideoResolutionPreset) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectDpi: (Int) -> Unit,
    onSelectNightMode: (NightModeSetting) -> Unit,
    onSelectAudioMode: (AudioRoutingMode) -> Unit,
    onToggleMicrophone: (Boolean) -> Unit
) {
    val fpsOptions = remember { listOf(60 to "60 FPS", 30 to "30 FPS") }
    val nightOptions = remember {
        listOf(
            NightModeSetting.AUTO_TESLA to "Auto",
            NightModeSetting.DAY to "Día",
            NightModeSetting.NIGHT to "Noche"
        )
    }
    val audioOptions = remember {
        listOf(
            AudioRoutingMode.NATIVE_BLUETOOTH to "Bluetooth",
            AudioRoutingMode.BROWSER_WEBSOCKET to "Web PCM"
        )
    }

    TeslaGroupedCard {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Resolución",
                    style = MaterialTheme.typography.labelMedium,
                    color = TeslaSemanticColors.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val availablePresets = if (state.isDirectVpnMode) {
                        listOf(VideoResolutionPreset.SD_480P, VideoResolutionPreset.HD_720P)
                    } else {
                        VideoResolutionPreset.entries
                    }
                    val activePreset = if (state.isDirectVpnMode && state.videoResolution == VideoResolutionPreset.FHD_1080P) {
                        VideoResolutionPreset.HD_720P
                    } else {
                        state.videoResolution
                    }
                    availablePresets.forEach { preset ->
                        TeslaCompactChip(
                            label = preset.label,
                            selected = activePreset == preset,
                            onClick = { onSelectResolution(preset) }
                        )
                    }
                }
                if (state.isDirectVpnMode) {
                    Text(
                        text = "Modo Directo (WASM): 30 FPS máx. · Usa 480p si notas lag",
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaSemanticColors.textMuted
                    )
                }
            }

            if (!state.isDirectVpnMode) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Fluidez",
                        style = MaterialTheme.typography.labelMedium,
                        color = TeslaSemanticColors.textSecondary
                    )
                    TeslaSegmentedSelector(
                        options = fpsOptions,
                        selected = state.targetFps,
                        onSelect = onSelectFps
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Escala (DPI)",
                    style = MaterialTheme.typography.labelMedium,
                    color = TeslaSemanticColors.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(120, 160, 200, 240).forEach { dpi ->
                        TeslaCompactChip(
                            label = "$dpi",
                            selected = state.displayDpi == dpi,
                            onClick = { onSelectDpi(dpi) }
                        )
                    }
                }
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tema AA",
                        style = MaterialTheme.typography.labelMedium,
                        color = TeslaSemanticColors.textSecondary
                    )
                    if (state.isRunning) {
                        Text(
                            text = if (state.isNightModeActive) "Noche" else "Día",
                            style = MaterialTheme.typography.bodySmall,
                            color = TeslaSemanticColors.accentCobaltLight
                        )
                    }
                }
                TeslaSegmentedSelector(
                    options = nightOptions,
                    selected = state.nightModeSetting,
                    onSelect = onSelectNightMode
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Salida de audio",
                    style = MaterialTheme.typography.labelMedium,
                    color = TeslaSemanticColors.textSecondary
                )
                TeslaSegmentedSelector(
                    options = audioOptions,
                    selected = state.audioRoutingMode,
                    onSelect = onSelectAudioMode
                )
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            TeslaSettingSwitchRow(
                title = "Micrófono voz",
                checked = state.microphoneEnabled,
                onCheckedChange = onToggleMicrophone
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutomationCard(
    state: ProjectionState,
    hasBtConnectPermission: Boolean,
    onToggleAutoStart: (Boolean) -> Unit,
    onToggleAutoStop: (Boolean) -> Unit,
    onSelectBluetoothFilter: (String) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onToggleAutoManageAa: (Boolean) -> Unit,
    onToggleAutoManageHotspot: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onTestStartAa: () -> Unit,
    onTestStopAa: () -> Unit,
    onTestEnableHotspot: () -> Unit,
    onTestDisableHotspot: () -> Unit
) {
    var showManualTests by rememberSaveable { mutableStateOf(false) }

    TeslaGroupedCard {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TeslaSettingSwitchRow(
                title = "Auto-iniciar con Tesla",
                subtitle = "Bluetooth clásico · Auto-apagado 3 min",
                checked = state.autoStartOnBluetooth,
                onCheckedChange = onToggleAutoStart
            )

            AnimatedVisibility(visible = state.autoStartOnBluetooth || state.autoStopOnBluetoothDisconnect) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TeslaSettingSwitchRow(
                        title = "Auto-detener al desconectar",
                        checked = state.autoStopOnBluetoothDisconnect,
                        onCheckedChange = onToggleAutoStop
                    )

                    if (!hasBtConnectPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        OutlinedButton(
                            onClick = onRequestBluetoothPermission,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                        ) {
                            Text("Elegir dispositivo Bluetooth")
                        }
                    } else if (state.pairedBluetoothDevices.isNotEmpty()) {
                        var showAllBtDevicesDialog by rememberSaveable { mutableStateOf(false) }
                        var btSearchQuery by rememberSaveable { mutableStateOf("") }
                        val featuredDevices = remember(state.pairedBluetoothDevices, state.targetBluetoothFilter) {
                            buildList {
                                val selected = state.targetBluetoothFilter.trim()
                                if (selected.isNotEmpty()) {
                                    add(
                                        state.pairedBluetoothDevices.firstOrNull {
                                            it.equals(selected, ignoreCase = true)
                                        } ?: selected
                                    )
                                }
                                state.pairedBluetoothDevices.forEach { name ->
                                    if (size < 4 && none { it.equals(name, ignoreCase = true) }) {
                                        add(name)
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Vehículo Bluetooth",
                            style = MaterialTheme.typography.labelMedium,
                            color = TeslaSemanticColors.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TeslaCompactChip(
                                label = "Auto",
                                selected = state.targetBluetoothFilter.isBlank(),
                                onClick = { onSelectBluetoothFilter("") }
                            )
                            featuredDevices.forEach { deviceName ->
                                TeslaCompactChip(
                                    label = deviceName,
                                    selected = state.targetBluetoothFilter.equals(deviceName, ignoreCase = true),
                                    onClick = { onSelectBluetoothFilter(deviceName) }
                                )
                            }
                        }
                        if (state.pairedBluetoothDevices.size > 4) {
                            TextButton(
                                onClick = {
                                    btSearchQuery = ""
                                    showAllBtDevicesDialog = true
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = TeslaSemanticColors.accentCobaltLight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Todos (${state.pairedBluetoothDevices.size})",
                                    color = TeslaSemanticColors.accentCobaltLight
                                )
                            }
                        }

                        if (showAllBtDevicesDialog) {
                            val filteredDevices = remember(state.pairedBluetoothDevices, btSearchQuery) {
                                val q = btSearchQuery.trim()
                                if (q.isEmpty()) state.pairedBluetoothDevices
                                else state.pairedBluetoothDevices.filter { it.contains(q, ignoreCase = true) }
                            }
                            AlertDialog(
                                onDismissRequest = { showAllBtDevicesDialog = false },
                                containerColor = TeslaSemanticColors.surfaceElevated,
                                title = {
                                    Text(
                                        text = "Elegir vehículo Bluetooth",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = btSearchQuery,
                                            onValueChange = { btSearchQuery = it },
                                            label = { Text("Buscar...") },
                                            leadingIcon = {
                                                Icon(Icons.Default.Search, contentDescription = null)
                                            },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 360.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            item(key = "__auto__") {
                                                val selected = state.targetBluetoothFilter.isBlank()
                                                BluetoothDeviceOptionRow(
                                                    label = "Auto (Tesla / coche)",
                                                    selected = selected,
                                                    onClick = {
                                                        onSelectBluetoothFilter("")
                                                        showAllBtDevicesDialog = false
                                                    }
                                                )
                                            }
                                            items(items = filteredDevices, key = { it }) { deviceName ->
                                                val selected = state.targetBluetoothFilter.equals(
                                                    deviceName,
                                                    ignoreCase = true
                                                )
                                                BluetoothDeviceOptionRow(
                                                    label = deviceName,
                                                    selected = selected,
                                                    onClick = {
                                                        onSelectBluetoothFilter(deviceName)
                                                        showAllBtDevicesDialog = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showAllBtDevicesDialog = false }) {
                                        Text("Cerrar")
                                    }
                                }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            TeslaSettingSwitchRow(
                title = "Auto Head Unit AA",
                checked = state.autoManageAaHeadUnit,
                onCheckedChange = onToggleAutoManageAa
            )
            TeslaSettingSwitchRow(
                title = "Auto Hotspot Wi-Fi",
                checked = state.autoManageHotspot,
                onCheckedChange = onToggleAutoManageHotspot
            )

            if (state.headUnitAutomationStatus.isNotBlank()) {
                Text(
                    text = state.headUnitAutomationStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = TeslaSemanticColors.accentCobaltLight
                )
            }

            if (!state.isAccessibilityServiceEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = TeslaSemanticColors.warningContainer,
                    border = BorderStroke(1.dp, TeslaSemanticColors.warning.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Activa Accesibilidad (Android 13+: «Permitir ajustes restringidos» en Info de app).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TeslaSemanticColors.onWarningContainer
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = onOpenAccessibilitySettings,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TeslaSemanticColors.accentCobalt,
                                    contentColor = TeslaSemanticColors.textPrimary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Text("Activar")
                            }
                            OutlinedButton(
                                onClick = onOpenAppInfoSettings,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Text("Info de app")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showManualTests = !showManualTests }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pruebas manuales",
                        style = MaterialTheme.typography.labelLarge,
                        color = TeslaSemanticColors.textSecondary
                    )
                    Icon(
                        imageVector = if (showManualTests) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = TeslaSemanticColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(visible = showManualTests) {
                    FlowRow(
                        modifier = Modifier.padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTestStartAa,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Iniciar AA")
                        }
                        OutlinedButton(
                            onClick = onTestStopAa,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Detener AA")
                        }
                        OutlinedButton(
                            onClick = onTestEnableHotspot,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hotspot ON")
                        }
                        OutlinedButton(
                            onClick = onTestDisableHotspot,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hotspot OFF")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BluetoothDeviceOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) TeslaSemanticColors.accentCobaltContainer else TeslaSemanticColors.surfaceTrack
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = TeslaSemanticColors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Seleccionado",
                    tint = TeslaSemanticColors.accentCobaltLight,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedDiagnosticsCard(
    state: ProjectionState,
    carrierIp: String?,
    onSyncHubNow: () -> Unit,
    onSelectVideoMode: (VideoSourceMode) -> Unit,
    onToggleLocalOnly: (Boolean) -> Unit,
    onRelayUrlChanged: (String) -> Unit,
    onRelayTokenChanged: (String) -> Unit,
    onRestoreDefaultRelayToken: () -> Unit,
    onApplyRelayConfig: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showHubToken by remember { mutableStateOf(false) }
    val videoSourceOptions = remember {
        listOf(
            VideoSourceMode.ANDROID_AUTO_AAP to "Android Auto",
            VideoSourceMode.TEST_PATTERN to "Prueba H.264"
        )
    }

    TeslaGroupedCard {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Avanzado y diagnóstico",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TeslaSemanticColors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Contraer avanzado" else "Expandir avanzado",
                    tint = TeslaSemanticColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                    if (!state.isDirectVpnMode) {
                        val (_, relayColor) = syncHealthColors(
                            if (state.isRelayConnected) SyncHealth.CONNECTED else state.relayHealth
                        )
                        MetricRow("Hub", state.relayStatus)
                        Text(
                            text = carrierIp?.let { "IP móvil: $it" } ?: "IP móvil: sin detectar",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (carrierIp != null) TeslaSemanticColors.signalGreen else relayColor
                        )
                        val (_, ddnsColor) = syncHealthColors(state.ddnsHealth)
                        Text(
                            text = "${state.customDomain} · ${state.ddnsStatus}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.ddnsHealth == SyncHealth.IDLE) {
                                TeslaSemanticColors.textSecondary
                            } else ddnsColor
                        )
                        state.certificateInfo?.let { cert ->
                            val dateText = remember(cert.expiresAtMs) {
                                SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(cert.expiresAtMs))
                            }
                            Text(
                                text = "TLS: ${cert.subjectCn} · Expira $dateText (${cert.daysRemaining} d)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TeslaSemanticColors.textSecondary
                            )
                        }
                        if (state.certRenewalStatus.isNotBlank()) {
                            val (_, renewalColor) = syncHealthColors(state.certRenewalHealth)
                            Text(
                                text = state.certRenewalStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = renewalColor
                            )
                        }
                        OutlinedButton(
                            onClick = onSyncHubNow,
                            enabled = state.ddnsHealth != SyncHealth.SYNCING,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sincronizar Hub")
                        }
                        HorizontalDivider(color = TeslaSemanticColors.borderSubtle)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Fuente de vídeo",
                            style = MaterialTheme.typography.labelMedium,
                            color = TeslaSemanticColors.textSecondary
                        )
                        TeslaSegmentedSelector(
                            options = videoSourceOptions,
                            selected = state.videoSourceMode,
                            onSelect = onSelectVideoMode
                        )
                    }

                    TeslaSettingSwitchRow(
                        title = "Solo Wi-Fi local",
                        checked = state.localClientsOnly,
                        onCheckedChange = onToggleLocalOnly
                    )

                    HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                    MetricRow(
                        "Clientes V / A / I",
                        "${state.connectedVideoClients} / ${state.connectedAudioClients} / ${state.connectedInputClients}"
                    )
                    MetricRow(
                        "Vídeo",
                        "${state.streamConfig.activeWidth}×${state.streamConfig.activeHeight} · ${state.displayDpi} DPI"
                    )
                    MetricRow(
                        "Rendimiento",
                        String.format(Locale.US, "%.1f fps · %d kbps", state.currentFps, state.currentBitrateKbps)
                    )
                    MetricRow("Frames H.264", "${state.encodedFramesCount}")
                    val inputSummary = state.lastMediaKeyCommand?.let { "MEDIA $it" }
                        ?: state.lastTouchEvent?.let { touch ->
                            val p = touch.pointers.firstOrNull()
                            if (p != null) {
                                "${touch.action.name} (${p.toPixelX(state.streamConfig.width, state.streamConfig.marginWidth)}, ${p.toPixelY(state.streamConfig.height, state.streamConfig.marginHeight)})"
                            } else touch.action.name
                        } ?: "Sin eventos"
                    MetricRow("Último control", inputSummary)

                    if (!state.isDirectVpnMode) {
                        HorizontalDivider(color = TeslaSemanticColors.borderSubtle)
                        OutlinedTextField(
                            value = state.relayServerUrl,
                            onValueChange = onRelayUrlChanged,
                            label = { Text("URL HTTPS del Hub") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.relayAuthToken,
                            onValueChange = onRelayTokenChanged,
                            label = { Text("RELAY_TOKEN") },
                            singleLine = true,
                            visualTransformation = if (showHubToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showHubToken = !showHubToken }) {
                                    Icon(
                                        imageVector = if (showHubToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showHubToken) "Ocultar token" else "Mostrar token"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (BuildConfig.DEFAULT_RELAY_TOKEN.isNotBlank() &&
                                state.relayAuthToken != BuildConfig.DEFAULT_RELAY_TOKEN
                            ) {
                                OutlinedButton(
                                    onClick = onRestoreDefaultRelayToken,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Restaurar token")
                                }
                            }
                            Button(
                                onClick = onApplyRelayConfig,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TeslaSemanticColors.accentCobalt,
                                    contentColor = TeslaSemanticColors.textPrimary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Text("Guardar")
                            }
                        }
                        Text(
                            text = "Sala: ${state.relayRoomId.take(8)}…",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = TeslaSemanticColors.textMuted
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivePairWindowCard(
    code: String,
    expiresAtMs: Long,
    primaryUrl: String,
    onCancel: () -> Unit,
    onNewCode: () -> Unit
) {
    var remainingSec by remember(code, expiresAtMs) {
        mutableLongStateOf(
            if (expiresAtMs > 0L) ((expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            else 120L
        )
    }

    LaunchedEffect(code, expiresAtMs) {
        if (expiresAtMs <= 0L) return@LaunchedEffect
        while (true) {
            val left = ((expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            remainingSec = left
            if (left <= 0L) {
                onCancel()
                break
            }
            delay(500L)
        }
    }

    val countdown = String.format(Locale.US, "%d:%02d", remainingSec / 60L, remainingSec % 60L)

    TeslaGroupedCard(borderColor = TeslaSemanticColors.accentCobaltLight.copy(alpha = 0.6f)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Código de vinculación",
                        style = MaterialTheme.typography.titleSmall,
                        color = TeslaSemanticColors.textPrimary
                    )
                    Text(
                        text = primaryUrl,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = TeslaSemanticColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TeslaSemanticColors.accentCobaltContainer
                ) {
                    Text(
                        text = countdown,
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        color = TeslaSemanticColors.accentCobaltLight,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = TeslaSemanticColors.surfaceTrack
            ) {
                Text(
                    text = if (code.length == 6) "${code.take(3)} ${code.drop(3)}" else code,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 3.sp
                    ),
                    color = TeslaSemanticColors.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Text("Cerrar")
                }
                TextButton(
                    onClick = onNewCode,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Text("Otro código", color = TeslaSemanticColors.accentCobaltLight)
                }
            }
        }
    }
}

@Composable
private fun syncHealthColors(health: SyncHealth): Pair<Color, Color> = when (health) {
    SyncHealth.CONNECTED -> TeslaSemanticColors.signalGreenContainer to TeslaSemanticColors.signalGreen
    SyncHealth.SYNCING -> TeslaSemanticColors.accentCobaltContainer to TeslaSemanticColors.accentCobaltLight
    SyncHealth.WARNING -> TeslaSemanticColors.warningContainer to TeslaSemanticColors.warning
    SyncHealth.ERROR -> TeslaSemanticColors.dangerContainer to TeslaSemanticColors.crimson
    SyncHealth.IDLE -> TeslaSemanticColors.surfaceElevated to TeslaSemanticColors.textSecondary
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorizedDevicesCard(
    state: ProjectionState,
    onRevokeDevice: (String) -> Unit,
    onRevokeAllDevices: () -> Unit,
    onOpenPairWindow: () -> Unit,
    onClosePairWindow: () -> Unit
) {
    TeslaGroupedCard {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = TeslaSemanticColors.accentCobaltLight,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "${state.pairedViewerDevices.size} autorizado(s)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TeslaSemanticColors.textPrimary
                    )
                }
                if (state.isRelayConnected && state.relayPairCode != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TeslaSemanticColors.accentCobaltContainer
                    ) {
                        Text(
                            text = "${state.relayPairCode.take(3)} ${state.relayPairCode.drop(3)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            color = TeslaSemanticColors.accentCobaltLight,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (state.pairedViewerDevices.isEmpty()) {
                Text(
                    text = "Sin coches vinculados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TeslaSemanticColors.textSecondary
                )
            } else {
                var pendingRevokeDevice by remember { mutableStateOf<PairedViewerDevice?>(null) }
                var confirmRevokeAll by remember { mutableStateOf(false) }

                pendingRevokeDevice?.let { devToRevoke ->
                    AlertDialog(
                        onDismissRequest = { pendingRevokeDevice = null },
                        containerColor = TeslaSemanticColors.surfaceElevated,
                        title = { Text("¿Desvincular navegador?") },
                        text = {
                            Text("«${devToRevoke.label}» perderá el acceso hasta volver a vincularlo con un código.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onRevokeDevice(devToRevoke.id)
                                    pendingRevokeDevice = null
                                }
                            ) {
                                Text("Desvincular", color = TeslaSemanticColors.crimson)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingRevokeDevice = null }) {
                                Text("Cancelar")
                            }
                        }
                    )
                }

                if (confirmRevokeAll) {
                    AlertDialog(
                        onDismissRequest = { confirmRevokeAll = false },
                        containerColor = TeslaSemanticColors.surfaceElevated,
                        title = { Text("¿Revocar todos los coches?") },
                        text = {
                            Text("Todos los navegadores vinculados perderán el acceso.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onRevokeAllDevices()
                                    confirmRevokeAll = false
                                }
                            ) {
                                Text("Revocar todos", color = TeslaSemanticColors.crimson)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmRevokeAll = false }) {
                                Text("Cancelar")
                            }
                        }
                    )
                }

                state.pairedViewerDevices.forEach { device ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = TeslaSemanticColors.surfaceTrack
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = TeslaSemanticColors.textPrimary
                                )
                                if (device.location.isNotBlank()) {
                                    Text(
                                        text = device.location,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TeslaSemanticColors.textMuted
                                    )
                                }
                            }
                            TextButton(
                                onClick = { pendingRevokeDevice = device },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Text("Revocar", color = TeslaSemanticColors.crimson)
                            }
                        }
                    }
                }

                if (state.isRelayConnected || state.pairedViewerDevices.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isRelayConnected) {
                            if (state.relayPairCode.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = onOpenPairWindow,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                                    modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                                ) {
                                    Text("Vincular coche")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onClosePairWindow,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                                    modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                                ) {
                                    Text("Cerrar ventana")
                                }
                            }
                        }
                        if (state.pairedViewerDevices.size > 1) {
                            OutlinedButton(
                                onClick = { confirmRevokeAll = true },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, TeslaSemanticColors.crimson.copy(alpha = 0.45f)),
                                modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                            ) {
                                Text("Revocar todos", color = TeslaSemanticColors.crimson)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TeslaSemanticColors.textSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = TeslaSemanticColors.textPrimary
        )
    }
}
