package com.tesla.aaprojection.server

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

class ManagedHubClientTest {

    @Test
    fun normalizeHubBaseUrl_handlesSchemesTrailingSlashesAndRelayPath() {
        assertEquals("https://tesla.example.com", ManagedHubClient.normalizeHubBaseUrl("tesla.example.com"))
        assertEquals("https://tesla.example.com", ManagedHubClient.normalizeHubBaseUrl("https://tesla.example.com/"))
        assertEquals("https://tesla.example.com", ManagedHubClient.normalizeHubBaseUrl("wss://tesla.example.com/relay/phone"))
        assertEquals("http://192.168.1.20:8787", ManagedHubClient.normalizeHubBaseUrl("http://192.168.1.20:8787/"))
        assertNull(ManagedHubClient.normalizeHubBaseUrl("   "))
        assertNull(ManagedHubClient.normalizeHubBaseUrl("ftp://tesla.example.com"))
    }

    @Test
    fun syncLocalDns_andFetchWildcardCert_communicateWithHubHeadersAndParseJson() = runTest {
        var capturedAuth: String? = null
        var capturedRoomId: String? = null
        var capturedRoomSecret: String? = null

        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            while (!serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                client.use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                    val requestLine = reader.readLine().orEmpty()
                    val headers = HashMap<String, String>()
                    var contentLength = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            val k = line.substring(0, idx).trim().lowercase()
                            val v = line.substring(idx + 1).trim()
                            headers[k] = v
                            if (k == "content-length") {
                                contentLength = v.toIntOrNull() ?: 0
                            }
                        }
                    }
                    if (contentLength > 0) {
                        val bodyChars = CharArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val n = reader.read(bodyChars, read, contentLength - read)
                            if (n < 0) break
                            read += n
                        }
                    }

                    val bodyJson = if (requestLine.contains("/api/local/dns")) {
                        capturedAuth = headers["authorization"]
                        capturedRoomId = headers["x-tesla-room-id"]
                        capturedRoomSecret = headers["x-tesla-room-secret"]
                        """{"ok":true,"domain":"u-abcd123456.l.example.com","ip":"5.78.216.216","certAvailable":true}"""
                    } else {
                        """{"ok":true,"domain":"*.l.example.com","expiresAtMs":1900000000000,"fullchainPem":"CERT_PEM","privkeyPem":"KEY_PEM"}"""
                    }
                    val bytes = bodyJson.toByteArray(StandardCharsets.UTF_8)
                    val respHeader = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${bytes.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    val out = sock.getOutputStream()
                    out.write(respHeader.toByteArray(StandardCharsets.US_ASCII))
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:${serverSocket.localPort}"
            val client = ManagedHubClient()

            val dnsResult = client.syncLocalDns(
                hubBaseUrl = baseUrl,
                authToken = "tok123",
                roomId = "room123",
                roomSecret = "sec123",
                carrierIp = "5.78.216.216"
            )
            assertTrue(dnsResult.success)
            assertEquals("u-abcd123456.l.example.com", dnsResult.domain)
            assertEquals("5.78.216.216", dnsResult.syncedIp)
            assertTrue(dnsResult.certAvailable)
            assertEquals("Bearer tok123", capturedAuth)
            assertEquals("room123", capturedRoomId)
            assertEquals("sec123", capturedRoomSecret)

            val certResult = client.fetchWildcardCert(
                hubBaseUrl = baseUrl,
                authToken = "tok123",
                roomId = "room123",
                roomSecret = "sec123"
            )
            assertTrue(certResult.isSuccess)
            val cert = certResult.getOrThrow()
            assertEquals("*.l.example.com", cert.domain)
            assertEquals(1900000000000L, cert.expiresAtMs)
            assertEquals("CERT_PEM", cert.fullchainPem)
            assertEquals("KEY_PEM", cert.privkeyPem)

            val invalid = client.syncLocalDns("", "tok", "r", "s", "5.78.216.216")
            assertFalse(invalid.success)
        } finally {
            runCatching { serverSocket.close() }
            worker.join(500L)
        }
    }
}
