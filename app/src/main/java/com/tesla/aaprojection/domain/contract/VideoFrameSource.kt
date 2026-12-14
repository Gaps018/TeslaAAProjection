package com.tesla.aaprojection.domain.contract

import com.tesla.aaprojection.domain.model.VideoStreamConfig
import kotlinx.coroutines.flow.StateFlow

/**
 * Source producing raw Annex-B H.264 NAL units into [com.tesla.aaprojection.media.H264StreamHub].
 * Phase 1 uses [com.tesla.aaprojection.media.TestPatternH264Generator];
 * Phase 2 will plug in the AAP Head Unit socket receiver (`127.0.0.1:5277`).
 */
interface VideoFrameSource {
    val isStreaming: StateFlow<Boolean>
    val config: VideoStreamConfig

    suspend fun start()
    suspend fun stop()
    fun requestSyncFrame()
    fun updateViewportMargins(marginWidth: Int, marginHeight: Int): Boolean = false
}
