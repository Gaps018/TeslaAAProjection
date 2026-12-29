package com.tesla.aaprojection.automation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.vpn.TeslaDnsVpnService

enum class PermissionAction {
    REQUEST_VPN,
    OPEN_VPN_SETTINGS,
    REQUEST_NOTIFICATIONS,
    OPEN_BATTERY_SETTINGS,
    REQUEST_BLUETOOTH,
    OPEN_ACCESSIBILITY_SETTINGS,
    REQUEST_MICROPHONE
}

enum class PermissionSeverity {
    REQUIRED,
    RECOMMENDED
}

data class PermissionCheckItem(
    val id: String,
    val title: String,
    val description: String,
    val isGranted: Boolean,
    val severity: PermissionSeverity,
    val action: PermissionAction,
    val actionLabel: String
)

object PermissionStatusChecker {

    fun inspectPermissions(context: Context, state: ProjectionState): List<PermissionCheckItem> {
        val items = mutableListOf<PermissionCheckItem>()

        if (state.isDirectVpnMode) {
            val vpnPrepared = runCatching { VpnService.prepare(context) == null }.getOrDefault(false)
            items.add(
                PermissionCheckItem(
                    id = "vpn_local",
                    title = "VPN Local (IP fija del Tesla)",
                    description = if (vpnPrepared) {
                        "Concedida · Solo afecta a esta app (no toca tus datos ni otras apps)."
                    } else {
                        "Necesaria para exponer ${state.virtualTunnelIp} sin servidor ni Docker."
                    },
                    isGranted = vpnPrepared,
                    severity = PermissionSeverity.REQUIRED,
                    action = PermissionAction.REQUEST_VPN,
                    actionLabel = "Activar"
                )
            )

            val otherVpnActive = runCatching {
                TeslaDnsVpnService.isAnotherVpnActive(context, state.isVpnActive)
            }.getOrDefault(false)
            if (otherVpnActive) {
                items.add(
                    PermissionCheckItem(
                        id = "vpn_conflict",
                        title = "Conflicto: otra VPN activa",
                        description = "Desconecta tu otra VPN (WireGuard, Tailscale, etc.) para usar el Modo Directo, o cambia al Modo Hub Docker.",
                        isGranted = false,
                        severity = PermissionSeverity.REQUIRED,
                        action = PermissionAction.OPEN_VPN_SETTINGS,
                        actionLabel = "Abrir VPN"
                    )
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            items.add(
                PermissionCheckItem(
                    id = "notifications",
                    title = "Notificaciones del servicio",
                    description = "Mantiene el estado de la proyección visible y el botón Detener.",
                    isGranted = notifGranted,
                    severity = PermissionSeverity.REQUIRED,
                    action = PermissionAction.REQUEST_NOTIFICATIONS,
                    actionLabel = "Permitir"
                )
            )
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryUnrestricted = runCatching {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
        items.add(
            PermissionCheckItem(
                id = "battery",
                title = "Batería sin restricciones",
                description = "Evita que Android cierre el servidor al bloquear la pantalla.",
                isGranted = batteryUnrestricted,
                severity = PermissionSeverity.RECOMMENDED,
                action = PermissionAction.OPEN_BATTERY_SETTINGS,
                actionLabel = "Configurar"
            )
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (state.autoStartOnBluetooth || state.autoStopOnBluetoothDisconnect)
        ) {
            val btGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
            items.add(
                PermissionCheckItem(
                    id = "bluetooth",
                    title = "Bluetooth (dispositivos cercanos)",
                    description = "Necesario para arrancar y detener automáticamente con tu Tesla.",
                    isGranted = btGranted,
                    severity = PermissionSeverity.RECOMMENDED,
                    action = PermissionAction.REQUEST_BLUETOOTH,
                    actionLabel = "Permitir"
                )
            )
        }

        if (state.autoManageAaHeadUnit || state.autoManageHotspot) {
            val accEnabled = HeadUnitAccessibilityService.isServiceEnabled(context)
            items.add(
                PermissionCheckItem(
                    id = "accessibility",
                    title = "Accesibilidad (Auto AA y Hotspot)",
                    description = "Enciende y apaga el Hotspot y el servidor de Android Auto sin pasos manuales.",
                    isGranted = accEnabled,
                    severity = PermissionSeverity.RECOMMENDED,
                    action = PermissionAction.OPEN_ACCESSIBILITY_SETTINGS,
                    actionLabel = "Activar"
                )
            )
        }

        if (state.microphoneEnabled) {
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            items.add(
                PermissionCheckItem(
                    id = "microphone",
                    title = "Micrófono",
                    description = "Activaste el micrófono para comandos de voz en Android Auto.",
                    isGranted = micGranted,
                    severity = PermissionSeverity.REQUIRED,
                    action = PermissionAction.REQUEST_MICROPHONE,
                    actionLabel = "Permitir"
                )
            )
        }

        return items
    }

    fun computeMissingCount(items: List<PermissionCheckItem>): Int =
        items.count { !it.isGranted }
}
