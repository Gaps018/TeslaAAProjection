package com.tesla.aaprojection.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayWireCodecTest {

    @Test
    fun encodeAndDecodeFrame_preservesChannelAndPayloadForAllChannels() {
        val channels = listOf(
            RelayWireCodec.CHANNEL_VIDEO_BINARY,
            RelayWireCodec.CHANNEL_VIDEO_TEXT,
            RelayWireCodec.CHANNEL_AUDIO_BINARY,
            RelayWireCodec.CHANNEL_INPUT_BINARY,
            RelayWireCodec.CHANNEL_INPUT_TEXT,
            RelayWireCodec.CHANNEL_CONTROL_JSON
        )

        channels.forEachIndexed { idx, channel ->
            val payload = byteArrayOf(0x10, 0x20, idx.toByte(), 0x7F)
            val encoded = RelayWireCodec.encodeFrame(channel, payload)
            assertEquals(1 + payload.size, encoded.size)
            assertEquals(channel, encoded[0])

            val decoded = RelayWireCodec.decodeFrame(encoded)
            assertNotNull(decoded)
            assertEquals(channel, decoded!!.channel)
            assertArrayEquals(payload, decoded.payload)
        }

        val textFrame = RelayWireCodec.encodeTextFrame(
            RelayWireCodec.CHANNEL_VIDEO_TEXT,
            """{"type":"stream_info"}"""
        )
        val decodedText = RelayWireCodec.decodeFrame(textFrame)
        assertNotNull(decodedText)
        assertEquals(RelayWireCodec.CHANNEL_VIDEO_TEXT, decodedText!!.channel)
        assertEquals("""{"type":"stream_info"}""", decodedText.payload.toString(Charsets.UTF_8))

        assertNull(RelayWireCodec.decodeFrame(ByteArray(0)))
    }

    @Test
    fun parseControlMessage_parsesClientsAndViewerJoined() {
        val clientsCtrl = RelayWireCodec.parseControlMessage(
            """{"type":"clients","video":2,"audio":1,"input":1}""".toByteArray(Charsets.UTF_8)
        )
        assertNotNull(clientsCtrl)
        assertEquals("clients", clientsCtrl!!.type)
        assertEquals(2, clientsCtrl.video)
        assertEquals(1, clientsCtrl.audio)
        assertEquals(1, clientsCtrl.input)

        val joinCtrl = RelayWireCodec.parseControlMessage(
            """{"type":"viewer_joined","video":1,"audio":0,"input":0}""".toByteArray(Charsets.UTF_8)
        )
        assertNotNull(joinCtrl)
        assertEquals("viewer_joined", joinCtrl!!.type)
        assertEquals(1, joinCtrl.video)

        assertNull(RelayWireCodec.parseControlMessage(ByteArray(0)))
        assertNull(RelayWireCodec.parseControlMessage("not-json".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun normalizeRelayPhoneUri_handlesSchemesTrailingSlashesAndInvalidInputs() {
        assertEquals(
            "wss://tesla.example.com/relay/phone",
            RelayWireCodec.normalizeRelayPhoneUri("https://tesla.example.com")?.toString()
        )
        assertEquals(
            "wss://tesla.example.com/relay/phone",
            RelayWireCodec.normalizeRelayPhoneUri("https://tesla.example.com/")?.toString()
        )
        assertEquals(
            "ws://10.108.70.27:8787/relay/phone",
            RelayWireCodec.normalizeRelayPhoneUri("http://10.108.70.27:8787")?.toString()
        )
        assertEquals(
            "wss://relay.example.com/relay/phone",
            RelayWireCodec.normalizeRelayPhoneUri("wss://relay.example.com/relay/phone")?.toString()
        )
        assertEquals(
            "wss://tesla.example.com/relay/phone",
            RelayWireCodec.normalizeRelayPhoneUri("tesla.example.com")?.toString()
        )
        assertEquals(
            "wss://tesla.example.com/relay/phone?room=room_abc1234567890123",
            RelayWireCodec.normalizeRelayPhoneUri("https://tesla.example.com", "room_abc1234567890123")?.toString()
        )

        assertNull(RelayWireCodec.normalizeRelayPhoneUri(""))
        assertNull(RelayWireCodec.normalizeRelayPhoneUri("ftp://tesla.example.com"))
        assertNull(RelayWireCodec.normalizeRelayPhoneUri("https://"))
    }

    @Test
    fun buildViewerUrl_andGenerateSecureToken_formatSafely() {
        assertEquals(
            "https://tesla.example.com",
            RelayWireCodec.buildViewerUrl("https://tesla.example.com/", "")
        )
        assertEquals(
            "https://tesla.example.com/?k=1234",
            RelayWireCodec.buildViewerUrl("https://tesla.example.com/", "1234")
        )
        assertEquals(
            "http://127.0.0.1:8787/?k=a+b",
            RelayWireCodec.buildViewerUrl("ws://127.0.0.1:8787", "a b")
        )

        val t1 = RelayWireCodec.generateSecureToken(24)
        val t2 = RelayWireCodec.generateSecureToken(24)
        assertEquals(24, t1.length)
        assertEquals(24, t2.length)
        assertTrue(t1.all { it.isLetterOrDigit() })
        assertNotEquals(t1, t2)
    }

    @Test
    fun pairingControlMessages_parseAndEncodeCorrectly() {
        val pairReq = RelayWireCodec.parseControlMessage(
            """{"type":"pair_request","requestId":"req_12345","code":"4821","label":"Navegador Tesla","location":"Madrid, ES","expiresAt":1700000090000}"""
                .toByteArray(Charsets.UTF_8)
        )
        assertNotNull(pairReq)
        assertEquals("pair_request", pairReq!!.type)
        assertEquals("req_12345", pairReq.requestId)
        assertEquals("4821", pairReq.code)
        assertEquals("Navegador Tesla", pairReq.label)
        assertEquals("Madrid, ES", pairReq.location)

        val devicesMsg = RelayWireCodec.parseControlMessage(
            """{"type":"devices","devices":[{"id":"dev_1","label":"Navegador Tesla","location":"ES","createdAt":100,"lastSeenAt":200}]}"""
                .toByteArray(Charsets.UTF_8)
        )
        assertNotNull(devicesMsg)
        assertEquals(1, devicesMsg!!.devices.size)
        assertEquals("dev_1", devicesMsg.devices[0].id)
        assertEquals("Navegador Tesla", devicesMsg.devices[0].label)

        val respFrame = RelayWireCodec.decodeFrame(
            RelayWireCodec.encodePairResponseFrame("req_12345", true)
        )
        assertNotNull(respFrame)
        assertEquals(RelayWireCodec.CHANNEL_CONTROL_JSON, respFrame!!.channel)
        val respJson = respFrame.payload.toString(Charsets.UTF_8)
        assertTrue(respJson.contains("\"type\":\"pair_response\""))
        assertTrue(respJson.contains("\"requestId\":\"req_12345\""))
        assertTrue(respJson.contains("\"approve\":true"))

        val revokeFrame = RelayWireCodec.decodeFrame(
            RelayWireCodec.encodeRevokeDeviceFrame("dev_1")
        )
        assertNotNull(revokeFrame)
        val revokeJson = revokeFrame!!.payload.toString(Charsets.UTF_8)
        assertTrue(revokeJson.contains("\"type\":\"revoke_device\""))
        assertTrue(revokeJson.contains("\"deviceId\":\"dev_1\""))

        val openWinFrame = RelayWireCodec.decodeFrame(RelayWireCodec.encodeOpenPairWindowFrame())
        assertNotNull(openWinFrame)
        assertTrue(openWinFrame!!.payload.toString(Charsets.UTF_8).contains("\"type\":\"open_pair_window\""))

        val closeWinFrame = RelayWireCodec.decodeFrame(RelayWireCodec.encodeClosePairWindowFrame())
        assertNotNull(closeWinFrame)
        assertTrue(closeWinFrame!!.payload.toString(Charsets.UTF_8).contains("\"type\":\"close_pair_window\""))

        val pairWindowMsg = RelayWireCodec.parseControlMessage(
            """{"type":"pair_window","code":"654321","expiresAt":1700000120000}"""
                .toByteArray(Charsets.UTF_8)
        )
        assertNotNull(pairWindowMsg)
        assertEquals("pair_window", pairWindowMsg!!.type)
        assertEquals("654321", pairWindowMsg.code)
        assertEquals(1700000120000L, pairWindowMsg.expiresAt)
    }

    @Test
    fun localHintAndOriginHelpers_encodeAndExtractCorrectly() {
        val frame = RelayWireCodec.decodeFrame(
            RelayWireCodec.encodeLocalHintFrame("https://local.example.com:8443", "abc123456789012345", autoSwitch = false)
        )
        assertNotNull(frame)
        assertEquals(RelayWireCodec.CHANNEL_CONTROL_JSON, frame!!.channel)
        val json = frame.payload.toString(Charsets.UTF_8)
        assertTrue(json.contains("\"type\":\"local_hint\""))
        assertTrue(json.contains("\"httpsUrl\":\"https://local.example.com:8443\""))
        assertTrue(json.contains("\"token\":\"abc123456789012345\""))
        assertTrue(json.contains("\"autoSwitch\":false"))

        val clearFrame = RelayWireCodec.decodeFrame(RelayWireCodec.encodeLocalHintFrame(null, null))
        assertNotNull(clearFrame)
        val clearJson = clearFrame!!.payload.toString(Charsets.UTF_8)
        assertTrue(clearJson.contains("\"type\":\"local_hint\""))
        assertTrue(clearJson.contains("\"httpsUrl\":\"\""))
        assertTrue(clearJson.contains("\"token\":\"\""))

        assertEquals("https://tesla.example.com", RelayWireCodec.extractOrigin("https://tesla.example.com/foo?bar=1"))
        assertEquals("https://tesla.example.com", RelayWireCodec.extractOrigin("tesla.example.com"))
        assertEquals("https://local.example.com:8443", RelayWireCodec.extractOrigin("https://local.example.com:8443/ws/video"))
        assertNull(RelayWireCodec.extractOrigin(""))
    }
}
