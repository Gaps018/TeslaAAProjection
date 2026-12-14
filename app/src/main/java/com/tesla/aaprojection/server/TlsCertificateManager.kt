package com.tesla.aaprojection.server

import android.content.Context
import com.tesla.aaprojection.domain.model.CertificateMetadata
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date

/**
 * Provides the PKCS#12 [KeyStore] for Ktor Netty's HTTPS/WSS connector (`port 8443`).
 *
 * Priority order:
 * 0. User-imported PKCS#12 certificate in `filesDir/certs/imported_identity.p12`.
 * 1. Bundled signed certificate in `assets/certs/keystore.p12` (Let's Encrypt `*.example.com` chain).
 * 2. Bundled PEM chain fallback (`assets/certs/fullchain.pem` + `assets/certs/privkey.pem`).
 * 3. Persistent local X.509v3 certificate generated with BouncyCastle as a last resort.
 */
class TlsCertificateManager(private val context: Context) {

    data class LoadedTlsIdentity(
        val keyStore: KeyStore,
        val keyAlias: String,
        val password: String,
        val isBundledAsset: Boolean,
        val certificatePem: String,
        val metadata: CertificateMetadata
    )

    fun loadOrGenerateIdentity(
        domain: String,
        localIps: List<String> = emptyList(),
        bundledAssetPath: String = DEFAULT_ASSET_KEYSTORE,
        bundledPassword: String = DEFAULT_KEYSTORE_PASSWORD,
        bundledAlias: String = DEFAULT_KEY_ALIAS
    ): LoadedTlsIdentity {
        loadImportedKeyStore()?.let { (ks, alias) ->
            val cert = ks.getCertificate(alias) as? X509Certificate
            if (cert != null) {
                return LoadedTlsIdentity(
                    keyStore = ks,
                    keyAlias = alias,
                    password = DEFAULT_KEYSTORE_PASSWORD,
                    isBundledAsset = false,
                    certificatePem = exportPem(cert),
                    metadata = buildMetadata(cert, isUserImported = true, isBundledAsset = false)
                )
            }
        }

        loadBundledKeyStore(bundledAssetPath, bundledPassword, bundledAlias)?.let { ks ->
            val cert = ks.getCertificate(bundledAlias) as? X509Certificate
            if (cert != null) {
                return LoadedTlsIdentity(
                    keyStore = ks,
                    keyAlias = bundledAlias,
                    password = bundledPassword,
                    isBundledAsset = true,
                    certificatePem = exportPem(cert),
                    metadata = buildMetadata(cert, isUserImported = false, isBundledAsset = true)
                )
            }
        }

        loadBundledPemChain(DEFAULT_ASSET_FULLCHAIN, DEFAULT_ASSET_PRIVKEY, bundledPassword, bundledAlias)?.let { ks ->
            val cert = ks.getCertificate(bundledAlias) as? X509Certificate
            if (cert != null) {
                return LoadedTlsIdentity(
                    keyStore = ks,
                    keyAlias = bundledAlias,
                    password = bundledPassword,
                    isBundledAsset = true,
                    certificatePem = exportPem(cert),
                    metadata = buildMetadata(cert, isUserImported = false, isBundledAsset = true)
                )
            }
        }

        val normalizedDomain = domain.trim().lowercase().ifBlank { DEFAULT_DOMAIN }
        val p12File = localFallbackFile(normalizedDomain)

        val keyStore = if (p12File.exists()) {
            runCatching {
                KeyStore.getInstance("PKCS12").apply {
                    p12File.inputStream().use { load(it, DEFAULT_KEYSTORE_PASSWORD.toCharArray()) }
                }
            }.getOrNull()
        } else {
            null
        } ?: generateAndPersistLocalKeyStore(p12File, normalizedDomain, localIps)

        val cert = keyStore.getCertificate(DEFAULT_KEY_ALIAS) as? X509Certificate
        val metadata = cert?.let { buildMetadata(it, isUserImported = false, isBundledAsset = false) }
            ?: CertificateMetadata(
                subjectCn = normalizedDomain,
                issuer = "Local",
                expiresAtMs = 0L,
                daysRemaining = 0,
                isUserImported = false,
                isBundledAsset = false
            )
        return LoadedTlsIdentity(
            keyStore = keyStore,
            keyAlias = DEFAULT_KEY_ALIAS,
            password = DEFAULT_KEYSTORE_PASSWORD,
            isBundledAsset = false,
            certificatePem = exportPem(cert),
            metadata = metadata
        )
    }

    fun importPkcs12Bytes(bytes: ByteArray, sourcePassword: String): Result<CertificateMetadata> {
        return runCatching {
            val candidates = listOf(sourcePassword, "", DEFAULT_KEYSTORE_PASSWORD).distinct()
            var loadedKs: KeyStore? = null
            var usedPassword = sourcePassword
            var lastError: Throwable? = null

            for (candidate in candidates) {
                try {
                    val ks = KeyStore.getInstance("PKCS12")
                    ByteArrayInputStream(bytes).use { ks.load(it, candidate.toCharArray()) }
                    loadedKs = ks
                    usedPassword = candidate
                    break
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            val sourceKs = loadedKs ?: throw (lastError ?: IllegalArgumentException("No se pudo abrir el archivo PKCS#12"))
            val keyAlias = sourceKs.aliases().toList().firstOrNull { sourceKs.isKeyEntry(it) }
                ?: throw IllegalArgumentException("El archivo .p12 no contiene ninguna clave privada.")

            val privateKey = (runCatching { sourceKs.getKey(keyAlias, usedPassword.toCharArray()) }.getOrNull()
                ?: runCatching { sourceKs.getKey(keyAlias, CharArray(0)) }.getOrNull()) as? PrivateKey
                ?: throw IllegalArgumentException("Contraseña incorrecta para la clave privada del .p12.")

            val rawChain = sourceKs.getCertificateChain(keyAlias)
            val certChain = if (!rawChain.isNullOrEmpty()) {
                rawChain
            } else {
                val single = sourceKs.getCertificate(keyAlias)
                    ?: throw IllegalArgumentException("El archivo .p12 no contiene certificado X.509.")
                arrayOf(single)
            }
            val leafCert = certChain.firstOrNull() as? X509Certificate
                ?: throw IllegalArgumentException("Certificado X.509 inválido en el .p12.")

            persistImportedIdentity(privateKey, certChain)
        }
    }

    fun installPemChainAndKey(fullchainPem: String, privateKey: PrivateKey): Result<CertificateMetadata> {
        return runCatching {
            val parsedCerts = ByteArrayInputStream(fullchainPem.toByteArray(Charsets.UTF_8)).use { stream ->
                CertificateFactory.getInstance("X.509").generateCertificates(stream)
            }.toList()
            if (parsedCerts.isEmpty()) {
                throw IllegalArgumentException("La cadena PEM descargada no contiene certificados X.509.")
            }
            val certChain = parsedCerts.toTypedArray<Certificate>()
            persistImportedIdentity(privateKey, certChain)
        }
    }

    fun installPemChainAndKeyPem(fullchainPem: String, privkeyPem: String): Result<CertificateMetadata> {
        return runCatching {
            val parsedCerts = ByteArrayInputStream(fullchainPem.toByteArray(Charsets.UTF_8)).use { stream ->
                CertificateFactory.getInstance("X.509").generateCertificates(stream)
            }.toList()
            if (parsedCerts.isEmpty()) {
                throw IllegalArgumentException("La cadena PEM recibida no contiene certificados X.509.")
            }
            val preferredAlg = parsedCerts.first().publicKey.algorithm
            val privateKey = parsePrivateKeyPem(privkeyPem, preferredAlg)
            persistImportedIdentity(privateKey, parsedCerts.toTypedArray<Certificate>())
        }
    }

    private fun parsePrivateKeyPem(keyPem: String, preferredAlg: String): PrivateKey {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        val bcParsed = runCatching {
            val obj = PEMParser(StringReader(keyPem)).use { it.readObject() }
            val converter = JcaPEMKeyConverter()
            when (obj) {
                is PEMKeyPair -> converter.getKeyPair(obj).private
                is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> converter.getPrivateKey(obj)
                else -> null
            }
        }.getOrNull()
        if (bcParsed != null) return bcParsed

        val stripped = keyPem
            .replace(Regex("-----BEGIN [^-]+-----"), "")
            .replace(Regex("-----END [^-]+-----"), "")
            .replace(Regex("\\s+"), "")
        val keyBytes = Base64.getDecoder().decode(stripped)
        val keySpec = PKCS8EncodedKeySpec(keyBytes)
        return runCatching { KeyFactory.getInstance(preferredAlg).generatePrivate(keySpec) }
            .recoverCatching { KeyFactory.getInstance("EC").generatePrivate(keySpec) }
            .recoverCatching { KeyFactory.getInstance("RSA").generatePrivate(keySpec) }
            .getOrThrow()
    }

    private fun persistImportedIdentity(
        privateKey: PrivateKey,
        certChain: Array<Certificate>
    ): CertificateMetadata {
        val leafCert = certChain.firstOrNull() as? X509Certificate
            ?: throw IllegalArgumentException("Certificado X.509 inválido en la cadena.")

        val normalizedPass = DEFAULT_KEYSTORE_PASSWORD.toCharArray()
        val normalizedKs = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(DEFAULT_KEY_ALIAS, privateKey, normalizedPass, certChain)
        }

        val targetFile = importedIdentityFile()
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        tempFile.outputStream().use { normalizedKs.store(it, normalizedPass) }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }

        return buildMetadata(leafCert, isUserImported = true, isBundledAsset = false)
    }

    fun clearImportedCertificate(): Boolean {
        val file = importedIdentityFile()
        return !file.exists() || file.delete()
    }

    fun inspectActiveCertificateMetadata(domain: String): CertificateMetadata? {
        loadImportedKeyStore()?.let { (ks, alias) ->
            (ks.getCertificate(alias) as? X509Certificate)?.let {
                return buildMetadata(it, isUserImported = true, isBundledAsset = false)
            }
        }
        loadBundledKeyStore(DEFAULT_ASSET_KEYSTORE, DEFAULT_KEYSTORE_PASSWORD, DEFAULT_KEY_ALIAS)?.let { ks ->
            (ks.getCertificate(DEFAULT_KEY_ALIAS) as? X509Certificate)?.let {
                return buildMetadata(it, isUserImported = false, isBundledAsset = true)
            }
        }
        runCatching {
            context.assets.open(DEFAULT_ASSET_FULLCHAIN).use { stream ->
                CertificateFactory.getInstance("X.509").generateCertificates(stream)
                    .firstOrNull() as? X509Certificate
            }
        }.getOrNull()?.let {
            return buildMetadata(it, isUserImported = false, isBundledAsset = true)
        }
        val normalizedDomain = domain.trim().lowercase().ifBlank { DEFAULT_DOMAIN }
        val localFile = localFallbackFile(normalizedDomain)
        if (localFile.exists()) {
            runCatching {
                KeyStore.getInstance("PKCS12").apply {
                    localFile.inputStream().use { load(it, DEFAULT_KEYSTORE_PASSWORD.toCharArray()) }
                }.getCertificate(DEFAULT_KEY_ALIAS) as? X509Certificate
            }.getOrNull()?.let {
                return buildMetadata(it, isUserImported = false, isBundledAsset = false)
            }
        }
        return null
    }

    private fun importedIdentityFile(): File =
        File(File(context.filesDir, "certs"), IMPORTED_KEYSTORE_FILE)

    private fun localFallbackFile(normalizedDomain: String): File {
        val certsDir = File(context.filesDir, "certs").apply { mkdirs() }
        val sanitizedName = normalizedDomain.replace(Regex("[^a-z0-9.-]"), "_")
        return File(certsDir, "local_$sanitizedName.p12")
    }

    private fun loadImportedKeyStore(): Pair<KeyStore, String>? {
        val file = importedIdentityFile()
        if (!file.exists()) return null
        return runCatching {
            val ks = KeyStore.getInstance("PKCS12").apply {
                file.inputStream().use { load(it, DEFAULT_KEYSTORE_PASSWORD.toCharArray()) }
            }
            val alias = if (ks.containsAlias(DEFAULT_KEY_ALIAS) && ks.isKeyEntry(DEFAULT_KEY_ALIAS)) {
                DEFAULT_KEY_ALIAS
            } else {
                ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) } ?: return null
            }
            ks to alias
        }.getOrNull()
    }

    private fun loadBundledKeyStore(
        assetPath: String,
        password: String,
        alias: String
    ): KeyStore? {
        return runCatching {
            context.assets.open(assetPath).use { stream ->
                KeyStore.getInstance("PKCS12").apply {
                    load(stream, password.toCharArray())
                    if (!containsAlias(alias)) return null
                }
            }
        }.getOrNull()
    }

    private fun loadBundledPemChain(
        fullchainPath: String,
        privkeyPath: String,
        password: String,
        alias: String
    ): KeyStore? {
        return runCatching {
            val certs = context.assets.open(fullchainPath).use { stream ->
                CertificateFactory.getInstance("X.509").generateCertificates(stream)
            }
            if (certs.isEmpty()) return null

            val keyPem = context.assets.open(privkeyPath).bufferedReader().use { it.readText() }
            val preferredAlg = certs.first().publicKey.algorithm
            val privateKey = parsePrivateKeyPem(keyPem, preferredAlg)

            val passChars = password.toCharArray()
            KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry(alias, privateKey, passChars, certs.toTypedArray())
            }
        }.getOrNull()
    }

    private fun generateAndPersistLocalKeyStore(
        targetFile: File,
        domain: String,
        localIps: List<String>
    ): KeyStore {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }

        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()

        val now = System.currentTimeMillis()
        val subject = X500Name("CN=$domain, O=TeslaAAProjection, C=US")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(now),
            Date(now - 86_400_000L),
            Date(now + 3650L * 86_400_000L),
            subject,
            keyPair.public
        )

        val sanEntries = buildList {
            add(GeneralName(GeneralName.dNSName, domain))
            add(GeneralName(GeneralName.dNSName, "*.$domain"))
            add(GeneralName(GeneralName.dNSName, "localhost"))
            add(GeneralName(GeneralName.iPAddress, "127.0.0.1"))
            add(GeneralName(GeneralName.iPAddress, "198.18.0.1"))
            localIps.distinct().forEach { ip ->
                runCatching { add(GeneralName(GeneralName.iPAddress, ip)) }
            }
        }

        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment or KeyUsage.keyCertSign)
        )
        builder.addExtension(
            Extension.extendedKeyUsage,
            false,
            ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth)
        )
        builder.addExtension(
            Extension.subjectAlternativeName,
            false,
            GeneralNames(sanEntries.toTypedArray())
        )

        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        val passChars = DEFAULT_KEYSTORE_PASSWORD.toCharArray()
        val ks = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(DEFAULT_KEY_ALIAS, keyPair.private, passChars, arrayOf(cert))
        }
        targetFile.outputStream().use { ks.store(it, passChars) }
        return ks
    }

    private fun buildMetadata(
        cert: X509Certificate,
        isUserImported: Boolean,
        isBundledAsset: Boolean
    ): CertificateMetadata {
        val subjectDn = cert.subjectX500Principal.name
        val issuerDn = cert.issuerX500Principal.name
        val subjectCn = extractRdnValue(subjectDn, "CN") ?: subjectDn
        val issuerOrg = extractRdnValue(issuerDn, "O")
        val issuerCn = extractRdnValue(issuerDn, "CN")
        val issuerLabel = when {
            issuerOrg != null && issuerCn != null && issuerOrg != issuerCn -> "$issuerOrg ($issuerCn)"
            issuerOrg != null -> issuerOrg
            issuerCn != null -> issuerCn
            else -> issuerDn
        }
        val expiresAtMs = cert.notAfter.time
        val daysRemaining = ((expiresAtMs - System.currentTimeMillis()) / 86_400_000L).toInt()
        val dnsNames = runCatching {
            cert.subjectAlternativeNames
                ?.mapNotNull { entry ->
                    val type = entry.getOrNull(0) as? Int
                    val value = entry.getOrNull(1) as? String
                    if (type == 2 && !value.isNullOrBlank()) {
                        value.trim().trimEnd('.').lowercase()
                    } else {
                        null
                    }
                }
                ?.distinct()
                .orEmpty()
        }.getOrDefault(emptyList())
        return CertificateMetadata(
            subjectCn = subjectCn,
            issuer = issuerLabel,
            expiresAtMs = expiresAtMs,
            daysRemaining = daysRemaining,
            isUserImported = isUserImported,
            isBundledAsset = isBundledAsset,
            dnsNames = dnsNames
        )
    }

    private fun extractRdnValue(dn: String, key: String): String? {
        val match = Regex("(?:^|,)\\s*$key=([^,]+)", RegexOption.IGNORE_CASE).find(dn)
        return match?.groupValues?.getOrNull(1)?.trim()?.removeSurrounding("\"")
    }

    private fun exportPem(cert: X509Certificate?): String {
        if (cert == null) return ""
        val b64 = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded)
        return "-----BEGIN CERTIFICATE-----\n$b64\n-----END CERTIFICATE-----\n"
    }

    companion object {
        const val DEFAULT_DOMAIN = "local.example.com"
        const val DEFAULT_ASSET_KEYSTORE = "certs/keystore.p12"
        const val DEFAULT_ASSET_FULLCHAIN = "certs/fullchain.pem"
        const val DEFAULT_ASSET_PRIVKEY = "certs/privkey.pem"
        const val DEFAULT_KEYSTORE_PASSWORD = "tesla_aa_keystore"
        const val DEFAULT_KEY_ALIAS = "tesla-aa"
        private const val IMPORTED_KEYSTORE_FILE = "imported_identity.p12"
    }
}
