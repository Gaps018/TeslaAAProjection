package com.tesla.aaprojection.aap.protocol

import com.tesla.aaprojection.domain.model.TouchAction
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lightweight zero-codegen Protobuf binary encoder/decoder for Android Auto Protocol (AAP)
 * control, video, sensor, and touch messages (matching `f1xpl/aasdk` and `andreknieriem/open-headunit`).
 */
object AapProtobufWire {

    // --- Low-level Protobuf Wire Primitives ---

    private class ProtoWriter {
        private val out = ByteArrayOutputStream(128)

        fun writeVarintField(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, 0)
            writeRawVarint64(value)
        }

        fun writeBoolField(fieldNumber: Int, value: Boolean) {
            writeVarintField(fieldNumber, if (value) 1L else 0L)
        }

        fun writeStringField(fieldNumber: Int, value: String) {
            writeBytesField(fieldNumber, value.toByteArray(Charsets.UTF_8))
        }

        fun writeBytesField(fieldNumber: Int, bytes: ByteArray) {
            writeTag(fieldNumber, 2)
            writeRawVarint64(bytes.size.toLong())
            out.write(bytes)
        }

        inline fun writeMessageField(fieldNumber: Int, block: ProtoWriter.() -> Unit) {
            val nested = ProtoWriter().apply(block).toByteArray()
            writeBytesField(fieldNumber, nested)
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun writeTag(fieldNumber: Int, wireType: Int) {
            writeRawVarint64(((fieldNumber shl 3) or wireType).toLong())
        }

        private fun writeRawVarint64(v: Long) {
            var value = v
            while (true) {
                if ((value and 0x7FL.inv()) == 0L) {
                    out.write(value.toInt() and 0x7F)
                    return
                }
                out.write((value.toInt() and 0x7F) or 0x80)
                value = value ushr 7
            }
        }
    }

    /**
     * Reads top-level varint fields from a serialized Protobuf message.
     * Useful for extracting `timestamp`, `session_id`, `status`, or `channel_id` from AAP requests.
     */
    fun parseVarintFields(bytes: ByteArray): Map<Int, List<Long>> {
        val result = LinkedHashMap<Int, MutableList<Long>>()
        var pos = 0
        while (pos < bytes.size) {
            val (tag, nextPos) = readVarint(bytes, pos) ?: break
            pos = nextPos
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07).toInt()
            when (wireType) {
                0 -> {
                    val (value, afterVal) = readVarint(bytes, pos) ?: break
                    pos = afterVal
                    result.getOrPut(fieldNumber) { mutableListOf() }.add(value)
                }
                1 -> pos += 8
                2 -> {
                    val (len, afterLen) = readVarint(bytes, pos) ?: break
                    if (len < 0L || len > (bytes.size - afterLen).toLong()) break
                    pos = afterLen + len.toInt()
                }
                5 -> pos += 4
                else -> break
            }
        }
        return result
    }

    private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < bytes.size && shift < 64) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) {
                return result to pos
            }
            shift += 7
        }
        return null
    }

    fun prependMessageId(messageId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(2 + payload.size)
        out[0] = ((messageId ushr 8) and 0xFF).toByte()
        out[1] = (messageId and 0xFF).toByte()
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, 2, payload.size)
        }
        return out
    }

    fun buildVersionRequest(major: Int = 1, minor: Int = 7): ByteArray {
        val buf = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(AapSessionContract.CONTROL_MSG_VERSION_REQUEST.toShort())
        buf.putShort(major.toShort())
        buf.putShort(minor.toShort())
        return buf.array()
    }

    fun buildAuthCompleteIndication(status: Int = 0): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, status.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_AUTH_COMPLETE, payload)
    }

    /**
     * Announces Head Unit capabilities to Android Auto:
     * - Channel 1: Capacitive Touchscreen (`INPUT_SOURCE`)
     * - Channel 2: Driving Status + Night Mode (`SENSOR_SOURCE`)
     * - Channel 3: H.264 Video Sink (`VIDEO_SINK`)
     * - Channels 4/5: Media & Speech Audio Sinks (included when [includeMediaAudioSinks] is true)
     * - Channel 6: System Audio Sink (always declared to satisfy CAR.SERVICE audio validation)
     */
    fun buildServiceDiscoveryResponse(
        width: Int = 1280,
        height: Int = 720,
        fps: Int = 60,
        includeMediaAudioSinks: Boolean = true,
        dpi: Int = 160,
        marginWidth: Int = 0,
        marginHeight: Int = 0
    ): ByteArray {
        val clampedDpi = dpi.coerceIn(100, 320).toLong()
        val (clampedW, clampedH) = VideoStreamConfig.clampAapMargins(width, height, marginWidth, marginHeight)
        val safeMarginW = clampedW.toLong()
        val safeMarginH = clampedH.toLong()
        val activeWidth = (width - clampedW).coerceAtLeast(1)
        val activeHeight = (height - clampedH).coerceAtLeast(1)
        val payload = ProtoWriter().apply {
            // Channel 1: Input Source (TouchScreenConfig covers the active centered region [0..activeW x 0..activeH])
            writeMessageField(1) {
                writeVarintField(1, AapChannelId.INPUT_SOURCE.id.toLong())
                writeMessageField(4) {
                    val keycodes = intArrayOf(1, 2, 3, 4, 19, 20, 21, 22, 23, 84, 85, 87, 88, 126, 127)
                    keycodes.forEach { writeVarintField(1, it.toLong()) }
                    writeMessageField(2) {
                        writeVarintField(1, activeWidth.toLong())
                        writeVarintField(2, activeHeight.toLong())
                    }
                }
            }
            // Channel 2: Sensor Source
            writeMessageField(1) {
                writeVarintField(1, AapChannelId.SENSOR_SOURCE.id.toLong())
                writeMessageField(2) {
                    writeMessageField(1) { writeVarintField(1, 13L) } // SENSOR_DRIVING_STATUS_DATA
                    writeMessageField(1) { writeVarintField(1, 10L) } // SENSOR_NIGHT_MODE
                }
            }
            // Channel 3: Video Sink
            writeMessageField(1) {
                writeVarintField(1, AapChannelId.VIDEO_SINK.id.toLong())
                writeMessageField(3) {
                    writeVarintField(1, 3L) // AVStreamType.VIDEO
                    val preferredRes = if (width >= 1920) 3L else if (width >= 1280) 2L else 1L
                    val preferredFps = if (fps >= 60) 2L else 1L
                    val videoProfiles = buildList {
                        add(preferredRes to preferredFps)
                        if (preferredFps == 2L) {
                            add(preferredRes to 1L)
                        }
                    }.distinct()
                    for ((resCode, fpsCode) in videoProfiles) {
                        writeMessageField(4) {
                            writeVarintField(1, resCode)
                            writeVarintField(2, fpsCode)
                            writeVarintField(3, safeMarginW) // margin_width
                            writeVarintField(4, safeMarginH) // margin_height
                            writeVarintField(5, clampedDpi) // dpi
                        }
                    }
                    writeBoolField(5, true) // available_while_in_call
                }
            }
            if (includeMediaAudioSinks) {
                // Channel 4: Media Audio Sink (48kHz stereo PCM -> WebSocket /ws/audio)
                writeMessageField(1) {
                    writeVarintField(1, AapChannelId.MEDIA_AUDIO_SINK.id.toLong())
                    writeMessageField(3) {
                        writeVarintField(1, 1L) // AVStreamType.AUDIO = 1
                        writeVarintField(2, 3L) // AudioType.MEDIA = 3
                        writeMessageField(3) {
                            writeVarintField(1, 48000L) // sample_rate
                            writeVarintField(2, 16L)    // bit_depth
                            writeVarintField(3, 2L)     // channel_count
                        }
                        writeBoolField(5, true) // available_while_in_call
                    }
                }
                // Channel 5: Speech Audio Sink (16kHz mono PCM -> WebSocket /ws/audio)
                writeMessageField(1) {
                    writeVarintField(1, AapChannelId.SPEECH_AUDIO_SINK.id.toLong())
                    writeMessageField(3) {
                        writeVarintField(1, 1L) // AVStreamType.AUDIO = 1
                        writeVarintField(2, 1L) // AudioType.SPEECH = 1
                        writeMessageField(3) {
                            writeVarintField(1, 16000L)
                            writeVarintField(2, 16L)
                            writeVarintField(3, 1L)
                        }
                        writeBoolField(5, true)
                    }
                }
            }
            // Channel 6: System Audio Sink
            writeMessageField(1) {
                writeVarintField(1, AapChannelId.SYSTEM_AUDIO_SINK.id.toLong())
                writeMessageField(3) {
                    writeVarintField(1, 1L) // AVStreamType.AUDIO = 1
                    writeVarintField(2, 2L) // AudioType.SYSTEM = 2
                    writeMessageField(3) {
                        writeVarintField(1, 16000L)
                        writeVarintField(2, 16L)
                        writeVarintField(3, 1L)
                    }
                    writeBoolField(5, true)
                }
            }
            // Channel 7: AV Input Source
            writeMessageField(1) {
                writeVarintField(1, AapChannelId.AV_INPUT_SOURCE.id.toLong())
                writeMessageField(5) {
                    writeVarintField(1, 1L) // AVStreamType.AUDIO = 1
                    writeMessageField(2) {
                        writeVarintField(1, 16000L)
                        writeVarintField(2, 16L)
                        writeVarintField(3, 1L)
                    }
                }
            }

            writeStringField(2, "Tesla AA Projection")
            writeStringField(3, "Tesla")
            writeStringField(4, "2024")
            writeStringField(5, "TAA-0001")
            writeBoolField(6, true) // left_hand_drive_vehicle
            writeStringField(7, "OpenHeadUnit")
            writeStringField(8, "TeslaBrowser")
            writeStringField(9, "1.0")
            writeStringField(10, "1.0")
            writeBoolField(11, true) // can_play_native_media_during_vr
            writeBoolField(12, false) // hide_clock
        }.toByteArray()

        return prependMessageId(AapSessionContract.CONTROL_MSG_SERVICE_DISCOVERY_RESPONSE, payload)
    }

    fun buildChannelOpenResponse(status: Int = 0): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, status.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_CHANNEL_OPEN_RESPONSE, payload)
    }

    fun buildPingResponse(timestamp: Long): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, timestamp)
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_PING_RESPONSE, payload)
    }

    fun buildPingRequest(timestamp: Long = System.currentTimeMillis()): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, timestamp)
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_PING_REQUEST, payload)
    }

    fun buildByebyeRequest(reason: Int = 1): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, reason.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_BYEBYE_REQUEST, payload)
    }

    fun buildAudioFocusNotification(stateGain: Int = 1): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, stateGain.toLong())
            writeBoolField(2, false)
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_AUDIO_FOCUS_NOTIFICATION, payload)
    }

    fun buildNavFocusNotification(focusProjected: Int = 2): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, focusProjected.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.CONTROL_MSG_NAV_FOCUS_NOTIFICATION, payload)
    }

    fun buildSensorStartResponse(status: Int = 0): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, status.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.SENSOR_MSG_START_RESPONSE, payload)
    }

    fun buildDrivingStatusUnrestrictedIndication(nightMode: Boolean = false): ByteArray {
        val payload = ProtoWriter().apply {
            writeMessageField(13) {
                writeVarintField(1, 0L) // DRIVE_STATUS_UNRESTRICTED
            }
            writeMessageField(10) {
                writeBoolField(1, nightMode)
            }
        }.toByteArray()
        return prependMessageId(AapSessionContract.SENSOR_MSG_EVENT_INDICATION, payload)
    }

    fun buildNightModeSensorIndication(nightMode: Boolean): ByteArray {
        val payload = ProtoWriter().apply {
            writeMessageField(10) {
                writeBoolField(1, nightMode)
            }
        }.toByteArray()
        return prependMessageId(AapSessionContract.SENSOR_MSG_EVENT_INDICATION, payload)
    }

    fun buildVideoSetupResponse(maxUnacked: Int = 1, configCount: Int = 2): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, 2L) // STATUS_READY
            writeVarintField(2, maxUnacked.toLong())
            for (idx in 0 until configCount.coerceAtLeast(1)) {
                writeVarintField(3, idx.toLong())
            }
        }.toByteArray()
        return prependMessageId(AapSessionContract.MEDIA_MSG_SETUP_RESPONSE, payload)
    }

    fun buildAudioSetupResponse(maxUnacked: Int = 8): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, 2L) // STATUS_READY
            writeVarintField(2, maxUnacked.toLong())
            writeVarintField(3, 0L) // config index 0
        }.toByteArray()
        return prependMessageId(AapSessionContract.MEDIA_MSG_SETUP_RESPONSE, payload)
    }

    fun buildAvInputOpenResponse(session: Int, status: Int = 0): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, session.toLong())
            writeVarintField(2, status.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.AV_INPUT_OPEN_RESPONSE, payload)
    }

    fun buildAvInputMediaFrame(timestampUs: Long, pcmData: ByteArray): ByteArray {
        val out = ByteArray(10 + pcmData.size)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(AapSessionContract.MEDIA_MSG_WITH_TIMESTAMP_INDICATION.toShort())
        buf.putLong(timestampUs)
        buf.put(pcmData)
        return out
    }

    fun buildVideoFocusIndication(projected: Boolean = true, unsolicited: Boolean = false): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, if (projected) 1L else 2L)
            writeBoolField(2, unsolicited)
        }.toByteArray()
        return prependMessageId(AapSessionContract.VIDEO_MSG_FOCUS_INDICATION, payload)
    }

    fun buildVideoAckIndication(sessionId: Int, ackCount: Int = 1): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, sessionId.toLong())
            writeVarintField(2, ackCount.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.MEDIA_MSG_ACK_INDICATION, payload)
    }

    fun buildInputBindingResponse(status: Int = 0): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, status.toLong())
        }.toByteArray()
        return prependMessageId(AapSessionContract.INPUT_MSG_BINDING_RESPONSE, payload)
    }

    /**
     * Converts a normalized web touch event into an AAP `InputEventIndication` (channel 1).
     * Maps web wire actions to `aasdk` `PointerAction`: DOWN=0, UP=1, MOVED=2, POINTER_DOWN=5, POINTER_UP=6.
     */
    fun buildTouchEventIndication(
        event: TouchEventPayload,
        videoWidth: Int,
        videoHeight: Int,
        marginWidth: Int = 0,
        marginHeight: Int = 0
    ): ByteArray {
        val (clampedW, clampedH) = VideoStreamConfig.clampAapMargins(videoWidth, videoHeight, marginWidth, marginHeight)
        val aapAction = when (event.action) {
            TouchAction.DOWN -> if (event.pointers.size > 1) 5 else 0
            TouchAction.UP -> if (event.pointers.size > 1) 6 else 1
            TouchAction.MOVE -> 2
            TouchAction.CANCEL -> 1
        }
        val timestampUs = event.timestampMs * 1000L

        val payload = ProtoWriter().apply {
            writeVarintField(1, timestampUs)
            writeMessageField(3) {
                for (pointer in event.pointers) {
                    writeMessageField(1) {
                        writeVarintField(1, pointer.toPixelX(videoWidth, clampedW).toLong())
                        writeVarintField(2, pointer.toPixelY(videoHeight, clampedH).toLong())
                        writeVarintField(3, pointer.pointerId.toLong())
                    }
                }
                writeVarintField(2, event.actionIndex.toLong())
                writeVarintField(3, aapAction.toLong())
            }
        }.toByteArray()

        return prependMessageId(AapSessionContract.INPUT_MSG_EVENT_INDICATION, payload)
    }

    /**
     * Encodes an AAP `InputEventIndication` (channel 1) carrying a hardware/steering-wheel
     * `ButtonEvent` (field 4 -> repeated `ButtonEvent` field 1: `scan_code`=1, `is_pressed`=2, `meta`=3, `long_press`=4).
     */
    fun buildButtonEventIndication(
        keycode: Int,
        isPressed: Boolean,
        timestampUs: Long = System.currentTimeMillis() * 1000L
    ): ByteArray {
        val payload = ProtoWriter().apply {
            writeVarintField(1, timestampUs)
            writeMessageField(4) {
                writeMessageField(1) {
                    writeVarintField(1, keycode.toLong())
                    writeBoolField(2, isPressed)
                    writeVarintField(3, 0L)
                    writeBoolField(4, false)
                }
            }
        }.toByteArray()
        return prependMessageId(AapSessionContract.INPUT_MSG_EVENT_INDICATION, payload)
    }
}
