package com.tesla.aaprojection.aap

import com.tesla.aaprojection.aap.protocol.AapProtobufWire
import com.tesla.aaprojection.aap.protocol.AapSessionContract
import com.tesla.aaprojection.domain.model.TouchAction
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.TouchPointer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AapProtocolTest {

    @Test
    fun buildVersionRequest_encodesMessageIdAndMajorMinor() {
        val packet = AapProtobufWire.buildVersionRequest(major = 1, minor = 7)
        assertEquals(6, packet.size)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        val major = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val minor = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_VERSION_REQUEST, msgId)
        assertEquals(1, major)
        assertEquals(7, minor)
    }

    @Test
    fun buildVideoAckIndication_roundTripsThroughProtobufVarintParser() {
        val packet = AapProtobufWire.buildVideoAckIndication(sessionId = 42, ackCount = 1)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.MEDIA_MSG_ACK_INDICATION, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(42L, fields[1]?.firstOrNull())
        assertEquals(1L, fields[2]?.firstOrNull())
    }

    @Test
    fun buildServiceDiscoveryResponse_containsMessageIdAndPayload() {
        val packet = AapProtobufWire.buildServiceDiscoveryResponse(width = 1280, height = 720, fps = 60)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_SERVICE_DISCOVERY_RESPONSE, msgId)
        assertTrue(packet.size > 30)
    }

    @Test
    fun buildTouchEventIndication_encodesInputEventAndTimestamp() {
        val touch = TouchEventPayload(
            action = TouchAction.DOWN,
            actionIndex = 0,
            pointers = listOf(TouchPointer(pointerId = 0, normalizedX = 0.5f, normalizedY = 0.5f)),
            timestampMs = 1234L
        )
        val packet = AapProtobufWire.buildTouchEventIndication(touch, videoWidth = 1280, videoHeight = 720)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.INPUT_MSG_EVENT_INDICATION, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(1_234_000L, fields[1]?.firstOrNull())
    }

    @Test
    fun buildButtonEventIndication_encodesInputMessageIdAndTimestamp() {
        val packet = AapProtobufWire.buildButtonEventIndication(
            keycode = 87,
            isPressed = true,
            timestampUs = 5_555_000L
        )
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.INPUT_MSG_EVENT_INDICATION, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(5_555_000L, fields[1]?.firstOrNull())
    }

    @Test
    fun buildVideoFocusIndication_encodesFocusModeAndUnsolicitedFlag() {
        val dropFocus = AapProtobufWire.buildVideoFocusIndication(projected = false, unsolicited = true)
        val dropMsgId = ((dropFocus[0].toInt() and 0xFF) shl 8) or (dropFocus[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.VIDEO_MSG_FOCUS_INDICATION, dropMsgId)
        val dropFields = AapProtobufWire.parseVarintFields(dropFocus.copyOfRange(2, dropFocus.size))
        assertEquals(2L, dropFields[1]?.firstOrNull())
        assertEquals(1L, dropFields[2]?.firstOrNull())

        val gainFocus = AapProtobufWire.buildVideoFocusIndication(projected = true, unsolicited = true)
        val gainMsgId = ((gainFocus[0].toInt() and 0xFF) shl 8) or (gainFocus[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.VIDEO_MSG_FOCUS_INDICATION, gainMsgId)
        val gainFields = AapProtobufWire.parseVarintFields(gainFocus.copyOfRange(2, gainFocus.size))
        assertEquals(1L, gainFields[1]?.firstOrNull())
        assertEquals(1L, gainFields[2]?.firstOrNull())
    }

    @Test
    fun buildNightModeSensorIndication_encodesSensorEventAndBooleanValue() {
        val nightPacket = AapProtobufWire.buildNightModeSensorIndication(nightMode = true)
        assertArrayEquals(
            byteArrayOf(0x80.toByte(), 0x03, 0x52, 0x02, 0x08, 0x01),
            nightPacket
        )

        val dayPacket = AapProtobufWire.buildNightModeSensorIndication(nightMode = false)
        assertArrayEquals(
            byteArrayOf(0x80.toByte(), 0x03, 0x52, 0x02, 0x08, 0x00),
            dayPacket
        )
    }

    @Test
    fun buildServiceDiscoveryResponse_supports1080pAndCustomDpi() {
        val packet = AapProtobufWire.buildServiceDiscoveryResponse(
            width = 1920,
            height = 1080,
            fps = 60,
            dpi = 200
        )
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_SERVICE_DISCOVERY_RESPONSE, msgId)
        assertTrue(packet.size > 30)
    }

    @Test
    fun buildAvInputOpenResponse_encodesSessionAndStatus() {
        val packet = AapProtobufWire.buildAvInputOpenResponse(session = 3, status = 0)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.AV_INPUT_OPEN_RESPONSE, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(3L, fields[1]?.firstOrNull())
        assertEquals(0L, fields[2]?.firstOrNull())
    }

    @Test
    fun buildAvInputMediaFrame_encodesMessageIdTimestampAndPcmPayload() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        val packet = AapProtobufWire.buildAvInputMediaFrame(timestampUs = 987_654L, pcmData = pcm)
        assertEquals(10 + pcm.size, packet.size)

        val buf = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)
        assertEquals(AapSessionContract.MEDIA_MSG_WITH_TIMESTAMP_INDICATION, buf.short.toInt() and 0xFFFF)
        assertEquals(987_654L, buf.long)
        val decoded = ByteArray(pcm.size)
        buf.get(decoded)
        assertArrayEquals(pcm, decoded)
    }

    @Test
    fun buildServiceDiscoveryResponse_reportsActiveTouchDimensionsAndVideoMargins() {
        val packet = AapProtobufWire.buildServiceDiscoveryResponse(
            width = 1280,
            height = 720,
            fps = 60,
            marginWidth = 280,
            marginHeight = 0
        )
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_SERVICE_DISCOVERY_RESPONSE, msgId)

        val root = parseProto(packet.copyOfRange(2, packet.size))
        val channels = root.bytes[1] ?: emptyList()
        assertTrue(channels.isNotEmpty())

        var touchW: Long? = null
        var touchH: Long? = null
        var videoMarginW: Long? = null
        var videoMarginH: Long? = null

        for (chBytes in channels) {
            val ch = parseProto(chBytes)
            val chId = ch.varints[1]?.firstOrNull()?.toInt()
            if (chId == 1) { // INPUT_SOURCE
                val inputChannel = parseProto(ch.bytes[4]!!.first())
                val touchConfig = parseProto(inputChannel.bytes[2]!!.first())
                touchW = touchConfig.varints[1]?.firstOrNull()
                touchH = touchConfig.varints[2]?.firstOrNull()
            } else if (chId == 3) { // VIDEO_SINK
                val videoSink = parseProto(ch.bytes[3]!!.first())
                val firstCfg = parseProto(videoSink.bytes[4]!!.first())
                videoMarginW = firstCfg.varints[3]?.firstOrNull()
                videoMarginH = firstCfg.varints[4]?.firstOrNull()
            }
        }

        assertEquals(1000L, touchW)
        assertEquals(720L, touchH)
        assertEquals(280L, videoMarginW)
        assertEquals(0L, videoMarginH)
    }

    @Test
    fun buildTouchEventIndication_scalesIntoActiveOriginWithoutMarginOffset() {
        val topLeftTouch = TouchEventPayload(
            action = TouchAction.DOWN,
            actionIndex = 0,
            pointers = listOf(TouchPointer(pointerId = 0, normalizedX = 0f, normalizedY = 0f)),
            timestampMs = 100L
        )
        val topLeftPacket = AapProtobufWire.buildTouchEventIndication(
            event = topLeftTouch,
            videoWidth = 1280,
            videoHeight = 720,
            marginWidth = 280,
            marginHeight = 0
        )
        val topLeftPointer = extractFirstPointer(topLeftPacket)
        assertEquals(0L, topLeftPointer.first)
        assertEquals(0L, topLeftPointer.second)

        val bottomRightTouch = TouchEventPayload(
            action = TouchAction.UP,
            actionIndex = 0,
            pointers = listOf(TouchPointer(pointerId = 0, normalizedX = 1f, normalizedY = 1f)),
            timestampMs = 200L
        )
        val bottomRightPacket = AapProtobufWire.buildTouchEventIndication(
            event = bottomRightTouch,
            videoWidth = 1280,
            videoHeight = 720,
            marginWidth = 280,
            marginHeight = 0
        )
        val bottomRightPointer = extractFirstPointer(bottomRightPacket)
        assertEquals(999L, bottomRightPointer.first)
        assertEquals(719L, bottomRightPointer.second)
    }

    @Test
    fun buildPingRequest_encodesPingRequestIdAndTimestamp() {
        val packet = AapProtobufWire.buildPingRequest(timestamp = 9_876_543L)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_PING_REQUEST, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(9_876_543L, fields[1]?.firstOrNull())
    }

    @Test
    fun buildByebyeRequest_encodesByebyeRequestIdAndReason() {
        val packet = AapProtobufWire.buildByebyeRequest(reason = 1)
        val msgId = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        assertEquals(AapSessionContract.CONTROL_MSG_BYEBYE_REQUEST, msgId)

        val fields = AapProtobufWire.parseVarintFields(packet.copyOfRange(2, packet.size))
        assertEquals(1L, fields[1]?.firstOrNull())
    }

    @Test
    fun isPhaseActive_returnsFalseForIdleConnectingOrErrorAndTrueDuringSession() {
        assertFalse(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.IDLE))
        assertFalse(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.CONNECTING_SOCKET))
        assertFalse(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.ERROR))

        assertTrue(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.VERSION_NEGOTIATION))
        assertTrue(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.TLS_HANDSHAKE))
        assertTrue(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.SERVICE_DISCOVERY))
        assertTrue(AapLoopbackSession.isPhaseActive(AapSessionContract.ConnectionPhase.STREAMING))
    }

    @Test
    fun shouldAllowSyncFrameRequest_requiresRunningEncryptedVideoChannelAndStreaming() {
        assertFalse(AapLoopbackSession.shouldAllowSyncFrameRequest(false, true, true, true))
        assertFalse(AapLoopbackSession.shouldAllowSyncFrameRequest(true, false, true, true))
        assertFalse(AapLoopbackSession.shouldAllowSyncFrameRequest(true, true, false, true))
        assertFalse(AapLoopbackSession.shouldAllowSyncFrameRequest(true, true, true, false))
        assertTrue(AapLoopbackSession.shouldAllowSyncFrameRequest(true, true, true, true))
    }

    @Test
    fun shouldReconnectOnViewportChange_requiresServiceDiscoverySent() {
        assertFalse(AapLoopbackSession.shouldReconnectOnViewportChange(false, true, true))
        assertFalse(AapLoopbackSession.shouldReconnectOnViewportChange(true, false, true))
        assertFalse(AapLoopbackSession.shouldReconnectOnViewportChange(true, true, false))
        assertTrue(AapLoopbackSession.shouldReconnectOnViewportChange(true, true, true))
    }

    private data class ProtoFields(
        val varints: Map<Int, List<Long>>,
        val bytes: Map<Int, List<ByteArray>>
    )

    private fun extractFirstPointer(packet: ByteArray): Pair<Long, Long> {
        val root = parseProto(packet.copyOfRange(2, packet.size))
        val touchEvent = parseProto(root.bytes[3]!!.first())
        val pointer = parseProto(touchEvent.bytes[1]!!.first())
        return (pointer.varints[1]!!.first() to pointer.varints[2]!!.first())
    }

    private fun parseProto(bytes: ByteArray): ProtoFields {
        val varints = LinkedHashMap<Int, MutableList<Long>>()
        val lenDelimited = LinkedHashMap<Int, MutableList<ByteArray>>()
        var pos = 0
        while (pos < bytes.size) {
            val (tag, nextPos) = readVarint(bytes, pos) ?: break
            pos = nextPos
            val fieldNum = (tag ushr 3).toInt()
            when ((tag and 0x07).toInt()) {
                0 -> {
                    val (v, afterVal) = readVarint(bytes, pos) ?: break
                    pos = afterVal
                    varints.getOrPut(fieldNum) { mutableListOf() }.add(v)
                }
                1 -> pos += 8
                2 -> {
                    val (len, afterLen) = readVarint(bytes, pos) ?: break
                    pos = afterLen
                    val intLen = len.toInt()
                    lenDelimited.getOrPut(fieldNum) { mutableListOf() }
                        .add(bytes.copyOfRange(pos, pos + intLen))
                    pos += intLen
                }
                5 -> pos += 4
                else -> break
            }
        }
        return ProtoFields(varints, lenDelimited)
    }

    private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < bytes.size && shift < 64) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        return null
    }
}
