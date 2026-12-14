package com.tesla.aaprojection.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.security.SecureRandom

@Serializable
data class RelayDeviceDto(
    val id: String,
    val label: String = "Navegador",
    val location: String = "",
    val createdAt: Long = 0L,
    val lastSeenAt: Long = 0L
)

@Serializable
data class RelayControlMessage(
    val type: String,
    val video: Int = 0,
    val audio: Int = 0,
    val input: Int = 0,
    val message: String? = null,
    val code: String? = null,
    val requestId: String? = null,
    val label: String? = null,
    val location: String? = null,
    val expiresAt: Long = 0L,
    val result: String? = null,
    val devices: List<RelayDeviceDto> = emptyList()
)

@Serializable
private data class OutboundControlCommand(
    val type: String,
    val requestId: String? = null,
    val approve: Boolean? = null,
    val deviceId: String? = null,
    val httpsUrl: String? = null,
    val token: String? = null,
    val autoSwitch: Boolean? = null
)

data class RelayFrame(
    val channel: Byte,
    val payload: ByteArray
)

/**
 * Binary multiplexing wire codec shared identically between [ReverseRelayClient] and the
 * Cloudflare Worker / Node.js relay backends.
 *
 * Frame layout: `[1-byte channel ID][payload bytes...]`
 */
object RelayWireCodec {

    const val CHANNEL_VIDEO_BINARY: Byte = 0x01
    const val CHANNEL_VIDEO_TEXT: Byte = 0x02
    const val CHANNEL_AUDIO_BINARY: Byte = 0x03
    const val CHANNEL_INPUT_BINARY: Byte = 0x04
    const val CHANNEL_INPUT_TEXT: Byte = 0x05
    const val CHANNEL_CONTROL_JSON: Byte = 0x06

    private val controlJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private const val TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    private val secureRandom = SecureRandom()

    fun encodeFrame(channel: Byte, payload: ByteArray): ByteArray {
        val out = ByteArray(1 + payload.size)
        out[0] = channel
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, 1, payload.size)
        }
        return out
    }

    fun encodeTextFrame(channel: Byte, text: String): ByteArray =
        encodeFrame(channel, text.toByteArray(Charsets.UTF_8))

    fun decodeFrame(raw: ByteArray): RelayFrame? {
        if (raw.isEmpty()) return null
        val channel = raw[0]
        val payload = if (raw.size == 1) ByteArray(0) else raw.copyOfRange(1, raw.size)
        return RelayFrame(channel = channel, payload = payload)
    }

    fun parseControlMessage(payload: ByteArray): RelayControlMessage? {
        if (payload.isEmpty()) return null
        val text = payload.toString(Charsets.UTF_8)
        return runCatching { controlJson.decodeFromString<RelayControlMessage>(text) }.getOrNull()
    }

    fun encodePairResponseFrame(requestId: String, approve: Boolean): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "pair_response", requestId = requestId, approve = approve)
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeRevokeDeviceFrame(deviceId: String): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "revoke_device", deviceId = deviceId)
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeRevokeAllDevicesFrame(): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "revoke_all_devices")
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeRotateCodeFrame(): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "rotate_code")
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeOpenPairWindowFrame(): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "open_pair_window")
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeClosePairWindowFrame(): ByteArray {
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(type = "close_pair_window")
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun encodeLocalHintFrame(
        httpsUrl: String?,
        token: String?,
        autoSwitch: Boolean = true
    ): ByteArray {
        val cleanUrl = httpsUrl?.trim().orEmpty()
        val cleanToken = token?.trim().orEmpty()
        val json = controlJson.encodeToString(
            OutboundControlCommand.serializer(),
            OutboundControlCommand(
                type = "local_hint",
                httpsUrl = cleanUrl,
                token = cleanToken,
                autoSwitch = if (cleanUrl.isNotEmpty() && cleanToken.isNotEmpty()) autoSwitch else null
            )
        )
        return encodeTextFrame(CHANNEL_CONTROL_JSON, json)
    }

    fun extractOrigin(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            trimmed.contains("://") -> return null
            else -> "https://$trimmed"
        }
        val parsed = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        val host = parsed.host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val portSuffix = if (
            parsed.port > 0 &&
            !((scheme == "https" && parsed.port == 443) || (scheme == "http" && parsed.port == 80))
        ) {
            ":${parsed.port}"
        } else {
            ""
        }
        return "$scheme://$host$portSuffix"
    }

    fun normalizeRelayPhoneUri(baseUrl: String, roomId: String = ""): URI? {
        val raw = baseUrl.trim()
        if (raw.isEmpty()) return null
        val withScheme = when {
            raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("wss://", ignoreCase = true) ||
                raw.startsWith("ws://", ignoreCase = true) -> raw
            raw.contains("://") -> return null
            else -> "https://$raw"
        }

        val parsed = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val host = parsed.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val wsScheme = when (parsed.scheme?.lowercase()) {
            "https", "wss" -> "wss"
            "http", "ws" -> "ws"
            else -> return null
        }

        val cleanPath = parsed.rawPath
            ?.trimEnd('/')
            ?.takeIf { it.isNotEmpty() && it != "/relay/phone" }
            .orEmpty()
        val phonePath = "$cleanPath/relay/phone"
        val cleanRoom = roomId.trim()
        val query = if (cleanRoom.isNotEmpty()) {
            "room=" + URLEncoder.encode(cleanRoom, Charsets.UTF_8.name())
        } else {
            null
        }

        return runCatching {
            URI(wsScheme, null, host, parsed.port, phonePath, query, null)
        }.getOrNull()
    }

    fun buildViewerUrl(baseUrl: String, viewerPin: String): String {
        val trimmedBase = baseUrl.trim()
        if (trimmedBase.isEmpty()) return ""

        val withScheme = when {
            trimmedBase.startsWith("https://", ignoreCase = true) ||
                trimmedBase.startsWith("http://", ignoreCase = true) -> trimmedBase
            trimmedBase.startsWith("wss://", ignoreCase = true) -> "https://" + trimmedBase.substring(6)
            trimmedBase.startsWith("ws://", ignoreCase = true) -> "http://" + trimmedBase.substring(5)
            trimmedBase.contains("://") -> return ""
            else -> "https://$trimmedBase"
        }

        val parsed = runCatching { URI(withScheme) }.getOrNull()
        val cleanBase = if (parsed != null && !parsed.host.isNullOrBlank()) {
            val cleanPath = parsed.rawPath?.trimEnd('/').orEmpty()
            URI(parsed.scheme.lowercase(), null, parsed.host, parsed.port, cleanPath, null, null)
                .toString()
                .trimEnd('/')
        } else {
            withScheme.trimEnd('/')
        }

        val pin = viewerPin.trim()
        if (pin.isEmpty()) return cleanBase
        val encodedPin = URLEncoder.encode(pin, Charsets.UTF_8.name())
        return "$cleanBase/?k=$encodedPin"
    }

    fun generateSecureToken(length: Int = 24): String {
        val count = length.coerceAtLeast(16)
        val chars = CharArray(count)
        for (i in 0 until count) {
            chars[i] = TOKEN_ALPHABET[secureRandom.nextInt(TOKEN_ALPHABET.length)]
        }
        return String(chars)
    }
}
