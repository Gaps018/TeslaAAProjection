package com.tesla.aaprojection.aap.ssl

import android.annotation.SuppressLint
import android.content.Context
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Security
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * In-memory [SSLEngine] manager for Android Auto Protocol (AAP) encapsulated TLS.
 *
 * AAP wraps TLS handshake bytes inside Channel-0 `SSL_HANDSHAKE` (`0x0003`) frames and
 * encrypts subsequent frames individually with `FLAG_ENCRYPTED` (`0x08`).
 */
class AapSslEngineProvider(
    private val context: Context? = null
) {
    private val wrapLock = Any()
    private val unwrapLock = Any()

    fun createEngine(
        clientMode: Boolean = true,
        keyStore: KeyStore? = loadAssetHeadUnitKeyStore() ?: buildOfficialHeadUnitKeyStore(),
        password: CharArray = DEFAULT_KEYSTORE_PASS
    ): SSLEngine {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, password)
        }
        val trustAllLoopback = arrayOf<TrustManager>(LoopbackTrustManager())
        val sslContext = SSLContext.getInstance("TLSv1.2").apply {
            init(kmf.keyManagers, trustAllLoopback, SecureRandom())
        }
        return sslContext.createSSLEngine().apply {
            useClientMode = clientMode
        }
    }

    /**
     * Advances the TLS handshake state machine with optional [inboundBytes] received from
     * an `SSL_HANDSHAKE` frame, emitting any outbound handshake records through [onOutboundRecord].
     *
     * @return `true` once the TLS handshake completes (`FINISHED` or `NOT_HANDSHAKING`).
     */
    fun stepHandshake(
        engine: SSLEngine,
        inboundBytes: ByteArray = ByteArray(0),
        onOutboundRecord: (ByteArray) -> Unit
    ): Boolean {
        val session = engine.session
        val netIn = ByteBuffer.wrap(inboundBytes)
        var appIn = ByteBuffer.allocate(session.applicationBufferSize.coerceAtLeast(32_768))
        var netOut = ByteBuffer.allocate(session.packetBufferSize.coerceAtLeast(32_768))
        val emptyAppOut = ByteBuffer.allocate(0)
        val outboundFlight = ByteArrayOutputStream()

        try {
            var safetyCounter = 0
            while (safetyCounter++ < 64) {
                when (engine.handshakeStatus) {
                    SSLEngineResult.HandshakeStatus.FINISHED,
                    SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING -> return true

                    SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                        var task = engine.delegatedTask
                        while (task != null) {
                            task.run()
                            task = engine.delegatedTask
                        }
                    }

                    SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                        netOut.clear()
                        val res = synchronized(wrapLock) {
                            engine.wrap(emptyAppOut, netOut)
                        }
                        when (res.status) {
                            SSLEngineResult.Status.OK -> {
                                netOut.flip()
                                if (netOut.hasRemaining()) {
                                    val outBytes = ByteArray(netOut.remaining())
                                    netOut.get(outBytes)
                                    outboundFlight.write(outBytes)
                                }
                                if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) {
                                    return true
                                }
                            }
                            SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                                netOut = ByteBuffer.allocate(netOut.capacity() * 2)
                            }
                            SSLEngineResult.Status.BUFFER_UNDERFLOW,
                            SSLEngineResult.Status.CLOSED -> return false
                        }
                    }

                    SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                        if (!netIn.hasRemaining()) {
                            return false
                        }
                        appIn.clear()
                        val res = synchronized(unwrapLock) {
                            engine.unwrap(netIn, appIn)
                        }
                        when (res.status) {
                            SSLEngineResult.Status.OK -> {
                                if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) {
                                    return true
                                }
                            }
                            SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                                appIn = ByteBuffer.allocate(appIn.capacity() * 2)
                            }
                            SSLEngineResult.Status.BUFFER_UNDERFLOW -> return false
                            SSLEngineResult.Status.CLOSED -> return false
                        }
                    }

                    else -> return false
                }
            }
            return engine.handshakeStatus == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
        } finally {
            if (outboundFlight.size() > 0) {
                onOutboundRecord(outboundFlight.toByteArray())
            }
        }
    }

    fun encrypt(engine: SSLEngine, plainBytes: ByteArray): ByteArray = synchronized(wrapLock) {
        val src = ByteBuffer.wrap(plainBytes)
        var dst = ByteBuffer.allocate(
            (plainBytes.size + engine.session.packetBufferSize).coerceAtLeast(32_768)
        )
        val out = ByteArrayOutputStream(plainBytes.size + 64)

        while (src.hasRemaining()) {
            dst.clear()
            val res = engine.wrap(src, dst)
            when (res.status) {
                SSLEngineResult.Status.OK -> {
                    dst.flip()
                    if (dst.hasRemaining()) {
                        val chunk = ByteArray(dst.remaining())
                        dst.get(chunk)
                        out.write(chunk)
                    }
                }
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    dst = ByteBuffer.allocate(dst.capacity() * 2)
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW,
                SSLEngineResult.Status.CLOSED -> break
            }
        }
        out.toByteArray()
    }

    fun decrypt(engine: SSLEngine, encryptedBytes: ByteArray): ByteArray = synchronized(unwrapLock) {
        val src = ByteBuffer.wrap(encryptedBytes)
        var dst = ByteBuffer.allocate(
            (encryptedBytes.size + engine.session.applicationBufferSize).coerceAtLeast(32_768)
        )
        val out = ByteArrayOutputStream(encryptedBytes.size)

        while (src.hasRemaining()) {
            dst.clear()
            val res = engine.unwrap(src, dst)
            when (res.status) {
                SSLEngineResult.Status.OK -> {
                    dst.flip()
                    if (dst.hasRemaining()) {
                        val chunk = ByteArray(dst.remaining())
                        dst.get(chunk)
                        out.write(chunk)
                    }
                }
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    dst = ByteBuffer.allocate(dst.capacity() * 2)
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW,
                SSLEngineResult.Status.CLOSED -> break
            }
        }
        out.toByteArray()
    }

    private fun loadAssetHeadUnitKeyStore(): KeyStore? {
        val ctx = context ?: return null
        return runCatching {
            ctx.assets.open(ASSET_HEADUNIT_KEYSTORE).use { stream ->
                KeyStore.getInstance("PKCS12").apply {
                    load(stream, DEFAULT_KEYSTORE_PASS)
                }
            }
        }.getOrNull()
    }

    private fun buildOfficialHeadUnitKeyStore(): KeyStore {
        ensureBouncyCastleProvider()
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(HEADUNIT_CERT_PEM.byteInputStream()) as X509Certificate

        val parsedObj = PEMParser(StringReader(HEADUNIT_KEY_PEM)).use { it.readObject() }
        val converter = JcaPEMKeyConverter()
        val privateKey = when (parsedObj) {
            is PEMKeyPair -> converter.getKeyPair(parsedObj).private
            is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> converter.getPrivateKey(parsedObj)
            else -> throw IllegalStateException("Unsupported head unit private key format")
        }

        return KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("headunit", privateKey, DEFAULT_KEYSTORE_PASS, arrayOf(cert))
        }
    }

    private fun ensureBouncyCastleProvider() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    @SuppressLint("CustomX509TrustManager")
    private class LoopbackTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val ASSET_HEADUNIT_KEYSTORE = "certs/aap_headunit.p12"
        private val DEFAULT_KEYSTORE_PASS = "aa_headunit".toCharArray()

        // Publicly documented AOSP / Google Automotive Link Head Unit client identity (`f1xpl/aasdk`)
        private const val HEADUNIT_CERT_PEM =
            "-----BEGIN CERTIFICATE-----\n" +
                "MIIDKjCCAhICARswDQYJKoZIhvcNAQELBQAwWzELMAkGA1UEBhMCVVMxEzARBgNV\n" +
                "BAgMCkNhbGlmb3JuaWExFjAUBgNVBAcMDU1vdW50YWluIFZpZXcxHzAdBgNVBAoM\n" +
                "Fkdvb2dsZSBBdXRvbW90aXZlIExpbmswJhcRMTQwNzA0MDAwMDAwLTA3MDAXETQ1\n" +
                "MDQyOTE0MjgzOC0wNzAwMFMxCzAJBgNVBAYTAkpQMQ4wDAYDVQQIDAVUb2t5bzER\n" +
                "MA8GA1UEBwwISGFjaGlvamkxFDASBgNVBAoMC0pWQyBLZW53b29kMQswCQYDVQQL\n" +
                "DAIwMTCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBAM911mNnUfx+WJtx\n" +
                "uk06GO7kXRW/gXUVNQBkbAFZmVdVNvLoEQNthi2X8WCOwX6n6oMPxU2MGJnvicP3\n" +
                "6kBqfHhfQ2Fvqlf7YjjhgBHh0lqKShVPxIvdatBjVQ76aym5H3GpkigLGkmeyiVo\n" +
                "VO8oc3cJ1bO96wFRmk7kJbYcEjQyakODPDu4QgWUTwp1Z8Dn41ARMG5OFh6otITL\n" +
                "XBzj9REkUPkxfS03dBXGr5/LIqvSsnxib1hJ47xnYJXROUsBy3e6T+fYZEEzZa7y\n" +
                "7tFioHIQ8G/TziPmvFzmQpaWMGiYfoIgX8WoR3GD1diYW+wBaZTW+4SFUZJmRKgq\n" +
                "TbMNFkMCAwEAATANBgkqhkiG9w0BAQsFAAOCAQEAsGdH5VFn78WsBElMXaMziqFC\n" +
                "zmilkvr85/QpGCIztI0FdF6xyMBJk/gYs2thwvF+tCCpXoO8mjgJuvJZlwr6fHzK\n" +
                "Ox5hNUb06AeMtsUzUfFjSZXKrSR+XmclVd+Z6/ie33VhGePOPTKYmJ/PPfTT9wvT\n" +
                "93qswcxhA+oX5yqLbU3uDPF1ZnJaEeD/YN45K/4eEA4/0SDXaWW14OScdS2LV0Bc\n" +
                "YmsbkPVNYZn37FlY7e2Z4FUphh0A7yME2Eh/e57QxWrJ1wubdzGnX8mrABc67ADU\n" +
                "U5r9tlTRqMs7FGOk6QS2Cxp4pqeVQsrPts4OEwyPUyb3LfFNo3+sP111D9zEow==\n" +
                "-----END CERTIFICATE-----\n"

        private const val HEADUNIT_KEY_PEM =
            "-----BEGIN RSA PRIVATE KEY-----\n" +
                "MIIEowIBAAKCAQEAz3XWY2dR/H5Ym3G6TToY7uRdFb+BdRU1AGRsAVmZV1U28ugR\n" +
                "A22GLZfxYI7Bfqfqgw/FTYwYme+Jw/fqQGp8eF9DYW+qV/tiOOGAEeHSWopKFU/E\n" +
                "i91q0GNVDvprKbkfcamSKAsaSZ7KJWhU7yhzdwnVs73rAVGaTuQlthwSNDJqQ4M8\n" +
                "O7hCBZRPCnVnwOfjUBEwbk4WHqi0hMtcHOP1ESRQ+TF9LTd0Fcavn8siq9KyfGJv\n" +
                "WEnjvGdgldE5SwHLd7pP59hkQTNlrvLu0WKgchDwb9POI+a8XOZClpYwaJh+giBf\n" +
                "xahHcYPV2Jhb7AFplNb7hIVRkmZEqCpNsw0WQwIDAQABAoIBAB2u7ZLheKCY71Km\n" +
                "bhKYqnKb6BmxgfNfqmq4858p07/kKG2O+Mg1xooFgHrhUhwuKGbCPee/kNGNrXeF\n" +
                "pFW9JrwOXVS2pnfaNw6ObUWhuvhLaxgrhqLAdoUEgWoYOHcKzs3zhj8Gf6di+edq\n" +
                "SyTA8+xnUtVZ6iMRKvP4vtCUqaIgBnXdmQbGINP+/4Qhb5R7XzMt/xPe6uMyAIyC\n" +
                "y5Fm9HnvekaepaeFEf3bh4NV1iN/R8px6cFc6ELYxIZc/4Xbm91WGqSdB0iSriaZ\n" +
                "TjgrmaFjSO40tkCaxI9N6DGzJpmpnMn07ifhl2VjnGOYwtyuh6MKEnyLqTrTg9x0\n" +
                "i3mMwskCgYEA9IyljPRerXxHUAJt+cKOayuXyNt80q9PIcGbyRNvn7qIY6tr5ut+\n" +
                "ZbaFgfgHdSJ/4nICRq02HpeDJ8oj9BmhTAhcX6c1irH5ICjRlt40qbPwemIcpybt\n" +
                "mb+DoNYbI8O4dUNGH9IPfGK8dRpOok2m+ftfk94GmykWbZF5CnOKIp8CgYEA2Syc\n" +
                "5xlKB5Qk2ZkwXIzxbzozSfunHhWWdg4lAbyInwa6Y5GB35UNdNWI8TAKZsN2fKvX\n" +
                "RFgCjbPreUbREJaM3oZ92o5X4nFxgjvAE1tyRqcPVbdKbYZgtcqqJX06sW/g3r/3\n" +
                "RH0XPj2SgJIHew9sMzjGWDViMHXLmntI8rVA7d0CgYBOr36JFwvrqERN0ypNpbMr\n" +
                "epBRGYZVSAEfLGuSzEUrUNqXr019tKIr2gmlIwhLQTmCxApFcXArcbbKs7jTzvde\n" +
                "PoZyZJvOr6soFNozP/YT8Ijc5/quMdFbmgqhUqLS5CPS3z2N+YnwDNj0mO1aPcAP\n" +
                "STmcm2DmxdaolJksqrZ0owKBgQCD0KJDWoQmaXKcaHCEHEAGhMrQot/iULQMX7Vy\n" +
                "gl5iN5E2EgFEFZIfUeRWkBQgH49xSFPWdZzHKWdJKwSGDvrdrcABwdfx520/4MhK\n" +
                "d3y7CXczTZbtN1zHuoTfUE0pmYBhcx7AATT0YCblxrynosrHpDQvIefBBh5YW3AB\n" +
                "cKZCOQKBgEM/ixzI/OVSZ0Py2g+XV8+uGQyC5XjQ6cxkVTX3Gs0ZXbemgUOnX8co\n" +
                "eCXS4VrhEf4/HYMWP7GB5MFUOEVtlLiLM05ruUL7CrphdfgayDXVcTPfk75lLhmu\n" +
                "KAwp3tIHPoJOQiKNQ3/qks5km/9dujUGU2ARiU3qmxLMdgegFz8e\n" +
                "-----END RSA PRIVATE KEY-----\n"
    }
}
