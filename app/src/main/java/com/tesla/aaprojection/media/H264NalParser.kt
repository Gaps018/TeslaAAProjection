package com.tesla.aaprojection.media

import com.tesla.aaprojection.domain.model.H264NalUnit
import com.tesla.aaprojection.domain.model.NalUnitType

/**
 * Parses raw Annex-B H.264 byte streams (`00 00 00 01` or `00 00 01` start codes)
 * into individual [H264NalUnit] slices and extracts the RFC 6381 `avc1.XXYYZZ` codec string
 * required by WebCodecs `VideoDecoder.configure()` and MSE/JMuxer.
 */
object H264NalParser {

    /**
     * Splits an Annex-B byte array containing one or more NAL units into normalized
     * [H264NalUnit] instances (each preserving its start code prefix).
     */
    fun splitAnnexBNalUnits(buffer: ByteArray, timestampUs: Long): List<H264NalUnit> {
        if (buffer.size < 4) return emptyList()

        val startOffsets = ArrayList<Int>(4)
        val prefixLengths = ArrayList<Int>(4)

        var i = 0
        while (i <= buffer.size - 3) {
            if (buffer[i] == 0.toByte() && buffer[i + 1] == 0.toByte()) {
                if (i + 3 < buffer.size && buffer[i + 2] == 0.toByte() && buffer[i + 3] == 1.toByte()) {
                    startOffsets.add(i)
                    prefixLengths.add(4)
                    i += 4
                    continue
                } else if (buffer[i + 2] == 1.toByte()) {
                    startOffsets.add(i)
                    prefixLengths.add(3)
                    i += 3
                    continue
                }
            }
            i++
        }

        if (startOffsets.isEmpty()) {
            val type = NalUnitType.fromHeaderByte(buffer[0])
            val normalized = ByteArray(4 + buffer.size)
            normalized[3] = 1
            System.arraycopy(buffer, 0, normalized, 4, buffer.size)
            return listOf(H264NalUnit(type = type, timestampUs = timestampUs, data = normalized))
        }

        val result = ArrayList<H264NalUnit>(startOffsets.size)
        for (idx in startOffsets.indices) {
            val nalStart = startOffsets[idx]
            val prefixLen = prefixLengths[idx]
            val nalEnd = if (idx + 1 < startOffsets.size) startOffsets[idx + 1] else buffer.size
            val headerIndex = nalStart + prefixLen
            if (headerIndex >= nalEnd) continue

            val type = NalUnitType.fromHeaderByte(buffer[headerIndex])
            val slice = if (prefixLen == 4) {
                buffer.copyOfRange(nalStart, nalEnd)
            } else {
                // Normalize 3-byte start code to 4-byte Annex-B (`00 00 00 01`) for WebCodecs/JMuxer consistency.
                val payloadLen = nalEnd - headerIndex
                ByteArray(4 + payloadLen).apply {
                    this[3] = 1
                    System.arraycopy(buffer, headerIndex, this, 4, payloadLen)
                }
            }
            result.add(H264NalUnit(type = type, timestampUs = timestampUs, data = slice))
        }
        return result
    }

    /**
     * Extracts `avc1.XXYYZZ` from an Annex-B SPS NAL unit (`profile_idc`, `constraint_set_flags`, `level_idc`).
     * Returns null if [spsNal] is not an SPS or is too short.
     */
    fun extractCodecStringFromSps(spsNal: ByteArray): String? {
        val headerIdx = findNalHeaderIndex(spsNal) ?: return null
        if ((spsNal[headerIdx].toInt() and 0x1F) != NalUnitType.SPS.code) return null
        if (headerIdx + 3 >= spsNal.size) return null

        val profileIdc = spsNal[headerIdx + 1].toInt() and 0xFF
        val constraintFlags = spsNal[headerIdx + 2].toInt() and 0xFF
        val levelIdc = spsNal[headerIdx + 3].toInt() and 0xFF
        return "avc1.%02X%02X%02X".format(profileIdc, constraintFlags, levelIdc)
    }

    private fun findNalHeaderIndex(nal: ByteArray): Int? {
        if (nal.size >= 5 &&
            nal[0] == 0.toByte() &&
            nal[1] == 0.toByte() &&
            nal[2] == 0.toByte() &&
            nal[3] == 1.toByte()
        ) {
            return 4
        }
        if (nal.size >= 4 &&
            nal[0] == 0.toByte() &&
            nal[1] == 0.toByte() &&
            nal[2] == 1.toByte()
        ) {
            return 3
        }
        return if (nal.isNotEmpty()) 0 else null
    }
}
