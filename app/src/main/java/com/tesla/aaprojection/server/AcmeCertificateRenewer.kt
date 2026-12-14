package com.tesla.aaprojection.server

import android.content.Context
import com.tesla.aaprojection.domain.model.CertificateMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.ExtensionsGenerator
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder
import java.io.File
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

@Serializable
private data class AcmeDirectory(
    val newNonce: String = "",
    val newAccount: String = "",
    val newOrder: String = ""
)

@Serializable
private data class AcmeProblemDetail(
    val type: String = "",
    val detail: String = "",
    val status: Int = 0
)

@Serializable
private data class AcmeIdentifier(
    val type: String = "dns",
    val value: String = ""
)

@Serializable
private data class AcmeNewAccountRequest(
    val termsOfServiceAgreed: Boolean = true
)

@Serializable
private data class AcmeNewOrderRequest(
    val identifiers: List<AcmeIdentifier>
)

@Serializable
private data class AcmeFinalizeRequest(
    val csr: String
)

@Serializable
private data class AcmeOrderResponse(
    val status: String = "",
    val authorizations: List<String> = emptyList(),
    val finalize: String = "",
    val certificate: String? = null,
    val error: AcmeProblemDetail? = null
)

@Serializable
private data class AcmeChallenge(
    val type: String = "",
    val url: String = "",
    val status: String = "",
    val token: String = "",
    val error: AcmeProblemDetail? = null
)

@Serializable
private data class AcmeAuthorizationResponse(
    val status: String = "",
    val identifier: AcmeIdentifier? = null,
    val challenges: List<AcmeChallenge> = emptyList()
)

@Serializable
private data class AcmeJwk(
    val crv: String = "P-256",
    val kty: String = "EC",
    val x: String,
    val y: String
)

@Serializable
private data class AcmeProtectedHeaderJwk(
    val alg: String = "ES256",
    val jwk: AcmeJwk,
    val nonce: String,
    val url: String
)

@Serializable
private data class AcmeProtectedHeaderKid(
    val alg: String = "ES256",
    val kid: String,
    val nonce: String,
    val url: String
)

@Serializable
private data class AcmeFlattenedJws(
    val protected: String,
    val payload: String,
    val signature: String
)

@Serializable
private data class DohAnswerItem(
    val type: Int = 0,
    val data: String = ""
)

@Serializable
private data class DohResponse(
    val Status: Int = 0,
    val Answer: List<DohAnswerItem> = emptyList()
)

/**
 * Pure Kotlin RFC 8555 ACME v2 DNS-01 certificate issuer/renewer backed by
 * Cloudflare DNS API and installed atomically into [TlsCertificateManager].
 */
class AcmeCertificateRenewer(
    private val directoryUrl: String = LETS_ENCRYPT_PROD_DIRECTORY,
    private val cloudflareClient: CloudflareDdnsClient = CloudflareDdnsClient(),
    private val dnsPropagationCheck: suspend (recordName: String, expectedTxt: String) -> Boolean = ::checkCloudflareDohTxt,
    private val pollDelayMs: Long = 3_000L
) {

    suspend fun renewCertificate(
        context: Context,
        domain: String,
        cloudflareApiToken: String,
        configuredZoneId: String = "",
        onProgress: (String) -> Unit = {}
    ): Result<CertificateMetadata> = withContext(Dispatchers.IO) {
        val cleanDomain = CloudflareDdnsClient.normalizeDomain(domain)
            ?: return@withContext Result.failure(IllegalArgumentException("Dominio HTTPS no válido para certificado"))
        val cleanToken = cloudflareApiToken.trim()
        if (cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Falta el token DNS de Cloudflare (Zone:DNS:Edit)"))
        }

        try {
            onProgress("Cargando cuenta ACME (Let's Encrypt)...")
            val accountKeyPair = loadOrGenerateAccountKeyPair(context)
            val accountPublicKey = accountKeyPair.public as? ECPublicKey
                ?: return@withContext Result.failure(IllegalStateException("Clave ACME EC inválida"))
            val thumbprint = computeJwkThumbprint(accountPublicKey)

            val dirResp = httpRequest(method = "GET", url = directoryUrl)
            if (!dirResp.isOk) {
                return@withContext Result.failure(
                    IllegalStateException("Error al leer directorio Let's Encrypt (${dirResp.statusCode})")
                )
            }
            val directory = acmeJson.decodeFromString<AcmeDirectory>(dirResp.body)
            if (directory.newNonce.isBlank() || directory.newAccount.isBlank() || directory.newOrder.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Directorio ACME incompleto"))
            }

            var currentNonce = dirResp.replayNonce ?: fetchNonce(directory.newNonce)
                ?: return@withContext Result.failure(IllegalStateException("No se obtuvo Replay-Nonce de Let's Encrypt"))

            suspend fun signedPost(
                targetUrl: String,
                payloadJson: String,
                kidUrl: String? = null,
                acceptHeader: String = "application/json"
            ): Pair<HttpResult, String> {
                var nonce = currentNonce
                repeat(3) { attempt ->
                    val protectedJson = if (kidUrl == null) {
                        acmeJson.encodeToString(
                            AcmeProtectedHeaderJwk(
                                jwk = ecPublicKeyToJwk(accountPublicKey),
                                nonce = nonce,
                                url = targetUrl
                            )
                        )
                    } else {
                        acmeJson.encodeToString(
                            AcmeProtectedHeaderKid(
                                kid = kidUrl,
                                nonce = nonce,
                                url = targetUrl
                            )
                        )
                    }
                    val protectedB64 = b64Url(protectedJson.toByteArray(Charsets.UTF_8))
                    val payloadB64 = if (payloadJson.isEmpty()) {
                        ""
                    } else {
                        b64Url(payloadJson.toByteArray(Charsets.UTF_8))
                    }
                    val signingInput = "$protectedB64.$payloadB64".toByteArray(Charsets.US_ASCII)
                    val derSig = Signature.getInstance("SHA256withECDSA").apply {
                        initSign(accountKeyPair.private)
                        update(signingInput)
                    }.sign()
                    val jws = AcmeFlattenedJws(
                        protected = protectedB64,
                        payload = payloadB64,
                        signature = b64Url(derEcdsaToP1363(derSig))
                    )
                    val res = httpRequest(
                        method = "POST",
                        url = targetUrl,
                        contentType = "application/jose+json",
                        accept = acceptHeader,
                        body = acmeJson.encodeToString(jws)
                    )
                    val nextNonce = res.replayNonce ?: fetchNonce(directory.newNonce) ?: nonce
                    currentNonce = nextNonce
                    if (res.statusCode == 400 && attempt < 2) {
                        val problem = runCatching { acmeJson.decodeFromString<AcmeProblemDetail>(res.body) }.getOrNull()
                        if (problem?.type?.endsWith(":badNonce") == true) {
                            nonce = nextNonce
                            return@repeat
                        }
                    }
                    return res to nextNonce
                }
                error("Reintentos badNonce agotados")
            }

            // 1. Register / locate ACME account
            val (acctResp, _) = signedPost(
                targetUrl = directory.newAccount,
                payloadJson = acmeJson.encodeToString(AcmeNewAccountRequest(termsOfServiceAgreed = true))
            )
            if (!acctResp.isOk) {
                return@withContext Result.failure(IllegalStateException(formatAcmeError("newAccount", acctResp)))
            }
            val accountUrl = acctResp.location
                ?: return@withContext Result.failure(IllegalStateException("Let's Encrypt no devolvió URL de cuenta"))

            // 2. Create order for custom domain
            onProgress("Creando pedido TLS para $cleanDomain...")
            val (orderResp, _) = signedPost(
                targetUrl = directory.newOrder,
                payloadJson = acmeJson.encodeToString(
                    AcmeNewOrderRequest(listOf(AcmeIdentifier(type = "dns", value = cleanDomain)))
                ),
                kidUrl = accountUrl
            )
            if (!orderResp.isOk) {
                return@withContext Result.failure(IllegalStateException(formatAcmeError("newOrder", orderResp)))
            }
            val orderUrl = orderResp.location ?: directory.newOrder
            var order = acmeJson.decodeFromString<AcmeOrderResponse>(orderResp.body)

            // 3. Complete DNS-01 challenges for any non-valid authorization
            for (authUrl in order.authorizations) {
                val (authResp, _) = signedPost(targetUrl = authUrl, payloadJson = "", kidUrl = accountUrl)
                if (!authResp.isOk) {
                    return@withContext Result.failure(IllegalStateException(formatAcmeError("authz", authResp)))
                }
                var authz = acmeJson.decodeFromString<AcmeAuthorizationResponse>(authResp.body)
                if (authz.status == "valid") continue

                val challenge = authz.challenges.firstOrNull { it.type == "dns-01" && it.url.isNotBlank() && it.token.isNotBlank() }
                    ?: return@withContext Result.failure(IllegalStateException("Let's Encrypt no ofreció reto DNS-01 para $cleanDomain"))

                val txtValue = computeDns01TxtValue(challenge.token, thumbprint)
                val challengeRecordName = "_acme-challenge.$cleanDomain"

                onProgress("Creando TXT DNS-01 en Cloudflare...")
                val txtHandle = cloudflareClient.createTxtRecord(
                    apiToken = cleanToken,
                    domainForZone = cleanDomain,
                    recordName = challengeRecordName,
                    txtValue = txtValue,
                    configuredZoneId = configuredZoneId
                ).getOrElse { err ->
                    return@withContext Result.failure(err)
                }

                try {
                    onProgress("Esperando propagación DNS ($challengeRecordName)...")
                    var propagated = false
                    for (check in 1..15) {
                        if (dnsPropagationCheck(challengeRecordName, txtValue)) {
                            propagated = true
                            break
                        }
                        if (check < 15) delay(pollDelayMs)
                    }
                    if (propagated) {
                        delay(pollDelayMs)
                    }

                    onProgress("Validando dominio con Let's Encrypt...")
                    val (trigResp, _) = signedPost(targetUrl = challenge.url, payloadJson = "{}", kidUrl = accountUrl)
                    if (!trigResp.isOk) {
                        return@withContext Result.failure(IllegalStateException(formatAcmeError("challenge", trigResp)))
                    }

                    var validated = false
                    for (poll in 1..20) {
                        delay(pollDelayMs)
                        val (pollResp, _) = signedPost(targetUrl = authUrl, payloadJson = "", kidUrl = accountUrl)
                        if (!pollResp.isOk) continue
                        authz = acmeJson.decodeFromString<AcmeAuthorizationResponse>(pollResp.body)
                        when (authz.status) {
                            "valid" -> {
                                validated = true
                                break
                            }
                            "invalid" -> {
                                val detail = authz.challenges.firstOrNull { it.type == "dns-01" }?.error?.detail
                                    ?: "Validación DNS-01 rechazada"
                                return@withContext Result.failure(IllegalStateException("Let's Encrypt: $detail"))
                            }
                        }
                    }
                    if (!validated) {
                        return@withContext Result.failure(IllegalStateException("Tiempo agotado validando DNS-01 para $cleanDomain"))
                    }
                } finally {
                    withContext(NonCancellable) {
                        cloudflareClient.deleteDnsRecord(
                            apiToken = cleanToken,
                            zoneId = txtHandle.zoneId,
                            recordId = txtHandle.recordId
                        )
                    }
                }
            }

            // Ensure order reaches "ready" or "valid" before finalizing
            for (waitIdx in 1..10) {
                if (order.status == "ready" || order.status == "valid") break
                delay(pollDelayMs)
                val (pollOrderResp, _) = signedPost(targetUrl = orderUrl, payloadJson = "", kidUrl = accountUrl)
                if (pollOrderResp.isOk) {
                    order = acmeJson.decodeFromString<AcmeOrderResponse>(pollOrderResp.body)
                }
                if (order.status == "invalid") {
                    val detail = order.error?.detail ?: "Pedido ACME rechazado"
                    return@withContext Result.failure(IllegalStateException("Let's Encrypt: $detail"))
                }
            }

            // 4. Generate domain key pair + CSR and finalize
            onProgress("Generando clave y emitiendo certificado TLS...")
            val domainKeyPair = generateEcP256KeyPair()
            if (order.status != "valid") {
                if (order.finalize.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Orden ACME sin URL de finalización"))
                }
                val csrDer = generateCsrDer(cleanDomain, domainKeyPair)
                val (finResp, _) = signedPost(
                    targetUrl = order.finalize,
                    payloadJson = acmeJson.encodeToString(AcmeFinalizeRequest(csr = b64Url(csrDer))),
                    kidUrl = accountUrl
                )
                if (!finResp.isOk) {
                    return@withContext Result.failure(IllegalStateException(formatAcmeError("finalize", finResp)))
                }
                order = acmeJson.decodeFromString<AcmeOrderResponse>(finResp.body)
            }

            for (pollIdx in 1..20) {
                if (order.status == "valid" && !order.certificate.isNullOrBlank()) break
                if (order.status == "invalid") {
                    val detail = order.error?.detail ?: "Error al emitir certificado"
                    return@withContext Result.failure(IllegalStateException("Let's Encrypt: $detail"))
                }
                delay(pollDelayMs)
                val (pollResp, _) = signedPost(targetUrl = orderUrl, payloadJson = "", kidUrl = accountUrl)
                if (pollResp.isOk) {
                    order = acmeJson.decodeFromString<AcmeOrderResponse>(pollResp.body)
                }
            }

            val certUrl = order.certificate
            if (order.status != "valid" || certUrl.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Let's Encrypt no entregó la URL del certificado"))
            }

            // 5. Download full PEM chain and install atomically into TlsCertificateManager
            onProgress("Descargando e instalando certificado firmado...")
            val (certResp, _) = signedPost(
                targetUrl = certUrl,
                payloadJson = "",
                kidUrl = accountUrl,
                acceptHeader = "application/pem-certificate-chain"
            )
            if (!certResp.isOk || certResp.body.isBlank()) {
                return@withContext Result.failure(IllegalStateException(formatAcmeError("certificate", certResp)))
            }

            TlsCertificateManager(context).installPemChainAndKey(certResp.body, domainKeyPair.private)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun fetchNonce(nonceUrl: String): String? =
        runCatching { httpRequest(method = "HEAD", url = nonceUrl).replayNonce }.getOrNull()

    private fun loadOrGenerateAccountKeyPair(context: Context): KeyPair {
        val certsDir = File(context.filesDir, "certs").apply { mkdirs() }
        val privFile = File(certsDir, ACCOUNT_PRIV_FILE)
        val pubFile = File(certsDir, ACCOUNT_PUB_FILE)
        if (privFile.exists() && pubFile.exists()) {
            val loaded = runCatching {
                val kf = KeyFactory.getInstance("EC")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                KeyPair(pub, priv)
            }.getOrNull()
            if (loaded != null) return loaded
        }
        val kp = generateEcP256KeyPair()
        privFile.writeBytes(kp.private.encoded)
        pubFile.writeBytes(kp.public.encoded)
        return kp
    }

    private fun generateEcP256KeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

    private data class HttpResult(
        val statusCode: Int,
        val body: String,
        val replayNonce: String?,
        val location: String?
    ) {
        val isOk: Boolean get() = statusCode in 200..299
    }

    private fun httpRequest(
        method: String,
        url: String,
        contentType: String? = null,
        accept: String = "application/json",
        body: String? = null
    ): HttpResult {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "TeslaAAProjection/1.4")
            if (contentType != null) {
                setRequestProperty("Content-Type", contentType)
            }
            if (body != null) {
                doOutput = true
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream ?: conn.inputStream else conn.inputStream
            val bodyText = if (method == "HEAD") {
                ""
            } else {
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }
            HttpResult(
                statusCode = code,
                body = bodyText,
                replayNonce = conn.getHeaderField("Replay-Nonce")?.trim()?.takeIf { it.isNotEmpty() },
                location = conn.getHeaderField("Location")?.trim()?.takeIf { it.isNotEmpty() }
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun formatAcmeError(step: String, resp: HttpResult): String {
        val problem = runCatching { acmeJson.decodeFromString<AcmeProblemDetail>(resp.body) }.getOrNull()
        val detail = problem?.detail?.takeIf { it.isNotBlank() }
        return if (detail != null) {
            "Let's Encrypt ($step ${resp.statusCode}): $detail"
        } else {
            "Error ACME en $step (HTTP ${resp.statusCode})"
        }
    }

    companion object {
        const val LETS_ENCRYPT_PROD_DIRECTORY = "https://acme-v02.api.letsencrypt.org/directory"
        const val AUTO_RENEW_THRESHOLD_DAYS = 30
        const val FAILED_ATTEMPT_COOLDOWN_MS = 6L * 60L * 60L * 1000L

        private const val ACCOUNT_PRIV_FILE = "acme_account_ec256.priv"
        private const val ACCOUNT_PUB_FILE = "acme_account_ec256.pub"
        private const val HTTP_TIMEOUT_MS = 15_000

        private val acmeJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun needsRenewal(
            meta: CertificateMetadata?,
            targetDomain: String,
            thresholdDays: Int = AUTO_RENEW_THRESHOLD_DAYS
        ): Boolean {
            if (meta == null) return true
            if (!meta.isTrustedPublicCert) return true
            if (!meta.coversHost(targetDomain)) return true
            return meta.daysRemaining <= thresholdDays
        }

        fun derEcdsaToP1363(der: ByteArray, componentSize: Int = 32): ByteArray {
            val seq = ASN1Sequence.getInstance(der)
            require(seq.size() == 2) { "Firma ECDSA DER inválida" }
            val r = (seq.getObjectAt(0) as ASN1Integer).positiveValue.toByteArray()
            val s = (seq.getObjectAt(1) as ASN1Integer).positiveValue.toByteArray()
            val out = ByteArray(componentSize * 2)
            copyUnsignedFixed(r, out, 0, componentSize)
            copyUnsignedFixed(s, out, componentSize, componentSize)
            return out
        }

        fun computeJwkThumbprint(pubKey: ECPublicKey): String {
            val jwk = ecPublicKeyToJwk(pubKey)
            // RFC 7638 canonical JSON with lexicographical keys, no whitespace
            val canonical = """{"crv":"${jwk.crv}","kty":"${jwk.kty}","x":"${jwk.x}","y":"${jwk.y}"}"""
            val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return b64Url(hash)
        }

        fun computeDns01TxtValue(token: String, jwkThumbprint: String): String {
            val keyAuth = "$token.$jwkThumbprint".toByteArray(Charsets.US_ASCII)
            val hash = MessageDigest.getInstance("SHA-256").digest(keyAuth)
            return b64Url(hash)
        }

        fun generateCsrDer(domain: String, domainKeyPair: KeyPair): ByteArray {
            val clean = domain.trim().trimEnd('.').lowercase()
            val subject = X500Name("CN=$clean")
            val extGen = ExtensionsGenerator()
            val san = GeneralNames(GeneralName(GeneralName.dNSName, clean))
            extGen.addExtension(Extension.subjectAlternativeName, false, san)
            val csrBuilder = JcaPKCS10CertificationRequestBuilder(subject, domainKeyPair.public)
                .addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest, extGen.generate())
            val signer = JcaContentSignerBuilder("SHA256withECDSA").build(domainKeyPair.private)
            return csrBuilder.build(signer).encoded
        }

        private fun ecPublicKeyToJwk(pubKey: ECPublicKey): AcmeJwk {
            val x = bigIntToFixedBytes(pubKey.w.affineX, 32)
            val y = bigIntToFixedBytes(pubKey.w.affineY, 32)
            return AcmeJwk(crv = "P-256", kty = "EC", x = b64Url(x), y = b64Url(y))
        }

        private fun bigIntToFixedBytes(value: BigInteger, size: Int): ByteArray {
            val out = ByteArray(size)
            copyUnsignedFixed(value.toByteArray(), out, 0, size)
            return out
        }

        private fun copyUnsignedFixed(src: ByteArray, dst: ByteArray, dstOffset: Int, len: Int) {
            var start = 0
            while (start < src.size && src[start] == 0.toByte()) {
                start++
            }
            val effective = src.size - start
            require(effective <= len) { "Componente EC excede $len bytes ($effective)" }
            if (effective > 0) {
                System.arraycopy(src, start, dst, dstOffset + (len - effective), effective)
            }
        }

        private fun b64Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        suspend fun checkCloudflareDohTxt(recordName: String, expectedTxt: String): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    val encodedName = URLEncoder.encode(recordName, Charsets.UTF_8.name())
                    val conn = (URL("https://cloudflare-dns.com/dns-query?name=$encodedName&type=TXT")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 5_000
                        readTimeout = 5_000
                        useCaches = false
                        setRequestProperty("Accept", "application/dns-json")
                    }
                    try {
                        if (conn.responseCode !in 200..299) return@withContext false
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val parsed = acmeJson.decodeFromString<DohResponse>(body)
                        parsed.Status == 0 && parsed.Answer.any { item ->
                            item.type == 16 && item.data.trim().removeSurrounding("\"") == expectedTxt
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault(false)
            }
    }
}
