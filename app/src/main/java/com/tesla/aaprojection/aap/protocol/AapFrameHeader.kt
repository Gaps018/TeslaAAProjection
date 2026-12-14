package com.tesla.aaprojection.aap.protocol

/**
 * Wire header for Android Auto Protocol (AAP) packets transported over the local loopback TCP socket.
 *
 * Frame layout:
 * - Byte 0: Channel ID
 * - Byte 1: Frame flags (`FIRST_FRAGMENT`, `LAST_FRAGMENT`, `CONTROL`, `ENCRYPTED`)
 * - Bytes 2..3: Payload length of this frame (unsigned 16-bit big-endian)
 * - Optional Bytes 4..7 (when `FIRST_FRAGMENT` is set and `LAST_FRAGMENT` is not set):
 *   Total reassembled message size (32-bit big-endian)
 */
data class AapFrameHeader(
    val channelId: Int,
    val flags: Int,
    val payloadLength: Int,
    val totalMessageSize: Int? = null
) {
    val isEncrypted: Boolean get() = (flags and FLAG_ENCRYPTED) != 0
    val isFirstFragment: Boolean get() = (flags and FLAG_FIRST_FRAGMENT) != 0
    val isLastFragment: Boolean get() = (flags and FLAG_LAST_FRAGMENT) != 0
    val isControlFrame: Boolean get() = (flags and FLAG_CONTROL) != 0

    companion object {
        const val FLAG_FIRST_FRAGMENT = 0x01
        const val FLAG_LAST_FRAGMENT = 0x02
        const val FLAG_BULK = FLAG_FIRST_FRAGMENT or FLAG_LAST_FRAGMENT
        const val FLAG_CONTROL = 0x04
        const val FLAG_ENCRYPTED = 0x08

        const val HEADER_SIZE_BYTES = 4
        const val EXTENDED_HEADER_SIZE_BYTES = 8
        const val MAX_FRAGMENT_PAYLOAD_BYTES = 16 * 1024
    }
}
