package com.tesla.aaprojection.aap.input

import com.tesla.aaprojection.aap.protocol.AapProtobufWire
import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.VideoStreamConfig

/**
 * Translates normalized web touch events into serialized AAP `InputEventIndication` packets
 * scaled to the negotiated video surface dimensions.
 */
class AapTouchInputSink(
    private val streamConfigProvider: () -> VideoStreamConfig,
    private val packetDispatcher: (ByteArray) -> Unit = {}
) : TouchInputSink {

    override fun onTouchEvent(event: TouchEventPayload) {
        val cfg = streamConfigProvider()
        if (event.pointers.isEmpty() || cfg.width <= 0 || cfg.height <= 0) return
        val packet = AapProtobufWire.buildTouchEventIndication(
            event = event,
            videoWidth = cfg.width,
            videoHeight = cfg.height,
            marginWidth = cfg.marginWidth,
            marginHeight = cfg.marginHeight
        )
        packetDispatcher(packet)
    }
}
