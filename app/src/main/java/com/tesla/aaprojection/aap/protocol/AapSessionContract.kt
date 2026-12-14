package com.tesla.aaprojection.aap.protocol

import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.contract.VideoFrameSource
import kotlinx.coroutines.flow.StateFlow

/**
 * Contract for the Phase 2 AAP Loopback Client connecting to Android Auto's Head Unit Server
 * (`127.0.0.1:5277` in Self-Mode).
 */
interface AapSessionContract : VideoFrameSource, TouchInputSink {
    enum class ConnectionPhase {
        IDLE,
        CONNECTING_SOCKET,
        VERSION_NEGOTIATION,
        TLS_HANDSHAKE,
        SERVICE_DISCOVERY,
        STREAMING,
        ERROR
    }

    val phase: StateFlow<ConnectionPhase>

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_HEAD_UNIT_PORT = 5277
        const val FALLBACK_WIRELESS_PORT = 5288

        // Control Channel (Channel 0 & Channel-open common messages)
        const val CONTROL_MSG_VERSION_REQUEST = 0x0001
        const val CONTROL_MSG_VERSION_RESPONSE = 0x0002
        const val CONTROL_MSG_SSL_HANDSHAKE = 0x0003
        const val CONTROL_MSG_AUTH_COMPLETE = 0x0004
        const val CONTROL_MSG_SERVICE_DISCOVERY_REQUEST = 0x0005
        const val CONTROL_MSG_SERVICE_DISCOVERY_RESPONSE = 0x0006
        const val CONTROL_MSG_CHANNEL_OPEN_REQUEST = 0x0007
        const val CONTROL_MSG_CHANNEL_OPEN_RESPONSE = 0x0008
        const val CONTROL_MSG_PING_REQUEST = 0x000B
        const val CONTROL_MSG_PING_RESPONSE = 0x000C
        const val CONTROL_MSG_NAV_FOCUS_REQUEST = 0x000D
        const val CONTROL_MSG_NAV_FOCUS_NOTIFICATION = 0x000E
        const val CONTROL_MSG_BYEBYE_REQUEST = 0x000F
        const val CONTROL_MSG_BYEBYE_RESPONSE = 0x0010
        const val CONTROL_MSG_AUDIO_FOCUS_REQUEST = 0x0012
        const val CONTROL_MSG_AUDIO_FOCUS_NOTIFICATION = 0x0013

        // Input Channel (Channel 1)
        const val INPUT_MSG_EVENT_INDICATION = 0x8001
        const val INPUT_MSG_BINDING_REQUEST = 0x8002
        const val INPUT_MSG_BINDING_RESPONSE = 0x8003

        // Sensor Channel (Channel 2)
        const val SENSOR_MSG_START_REQUEST = 0x8001
        const val SENSOR_MSG_START_RESPONSE = 0x8002
        const val SENSOR_MSG_EVENT_INDICATION = 0x8003

        // Video Sink Channel (Channel 3)
        const val MEDIA_MSG_WITH_TIMESTAMP_INDICATION = 0x0000
        const val MEDIA_MSG_INDICATION = 0x0001
        const val MEDIA_MSG_SETUP_REQUEST = 0x8000
        const val MEDIA_MSG_START_INDICATION = 0x8001
        const val MEDIA_MSG_STOP_INDICATION = 0x8002
        const val MEDIA_MSG_SETUP_RESPONSE = 0x8003
        const val MEDIA_MSG_ACK_INDICATION = 0x8004
        const val AV_INPUT_OPEN_REQUEST = 0x8005
        const val AV_INPUT_OPEN_RESPONSE = 0x8006
        const val VIDEO_MSG_FOCUS_REQUEST = 0x8007
        const val VIDEO_MSG_FOCUS_INDICATION = 0x8008
    }
}
