package com.tesla.aaprojection.domain.model

/**
 * H.264 Annex-B Network Abstraction Layer (NAL) types relevant to WebCodecs decoding.
 */
enum class NalUnitType(val code: Int) {
    NON_IDR(1),
    IDR(5),
    SEI(6),
    SPS(7),
    PPS(8),
    AUD(9),
    UNKNOWN(-1);

    companion object {
        fun fromHeaderByte(nalHeader: Byte): NalUnitType {
            val nalType = nalHeader.toInt() and 0x1F
            return entries.firstOrNull { it.code == nalType } ?: UNKNOWN
        }
    }
}

/**
 * Raw Annex-B H.264 NAL unit (or combined SPS+PPS configuration buffer) emitted by a video source.
 */
data class H264NalUnit(
    val type: NalUnitType,
    val timestampUs: Long,
    val data: ByteArray,
    val isKeyFrame: Boolean = type == NalUnitType.IDR,
    val isConfig: Boolean = type == NalUnitType.SPS || type == NalUnitType.PPS,
    val sequenceId: Long = 0L
) {
    /**
     * Wire flag byte for the `/ws/video` binary frame header:
     * - bit 0 (0x01): Keyframe (IDR)
     * - bit 1 (0x02): Codec configuration (SPS/PPS)
     */
    fun toWireFlags(): Byte {
        var flags = 0
        if (isKeyFrame) flags = flags or FLAG_KEYFRAME
        if (isConfig) flags = flags or FLAG_CONFIG
        return flags.toByte()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is H264NalUnit) return false
        return type == other.type &&
            timestampUs == other.timestampUs &&
            isKeyFrame == other.isKeyFrame &&
            isConfig == other.isConfig &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + timestampUs.hashCode()
        result = 31 * result + data.contentHashCode()
        result = 31 * result + isKeyFrame.hashCode()
        result = 31 * result + isConfig.hashCode()
        return result
    }

    companion object {
        const val FLAG_DELTA = 0x00
        const val FLAG_KEYFRAME = 0x01
        const val FLAG_CONFIG = 0x02
    }
}
