package com.tesla.aaprojection.domain.contract

import com.tesla.aaprojection.domain.model.TouchEventPayload

/**
 * Destination for normalized touch events received from the Tesla web client.
 * Phase 1 feeds the interactive diagnostic canvas; Phase 2 forwards into AAP Input Channel.
 */
interface TouchInputSink {
    fun onTouchEvent(event: TouchEventPayload)
    fun onMediaKeyCommand(keycode: Int) {}
    fun onNightModeChanged(isNight: Boolean) {}
}
