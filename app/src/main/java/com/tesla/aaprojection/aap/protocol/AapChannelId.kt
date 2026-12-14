package com.tesla.aaprojection.aap.protocol

/**
 * Logical channel IDs negotiated during AAP Service Discovery.
 * Audio playback sink channels are declared to satisfy Android Auto's CAR.SERVICE validation,
 * then acknowledged and discarded locally so vehicle audio can remain routed via Bluetooth.
 */
enum class AapChannelId(val id: Int) {
    CONTROL(0),
    INPUT_SOURCE(1),
    SENSOR_SOURCE(2),
    VIDEO_SINK(3),
    MEDIA_AUDIO_SINK(4),
    SPEECH_AUDIO_SINK(5),
    SYSTEM_AUDIO_SINK(6),
    AV_INPUT_SOURCE(7),
    BLUETOOTH(8);

    companion object {
        fun fromId(id: Int): AapChannelId? = entries.firstOrNull { it.id == id }
    }
}
