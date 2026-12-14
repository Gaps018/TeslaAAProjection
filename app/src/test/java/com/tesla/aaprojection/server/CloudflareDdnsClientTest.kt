package com.tesla.aaprojection.server

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class CloudflareDdnsClientTest {

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val query: String,
        val body: String
    )

    private data class StubResponse(
        val statusCode: Int,
        val jsonBody: String
    )

    private class MiniHttpServer(
        private val handler: (RecordedRequest) -> StubResponse
    ) : Closeable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)

        val port: Int get() = socket.localPort

        private val acceptThread = thread(isDaemon = true) {
            while (running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    client.use { s ->
                        val input = BufferedInputStream(s.getInputStream())
                        val reqLine = readLine(input) ?: return@use
                        val parts = reqLine.split(' ')
                        if (parts.size < 2) return@use
                        val method = parts[0].trim()
                        val uri = URI(parts[1].trim())
                        var contentLength = 0
                        while (true) {
                            val header = readLine(input) ?: break
                            if (header.isEmpty()) break
                            val colon = header.indexOf(':')
                            if (colon > 0 && header.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                                contentLength = header.substring(colon + 1).trim().toIntOrNull() ?: 0
                            }
                        }
                        val bodyBytes = ByteArray(contentLength)
                        var readSoFar = 0
                        while (readSoFar < contentLength) {
                            val n = input.read(bodyBytes, readSoFar, contentLength - readSoFar)
                            if (n <= 0) break
                            readSoFar += n
                        }
                        val resp = handler(
                            RecordedRequest(
                                method = method,
                                path = uri.path.orEmpty(),
                                query = uri.rawQuery.orEmpty(),
                                body = String(bodyBytes, 0, readSoFar, Charsets.UTF_8)
                            )
                        )
                        val respBytes = resp.jsonBody.toByteArray(Charsets.UTF_8)
                        val headers = buildString {
                            append("HTTP/1.1 ${resp.statusCode} OK\r\n")
                            append("Content-Type: application/json; charset=utf-8\r\n")
                            append("Content-Length: ${respBytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        val out = s.getOutputStream()
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.write(respBytes)
                        out.flush()
                    }
                }
            }
        }

        private fun readLine(input: BufferedInputStream): String? {
            val bytes = ArrayList<Byte>(64)
            while (true) {
                val b = input.read()
                if (b == -1) return if (bytes.isEmpty()) null else String(bytes.toByteArray(), Charsets.ISO_8859_1)
                if (b == '\n'.code) {
                    if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) {
                        bytes.removeAt(bytes.lastIndex)
                    }
                    return String(bytes.toByteArray(), Charsets.ISO_8859_1)
                }
                bytes.add(b.toByte())
            }
        }

        override fun close() {
            running.set(false)
            runCatching { socket.close() }
            runCatching { acceptThread.join(200) }
        }
    }

    @Test
    fun candidateZoneNames_andIpValidation_followDnsAndPublicIpv4Rules() {
        assertEquals(
            listOf("tesla.example.com", "example.com"),
            CloudflareDdnsClient.candidateZoneNames("tesla.example.com.")
        )
        assertEquals(
            listOf("sub.tesla.example.com", "tesla.example.com", "example.com"),
            CloudflareDdnsClient.candidateZoneNames("SUB.TESLA.EXAMPLE.COM")
        )
        assertTrue(CloudflareDdnsClient.candidateZoneNames("localhost").isEmpty())
        assertTrue(CloudflareDdnsClient.candidateZoneNames("https://tesla.example.com").isEmpty())

        assertTrue(CloudflareDdnsClient.isSyncablePublicIpv4("5.78.216.216"))
        assertTrue(CloudflareDdnsClient.isSyncablePublicIpv4("100.64.1.2"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4("10.40.67.222"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4("192.168.50.208"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4("172.16.0.5"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4("127.0.0.1"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4("224.0.0.1"))
        assertFalse(CloudflareDdnsClient.isSyncablePublicIpv4(""))
    }

    @Test
    fun syncARecord_rejectsPrivateIpBeforeAnyNetworkCall() = runBlocking {
        val requestCounter = AtomicInteger(0)
        MiniHttpServer {
            requestCounter.incrementAndGet()
            StubResponse(500, "{}")
        }.use { server ->
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val result = client.syncARecord(
                apiToken = "secret-cf-token",
                domain = "tesla.example.com",
                targetIp = "192.168.1.50"
            )
            assertFalse(result.success)
            assertEquals(0, requestCounter.get())
            assertFalse(result.message.contains("secret-cf-token"))
        }
    }

    @Test
    fun syncARecord_discoversZoneAndCreatesNewUnproxiedRecord() = runBlocking {
        var createdMethod = ""
        var createdBody = ""
        MiniHttpServer { req ->
            when {
                req.path == "/client/v4/zones" && req.query.contains("name=example.com") ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[{"id":"zone123","name":"example.com"}]}""")
                req.path == "/client/v4/zones" ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[]}""")
                req.path == "/client/v4/zones/zone123/dns_records" && req.method == "GET" ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[]}""")
                req.path == "/client/v4/zones/zone123/dns_records" && req.method == "POST" -> {
                    createdMethod = req.method
                    createdBody = req.body
                    StubResponse(
                        200,
                        """{"success":true,"errors":[],"result":{"id":"rec1","type":"A","name":"tesla.example.com","content":"5.78.216.216","ttl":60,"proxied":false}}"""
                    )
                }
                else -> StubResponse(404, """{"success":false,"errors":[{"code":404,"message":"not found"}]}""")
            }
        }.use { server ->
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val result = client.syncARecord(
                apiToken = "cf-tok-create",
                domain = "tesla.example.com",
                targetIp = "5.78.216.216"
            )
            assertTrue(result.success)
            assertEquals("5.78.216.216", result.syncedIp)
            assertEquals("zone123", result.resolvedZoneId)
            assertFalse(result.unchanged)
            assertFalse(result.hasConflictingAaaa)
            assertEquals("POST", createdMethod)
            assertTrue(createdBody.contains(""""proxied":false"""))
            assertTrue(createdBody.contains(""""ttl":60"""))
            assertTrue(createdBody.contains(""""content":"5.78.216.216""""))
        }
    }

    @Test
    fun syncARecord_updatesProxiedRecordAndWarnsOnConflictingAaaa() = runBlocking {
        var putMethod = ""
        var putBody = ""
        MiniHttpServer { req ->
            when {
                req.path == "/client/v4/zones/z999/dns_records" && req.method == "GET" && req.query.contains("type=A&") ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[{"id":"rec42","type":"A","name":"tesla.example.com","content":"1.2.3.4","ttl":1,"proxied":true}]}""")
                req.path == "/client/v4/zones/z999/dns_records" && req.method == "GET" && req.query.contains("type=AAAA") ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[{"id":"rec6","type":"AAAA","name":"tesla.example.com","content":"2001:db8::1","ttl":1,"proxied":true}]}""")
                req.path == "/client/v4/zones/z999/dns_records/rec42" && req.method == "PUT" -> {
                    putMethod = req.method
                    putBody = req.body
                    StubResponse(
                        200,
                        """{"success":true,"errors":[],"result":{"id":"rec42","type":"A","name":"tesla.example.com","content":"5.78.216.220","ttl":60,"proxied":false}}"""
                    )
                }
                else -> StubResponse(404, """{"success":false,"errors":[{"code":404,"message":"not found"}]}""")
            }
        }.use { server ->
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val result = client.syncARecord(
                apiToken = "cf-tok-put",
                domain = "tesla.example.com",
                targetIp = "5.78.216.220",
                configuredZoneId = "z999"
            )
            assertTrue(result.success)
            assertEquals("PUT", putMethod)
            assertTrue(putBody.contains(""""proxied":false"""))
            assertTrue(putBody.contains(""""ttl":60"""))
            assertTrue(result.hasConflictingAaaa)
            assertTrue(result.message.contains("AAAA"))
        }
    }

    @Test
    fun syncARecord_skipsWriteWhenAlreadySyncedAndUnproxied() = runBlocking {
        val writeCount = AtomicInteger(0)
        MiniHttpServer { req ->
            when {
                req.method == "GET" && req.query.contains("type=A&") ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[{"id":"rec42","type":"A","name":"tesla.example.com","content":"5.78.216.216","ttl":60,"proxied":false}]}""")
                req.method == "GET" && req.query.contains("type=AAAA") ->
                    StubResponse(200, """{"success":true,"errors":[],"result":[]}""")
                else -> {
                    writeCount.incrementAndGet()
                    StubResponse(500, """{"success":false,"errors":[]}""")
                }
            }
        }.use { server ->
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val result = client.syncARecord(
                apiToken = "cf-tok-noop",
                domain = "tesla.example.com",
                targetIp = "5.78.216.216",
                configuredZoneId = "z999"
            )
            assertTrue(result.success)
            assertTrue(result.unchanged)
            assertEquals(0, writeCount.get())
        }
    }

    @Test
    fun syncARecord_surfacesApiErrorsCleanlyWithoutLeakingToken() = runBlocking {
        MiniHttpServer {
            StubResponse(403, """{"success":false,"errors":[{"code":10000,"message":"Authentication error"}]}""")
        }.use { server ->
            val secretToken = "super-secret-bearer-token-value"
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val result = client.syncARecord(
                apiToken = secretToken,
                domain = "tesla.example.com",
                targetIp = "5.78.216.216"
            )
            assertFalse(result.success)
            assertNull(result.syncedIp)
            assertTrue(result.message.contains("Authentication error"))
            assertFalse(result.message.contains(secretToken))
        }
    }

    @Test
    fun createTxtRecord_andDeleteDnsRecord_omitProxiedFieldAndCallDelete() = runBlocking {
        var postBody = ""
        var deletedPath = ""
        MiniHttpServer { req ->
            when {
                req.path == "/client/v4/zones/z777/dns_records" && req.method == "POST" -> {
                    postBody = req.body
                    StubResponse(200, """{"success":true,"errors":[],"result":{"id":"txt99","type":"TXT","name":"_acme-challenge.legacy.example.com","content":"abc","ttl":60}}""")
                }
                req.path == "/client/v4/zones/z777/dns_records/txt99" && req.method == "DELETE" -> {
                    deletedPath = req.path
                    StubResponse(200, """{"success":true,"errors":[],"result":{"id":"txt99"}}""")
                }
                else -> StubResponse(404, """{"success":false,"errors":[]}""")
            }
        }.use { server ->
            val client = CloudflareDdnsClient("http://127.0.0.1:${server.port}/client/v4")
            val created = client.createTxtRecord(
                apiToken = "cf-tok-txt",
                domainForZone = "legacy.example.com",
                recordName = "_acme-challenge.legacy.example.com",
                txtValue = "challenge_digest_value",
                configuredZoneId = "z777"
            )
            assertTrue(created.isSuccess)
            val handle = created.getOrThrow()
            assertEquals("z777", handle.zoneId)
            assertEquals("txt99", handle.recordId)
            assertTrue(postBody.contains(""""type":"TXT""""))
            assertTrue(postBody.contains(""""name":"_acme-challenge.legacy.example.com""""))
            assertTrue(postBody.contains(""""content":"challenge_digest_value""""))
            assertFalse(postBody.contains("proxied"))

            assertTrue(client.deleteDnsRecord("cf-tok-txt", handle.zoneId, handle.recordId))
            assertEquals("/client/v4/zones/z777/dns_records/txt99", deletedPath)
        }
    }
}
