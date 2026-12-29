package com.tesla.aaprojection.automation

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.tesla.aaprojection.BuildConfig
import com.tesla.aaprojection.domain.model.AudioRoutingMode
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.VideoResolutionPreset
import com.tesla.aaprojection.domain.model.VideoSourceMode
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import com.tesla.aaprojection.server.RelayWireCodec
import java.security.MessageDigest

data class PreconfiguredConnectionResolution(
    val connectionMode: ConnectionMode,
    val relayServerUrl: String,
    val relayAuthToken: String,
    val relayViewerPin: String,
    val localDomain: String = ProjectionState.DEFAULT_DOMAIN,
    val appliedFingerprint: String,
    val didApplyPreconfig: Boolean
)

/**
 * Lightweight SharedPreferences persistence for automotive configuration, custom domain,
 * Cloudflare DDNS, reverse relay, virtual IP tunnel, video/audio preferences, and Bluetooth triggers.
 */
object ProjectionPreferences {

    private const val PREFS_NAME = "tesla_projection_prefs"
    private const val KEY_VIDEO_SOURCE_MODE = "video_source_mode"
    private const val KEY_AUDIO_ROUTING_MODE = "audio_routing_mode"
    private const val KEY_NIGHT_MODE_SETTING = "night_mode_setting"
    private const val KEY_CUSTOM_DOMAIN = "custom_domain"
    private const val KEY_VIRTUAL_TUNNEL_IP = "virtual_tunnel_ip"
    private const val KEY_AUTO_START_VPN = "auto_start_vpn_with_projection"
    private const val KEY_CONNECTION_MODE = "connection_mode"
    private const val KEY_CF_API_TOKEN = "cloudflare_api_token"
    private const val KEY_CF_ZONE_ID = "cloudflare_zone_id"
    private const val KEY_CF_AUTO_SYNC = "cloudflare_auto_sync"
    private const val KEY_RELAY_SERVER_URL = "relay_server_url"
    private const val KEY_RELAY_AUTH_TOKEN = "relay_auth_token"
    private const val KEY_RELAY_VIEWER_PIN = "relay_viewer_pin"
    private const val KEY_RELAY_ROOM_ID = "relay_room_id"
    private const val KEY_RELAY_ROOM_SECRET = "relay_room_secret"
    private const val KEY_PRECONFIG_FINGERPRINT = "applied_preconfig_fingerprint"
    private const val KEY_AUTO_SWITCH_TO_LOCAL = "auto_switch_to_local"
    private const val KEY_CERT_AUTO_RENEW = "cert_auto_renew_enabled"
    private const val KEY_LAST_CERT_RENEW_ATTEMPT_MS = "last_cert_renew_attempt_ms"
    private const val KEY_AUTO_MANAGE_AA_HEAD_UNIT = "auto_manage_aa_head_unit"
    private const val KEY_AUTO_MANAGE_HOTSPOT = "auto_manage_hotspot"
    private const val KEY_LOCAL_CLIENTS_ONLY = "local_clients_only"
    private const val KEY_VIDEO_RESOLUTION = "video_resolution"
    private const val KEY_TARGET_FPS = "target_fps"
    private const val KEY_DISPLAY_DPI = "display_dpi"
    private const val KEY_MICROPHONE_ENABLED = "microphone_enabled"
    private const val KEY_AUTO_START_BT = "auto_start_on_bluetooth"
    private const val KEY_AUTO_STOP_BT = "auto_stop_on_bluetooth_disconnect"
    private const val KEY_BT_FILTER = "target_bluetooth_filter"
    private const val KEY_LAST_VIEWPORT_WIDTH = "last_viewport_width"
    private const val KEY_LAST_VIEWPORT_HEIGHT = "last_viewport_height"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun computePreconfigFingerprint(
        url: String,
        token: String,
        pin: String,
        localDomain: String = ProjectionState.DEFAULT_DOMAIN,
        cfApiToken: String = ""
    ): String {
        val payload = "v2|${url.trim()}|${token.trim()}|${pin.trim()}|${localDomain.trim().lowercase()}|${cfApiToken.trim().isNotEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun resolvePreconfiguredConnection(
        sdkInt: Int,
        savedMode: ConnectionMode?,
        savedRelayUrl: String,
        savedRelayToken: String,
        savedRelayPin: String,
        savedFingerprint: String,
        buildRelayUrl: String,
        buildRelayToken: String,
        buildRelayPin: String,
        savedLocalDomain: String = "",
        buildLocalDomain: String = ProjectionState.DEFAULT_DOMAIN,
        buildCfApiToken: String = ""
    ): PreconfiguredConnectionResolution {
        val cleanBuildUrl = buildRelayUrl.trim()
        val cleanBuildToken = buildRelayToken.trim()
        val cleanBuildPin = buildRelayPin.trim()
        val cleanBuildLocalDomain = buildLocalDomain.trim().ifBlank { ProjectionState.DEFAULT_DOMAIN }

        if (cleanBuildToken.isNotEmpty()) {
            val targetFingerprint = computePreconfigFingerprint(
                url = cleanBuildUrl,
                token = cleanBuildToken,
                pin = cleanBuildPin,
                localDomain = cleanBuildLocalDomain,
                cfApiToken = buildCfApiToken
            )
            if (savedFingerprint != targetFingerprint) {
                return PreconfiguredConnectionResolution(
                    connectionMode = ConnectionMode.HYBRID_LOCAL_FIRST,
                    relayServerUrl = cleanBuildUrl,
                    relayAuthToken = cleanBuildToken,
                    relayViewerPin = cleanBuildPin,
                    localDomain = cleanBuildLocalDomain,
                    appliedFingerprint = targetFingerprint,
                    didApplyPreconfig = true
                )
            }
        }

        val resolvedMode = savedMode ?: if (cleanBuildToken.isNotEmpty()) {
            ConnectionMode.HYBRID_LOCAL_FIRST
        } else {
            ConnectionMode.LEGACY_VPN_TUNNEL
        }

        val relayHost = RelayWireCodec.normalizeRelayPhoneUri(cleanBuildUrl)?.host?.lowercase()
        val trimmedSavedDomain = savedLocalDomain.trim()
        val resolvedLocalDomain = if (
            trimmedSavedDomain.isEmpty() ||
            (resolvedMode == ConnectionMode.HYBRID_LOCAL_FIRST &&
                relayHost != null &&
                trimmedSavedDomain.equals(relayHost, ignoreCase = true))
        ) {
            cleanBuildLocalDomain
        } else {
            trimmedSavedDomain
        }

        return PreconfiguredConnectionResolution(
            connectionMode = resolvedMode,
            relayServerUrl = savedRelayUrl.trim().ifBlank { cleanBuildUrl },
            relayAuthToken = savedRelayToken.trim(),
            relayViewerPin = savedRelayPin.trim(),
            localDomain = resolvedLocalDomain,
            appliedFingerprint = savedFingerprint,
            didApplyPreconfig = false
        )
    }

    fun loadInitialState(context: Context): ProjectionState {
        val p = prefs(context)
        val savedMode = p.getString(KEY_CONNECTION_MODE, null)
            ?.let { runCatching { ConnectionMode.valueOf(it) }.getOrNull() }
        val savedCustomDomain = p.getString(KEY_CUSTOM_DOMAIN, "").orEmpty()

        val resolutionConfig = resolvePreconfiguredConnection(
            sdkInt = Build.VERSION.SDK_INT,
            savedMode = savedMode,
            savedRelayUrl = p.getString(KEY_RELAY_SERVER_URL, "").orEmpty(),
            savedRelayToken = p.getString(KEY_RELAY_AUTH_TOKEN, "").orEmpty(),
            savedRelayPin = p.getString(KEY_RELAY_VIEWER_PIN, "").orEmpty(),
            savedFingerprint = p.getString(KEY_PRECONFIG_FINGERPRINT, "").orEmpty(),
            buildRelayUrl = BuildConfig.DEFAULT_RELAY_URL,
            buildRelayToken = BuildConfig.DEFAULT_RELAY_TOKEN,
            buildRelayPin = BuildConfig.DEFAULT_RELAY_VIEWER_PIN,
            savedLocalDomain = savedCustomDomain,
            buildLocalDomain = BuildConfig.DEFAULT_LOCAL_DOMAIN,
            buildCfApiToken = BuildConfig.DEFAULT_CF_API_TOKEN
        )

        if (resolutionConfig.didApplyPreconfig) {
            val editor = p.edit()
                .putString(KEY_CONNECTION_MODE, resolutionConfig.connectionMode.name)
                .putString(KEY_RELAY_SERVER_URL, resolutionConfig.relayServerUrl)
                .putString(KEY_RELAY_AUTH_TOKEN, resolutionConfig.relayAuthToken)
                .putString(KEY_RELAY_VIEWER_PIN, resolutionConfig.relayViewerPin)
                .putString(KEY_CUSTOM_DOMAIN, resolutionConfig.localDomain)
                .putString(KEY_PRECONFIG_FINGERPRINT, resolutionConfig.appliedFingerprint)
            if (BuildConfig.DEFAULT_CF_API_TOKEN.trim().isEmpty()) {
                editor.putString(KEY_CF_API_TOKEN, "")
                    .putString(KEY_CF_ZONE_ID, "")
            }
            editor.apply()
        }

        val videoMode = p.getString(KEY_VIDEO_SOURCE_MODE, null)
            ?.let { runCatching { VideoSourceMode.valueOf(it) }.getOrNull() }
            ?: VideoSourceMode.ANDROID_AUTO_AAP

        val audioMode = p.getString(KEY_AUDIO_ROUTING_MODE, null)
            ?.let { runCatching { AudioRoutingMode.valueOf(it) }.getOrNull() }
            ?: AudioRoutingMode.BROWSER_WEBSOCKET

        val nightSetting = p.getString(KEY_NIGHT_MODE_SETTING, null)
            ?.let { runCatching { NightModeSetting.valueOf(it) }.getOrNull() }
            ?: NightModeSetting.AUTO_TESLA

        val domain = resolutionConfig.localDomain
            .trim()
            .ifBlank { ProjectionState.DEFAULT_DOMAIN }

        val storedVirtualIp = p.getString(KEY_VIRTUAL_TUNNEL_IP, ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP)
            ?.trim()
            .orEmpty()
        val virtualIp = if (storedVirtualIp.isBlank() ||
            storedVirtualIp == "198.18.0.1" ||
            storedVirtualIp == "169.254.88.1" ||
            storedVirtualIp == "169.254.77.1"
        ) {
            p.edit().putString(KEY_VIRTUAL_TUNNEL_IP, ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP).apply()
            ProjectionState.DEFAULT_VIRTUAL_TUNNEL_IP
        } else {
            storedVirtualIp
        }

        val cfApiToken = p.getString(KEY_CF_API_TOKEN, "").orEmpty().trim()
            .ifBlank { BuildConfig.DEFAULT_CF_API_TOKEN.trim() }
        val cfZoneId = p.getString(KEY_CF_ZONE_ID, "").orEmpty().trim()
            .ifBlank { BuildConfig.DEFAULT_CF_ZONE_ID.trim() }

        val resolution = p.getString(KEY_VIDEO_RESOLUTION, null)
            ?.let { runCatching { VideoResolutionPreset.valueOf(it) }.getOrNull() }
            ?: VideoResolutionPreset.HD_720P

        val defaultFpsForMode = if (resolutionConfig.connectionMode == ConnectionMode.LEGACY_VPN_TUNNEL) 30 else 60
        val targetFps = if (p.contains(KEY_TARGET_FPS)) {
            p.getInt(KEY_TARGET_FPS, defaultFpsForMode).let { if (it == 30) 30 else 60 }
        } else {
            defaultFpsForMode
        }
        val displayDpi = p.getInt(KEY_DISPLAY_DPI, VideoStreamConfig.DEFAULT_DPI).coerceIn(100, 320)

        var roomId = p.getString(KEY_RELAY_ROOM_ID, "").orEmpty().trim()
        var roomSecret = p.getString(KEY_RELAY_ROOM_SECRET, "").orEmpty().trim()
        if (roomId.length < 16 || roomSecret.length < 32) {
            roomId = RelayWireCodec.generateSecureToken(24)
            roomSecret = RelayWireCodec.generateSecureToken(40)
            p.edit()
                .putString(KEY_RELAY_ROOM_ID, roomId)
                .putString(KEY_RELAY_ROOM_SECRET, roomSecret)
                .apply()
        }

        return ProjectionState(
            videoSourceMode = videoMode,
            audioRoutingMode = audioMode,
            nightModeSetting = nightSetting,
            customDomain = domain,
            virtualTunnelIp = virtualIp,
            autoStartVpnWithProjection = p.getBoolean(KEY_AUTO_START_VPN, true),
            connectionMode = resolutionConfig.connectionMode,
            cloudflareApiToken = cfApiToken,
            cloudflareZoneId = cfZoneId,
            cloudflareAutoSync = p.getBoolean(KEY_CF_AUTO_SYNC, true),
            relayServerUrl = resolutionConfig.relayServerUrl,
            relayAuthToken = resolutionConfig.relayAuthToken,
            relayViewerPin = resolutionConfig.relayViewerPin,
            relayRoomId = roomId,
            relayRoomSecret = roomSecret,
            localClientsOnly = p.getBoolean(KEY_LOCAL_CLIENTS_ONLY, true),
            videoResolution = resolution,
            targetFps = targetFps,
            displayDpi = displayDpi,
            microphoneEnabled = p.getBoolean(KEY_MICROPHONE_ENABLED, false),
            autoStartOnBluetooth = p.getBoolean(KEY_AUTO_START_BT, true),
            autoStopOnBluetoothDisconnect = p.getBoolean(KEY_AUTO_STOP_BT, true),
            targetBluetoothFilter = p.getString(KEY_BT_FILTER, "").orEmpty(),
            autoSwitchToLocal = p.getBoolean(KEY_AUTO_SWITCH_TO_LOCAL, true),
            certAutoRenewEnabled = p.getBoolean(KEY_CERT_AUTO_RENEW, true),
            autoManageAaHeadUnit = p.getBoolean(KEY_AUTO_MANAGE_AA_HEAD_UNIT, true),
            autoManageHotspot = p.getBoolean(KEY_AUTO_MANAGE_HOTSPOT, true)
        )
    }

    fun saveConnectionMode(context: Context, mode: ConnectionMode) {
        prefs(context).edit().putString(KEY_CONNECTION_MODE, mode.name).apply()
    }

    fun saveAutoManageAaHeadUnit(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_MANAGE_AA_HEAD_UNIT, enabled).apply()
    }

    fun saveAutoManageHotspot(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_MANAGE_HOTSPOT, enabled).apply()
    }

    fun saveAutoSwitchToLocal(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SWITCH_TO_LOCAL, enabled).apply()
    }

    fun saveCertAutoRenewEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CERT_AUTO_RENEW, enabled).apply()
    }

    fun saveLastCertRenewAttemptMs(context: Context, timestampMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_CERT_RENEW_ATTEMPT_MS, timestampMs).apply()
    }

    fun loadLastCertRenewAttemptMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_CERT_RENEW_ATTEMPT_MS, 0L)

    fun saveCloudflareApiToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_CF_API_TOKEN, token.trim()).apply()
    }

    fun saveCloudflareZoneId(context: Context, zoneId: String) {
        prefs(context).edit().putString(KEY_CF_ZONE_ID, zoneId.trim()).apply()
    }

    fun saveCloudflareAutoSync(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CF_AUTO_SYNC, enabled).apply()
    }

    fun saveRelayServerUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_RELAY_SERVER_URL, url.trim()).apply()
    }

    fun saveRelayAuthToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_RELAY_AUTH_TOKEN, token.trim()).apply()
    }

    fun saveRelayViewerPin(context: Context, pin: String) {
        prefs(context).edit().putString(KEY_RELAY_VIEWER_PIN, pin.trim()).apply()
    }

    fun saveVideoSourceMode(context: Context, mode: VideoSourceMode) {
        prefs(context).edit().putString(KEY_VIDEO_SOURCE_MODE, mode.name).apply()
    }

    fun saveAudioRoutingMode(context: Context, mode: AudioRoutingMode) {
        prefs(context).edit().putString(KEY_AUDIO_ROUTING_MODE, mode.name).apply()
    }

    fun saveNightModeSetting(context: Context, setting: NightModeSetting) {
        prefs(context).edit().putString(KEY_NIGHT_MODE_SETTING, setting.name).apply()
    }

    fun saveCustomDomain(context: Context, domain: String) {
        prefs(context).edit().putString(KEY_CUSTOM_DOMAIN, domain.trim()).apply()
    }

    fun saveVirtualTunnelIp(context: Context, ip: String) {
        prefs(context).edit().putString(KEY_VIRTUAL_TUNNEL_IP, ip.trim()).apply()
    }

    fun saveAutoStartVpnWithProjection(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_START_VPN, enabled).apply()
    }

    fun saveLocalClientsOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOCAL_CLIENTS_ONLY, enabled).apply()
    }

    fun saveVideoResolution(context: Context, resolution: VideoResolutionPreset) {
        prefs(context).edit().putString(KEY_VIDEO_RESOLUTION, resolution.name).apply()
    }

    fun saveTargetFps(context: Context, fps: Int) {
        prefs(context).edit().putInt(KEY_TARGET_FPS, fps).apply()
    }

    fun saveDisplayDpi(context: Context, dpi: Int) {
        prefs(context).edit().putInt(KEY_DISPLAY_DPI, dpi).apply()
    }

    fun saveMicrophoneEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MICROPHONE_ENABLED, enabled).apply()
    }

    fun saveAutoStartOnBluetooth(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_START_BT, enabled).apply()
    }

    fun saveAutoStopOnBluetoothDisconnect(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_STOP_BT, enabled).apply()
    }

    fun saveTargetBluetoothFilter(context: Context, filter: String) {
        prefs(context).edit().putString(KEY_BT_FILTER, filter.trim()).apply()
    }

    fun saveLastBrowserViewport(context: Context, width: Int, height: Int) {
        if (width < 200 || height < 200) return
        prefs(context).edit()
            .putInt(KEY_LAST_VIEWPORT_WIDTH, width)
            .putInt(KEY_LAST_VIEWPORT_HEIGHT, height)
            .apply()
    }

    fun loadLastBrowserViewport(context: Context): Pair<Int, Int>? {
        val p = prefs(context)
        val w = p.getInt(KEY_LAST_VIEWPORT_WIDTH, 0)
        val h = p.getInt(KEY_LAST_VIEWPORT_HEIGHT, 0)
        return if (w >= 200 && h >= 200) w to h else null
    }
}
