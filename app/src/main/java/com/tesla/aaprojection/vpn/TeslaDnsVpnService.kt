package com.tesla.aaprojection.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.tesla.aaprojection.TeslaProjectionApp
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.server.service.ProjectionForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream

enum class VirtualIpSafety {
    IANA_UNROUTABLE_SAFE,
    PUBLIC_ROUTABLE_EXTERNAL,
    PRIVATE_BLOCKED_BY_TESLA,
    INVALID
}

data class VirtualIpPreset(
    val ip: String,
    val label: String,
    val note: String,
    val safety: VirtualIpSafety
)

/**
 * Virtual IP Local Tunnel [VpnService] (non-root, zero external traffic interception).
 *
 * Assigns a fixed, non-RFC1918 IPv4 `/32` address (e.g. `198.18.0.1`) to `tun0` WITHOUT adding
 * a default route (`0.0.0.0/0`) or DNS override (`addDnsServer`). Regular mobile internet and DNS
 * continue flowing untouched, while Hotspot traffic addressed from the Tesla browser to this fixed
 * IP is delivered by the Linux kernel's `table local` directly to Ktor (`0.0.0.0:8080` / `:8443`).
 */
class TeslaDnsVpnService : VpnService() {

    private val vpnScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var vpnInterface: ParcelFileDescriptor? = null
    private var tunnelLoopJob: Job? = null

    @Volatile
    private var activeVirtualIp: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_VPN -> {
                stopVpnTunnel()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_VPN, null -> {
                val appState = (application as? TeslaProjectionApp)?.container?.projectionState?.value
                val candidateIp = intent?.getStringExtra(EXTRA_VIRTUAL_IP)?.trim()
                    ?: appState?.virtualTunnelIp?.trim()
                    ?: ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP
                val targetIp = if (isUsableTunnelIp(candidateIp)) {
                    candidateIp
                } else {
                    ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP
                }

                startVirtualIpTunnel(targetIp)
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        stopVpnTunnel()
        vpnScope.cancel()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopVpnTunnel()
        stopSelf()
        super.onRevoke()
    }

    private fun startVirtualIpTunnel(virtualIp: String) {
        if (vpnInterface != null) {
            if (activeVirtualIp == virtualIp) {
                refreshAppEndpoints()
                return
            }
            stopVpnTunnel(updateState = false)
        }

        val tun = establishVirtualIpTunnel(virtualIp) ?: run {
            stopVpnTunnel()
            stopSelf()
            return
        }
        activeVirtualIp = virtualIp

        (application as? TeslaProjectionApp)?.container?.updateState { state ->
            state.copy(
                isVpnActive = true,
                endpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort)
            )
        }
        notifyRunningServiceEndpoints()

        tunnelLoopJob = vpnScope.launch {
            drainTunLoop(tun)
        }
    }

    private fun establishVirtualIpTunnel(virtualIp: String): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("Tesla AA Tunnel ($virtualIp)")
            .addAddress(virtualIp, 32)
            .addRoute(virtualIp, 32)
            .setMtu(1500)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        return runCatching { builder.establish() }.getOrNull()?.also { vpnInterface = it }
    }

    private fun drainTunLoop(tun: ParcelFileDescriptor) {
        val inputStream = FileInputStream(tun.fileDescriptor)
        val packetBuffer = ByteArray(4096)

        try {
            while (vpnScope.isActive && vpnInterface != null) {
                val length = inputStream.read(packetBuffer)
                if (length < 0) break
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // TUN fd closed cleanly during teardown
        }
    }

    private fun stopVpnTunnel(updateState: Boolean = true) {
        tunnelLoopJob?.cancel()
        tunnelLoopJob = null
        activeVirtualIp = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        if (updateState) {
            (application as? TeslaProjectionApp)?.container?.updateState { state ->
                state.copy(
                    isVpnActive = false,
                    endpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort)
                )
            }
            notifyRunningServiceEndpoints()
        }
    }

    private fun refreshAppEndpoints() {
        (application as? TeslaProjectionApp)?.container?.updateState { state ->
            state.copy(endpoints = NetworkAddressResolver.resolveEndpoints(state.serverPort))
        }
        notifyRunningServiceEndpoints()
    }

    private fun notifyRunningServiceEndpoints() {
        val app = application as? TeslaProjectionApp ?: return
        if (app.container.projectionState.value.isRunning) {
            runCatching {
                startService(
                    Intent(this, ProjectionForegroundService::class.java).apply {
                        action = ProjectionForegroundService.ACTION_REFRESH_NETWORK
                    }
                )
            }
        }
    }

    companion object {
        const val ACTION_START_VPN = "com.tesla.aaprojection.action.START_VPN"
        const val ACTION_STOP_VPN = "com.tesla.aaprojection.action.STOP_VPN"
        const val EXTRA_VIRTUAL_IP = "extra_virtual_ip"

        val VIRTUAL_IP_PRESETS: List<VirtualIpPreset> = listOf(
            VirtualIpPreset(
                ip = "198.18.0.1",
                label = "198.18.0.1 (IANA)",
                note = "Reservada IANA · 0% riesgo internet (probar 1.º)",
                safety = VirtualIpSafety.IANA_UNROUTABLE_SAFE
            ),
            VirtualIpPreset(
                ip = "203.0.113.1",
                label = "203.0.113.1 (TEST-NET)",
                note = "Reservada IANA · 0% riesgo internet",
                safety = VirtualIpSafety.IANA_UNROUTABLE_SAFE
            ),
            VirtualIpPreset(
                ip = "100.127.254.1",
                label = "100.127.254.1 (CGNAT)",
                note = "No enrutable en internet",
                safety = VirtualIpSafety.IANA_UNROUTABLE_SAFE
            ),
            VirtualIpPreset(
                ip = "9.9.0.1",
                label = "9.9.0.1 (Compat.)",
                note = "Alta compatibilidad Tesla (añadir registro CAA)",
                safety = VirtualIpSafety.PUBLIC_ROUTABLE_EXTERNAL
            )
        )

        fun start(context: Context, virtualIp: String) {
            val intent = Intent(context, TeslaDnsVpnService::class.java).apply {
                action = ACTION_START_VPN
                putExtra(EXTRA_VIRTUAL_IP, virtualIp.trim())
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TeslaDnsVpnService::class.java).apply {
                action = ACTION_STOP_VPN
            }
            context.startService(intent)
        }

        fun classifyVirtualIp(ip: String): VirtualIpSafety {
            val o = NetworkAddressResolver.parseIpv4Octets(ip) ?: return VirtualIpSafety.INVALID
            if (o[0] == 0 || o[0] == 127 || (o[0] == 169 && o[1] == 254) || o[0] >= 224) {
                return VirtualIpSafety.INVALID
            }
            if (NetworkAddressResolver.isRfc1918Private(ip)) {
                return VirtualIpSafety.PRIVATE_BLOCKED_BY_TESLA
            }
            val isBenchmarking = o[0] == 198 && (o[1] == 18 || o[1] == 19)
            val isTestNet1 = o[0] == 192 && o[1] == 0 && o[2] == 2
            val isTestNet2 = o[0] == 198 && o[1] == 51 && o[2] == 100
            val isTestNet3 = o[0] == 203 && o[1] == 0 && o[2] == 113
            val isCgnat = o[0] == 100 && o[1] in 64..127
            return if (isBenchmarking || isTestNet1 || isTestNet2 || isTestNet3 || isCgnat) {
                VirtualIpSafety.IANA_UNROUTABLE_SAFE
            } else {
                VirtualIpSafety.PUBLIC_ROUTABLE_EXTERNAL
            }
        }

        fun isUsableTunnelIp(ip: String): Boolean {
            val safety = classifyVirtualIp(ip)
            return safety == VirtualIpSafety.IANA_UNROUTABLE_SAFE ||
                safety == VirtualIpSafety.PUBLIC_ROUTABLE_EXTERNAL
        }
    }
}
