package com.tesla.aaprojection.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DdnsSyncResult(
    val success: Boolean,
    val syncedIp: String?,
    val resolvedZoneId: String?,
    val message: String,
    val unchanged: Boolean = false,
    val hasConflictingAaaa: Boolean = false
)

@Serializable
private data class CloudflareErrorItem(
    val code: Int = 0,
    val message: String = ""
)

@Serializable
private data class CloudflareZoneItem(
    val id: String = "",
    val name: String = ""
)

@Serializable
private data class CloudflareZoneListResponse(
    val success: Boolean = false,
    val errors: List<CloudflareErrorItem> = emptyList(),
    val result: List<CloudflareZoneItem> = emptyList()
)

@Serializable
private data class CloudflareDnsRecordItem(
    val id: String = "",
    val type: String = "",
    val name: String = "",
    val content: String = "",
    val ttl: Int = 1,
    val proxied: Boolean = false
)

@Serializable
private data class CloudflareDnsRecordListResponse(
    val success: Boolean = false,
    val errors: List<CloudflareErrorItem> = emptyList(),
    val result: List<CloudflareDnsRecordItem> = emptyList()
)

@Serializable
private data class CloudflareDnsRecordWriteRequest(
    val type: String,
    val name: String,
    val content: String,
    val ttl: Int,
    val proxied: Boolean
)

@Serializable
private data class CloudflareTxtRecordWriteRequest(
    val type: String = "TXT",
    val name: String,
    val content: String,
    val ttl: Int
)

data class CloudflareTxtRecordHandle(
    val zoneId: String,
    val recordId: String
)

@Serializable
private data class CloudflareDnsRecordWriteResponse(
    val success: Boolean = false,
    val errors: List<CloudflareErrorItem> = emptyList(),
    val result: CloudflareDnsRecordItem? = null
)

/**
 * Lightweight Cloudflare v4 API client that updates an unproxied (`proxied = false`) DNS `A`
 * record pointing to the phone's live non-RFC1918 cellular interface IP (`rmnet*`).
 */
class CloudflareDdnsClient(
    apiBaseUrl: String = DEFAULT_API_BASE_URL
) {
    private val baseUrl: String = apiBaseUrl.trim().trimEnd('/')

    suspend fun syncARecord(
        apiToken: String,
        domain: String,
        targetIp: String,
        configuredZoneId: String = ""
    ): DdnsSyncResult = withContext(Dispatchers.IO) {
        val cleanToken = apiToken.trim()
        val cleanDomain = normalizeDomain(domain)
        val cleanIp = targetIp.trim()
        val manualZoneId = configuredZoneId.trim()

        if (cleanToken.isEmpty()) {
            return@withContext DdnsSyncResult(
                success = false,
                syncedIp = null,
                resolvedZoneId = manualZoneId.ifBlank { null },
                message = "Falta el API Token de Cloudflare (permiso Zone:DNS:Edit)"
            )
        }
        if (cleanDomain == null) {
            return@withContext DdnsSyncResult(
                success = false,
                syncedIp = null,
                resolvedZoneId = manualZoneId.ifBlank { null },
                message = "Dominio no válido para DDNS"
            )
        }
        if (!isSyncablePublicIpv4(cleanIp)) {
            return@withContext DdnsSyncResult(
                success = false,
                syncedIp = null,
                resolvedZoneId = manualZoneId.ifBlank { null },
                message = "IP $cleanIp no válida o privada RFC 1918 (Tesla la bloqueará)"
            )
        }

        try {
            val zoneResolution = if (manualZoneId.isNotEmpty()) {
                Result.success(manualZoneId)
            } else {
                resolveZoneId(cleanToken, cleanDomain)
            }

            val zoneId = zoneResolution.getOrElse { err ->
                return@withContext DdnsSyncResult(
                    success = false,
                    syncedIp = null,
                    resolvedZoneId = null,
                    message = err.message ?: "No se pudo resolver la zona DNS en Cloudflare"
                )
            }

            val encodedDomain = URLEncoder.encode(cleanDomain, Charsets.UTF_8.name())
            val listAResp = requestJson(
                method = "GET",
                url = "$baseUrl/zones/$zoneId/dns_records?type=A&name=$encodedDomain",
                token = cleanToken
            )
            val parsedA = runCatching {
                cfJson.decodeFromString<CloudflareDnsRecordListResponse>(listAResp.body)
            }.getOrNull()

            if (!listAResp.isHttpOk || parsedA == null || !parsedA.success) {
                return@withContext DdnsSyncResult(
                    success = false,
                    syncedIp = null,
                    resolvedZoneId = zoneId,
                    message = extractCloudflareError(parsedA?.errors, listAResp.statusCode)
                )
            }

            val hasConflictingAaaa = checkHasAaaaRecord(cleanToken, zoneId, encodedDomain)
            val existing = parsedA.result.firstOrNull {
                it.type.equals("A", ignoreCase = true) && it.name.equals(cleanDomain, ignoreCase = true)
            }

            if (existing != null &&
                existing.content == cleanIp &&
                !existing.proxied &&
                existing.ttl == TARGET_TTL_SECONDS
            ) {
                val baseMsg = "DNS al día: $cleanDomain → $cleanIp (Solo DNS)"
                val finalMsg = if (hasConflictingAaaa) {
                    "$baseMsg • Aviso: existe registro AAAA IPv6 en Cloudflare"
                } else {
                    baseMsg
                }
                return@withContext DdnsSyncResult(
                    success = true,
                    syncedIp = cleanIp,
                    resolvedZoneId = zoneId,
                    message = finalMsg,
                    unchanged = true,
                    hasConflictingAaaa = hasConflictingAaaa
                )
            }

            val writePayload = cfJson.encodeToString(
                CloudflareDnsRecordWriteRequest(
                    type = "A",
                    name = cleanDomain,
                    content = cleanIp,
                    ttl = TARGET_TTL_SECONDS,
                    proxied = false
                )
            )

            val writeResp = if (existing != null) {
                requestJson(
                    method = "PUT",
                    url = "$baseUrl/zones/$zoneId/dns_records/${existing.id}",
                    token = cleanToken,
                    jsonBody = writePayload
                )
            } else {
                requestJson(
                    method = "POST",
                    url = "$baseUrl/zones/$zoneId/dns_records",
                    token = cleanToken,
                    jsonBody = writePayload
                )
            }

            val parsedWrite = runCatching {
                cfJson.decodeFromString<CloudflareDnsRecordWriteResponse>(writeResp.body)
            }.getOrNull()

            if (!writeResp.isHttpOk || parsedWrite == null || !parsedWrite.success) {
                return@withContext DdnsSyncResult(
                    success = false,
                    syncedIp = null,
                    resolvedZoneId = zoneId,
                    message = extractCloudflareError(parsedWrite?.errors, writeResp.statusCode),
                    hasConflictingAaaa = hasConflictingAaaa
                )
            }

            val actionVerb = if (existing != null) "actualizado" else "creado"
            val baseMsg = "DNS A $actionVerb: $cleanDomain → $cleanIp (nube gris)"
            val finalMsg = if (hasConflictingAaaa) {
                "$baseMsg • Aviso: existe registro AAAA IPv6"
            } else {
                baseMsg
            }

            DdnsSyncResult(
                success = true,
                syncedIp = parsedWrite.result?.content?.ifBlank { cleanIp } ?: cleanIp,
                resolvedZoneId = zoneId,
                message = finalMsg,
                unchanged = false,
                hasConflictingAaaa = hasConflictingAaaa
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DdnsSyncResult(
                success = false,
                syncedIp = null,
                resolvedZoneId = manualZoneId.ifBlank { null },
                message = "Error de red Cloudflare: ${t.message ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun resolveZoneId(token: String, domain: String): Result<String> {
        val candidates = candidateZoneNames(domain)
        if (candidates.isEmpty()) {
            return Result.failure(IllegalArgumentException("Dominio no válido para buscar zona"))
        }

        var lastApiError: String? = null
        for (candidate in candidates) {
            val encodedName = URLEncoder.encode(candidate, Charsets.UTF_8.name())
            val resp = requestJson(
                method = "GET",
                url = "$baseUrl/zones?name=$encodedName&status=active",
                token = token
            )
            val parsed = runCatching {
                cfJson.decodeFromString<CloudflareZoneListResponse>(resp.body)
            }.getOrNull()

            if (resp.isHttpOk && parsed != null && parsed.success) {
                val match = parsed.result.firstOrNull {
                    it.id.isNotBlank() && it.name.equals(candidate, ignoreCase = true)
                } ?: parsed.result.firstOrNull { it.id.isNotBlank() }
                if (match != null) {
                    return Result.success(match.id)
                }
            } else {
                lastApiError = extractCloudflareError(parsed?.errors, resp.statusCode)
                if (resp.statusCode == 401 || resp.statusCode == 403) {
                    return Result.failure(IllegalStateException(lastApiError))
                }
            }
        }

        val errMsg = lastApiError
            ?: "Zona DNS no encontrada para $domain (añade el Zone ID si el token no lista zonas)"
        return Result.failure(IllegalStateException(errMsg))
    }

    suspend fun createTxtRecord(
        apiToken: String,
        domainForZone: String,
        recordName: String,
        txtValue: String,
        configuredZoneId: String = ""
    ): Result<CloudflareTxtRecordHandle> = withContext(Dispatchers.IO) {
        val cleanToken = apiToken.trim()
        val cleanRecordName = normalizeDnsRecordName(recordName)
            ?: return@withContext Result.failure(IllegalArgumentException("Nombre TXT DNS no válido"))
        if (cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Falta el API Token de Cloudflare (Zone:DNS:Edit)"))
        }
        val manualZoneId = configuredZoneId.trim()
        try {
            val zoneId = if (manualZoneId.isNotEmpty()) {
                manualZoneId
            } else {
                resolveZoneId(cleanToken, domainForZone).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
            }
            val payload = cfJson.encodeToString(
                CloudflareTxtRecordWriteRequest(
                    type = "TXT",
                    name = cleanRecordName,
                    content = txtValue,
                    ttl = TARGET_TTL_SECONDS
                )
            )
            val resp = requestJson(
                method = "POST",
                url = "$baseUrl/zones/$zoneId/dns_records",
                token = cleanToken,
                jsonBody = payload
            )
            val parsed = runCatching {
                cfJson.decodeFromString<CloudflareDnsRecordWriteResponse>(resp.body)
            }.getOrNull()
            val createdId = parsed?.result?.id?.trim().orEmpty()
            if (!resp.isHttpOk || parsed == null || !parsed.success || createdId.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(extractCloudflareError(parsed?.errors, resp.statusCode))
                )
            }
            Result.success(CloudflareTxtRecordHandle(zoneId = zoneId, recordId = createdId))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun deleteDnsRecord(
        apiToken: String,
        zoneId: String,
        recordId: String
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanToken = apiToken.trim()
        val cleanZone = zoneId.trim()
        val cleanRecord = recordId.trim()
        if (cleanToken.isEmpty() || cleanZone.isEmpty() || cleanRecord.isEmpty()) return@withContext false
        try {
            val resp = requestJson(
                method = "DELETE",
                url = "$baseUrl/zones/$cleanZone/dns_records/$cleanRecord",
                token = cleanToken
            )
            resp.isHttpOk
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkHasAaaaRecord(token: String, zoneId: String, encodedDomain: String): Boolean {
        val resp = runCatching {
            requestJson(
                method = "GET",
                url = "$baseUrl/zones/$zoneId/dns_records?type=AAAA&name=$encodedDomain",
                token = token
            )
        }.getOrNull() ?: return false
        if (!resp.isHttpOk) return false
        val parsed = runCatching {
            cfJson.decodeFromString<CloudflareDnsRecordListResponse>(resp.body)
        }.getOrNull() ?: return false
        return parsed.success && parsed.result.isNotEmpty()
    }

    private data class HttpResult(
        val statusCode: Int,
        val body: String
    ) {
        val isHttpOk: Boolean get() = statusCode in 200..299
    }

    private fun requestJson(
        method: String,
        url: String,
        token: String,
        jsonBody: String? = null
    ): HttpResult {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "TeslaAAProjection/1.2")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        return try {
            if (jsonBody != null) {
                conn.outputStream.use { os ->
                    os.write(jsonBody.toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream ?: conn.inputStream else conn.inputStream
            val bodyText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResult(code, bodyText)
        } finally {
            conn.disconnect()
        }
    }

    private fun extractCloudflareError(errors: List<CloudflareErrorItem>?, statusCode: Int): String {
        val firstMessage = errors?.firstOrNull { it.message.isNotBlank() }?.message
        return when {
            !firstMessage.isNullOrBlank() -> "Cloudflare ($statusCode): $firstMessage"
            statusCode == 401 || statusCode == 403 -> "Token de Cloudflare sin permisos ($statusCode)"
            else -> "Error HTTP $statusCode en API de Cloudflare"
        }
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://api.cloudflare.com/client/v4"
        const val TARGET_TTL_SECONDS = 60
        private const val HTTP_TIMEOUT_MS = 10_000

        private val cfJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val labelRegex = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
        private val dnsRecordLabelRegex = Regex("^_?[a-z0-9]([a-z0-9-]{0,60}[a-z0-9])?$")

        fun normalizeDomain(domain: String): String? =
            normalizeDnsLabels(domain, labelRegex)

        fun normalizeDnsRecordName(recordName: String): String? =
            normalizeDnsLabels(recordName, dnsRecordLabelRegex)

        private fun normalizeDnsLabels(raw: String, regex: Regex): String? {
            val cleaned = raw.trim().trimEnd('.').lowercase()
            if (cleaned.isEmpty() || cleaned.length > 253) return null
            if (cleaned.contains('/') || cleaned.contains(':') || cleaned.contains(' ')) return null
            val labels = cleaned.split('.')
            if (labels.size < 2) return null
            if (labels.any { !regex.matches(it) }) return null
            return cleaned
        }

        fun candidateZoneNames(domain: String): List<String> {
            val normalized = normalizeDomain(domain) ?: return emptyList()
            val labels = normalized.split('.')
            if (labels.size < 2) return emptyList()
            val candidates = ArrayList<String>(labels.size - 1)
            for (startIdx in 0..labels.size - 2) {
                candidates.add(labels.subList(startIdx, labels.size).joinToString("."))
            }
            return candidates
        }

        fun isSyncablePublicIpv4(ip: String): Boolean {
            val o = NetworkAddressResolver.parseIpv4Octets(ip) ?: return false
            if (o[0] == 0 || o[0] == 127 || (o[0] == 169 && o[1] == 254) || o[0] >= 224) {
                return false
            }
            return !NetworkAddressResolver.isRfc1918Private(ip)
        }
    }
}
