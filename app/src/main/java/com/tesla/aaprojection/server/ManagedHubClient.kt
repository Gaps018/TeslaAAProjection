package com.tesla.aaprojection.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class ManagedLocalDnsResult(
    val success: Boolean,
    val domain: String? = null,
    val syncedIp: String? = null,
    val certAvailable: Boolean = false,
    val message: String
)

data class ManagedWildcardCert(
    val domain: String,
    val expiresAtMs: Long,
    val fullchainPem: String,
    val privkeyPem: String
)

@Serializable
private data class ManagedDnsSyncRequest(
    val ip: String
)

@Serializable
private data class ManagedDnsSyncResponse(
    val ok: Boolean = false,
    val domain: String? = null,
    val ip: String? = null,
    val certAvailable: Boolean = false,
    val error: String? = null
)

@Serializable
private data class ManagedCertResponse(
    val ok: Boolean = false,
    val domain: String? = null,
    val expiresAtMs: Long = 0L,
    val fullchainPem: String? = null,
    val privkeyPem: String? = null,
    val error: String? = null
)

/**
 * Zero-config client for the Docker Hub (`relay/docker-hub`) managed local DNS and
 * wildcard certificate endpoints (`POST /api/local/dns` and `GET /api/local/cert`).
 */
class ManagedHubClient {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    suspend fun syncLocalDns(
        hubBaseUrl: String,
        authToken: String,
        roomId: String,
        roomSecret: String,
        carrierIp: String
    ): ManagedLocalDnsResult = withContext(Dispatchers.IO) {
        val base = normalizeHubBaseUrl(hubBaseUrl)
            ?: return@withContext ManagedLocalDnsResult(
                success = false,
                message = "URL del Hub/Relay no válida"
            )
        val cleanToken = authToken.trim()
        val cleanRoomId = roomId.trim()
        val cleanSecret = roomSecret.trim()
        if (cleanToken.isEmpty() || cleanRoomId.isEmpty() || cleanSecret.isEmpty()) {
            return@withContext ManagedLocalDnsResult(
                success = false,
                message = "Faltan credenciales del Hub para el DNS automático"
            )
        }

        try {
            val payload = json.encodeToString(ManagedDnsSyncRequest(ip = carrierIp.trim()))
            val (code, body) = executeRequest(
                url = "$base/api/local/dns",
                method = "POST",
                authToken = cleanToken,
                roomId = cleanRoomId,
                roomSecret = cleanSecret,
                jsonBody = payload
            )
            val parsed = runCatching { json.decodeFromString<ManagedDnsSyncResponse>(body) }.getOrNull()
            if (code in 200..299 && parsed?.ok == true && !parsed.domain.isNullOrBlank()) {
                val synced = parsed.ip?.takeIf { it.isNotBlank() } ?: carrierIp.trim()
                ManagedLocalDnsResult(
                    success = true,
                    domain = parsed.domain.trim(),
                    syncedIp = synced,
                    certAvailable = parsed.certAvailable,
                    message = "DNS automático listo (${parsed.domain} → $synced)"
                )
            } else {
                val errDetail = parsed?.error?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                ManagedLocalDnsResult(
                    success = false,
                    message = "Hub local DNS no disponible ($errDetail)"
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ManagedLocalDnsResult(
                success = false,
                message = "Error al sincronizar con el Hub: ${t.message ?: t.javaClass.simpleName}"
            )
        }
    }

    suspend fun fetchWildcardCert(
        hubBaseUrl: String,
        authToken: String,
        roomId: String,
        roomSecret: String
    ): Result<ManagedWildcardCert> = withContext(Dispatchers.IO) {
        val base = normalizeHubBaseUrl(hubBaseUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("URL del Hub no válida"))
        val cleanToken = authToken.trim()
        val cleanRoomId = roomId.trim()
        val cleanSecret = roomSecret.trim()
        if (cleanToken.isEmpty() || cleanRoomId.isEmpty() || cleanSecret.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Faltan credenciales del Hub"))
        }

        try {
            val (code, body) = executeRequest(
                url = "$base/api/local/cert",
                method = "GET",
                authToken = cleanToken,
                roomId = cleanRoomId,
                roomSecret = cleanSecret,
                jsonBody = null
            )
            val parsed = runCatching { json.decodeFromString<ManagedCertResponse>(body) }.getOrNull()
            if (code in 200..299 &&
                parsed?.ok == true &&
                !parsed.fullchainPem.isNullOrBlank() &&
                !parsed.privkeyPem.isNullOrBlank()
            ) {
                Result.success(
                    ManagedWildcardCert(
                        domain = parsed.domain.orEmpty().trim(),
                        expiresAtMs = parsed.expiresAtMs,
                        fullchainPem = parsed.fullchainPem,
                        privkeyPem = parsed.privkeyPem
                    )
                )
            } else {
                val errDetail = parsed?.error?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                Result.failure(IllegalStateException("Certificado wildcard aún no disponible ($errDetail)"))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun executeRequest(
        url: String,
        method: String,
        authToken: String,
        roomId: String,
        roomSecret: String,
        jsonBody: String?
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Authorization", "Bearer $authToken")
            setRequestProperty("X-Tesla-Room-Id", roomId)
            setRequestProperty("X-Tesla-Room-Secret", roomSecret)
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (jsonBody != null) {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000

        fun normalizeHubBaseUrl(rawUrl: String): String? {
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
            val rawPath = parsed.rawPath.orEmpty().trimEnd('/')
            val cleanPath = if (rawPath == "/relay/phone") "" else rawPath
            return URI(scheme, null, host, parsed.port, cleanPath, null, null)
                .toString()
                .trimEnd('/')
        }
    }
}
