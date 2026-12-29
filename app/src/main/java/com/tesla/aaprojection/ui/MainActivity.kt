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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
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
import com.tesla.aaprojection.automation.PermissionSeverity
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
                "Conectado en Local Wi-Fi (0 MB datos)" to MaterialTheme.colorScheme.secondary
            state.relayVideoClients > 0 ->
                "Conectado por Relay (consume datos)" to TeslaSemanticColors.warning
            localReadiness.isReady && state.isRelayConnected ->
                "Local 0 MB listo + respaldo Relay" to MaterialTheme.colorScheme.secondary
            state.isRelayConnected ->
                "Servidor listo • Abre esta dirección en el Tesla" to MaterialTheme.colorScheme.primary
            state.relayHealth == SyncHealth.SYNCING ->
                "Conectando con $relayHost..." to MaterialTheme.colorScheme.primary
            state.relayHealth == SyncHealth.WARNING ->
                state.relayStatus to TeslaSemanticColors.warning
            state.relayHealth == SyncHealth.ERROR ->
                state.relayStatus to MaterialTheme.colorScheme.error
            state.relayAuthToken.isBlank() || state.relayServerUrl.isBlank() ->
                "Introduce la URL y el Token de tu Hub arriba" to TeslaSemanticColors.warning
            else ->
                "Pulsa INICIAR y abre $primaryUrl" to MaterialTheme.colorScheme.onSurfaceVariant
        }

        ConnectionMode.REVERSE_RELAY -> when (state.relayHealth) {
            SyncHealth.CONNECTED -> "Relay listo • Abre esta URL en el Tesla" to MaterialTheme.colorScheme.secondary
            SyncHealth.SYNCING -> "Conectando con $relayHost..." to MaterialTheme.colorScheme.primary
            SyncHealth.WARNING -> state.relayStatus to TeslaSemanticColors.warning
            SyncHealth.ERROR -> state.relayStatus to MaterialTheme.colorScheme.error
            SyncHealth.IDLE -> if (state.relayAuthToken.isBlank() || state.relayServerUrl.isBlank()) {
                "Introduce la URL y el Token de tu Hub arriba" to TeslaSemanticColors.warning
            } else {
                "Pulsa INICIAR y abre $primaryUrl" to MaterialTheme.colorScheme.onSurfaceVariant
            }
        }

        ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> when {
            localReadiness.isReady ->
                "Local 0 MB listo (${state.ddnsSyncedIp ?: carrierEndpoint?.ipAddress})" to MaterialTheme.colorScheme.secondary
            state.ddnsHealth == SyncHealth.SYNCING ->
                "Sincronizando modo Local 0 MB..." to MaterialTheme.colorScheme.primary
            else ->
                (localReadiness.blockerSummary ?: "Activa 4G/5G para Local 0 MB") to TeslaSemanticColors.warning
        }

        ConnectionMode.LEGACY_VPN_TUNNEL -> when {
            hasVpnConflict ->
                "Otra VPN está activa • Desconéctala o usa el Modo Hub Docker" to MaterialTheme.colorScheme.error
            isVpnPermMissing ->
                "Permiso VPN local pendiente • Actívalo arriba o pulsa INICIAR" to TeslaSemanticColors.warning
            state.isRunning && state.isVpnActive ->
                "VPN local activa (0 MB) • Abre $primaryUrl en el Tesla" to MaterialTheme.colorScheme.secondary
            else ->
                "Sin servidor ni Docker • Pulsa INICIAR y abre $primaryUrl" to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    val modeShortLabel = when (state.connectionMode) {
        ConnectionMode.HYBRID_LOCAL_FIRST -> when {
            state.localVideoClients > 0 -> "Local 0 MB"
            state.relayVideoClients > 0 -> "Relay"
            else -> "Auto"
        }
        ConnectionMode.REVERSE_RELAY -> "Relay"
        ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> "Local 0 MB"
        ConnectionMode.LEGACY_VPN_TUNNEL -> "Directo 0 MB"
    }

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
                snackbarHostState.showSnackbar("Permiso VPN cancelado (necesario en Modo Directo)")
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
                snackbarHostState.showSnackbar("Permiso Bluetooth denegado: usando detección genérica")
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
        val needsVpn = state.isDirectVpnMode &&
            runCatching { VpnService.prepare(context) }.getOrNull() != null
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        when {
            state.isDirectVpnMode && hasVpnConflict -> {
                uiScope.launch {
                    snackbarHostState.showSnackbar("Desconecta tu otra VPN o cambia al Modo Hub Docker")
                }
            }
            needsVpn -> {
                val prepIntent = runCatching { VpnService.prepare(context) }.getOrNull()
                if (prepIntent != null) {
                    pendingStartAfterVpn = true
                    vpnPermissionLauncher.launch(prepIntent)
                } else {
                    viewModel.startProjection()
                }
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
                hasBtConnectPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
                permissionRefreshKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
        permissionRefreshKey++
    }
    val onSelectHubMode: () -> Unit = {
        viewModel.selectConnectionMode(ConnectionMode.HYBRID_LOCAL_FIRST)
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = TeslaSemanticColors.navBar
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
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
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = modeShortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                },
                actions = {
                    Box(modifier = Modifier.padding(end = 16.dp)) {
                        StatusPill(isRunning = state.isRunning)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = TeslaSemanticColors.navBar,
                tonalElevation = 0.dp
            ) {
                DashboardTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        DashboardTab.HOME -> Icons.Default.Home
                        DashboardTab.SETTINGS -> Icons.Default.Tune
                        DashboardTab.GUIDE -> Icons.AutoMirrored.Filled.MenuBook
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(imageVector = icon, contentDescription = tab.label) },
                        label = { Text(text = tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Crossfade(
                targetState = selectedTab,
                animationSpec = tween(durationMillis = 220),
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
                        onSelectDirectMode = onSelectDirectMode,
                        onSelectHubMode = onSelectHubMode,
                        onStart = onStartClicked,
                        onStop = viewModel::stopProjection,
                        onCopyUrl = onCopyUrl,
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
                        onSelectDirectMode = onSelectDirectMode,
                        onSelectHubMode = onSelectHubMode,
                        onVirtualIpChanged = viewModel::updateVirtualTunnelIp,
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
        !hasCredentials -> "Falta configurar el servidor Hub en Ajustes → Avanzado"
        carrierIp == null -> "Activa 4G/5G (sin Wi-Fi de casa) para usar Local 0 MB"
        !ddnsReady -> "Sincronizando subdominio local 0 MB..."
        !certCoversLocal -> "Esperando certificado wildcard (*.l.example.com)..."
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
private fun MethodToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeslaActiveTransportCard(
    state: ProjectionState,
    localReadiness: LocalMethodReadiness,
    onEnableLocalMethod: () -> Unit,
    onEnableRelayMethod: () -> Unit,
    onEnableAutoSwitchToLocal: () -> Unit
) {
    val activeTransport = state.activeCarTransport
    val (bgColor, borderColor, titleText, bodyText) = when (activeTransport) {
        ActiveCarTransport.LOCAL_WIFI_ZERO_DATA -> listOf(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f),
            "Conectado en Local Wi-Fi (0 MB datos)",
            "El vídeo y los toques viajan directos por el Hotspot sin gastar datos móviles."
        )

        ActiveCarTransport.RELAY_MOBILE_DATA -> {
            val sub = when {
                localReadiness.isReady && state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST && state.autoSwitchToLocal ->
                    "Modo Local 0 MB listo: cambiará automáticamente en cuanto el Tesla conecte al Hotspot."
                localReadiness.isReady && state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST && !state.autoSwitchToLocal ->
                    "Local 0 MB disponible: pulsa «Cambiar a 0 MB» en el Tesla o activa el cambio automático."
                !state.isLocalMethodEnabled && localReadiness.isReady ->
                    "Local 0 MB está listo. Actívalo si estás conectado al Hotspot del móvil."
                else ->
                    localReadiness.blockerSummary ?: "Usando respaldo Relay mientras no haya Hotspot Wi-Fi."
            }
            listOf(
                TeslaSemanticColors.warningContainer,
                TeslaSemanticColors.warning.copy(alpha = 0.65f),
                "Conectado por Relay (usa datos)",
                sub
            )
        }

        ActiveCarTransport.BOTH -> listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
            "Conectado: Local (${state.localVideoClients}) + Relay (${state.relayVideoClients})",
            "Sesión activa en local (0 MB) y respaldo Relay."
        )

        ActiveCarTransport.DISCONNECTED -> when {
            state.connectionMode == ConnectionMode.CLOUDFLARE_DDNS_LOCAL && !localReadiness.isReady -> listOf(
                TeslaSemanticColors.warningContainer,
                TeslaSemanticColors.warning.copy(alpha = 0.65f),
                "Esperando modo Local 0 MB",
                "${localReadiness.blockerSummary}. Puedes activar el respaldo Relay si quieres conectar ya."
            )
            localReadiness.isReady && state.isLocalMethodEnabled -> listOf(
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                "Listo en modo Local 0 MB",
                "Al abrir la URL en el Tesla usará Wi-Fi local sin gastar datos."
            )
            state.isLocalMethodEnabled -> listOf(
                MaterialTheme.colorScheme.surfaceVariant,
                TeslaSemanticColors.cardBorder,
                "Esperando conexión del Tesla",
                "${localReadiness.blockerSummary ?: "Listo para conectar"}.${if (state.isRelayMethodEnabled) " Con respaldo Relay disponible." else ""}"
            )
            else -> listOf(
                MaterialTheme.colorScheme.surfaceVariant,
                TeslaSemanticColors.cardBorder,
                "Listo en modo Relay (usa datos)",
                "Conecta el navegador del Tesla.${if (localReadiness.isReady) " Local 0 MB también está disponible." else ""}"
            )
        }
    }

    val containerBg = bgColor as Color
    val containerBorder = borderColor as Color
    val heading = titleText as String
    val details = bodyText as String
    val textColor = when (containerBg) {
        MaterialTheme.colorScheme.secondaryContainer -> MaterialTheme.colorScheme.onSecondaryContainer
        TeslaSemanticColors.warningContainer -> TeslaSemanticColors.onWarningContainer
        MaterialTheme.colorScheme.primaryContainer -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerBg,
        border = BorderStroke(1.dp, containerBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = when (activeTransport) {
                        ActiveCarTransport.LOCAL_WIFI_ZERO_DATA -> Icons.Default.CheckCircle
                        ActiveCarTransport.RELAY_MOBILE_DATA -> Icons.Default.Hub
                        else -> Icons.Default.WifiTethering
                    },
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
            }
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = textColor
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!state.isRelayMethodEnabled && !localReadiness.isReady) {
                    Button(
                        onClick = onEnableRelayMethod,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Activar respaldo Relay")
                    }
                }
                if (!state.isLocalMethodEnabled && localReadiness.isReady) {
                    Button(
                        onClick = onEnableLocalMethod,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Activar Local (0 MB)")
                    }
                }
                if (activeTransport == ActiveCarTransport.RELAY_MOBILE_DATA &&
                    state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST &&
                    localReadiness.isReady &&
                    !state.autoSwitchToLocal
                ) {
                    OutlinedButton(
                        onClick = onEnableAutoSwitchToLocal,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Activar cambio auto a Local")
                    }
                }
            }
        }
    }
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
    onSelectDirectMode: () -> Unit,
    onSelectHubMode: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCopyUrl: (String) -> Unit,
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
    val missingPermissions = remember(permissionItems) {
        permissionItems.filter { !it.isGranted }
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
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.isRunning) {
            ConnectionModeSelectorCard(
                isDirectVpnMode = state.isDirectVpnMode,
                onSelectDirectMode = onSelectDirectMode,
                onSelectHubMode = onSelectHubMode
            )
        }

        if (missingPermissions.isNotEmpty()) {
            PermissionsHealthCard(
                items = permissionItems,
                showOnlyMissing = true,
                onAction = onPermissionAction
            )
        }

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

        PowerHeroButton(
            state = state,
            onStart = onStart,
            onStop = onStop
        )

        if (state.isRunning || state.isMicRecording || state.isRelayConnected) {
            LiveBadgesRow(state = state)
        }

        if (state.isRunning || state.connectedVideoClients > 0) {
            TeslaActiveTransportCard(
                state = state,
                localReadiness = localReadiness,
                onEnableLocalMethod = onEnableLocalMethod,
                onEnableRelayMethod = onEnableRelayMethod,
                onEnableAutoSwitchToLocal = onEnableAutoSwitchToLocal
            )
        }

        state.lastError?.let { errorMsg ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = TeslaSemanticColors.dangerContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaSemanticColors.onDangerContainer
                    )
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Pasos para conectar",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val hotspotRowSubtitle = if (state.isAccessibilityServiceEnabled && state.autoManageHotspot) {
                    "Auto-gestión activa · Enciende/apaga al conectar"
                } else {
                    "Conecta el Tesla al Wi-Fi de tu móvil (0 MB)"
                }
                HomeStepRow(
                    icon = Icons.Default.WifiTethering,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    title = "Hotspot Wi-Fi del móvil",
                    subtitle = hotspotRowSubtitle,
                    trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    onClick = onOpenHotspotSettings
                )

                HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                val aaRowSubtitle = when {
                    state.headUnitAutomationStatus.isNotBlank() ->
                        "${state.aapConnectionStatus} • ${state.headUnitAutomationStatus}"
                    state.isAccessibilityServiceEnabled && state.autoManageAaHeadUnit ->
                        "Auto-gestión activa • ${state.aapConnectionStatus}"
                    else -> state.aapConnectionStatus
                }
                HomeStepRow(
                    icon = Icons.Default.Settings,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    title = "Head Unit Android Auto",
                    subtitle = aaRowSubtitle,
                    trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    onClick = onOpenAndroidAutoSettings
                )

                HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                HomeStepRow(
                    icon = Icons.Default.Language,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    title = if (primaryUrl.isNotBlank()) "Abre $primaryUrl en el Tesla" else "Configura tu Hub Docker arriba",
                    subtitle = primarySubtitle,
                    subtitleColor = primarySubtitleColor,
                    trailingIcon = Icons.Default.ContentCopy,
                    onClick = {
                        if (primaryUrl.isNotBlank()) {
                            onCopyUrl(primaryUrl)
                        }
                    }
                )

                if (relayEnabledMode && state.isRelayConnected && state.relayPairCode.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onOpenPairWindow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Vincular nuevo coche (2 min)",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun PowerHeroButton(
    state: ProjectionState,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val isActive = state.isRunning
    val isStarting = state.isStarting
    val isConnectedToCar = isActive && state.connectedVideoClients > 0

    val accentColor by animateColorAsState(
        targetValue = if (isConnectedToCar) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        animationSpec = tween(durationMillis = 400),
        label = "HeroAccentColor"
    )

    val ringBorderColor by animateColorAsState(
        targetValue = when {
            isConnectedToCar -> MaterialTheme.colorScheme.secondary
            isActive -> MaterialTheme.colorScheme.primary
            else -> TeslaSemanticColors.cardBorder
        },
        animationSpec = tween(durationMillis = 360),
        label = "HeroRingBorder"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "HeroPulse")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive || isStarting) 2400 else 5200,
                easing = LinearEasing
            )
        ),
        label = "HeroOrbitSweep"
    )
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive || isStarting) 2000 else 3200,
                easing = FastOutSlowInEasing
            )
        ),
        label = "HeroSonarPulse"
    )
    val auraBreath by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "HeroAuraBreath"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "HeroPressScale"
    )

    val statusText = when {
        isStarting -> "Iniciando..."
        isConnectedToCar -> "Tesla conectado"
        isActive -> "Esperando Tesla"
        else -> "Inactivo"
    }

    val buttonTopColor = MaterialTheme.colorScheme.surfaceVariant
    val buttonBottomColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = Modifier
            .padding(top = 4.dp)
            .size(252.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(226.dp)
                .graphicsLayer {
                    scaleX = auraBreath
                    scaleY = auraBreath
                }
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isActive) 0.44f else 0.28f),
                            accentColor.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
        ) {
            val baseRadiusPx = 92.dp.toPx()
            val maxExtraPx = 30.dp.toPx()
            val ringStrokePx = 2.dp.toPx()
            val maxWaveAlpha = if (isActive || isStarting) 0.42f else 0.24f

            for (waveIdx in 0..1) {
                val p = (pulseProgress + waveIdx * 0.5f) % 1f
                val waveAlpha = (1f - p) * (1f - p) * maxWaveAlpha
                if (waveAlpha > 0.01f) {
                    drawCircle(
                        color = accentColor.copy(alpha = waveAlpha),
                        radius = baseRadiusPx + maxExtraPx * p,
                        style = Stroke(width = ringStrokePx)
                    )
                }
            }

            val orbitDiameter = 188.dp.toPx()
            val topLeft = androidx.compose.ui.geometry.Offset(
                (size.width - orbitDiameter) / 2f,
                (size.height - orbitDiameter) / 2f
            )
            val orbitStrokePx = if (isActive || isStarting) 3.dp.toPx() else 2.dp.toPx()
            rotate(degrees = sweepAngle) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        0.82f to accentColor.copy(alpha = if (isActive) 0.75f else 0.45f),
                        0.96f to accentColor,
                        1.0f to Color.Transparent
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = androidx.compose.ui.geometry.Size(orbitDiameter, orbitDiameter),
                    style = Stroke(width = orbitStrokePx, cap = StrokeCap.Round)
                )
            }
        }

        Surface(
            onClick = {
                if (isActive) onStop() else if (!isStarting) onStart()
            },
            enabled = !isStarting || isActive,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, ringBorderColor.copy(alpha = 0.75f)),
            modifier = Modifier
                .size(184.dp)
                .scale(pressScale)
                .shadow(
                    elevation = if (isActive) 16.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = accentColor,
                    spotColor = accentColor
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(buttonTopColor, buttonBottomColor)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedContent(
                        targetState = isActive,
                        transitionSpec = {
                            (fadeIn(tween(220)) + scaleIn(initialScale = 0.8f, animationSpec = tween(220)))
                                .togetherWith(fadeOut(tween(160)) + scaleOut(targetScale = 0.8f, animationSpec = tween(160)))
                        },
                        label = "HeroIconSwap"
                    ) { activeNow ->
                        Icon(
                            imageVector = if (activeNow) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (activeNow) "Detener proyección" else "Iniciar proyección",
                            tint = if (activeNow) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(46.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isActive) "DETENER" else "INICIAR",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isConnectedToCar -> MaterialTheme.colorScheme.secondary
                            isActive -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeStepRow(
    icon: ImageVector,
    iconTint: Color,
    iconContainerColor: Color,
    title: String,
    subtitle: String,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingIcon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = RoundedCornerShape(11.dp),
            color = iconContainerColor
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor
            )
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun GuideTabContent(
    primaryUrl: String,
    onCopyUrl: (String) -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onOpenAndroidAutoSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Guía de uso",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(12.dp)
                            .size(28.dp)
                    )
                }

                Icon(
                    imageVector = Icons.Default.ArrowDownward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Icon(
                            imageVector = Icons.Default.Smartphone,
                            contentDescription = "Móvil Android",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(28.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.WifiTethering,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(
                            imageVector = Icons.Default.DirectionsCar,
                            contentDescription = "Navegador Tesla",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(28.dp)
                        )
                    }
                }

                Text(
                    text = "Proyecta Android Auto en la pantalla de tu Tesla sin cables ni configuraciones técnicas",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        GuideStepCard(
            stepNumber = 1,
            title = "Activa el modo desarrollador en Android Auto (solo 1.ª vez)",
            description = "En Ajustes de Android Auto, toca «Versión» 10 veces seguidas para habilitar Ajustes de desarrollador. La app iniciará el servidor Head Unit automáticamente cuando subas al coche.",
            actionLabel = "Abrir Ajustes de Android Auto",
            actionIcon = Icons.Default.Settings,
            onAction = onOpenAndroidAutoSettings
        )

        GuideStepCard(
            stepNumber = 2,
            title = "Conecta tu Tesla al Hotspot Wi-Fi del móvil",
            description = "Enlaza una sola vez el Wi-Fi del coche al Hotspot de tu teléfono (marca «Mantener conectado al conducir» en el Tesla) y el Bluetooth para audio y auto-inicio.",
            actionLabel = "Abrir Hotspot Wi-Fi",
            actionIcon = Icons.Default.WifiTethering,
            onAction = onOpenHotspotSettings
        )

        GuideStepCard(
            stepNumber = 3,
            title = "Abre $primaryUrl y vincula el coche",
            description = "Guarda $primaryUrl en los favoritos del navegador del Tesla. La primera vez pulsa «Vincular nuevo coche» en el móvil e introduce el código temporal de 6 dígitos.",
            actionLabel = "Copiar $primaryUrl",
            actionIcon = Icons.Default.ContentCopy,
            onAction = { onCopyUrl(primaryUrl) }
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WifiTethering,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "Ahorro de datos automático",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "• Vídeo local 0 MB: con Hotspot Wi-Fi activo y 4G/5G encendido, la página salta automáticamente a conexión directa móvil ↔ Tesla sin gastar datos de vídeo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "• Respaldo automático: si algún día subes sin encender el Hotspot, el respaldo Relay mantiene Android Auto funcionando usando tus datos móviles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "• Audio por Bluetooth Coche: activado en Ajustes envía música y llamadas directos a los altavoces del Tesla y evita enviar PCM extra.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun GuideStepCard(
    stepNumber: Int,
    title: String,
    description: String,
    actionLabel: String,
    actionIcon: ImageVector,
    onAction: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$stepNumber",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Icon(imageVector = actionIcon, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SettingsTabContent(
    state: ProjectionState,
    carrierIp: String?,
    directVpnUrl: String,
    permissionItems: List<PermissionCheckItem>,
    hasBtConnectPermission: Boolean,
    onPermissionAction: (PermissionAction) -> Unit,
    onSelectDirectMode: () -> Unit,
    onSelectHubMode: () -> Unit,
    onVirtualIpChanged: (String) -> Unit,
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
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ConnectionModeSelectorCard(
            isDirectVpnMode = state.isDirectVpnMode,
            onSelectDirectMode = onSelectDirectMode,
            onSelectHubMode = onSelectHubMode
        )

        PermissionsHealthCard(
            items = permissionItems,
            showOnlyMissing = false,
            onAction = onPermissionAction
        )

        if (state.isDirectVpnMode) {
            DirectVpnModeCard(
                state = state,
                directVpnUrl = directVpnUrl,
                onVirtualIpChanged = onVirtualIpChanged,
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

            ConnectionPreferencesCard(
                state = state,
                onToggleLocalMethod = onToggleLocalMethod,
                onToggleRelayMethod = onToggleRelayMethod,
                onToggleAutoSwitchToLocal = onToggleAutoSwitchToLocal
            )
        }

        DisplayAndVoiceCard(
            state = state,
            onSelectResolution = onSelectResolution,
            onSelectFps = onSelectFps,
            onSelectDpi = onSelectDpi,
            onSelectNightMode = onSelectNightMode,
            onToggleMicrophone = onToggleMicrophone
        )

        AudioAndBluetoothCard(
            state = state,
            hasBtConnectPermission = hasBtConnectPermission,
            onSelectAudioMode = onSelectAudioMode,
            onToggleAutoStart = onToggleAutoStart,
            onToggleAutoStop = onToggleAutoStop,
            onSelectBluetoothFilter = onSelectBluetoothFilter,
            onRequestBluetoothPermission = onRequestBluetoothPermission
        )

        HeadUnitAutomationCard(
            state = state,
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
            AuthorizedDevicesCard(
                state = state,
                onRevokeDevice = onRevokeDevice,
                onRevokeAllDevices = onRevokeAllDevices,
                onOpenPairWindow = onOpenPairWindow,
                onClosePairWindow = onClosePairWindow
            )
        }

        OutlinedButton(
            onClick = onOpenBatterySettings,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder)
        ) {
            Icon(Icons.Default.Bolt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Optimización de batería (evitar cortes)")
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionModeSelectorCard(
    isDirectVpnMode: Boolean,
    onSelectDirectMode: () -> Unit,
    onSelectHubMode: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Modo de conexión",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = isDirectVpnMode,
                    onClick = onSelectDirectMode,
                    label = { Text("Directo · Sin servidor") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.WifiTethering,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                FilterChip(
                    selected = !isDirectVpnMode,
                    onClick = onSelectHubMode,
                    label = { Text("Hub Docker · HTTPS + Relay") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
            Text(
                text = if (isDirectVpnMode) {
                    "Solo Hotspot + VPN local (169.254.88.1:8080). Sin Docker, sin dominio y 0 MB de datos."
                } else {
                    "Dominio propio, HTTPS, respaldo por datos móviles, modo sigilo 404 y hasta 5 móviles."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionsHealthCard(
    items: List<PermissionCheckItem>,
    showOnlyMissing: Boolean,
    onAction: (PermissionAction) -> Unit
) {
    val missingItems = remember(items) { items.filter { !it.isGranted } }
    val allGranted = missingItems.isEmpty()
    val grantedCount = items.size - missingItems.size
    var expanded by rememberSaveable(allGranted) { mutableStateOf(!allGranted) }
    val displayedItems = if (showOnlyMissing) missingItems else items

    if (showOnlyMissing && allGranted) return

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (allGranted) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
            } else {
                TeslaSemanticColors.warning.copy(alpha = 0.7f)
            }
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !showOnlyMissing) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (allGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (allGranted) MaterialTheme.colorScheme.secondary else TeslaSemanticColors.warning
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (allGranted) {
                            "Todos los permisos activos ($grantedCount/${items.size})"
                        } else {
                            "Permisos pendientes (${missingItems.size})"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (allGranted) {
                            "Tu móvil está listo para proyectar sin cortes."
                        } else {
                            "Activa los elementos marcados para que la app funcione correctamente."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!showOnlyMissing) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (expanded) "Contraer" else "Expandir"
                    )
                }
            }

            AnimatedVisibility(visible = showOnlyMissing || expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    displayedItems.forEach { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                item.isGranted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                item.severity == PermissionSeverity.REQUIRED -> TeslaSemanticColors.dangerContainer
                                else -> TeslaSemanticColors.warningContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (item.isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = when {
                                        item.isGranted -> MaterialTheme.colorScheme.secondary
                                        item.severity == PermissionSeverity.REQUIRED -> MaterialTheme.colorScheme.error
                                        else -> TeslaSemanticColors.warning
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!item.isGranted) {
                                    Button(
                                        onClick = { onAction(item.action) },
                                        modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(item.actionLabel)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectVpnModeCard(
    state: ProjectionState,
    directVpnUrl: String,
    onVirtualIpChanged: (String) -> Unit,
    onToggleLocalOnly: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Modo Directo (Sin servidor)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (state.isVpnActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = if (state.isVpnActive) "VPN activa" else "En espera",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isVpnActive) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Dirección fija para guardar en favoritos del Tesla:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCopyUrl(directVpnUrl) },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = directVpnUrl,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copiar URL")
                }
            }

            Text(
                text = "IP virtual local",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TeslaDnsVpnService.VIRTUAL_IP_PRESETS.take(2).forEach { preset ->
                    FilterChip(
                        selected = state.virtualTunnelIp == preset.ip,
                        onClick = { onVirtualIpChanged(preset.ip) },
                        label = { Text(preset.label) }
                    )
                }
            }

            MethodToggleRow(
                title = "Solo clientes Wi-Fi locales",
                subtitle = "Bloquea conexiones externas fuera de tu Hotspot Wi-Fi.",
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

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (!state.isHubConfigured) {
                TeslaSemanticColors.warning.copy(alpha = 0.7f)
            } else {
                TeslaSemanticColors.cardBorder
            }
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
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
                        MaterialTheme.colorScheme.primary
                    } else {
                        TeslaSemanticColors.warning
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.isHubConfigured) "Servidor Hub configurado" else "Configura tu Hub Docker",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (state.isHubConfigured) {
                            configuredHost.ifBlank { state.relayServerUrl }
                        } else {
                            "Introduce solo la URL pública y el RELAY_TOKEN de tu servidor"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Contraer" else "Expandir"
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
                        label = { Text("URL de tu Hub HTTPS") },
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
                        label = { Text("Token del Hub (RELAY_TOKEN)") },
                        placeholder = { Text("El mismo RELAY_TOKEN de tu .env") },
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
                            shape = RoundedCornerShape(12.dp),
                            color = if (ok) MaterialTheme.colorScheme.secondaryContainer else TeslaSemanticColors.dangerContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ok) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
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
                            modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (isTesting) "Probando..." else "Probar conexión")
                        }

                        Button(
                            onClick = {
                                onApplyRelayConfig()
                                if (state.relayServerUrl.isNotBlank() && state.relayAuthToken.isNotBlank()) {
                                    expanded = false
                                }
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp)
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
    val activeSummaryLabel = when (state.connectionMode) {
        ConnectionMode.HYBRID_LOCAL_FIRST -> "Activo: Local 0 MB + Respaldo Relay"
        ConnectionMode.CLOUDFLARE_DDNS_LOCAL -> "Activo: Solo Local (0 MB)"
        ConnectionMode.REVERSE_RELAY -> "Activo: Solo Relay (consume datos)"
        ConnectionMode.LEGACY_VPN_TUNNEL -> "Activo: Modo Local"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Conexión con el coche",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = activeSummaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            MethodToggleRow(
                title = "Modo Local Wi-Fi (0 MB datos)",
                subtitle = "Usa tu Hotspot Wi-Fi automáticamente sin consumir datos móviles en el vídeo.",
                checked = state.isLocalMethodEnabled,
                onCheckedChange = onToggleLocalMethod
            )

            MethodToggleRow(
                title = "Respaldo por Relay (consume datos)",
                subtitle = "Mantiene Android Auto conectado aunque subas al coche sin encender el Hotspot.",
                checked = state.isRelayMethodEnabled,
                onCheckedChange = onToggleRelayMethod
            )

            if (state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST) {
                MethodToggleRow(
                    title = "Cambiar automáticamente a Local (0 MB)",
                    subtitle = if (state.autoSwitchToLocal) {
                        "Si empiezas por datos y detecta tu Hotspot, salta solo a 0 MB."
                    } else {
                        "Muestra un aviso en la pantalla del Tesla antes de cambiar a Local."
                    },
                    checked = state.autoSwitchToLocal,
                    onCheckedChange = onToggleAutoSwitchToLocal
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadUnitAutomationCard(
    state: ProjectionState,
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

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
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
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = if (state.isAccessibilityServiceEnabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = "Automatización AA y Hotspot",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (state.isAccessibilityServiceEnabled) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        TeslaSemanticColors.warningContainer
                    }
                ) {
                    Text(
                        text = if (state.isAccessibilityServiceEnabled) "Activa" else "Inactiva",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (state.isAccessibilityServiceEnabled) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            TeslaSemanticColors.onWarningContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            MethodToggleRow(
                title = "Auto-iniciar y detener servidor de AA",
                subtitle = "Enciende el servidor de la unidad principal al conectar al Tesla y lo detiene al salir.",
                checked = state.autoManageAaHeadUnit,
                onCheckedChange = onToggleAutoManageAa
            )

            MethodToggleRow(
                title = "Auto-encender y apagar Hotspot Wi-Fi",
                subtitle = "Enciende el Punto de acceso al subir al coche y lo apaga al desconectar.",
                checked = state.autoManageHotspot,
                onCheckedChange = onToggleAutoManageHotspot
            )

            if (state.headUnitAutomationStatus.isNotBlank()) {
                Text(
                    text = state.headUnitAutomationStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (!state.isAccessibilityServiceEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = TeslaSemanticColors.warningContainer,
                    border = BorderStroke(1.dp, TeslaSemanticColors.warning.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "Solo requiere permiso 1 vez (Android 13+):\n" +
                            "1) Pulsa «Info de app» → menú ⋮ arriba derecha → «Permitir ajustes restringidos».\n" +
                            "2) Pulsa «Activar Accesibilidad» y enciende «Tesla AA · Auto Head Unit y Hotspot».",
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaSemanticColors.onWarningContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenAccessibilitySettings,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Activar Accesibilidad")
                    }
                    OutlinedButton(
                        onClick = onOpenAppInfoSettings,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Info de app")
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showManualTests = !showManualTests }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Probar manualmente",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (showManualTests) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                AnimatedVisibility(visible = showManualTests) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTestStartAa,
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Iniciar AA")
                        }
                        OutlinedButton(
                            onClick = onTestStopAa,
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Detener AA")
                        }
                        OutlinedButton(
                            onClick = onTestEnableHotspot,
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.WifiTethering, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Hotspot ON")
                        }
                        OutlinedButton(
                            onClick = onTestDisableHotspot,
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Hotspot OFF")
                        }
                    }
                }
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

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Avanzado y diagnóstico",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Estado del servidor Hub, certificado wildcard, fuente y métricas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Contraer avanzado" else "Expandir avanzado",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                    if (!state.isDirectVpnMode) {
                        val (_, relayColor) = syncHealthColors(
                            if (state.isRelayConnected) SyncHealth.CONNECTED else state.relayHealth
                        )
                        MetricRow("Servidor Hub", state.relayStatus)
                        Text(
                            text = carrierIp?.let { "IP móvil 4G/5G: $it" }
                                ?: "IP móvil 4G/5G: sin detectar (usando Wi-Fi)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (carrierIp != null) MaterialTheme.colorScheme.secondary else relayColor
                        )

                        val (_, ddnsColor) = syncHealthColors(state.ddnsHealth)
                        Text(
                            text = "Subdominio local: ${state.customDomain} • ${state.ddnsStatus}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.ddnsHealth == SyncHealth.IDLE) MaterialTheme.colorScheme.onSurfaceVariant else ddnsColor
                        )

                        state.certificateInfo?.let { cert ->
                            val dateText = remember(cert.expiresAtMs) {
                                SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(cert.expiresAtMs))
                            }
                            Text(
                                text = "Certificado TLS: ${cert.subjectCn} • Expira $dateText (${cert.daysRemaining} días)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Sincronizar Hub ahora")
                        }

                        HorizontalDivider(color = TeslaSemanticColors.borderSubtle)
                    }

                    Text(
                        text = "Fuente de vídeo",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = state.videoSourceMode == VideoSourceMode.ANDROID_AUTO_AAP,
                            onClick = { onSelectVideoMode(VideoSourceMode.ANDROID_AUTO_AAP) },
                            label = { Text("Android Auto") }
                        )
                        FilterChip(
                            selected = state.videoSourceMode == VideoSourceMode.TEST_PATTERN,
                            onClick = { onSelectVideoMode(VideoSourceMode.TEST_PATTERN) },
                            label = { Text("Patrón H.264 (Prueba)") }
                        )
                    }

                    MethodToggleRow(
                        title = "Solo clientes Wi-Fi locales",
                        subtitle = "Bloquea conexiones entrantes fuera del Hotspot Wi-Fi.",
                        checked = state.localClientsOnly,
                        onCheckedChange = onToggleLocalOnly
                    )

                    HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                    MetricRow(
                        "Clientes Video / Audio / Input",
                        "${state.connectedVideoClients} / ${state.connectedAudioClients} / ${state.connectedInputClients}"
                    )
                    MetricRow(
                        "Resolución / Códec",
                        "${state.streamConfig.activeWidth}×${state.streamConfig.activeHeight} (${state.displayDpi} DPI) • ${state.streamConfig.codecProfile}"
                    )
                    MetricRow(
                        "Rendimiento",
                        String.format(Locale.US, "%.1f fps • %d kbps", state.currentFps, state.currentBitrateKbps)
                    )
                    MetricRow("Frames H.264", "${state.encodedFramesCount}")
                    val inputSummary = state.lastMediaKeyCommand?.let { "MEDIA $it" }
                        ?: state.lastTouchEvent?.let { touch ->
                            val p = touch.pointers.firstOrNull()
                            if (p != null) {
                                "${touch.action.name} (${p.toPixelX(state.streamConfig.width, state.streamConfig.marginWidth)}, ${p.toPixelY(state.streamConfig.height, state.streamConfig.marginHeight)})"
                            } else {
                                touch.action.name
                            }
                        } ?: "Sin eventos"
                    MetricRow("Último control", inputSummary)

                    if (!state.isDirectVpnMode) {
                        HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

                        OutlinedTextField(
                            value = state.relayServerUrl,
                            onValueChange = onRelayUrlChanged,
                            label = { Text("URL del Hub HTTPS") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.relayAuthToken,
                            onValueChange = onRelayTokenChanged,
                            label = { Text("Token del Hub (RELAY_TOKEN)") },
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
                                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Restaurar token integrado")
                                }
                            }
                            Button(
                                onClick = onApplyRelayConfig,
                                modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Guardar config")
                            }
                        }
                        Text(
                            text = "Sala de este móvil: ${state.relayRoomId.take(8)}…",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveBadgesRow(state: ProjectionState) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (state.isRunning) {
            val connected = state.connectedVideoClients > 0
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (connected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                Text(
                    text = if (connected) "Tesla conectado" else "Esperando Tesla",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (connected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        if (state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST && state.connectedVideoClients > 0) {
            val isLocalActive = state.localVideoClients > 0
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isLocalActive) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    TeslaSemanticColors.warningContainer
                }
            ) {
                Text(
                    text = if (isLocalActive) "Local 0 MB (Wi-Fi)" else "Relay (Datos)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isLocalActive) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        TeslaSemanticColors.onWarningContainer
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        val relayBadgeMode = state.connectionMode == ConnectionMode.REVERSE_RELAY ||
            state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST
        if (relayBadgeMode && state.isRelayConnected) {
            val (bg, fg) = syncHealthColors(SyncHealth.CONNECTED)
            Surface(shape = RoundedCornerShape(999.dp), color = bg) {
                Text(
                    text = "Online",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            state.relayPairCode?.takeIf { it.length == 6 }?.let { pairCode ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Código: ${pairCode.take(3)} ${pairCode.drop(3)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            if (state.pairedViewerDevices.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${state.pairedViewerDevices.size} autorizado(s)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        if (state.isMicRecording) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "Mic activo",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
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

    val mins = remainingSec / 60L
    val secs = remainingSec % 60L
    val countdown = String.format(Locale.US, "%d:%02d", mins, secs)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    ) {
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
                        text = "Ventana de vinculación abierta",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Escribe este código de 1 uso en $primaryUrl (caduca en $countdown)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = countdown,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Text(
                    text = if (code.length == 6) "${code.take(3)} ${code.drop(3)}" else code,
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cerrar ventana", fontWeight = FontWeight.SemiBold)
                }
                androidx.compose.material3.TextButton(
                    onClick = onNewCode,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Otro código")
                }
            }
        }
    }
}

@Composable
private fun syncHealthColors(health: SyncHealth): Pair<Color, Color> = when (health) {
    SyncHealth.CONNECTED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    SyncHealth.SYNCING -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    SyncHealth.WARNING -> TeslaSemanticColors.warningContainer to TeslaSemanticColors.onWarningContainer
    SyncHealth.ERROR -> TeslaSemanticColors.dangerContainer to TeslaSemanticColors.onDangerContainer
    SyncHealth.IDLE -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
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
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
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
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Coches autorizados (${state.pairedViewerDevices.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (state.isRelayConnected && state.relayPairCode != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${state.relayPairCode.take(3)} ${state.relayPairCode.drop(3)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (state.pairedViewerDevices.isEmpty()) {
                Text(
                    text = "Ningún coche vinculado todavía. Cuando subas al Tesla, pulsa «Vincular nuevo coche» e introduce el código temporal de 6 dígitos una sola vez.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                var pendingRevokeDevice by remember { mutableStateOf<PairedViewerDevice?>(null) }
                var confirmRevokeAll by remember { mutableStateOf(false) }

                pendingRevokeDevice?.let { devToRevoke ->
                    AlertDialog(
                        onDismissRequest = { pendingRevokeDevice = null },
                        title = { Text("¿Desvincular navegador?") },
                        text = {
                            Text("El navegador «${devToRevoke.label}» dejará de conectarse a este teléfono hasta que vuelvas a vincularlo con un código temporal de 6 dígitos.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onRevokeDevice(devToRevoke.id)
                                    pendingRevokeDevice = null
                                }
                            ) {
                                Text("Desvincular", color = MaterialTheme.colorScheme.error)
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
                        title = { Text("¿Revocar todos los coches?") },
                        text = {
                            Text("Todos los navegadores vinculados a este teléfono perderán el acceso y tendrás que volver a emparejarlos.")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onRevokeAllDevices()
                                    confirmRevokeAll = false
                                }
                            ) {
                                Text("Revocar todos", color = MaterialTheme.colorScheme.error)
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
                        color = MaterialTheme.colorScheme.surfaceVariant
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
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (device.location.isNotBlank()) {
                                    Text(
                                        text = device.location,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { pendingRevokeDevice = device },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Revocar")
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
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Security, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vincular nuevo coche (2 min)")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onClosePairWindow,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Cerrar ventana")
                                }
                            }
                        }
                        if (state.pairedViewerDevices.size > 1) {
                            OutlinedButton(
                                onClick = { confirmRevokeAll = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.LinkOff, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Revocar todos")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(isRunning: Boolean) {
    val bgColor = if (isRunning) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val dotColor = if (isRunning) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val haloScale: Float
    val haloAlpha: Float
    if (isRunning) {
        val pulse = rememberInfiniteTransition(label = "StatusDotPulse")
        val p by pulse.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing)
            ),
            label = "StatusDotFraction"
        )
        haloScale = 1f + p * 1.15f
        haloAlpha = (1f - p) * 0.55f
    } else {
        haloScale = 1f
        haloAlpha = 0f
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isRunning) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .graphicsLayer {
                                scaleX = haloScale
                                scaleY = haloScale
                                alpha = haloAlpha
                            }
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = if (isRunning) "ACTIVO" else "LISTO",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isRunning) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplayAndVoiceCard(
    state: ProjectionState,
    onSelectResolution: (VideoResolutionPreset) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectDpi: (Int) -> Unit,
    onSelectNightMode: (NightModeSetting) -> Unit,
    onToggleMicrophone: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Pantalla y Voz",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "Resolución Android Auto",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VideoResolutionPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = state.videoResolution == preset,
                        onClick = { onSelectResolution(preset) },
                        label = { Text(preset.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }

            Text(
                text = "Fluidez y Escala (DPI)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(60, 30).forEach { fps ->
                    FilterChip(
                        selected = state.targetFps == fps,
                        onClick = { onSelectFps(fps) },
                        label = { Text("$fps FPS") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
                listOf(120, 160, 200, 240).forEach { dpi ->
                    FilterChip(
                        selected = state.displayDpi == dpi,
                        onClick = { onSelectDpi(dpi) },
                        label = { Text("$dpi DPI") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    )
                }
            }

            Text(
                text = "La relación de aspecto se adapta automáticamente a la ventana del navegador del Tesla.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tema Android Auto",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (state.isRunning) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (state.isNightModeActive) "Noche" else "Día",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = state.nightModeSetting == NightModeSetting.AUTO_TESLA,
                    onClick = { onSelectNightMode(NightModeSetting.AUTO_TESLA) },
                    label = { Text("Auto (Tesla)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                FilterChip(
                    selected = state.nightModeSetting == NightModeSetting.DAY,
                    onClick = { onSelectNightMode(NightModeSetting.DAY) },
                    label = { Text("Día") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                FilterChip(
                    selected = state.nightModeSetting == NightModeSetting.NIGHT,
                    onClick = { onSelectNightMode(NightModeSetting.NIGHT) },
                    label = { Text("Noche") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = if (state.microphoneEnabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Column {
                        Text(
                            text = "Micrófono Asistente («Hey Google»)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Envía voz 16 kHz desde el móvil por Canal 7 AAP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = state.microphoneEnabled,
                    onCheckedChange = onToggleMicrophone
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioAndBluetoothCard(
    state: ProjectionState,
    hasBtConnectPermission: Boolean,
    onSelectAudioMode: (AudioRoutingMode) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onToggleAutoStop: (Boolean) -> Unit,
    onSelectBluetoothFilter: (String) -> Unit,
    onRequestBluetoothPermission: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TeslaSemanticColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Audio y Bluetooth",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = state.audioRoutingMode == AudioRoutingMode.BROWSER_WEBSOCKET,
                    onClick = { onSelectAudioMode(AudioRoutingMode.BROWSER_WEBSOCKET) },
                    label = { Text("Navegador Web (PCM)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                FilterChip(
                    selected = state.audioRoutingMode == AudioRoutingMode.NATIVE_BLUETOOTH,
                    onClick = { onSelectAudioMode(AudioRoutingMode.NATIVE_BLUETOOTH) },
                    label = { Text("Bluetooth Coche") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
            }

            HorizontalDivider(color = TeslaSemanticColors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BluetoothConnected,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Auto-iniciar al conectar al Tesla",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Solo con audio Bluetooth clásico del coche (ignora llave BLE); si el navegador no se conecta en 3 min, se apaga solo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = state.autoStartOnBluetooth,
                    onCheckedChange = onToggleAutoStart
                )
            }

            if (Build.VERSION.SDK_INT >= 36 && !state.isAccessibilityServiceEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = TeslaSemanticColors.warningContainer,
                    border = BorderStroke(1.dp, TeslaSemanticColors.warning.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = TeslaSemanticColors.warning
                        )
                        Text(
                            text = "Activa la «Automatización AA y Hotspot» de abajo para que la app encienda y apague el Hotspot automáticamente.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TeslaSemanticColors.onWarningContainer
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.autoStartOnBluetooth || state.autoStopOnBluetoothDisconnect) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-detener al desconectar del coche",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = state.autoStopOnBluetoothDisconnect,
                            onCheckedChange = onToggleAutoStop
                        )
                    }

                    if (!hasBtConnectPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        OutlinedButton(
                            onClick = onRequestBluetoothPermission,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Permitir elegir dispositivo Bluetooth del Tesla")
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
                            text = "Vehículo Bluetooth objetivo",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = state.targetBluetoothFilter.isBlank(),
                                onClick = { onSelectBluetoothFilter("") },
                                label = { Text("Auto (Tesla / Coche)") }
                            )
                            featuredDevices.forEach { deviceName ->
                                FilterChip(
                                    selected = state.targetBluetoothFilter.equals(deviceName, ignoreCase = true),
                                    onClick = { onSelectBluetoothFilter(deviceName) },
                                    label = { Text(deviceName) }
                                )
                            }
                        }
                        if (state.pairedBluetoothDevices.size > 4) {
                            OutlinedButton(
                                onClick = {
                                    btSearchQuery = ""
                                    showAllBtDevicesDialog = true
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Ver todos los Bluetooth (${state.pairedBluetoothDevices.size})")
                            }
                        }

                        if (showAllBtDevicesDialog) {
                            val filteredDevices = remember(state.pairedBluetoothDevices, btSearchQuery) {
                                val q = btSearchQuery.trim()
                                if (q.isEmpty()) {
                                    state.pairedBluetoothDevices
                                } else {
                                    state.pairedBluetoothDevices.filter {
                                        it.contains(q, ignoreCase = true)
                                    }
                                }
                            }
                            AlertDialog(
                                onDismissRequest = { showAllBtDevicesDialog = false },
                                title = {
                                    Text(
                                        text = "Elegir vehículo Bluetooth",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = btSearchQuery,
                                            onValueChange = { btSearchQuery = it },
                                            label = { Text("Buscar dispositivo...") },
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
                                                Surface(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable {
                                                            onSelectBluetoothFilter("")
                                                            showAllBtDevicesDialog = false
                                                        },
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceVariant
                                                    }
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
                                                            text = "Auto (solo Tesla / coche)",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        if (selected) {
                                                            Icon(
                                                                imageVector = Icons.Default.CheckCircle,
                                                                contentDescription = "Seleccionado",
                                                                tint = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            items(
                                                items = filteredDevices,
                                                key = { it }
                                            ) { deviceName ->
                                                val selected = state.targetBluetoothFilter.equals(
                                                    deviceName,
                                                    ignoreCase = true
                                                )
                                                Surface(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable {
                                                            onSelectBluetoothFilter(deviceName)
                                                            showAllBtDevicesDialog = false
                                                        },
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceVariant
                                                    }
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
                                                            text = deviceName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        if (selected) {
                                                            Icon(
                                                                imageVector = Icons.Default.CheckCircle,
                                                                contentDescription = "Seleccionado",
                                                                tint = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                }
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium
        )
    }
}
