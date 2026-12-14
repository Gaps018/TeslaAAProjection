package com.tesla.aaprojection.domain.model

enum class AudioStreamType(val wireId: Int) {
    SPEECH(1),
    SYSTEM(2),
    MEDIA(3);

    companion object {
        fun fromWireId(id: Int): AudioStreamType =
            entries.firstOrNull { it.wireId == id } ?: MEDIA
    }
}

enum class AudioRoutingMode {
    BROWSER_WEBSOCKET,
    NATIVE_BLUETOOTH
}

/**
 * Raw 16-bit signed little-endian PCM audio chunk received from Android Auto AAP channels 4, 5, or 6.
 */
data class PcmAudioFrame(
    val streamType: AudioStreamType,
    val sampleRate: Int,
    val channelCount: Int,
    val timestampUs: Long,
    val pcmData: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PcmAudioFrame
        return streamType == other.streamType &&
            sampleRate == other.sampleRate &&
            channelCount == other.channelCount &&
            timestampUs == other.timestampUs &&
            pcmData.contentEquals(other.pcmData)
    }

    override fun hashCode(): Int {
        var result = streamType.hashCode()
        result = 31 * result + sampleRate
        result = 31 * result + channelCount
        result = 31 * result + timestampUs.hashCode()
        result = 31 * result + pcmData.contentHashCode()
        return result
    }
}
