package com.tesla.aaprojection.media

import com.tesla.aaprojection.domain.model.PcmAudioFrame
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Low-latency fan-out hub for raw 16-bit PCM audio frames extracted from Android Auto AAP
 * audio channels (Media 48kHz stereo, Speech 16kHz mono, System 16kHz mono).
 */
class PcmAudioStreamHub {

    private val _audioFlow = MutableSharedFlow<PcmAudioFrame>(
        replay = 0,
        extraBufferCapacity = 96,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val audioFlow: SharedFlow<PcmAudioFrame> = _audioFlow.asSharedFlow()

    fun publishAudioFrame(frame: PcmAudioFrame) {
        if (frame.pcmData.isEmpty()) return
        _audioFlow.tryEmit(frame)
    }
}
