package com.tesla.aaprojection.media

import com.tesla.aaprojection.domain.model.H264NalUnit
import com.tesla.aaprojection.domain.model.NalUnitType
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Central fan-out hub for raw Annex-B H.264 NAL units.
 *
 * Guarantees Chromium WebCodecs Annex-B compliance by caching the latest `SPS`, `PPS`, and `IDR`
 * keyframe so late-joining or reconnecting Tesla browser clients receive a complete decoder bootstrap
 * sequence immediately upon opening `/ws/video`.
 */
class H264StreamHub {

    data class BootstrapSnapshot(
        val configUnit: H264NalUnit?,
        val currentIdrUnit: H264NalUnit?,
        val needsFreshIdr: Boolean
    )

    private val lock = Any()
    private var cachedSps: ByteArray? = null
    private var cachedPps: ByteArray? = null
    private var cachedConfigUnit: H264NalUnit? = null
    private var cachedIdrUnit: H264NalUnit? = null
    private var deltaFramesSinceLastIdr: Int = 0
    private var nextSequenceId: Long = 0L

    private val _streamConfig = MutableStateFlow(VideoStreamConfig())
    val streamConfig: StateFlow<VideoStreamConfig> = _streamConfig.asStateFlow()

    private val _nalFlow = MutableSharedFlow<H264NalUnit>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val nalFlow: SharedFlow<H264NalUnit> = _nalFlow.asSharedFlow()

    fun updateStreamDimensions(config: VideoStreamConfig) {
        synchronized(lock) {
            val currentCodec = _streamConfig.value.codecProfile
            _streamConfig.value = config.copy(codecProfile = currentCodec)
        }
    }

    /**
     * Parses a raw Annex-B buffer (such as a `MediaCodec` output buffer or AAP video frame),
     * updates cached SPS/PPS/IDR state, and broadcasts the units to active WebSocket subscribers.
     */
    fun publishAnnexBBuffer(rawBytes: ByteArray, timestampUs: Long) {
        val parsedUnits = H264NalParser.splitAnnexBNalUnits(rawBytes, timestampUs)
        if (parsedUnits.isEmpty()) return

        var configUpdated = false
        val framesToEmit = ArrayList<H264NalUnit>(parsedUnits.size)

        synchronized(lock) {
            for (unit in parsedUnits) {
                when (unit.type) {
                    NalUnitType.SPS -> {
                        cachedSps = unit.data
                        H264NalParser.extractCodecStringFromSps(unit.data)?.let { detectedProfile ->
                            if (_streamConfig.value.codecProfile != detectedProfile) {
                                _streamConfig.value = _streamConfig.value.copy(codecProfile = detectedProfile)
                            }
                        }
                        configUpdated = true
                    }

                    NalUnitType.PPS -> {
                        cachedPps = unit.data
                        configUpdated = true
                    }

                    NalUnitType.IDR -> {
                        if (configUpdated) {
                            buildCombinedConfigLocked(timestampUs)?.let { cfg ->
                                cachedConfigUnit = cfg
                                framesToEmit.add(cfg)
                            }
                            configUpdated = false
                        }
                        val idrUnit = unit.copy(sequenceId = ++nextSequenceId)
                        cachedIdrUnit = idrUnit
                        deltaFramesSinceLastIdr = 0
                        framesToEmit.add(idrUnit)
                    }

                    NalUnitType.NON_IDR,
                    NalUnitType.SEI,
                    NalUnitType.AUD,
                    NalUnitType.UNKNOWN -> {
                        if (configUpdated) {
                            buildCombinedConfigLocked(timestampUs)?.let { cfg ->
                                cachedConfigUnit = cfg
                                framesToEmit.add(cfg)
                            }
                            configUpdated = false
                        }
                        if (unit.type == NalUnitType.NON_IDR) {
                            deltaFramesSinceLastIdr++
                            framesToEmit.add(unit.copy(sequenceId = ++nextSequenceId))
                        }
                    }
                }
            }

            if (configUpdated) {
                buildCombinedConfigLocked(timestampUs)?.let { cfg ->
                    cachedConfigUnit = cfg
                    framesToEmit.add(cfg)
                }
            }
        }

        for (frame in framesToEmit) {
            _nalFlow.tryEmit(frame)
        }
    }

    /**
     * Returns the current SPS/PPS config and a cached IDR ONLY if zero P-frames have been emitted
     * since that IDR was produced. Once delta frames arrive, reconnecting clients must wait for a
     * fresh IDR to avoid corrupting their decoder reference frames (DPB).
     */
    fun getBootstrapSnapshot(): BootstrapSnapshot = synchronized(lock) {
        val validIdr = if (cachedIdrUnit != null && deltaFramesSinceLastIdr == 0) cachedIdrUnit else null
        BootstrapSnapshot(
            configUnit = cachedConfigUnit,
            currentIdrUnit = validIdr,
            needsFreshIdr = validIdr == null
        )
    }

    /**
     * Returns `[SPS+PPS, IDR]` if the IDR is still current, or `[SPS+PPS]` when a fresh IDR is needed.
     */
    fun getBootstrapUnits(): List<H264NalUnit> {
        val snapshot = getBootstrapSnapshot()
        return buildList {
            snapshot.configUnit?.let { add(it) }
            snapshot.currentIdrUnit?.let { add(it) }
        }
    }

    /**
     * Re-broadcasts current non-stale bootstrap units to active `/ws/video` subscribers.
     */
    fun reemitBootstrapUnits() {
        val units = getBootstrapUnits()
        for (unit in units) {
            _nalFlow.tryEmit(unit)
        }
    }

    fun clear() {
        synchronized(lock) {
            cachedSps = null
            cachedPps = null
            cachedConfigUnit = null
            cachedIdrUnit = null
            deltaFramesSinceLastIdr = 0
            nextSequenceId = 0L
        }
    }

    private fun buildCombinedConfigLocked(timestampUs: Long): H264NalUnit? {
        val sps = cachedSps ?: return null
        val pps = cachedPps ?: return null
        val combined = ByteArray(sps.size + pps.size)
        System.arraycopy(sps, 0, combined, 0, sps.size)
        System.arraycopy(pps, 0, combined, sps.size, pps.size)
        return H264NalUnit(
            type = NalUnitType.SPS,
            timestampUs = timestampUs,
            data = combined,
            isKeyFrame = false,
            isConfig = true
        )
    }
}
