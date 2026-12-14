package com.tesla.aaprojection.media

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.contract.VideoFrameSource
import com.tesla.aaprojection.domain.model.TouchAction
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-accelerated H.264 test stream generator (`MediaCodec` + `Surface`).
 *
 * Emits a genuine Annex-B H.264 720p@60fps stream into [H264StreamHub] and renders interactive
 * touch ripples/crosshairs whenever the Tesla/PC browser sends coordinates over `/ws/input`.
 * This enables full end-to-end verification of Phase 1 (Ktor + WebSockets + WebCodecs/MSE + Touch)
 * before connecting the Phase 2 AAP loopback socket (`127.0.0.1:5277`).
 */
class TestPatternH264Generator(
    private val streamHub: H264StreamHub,
    @Volatile override var config: VideoStreamConfig = VideoStreamConfig(),
    private val onStatsUpdated: (frames: Long, fps: Float, bitrateKbps: Int) -> Unit = { _, _, _ -> },
    private val onTouchReceived: (TouchEventPayload) -> Unit = {}
) : VideoFrameSource, TouchInputSink {

    private data class TouchMarker(
        val pointerId: Int,
        val normX: Float,
        val normY: Float,
        val action: TouchAction,
        val createdAtMs: Long
    )

    private val _isStreaming = MutableStateFlow(false)
    override val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val running = AtomicBoolean(false)
    private val activeCodec = AtomicReference<MediaCodec?>(null)
    private val frameCounter = AtomicLong(0L)
    private val activePointers = AtomicReference<List<TouchMarker>>(emptyList())
    private val trailMarkers = CopyOnWriteArrayList<TouchMarker>()

    private var encoderScope: CoroutineScope? = null
    private var renderJob: Job? = null
    private var drainJob: Job? = null
    private var inputSurface: Surface? = null

    override suspend fun start() {
        if (!running.compareAndSet(false, true)) return

        val cur = config
        val (safeW, safeH) = VideoStreamConfig.clampAapMargins(
            cur.width,
            cur.height,
            cur.marginWidth,
            cur.marginHeight
        )
        val initialCfg = cur.copy(marginWidth = safeW, marginHeight = safeH)
        config = initialCfg

        streamHub.clear()
        streamHub.updateStreamDimensions(initialCfg)

        val baseFormat = buildAvcFormat(includeBaselineProfile = false)
        val baselineFormat = buildAvcFormat(includeBaselineProfile = true)

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            try {
                codec.configure(baselineFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (_: Throwable) {
                codec.reset()
                codec.configure(baseFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val surface = codec.createInputSurface()
            codec.start()

            activeCodec.set(codec)
            inputSurface = surface
            _isStreaming.value = true

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            encoderScope = scope

            drainJob = scope.launch(Dispatchers.IO) {
                drainEncoderLoop(codec)
            }
            renderJob = scope.launch(Dispatchers.Default) {
                renderLoop(surface)
            }
        } catch (e: Throwable) {
            running.set(false)
            _isStreaming.value = false
            runCatching { codec.release() }
            throw e
        }
    }

    override suspend fun stop() {
        if (!running.compareAndSet(true, false)) return
        _isStreaming.value = false

        renderJob?.cancel()
        drainJob?.cancel()
        encoderScope?.cancel()
        encoderScope = null

        val codec = activeCodec.getAndSet(null)
        runCatching { codec?.signalEndOfInputStream() }
        runCatching { codec?.stop() }
        runCatching { codec?.release() }

        runCatching { inputSurface?.release() }
        inputSurface = null
        streamHub.clear()
    }

    override fun requestSyncFrame() {
        val codec = activeCodec.get() ?: return
        runCatching {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            codec.setParameters(params)
        }
    }

    override fun updateViewportMargins(marginWidth: Int, marginHeight: Int): Boolean {
        val cur = config
        val (safeW, safeH) = VideoStreamConfig.clampAapMargins(
            cur.width,
            cur.height,
            marginWidth,
            marginHeight
        )
        if (kotlin.math.abs(cur.marginWidth - safeW) < 8 && kotlin.math.abs(cur.marginHeight - safeH) < 8) {
            return false
        }
        val next = cur.copy(marginWidth = safeW, marginHeight = safeH)
        config = next
        streamHub.updateStreamDimensions(next)
        requestSyncFrame()
        return true
    }

    override fun onTouchEvent(event: TouchEventPayload) {
        onTouchReceived(event)
        val now = System.currentTimeMillis()
        if (event.action == TouchAction.UP || event.action == TouchAction.CANCEL) {
            if (event.pointers.size <= 1) {
                activePointers.set(emptyList())
            } else {
                val remaining = event.pointers.filterIndexed { index, _ -> index != event.actionIndex }
                    .map { TouchMarker(it.pointerId, it.normalizedX, it.normalizedY, event.action, now) }
                activePointers.set(remaining)
            }
        } else {
            val markers = event.pointers.map {
                TouchMarker(it.pointerId, it.normalizedX, it.normalizedY, event.action, now)
            }
            activePointers.set(markers)
        }

        event.pointers.forEach { pointer ->
            trailMarkers.add(
                TouchMarker(pointer.pointerId, pointer.normalizedX, pointer.normalizedY, event.action, now)
            )
        }
        while (trailMarkers.size > MAX_TRAIL_MARKERS) {
            trailMarkers.removeAt(0)
        }
    }

    private fun drainEncoderLoop(codec: MediaCodec) {
        val bufferInfo = MediaCodec.BufferInfo()
        var statsWindowStartMs = System.currentTimeMillis()
        var statsWindowFrames = 0
        var statsWindowBytes = 0L

        while (running.get()) {
            try {
                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outputBuffer.get(chunk)

                            streamHub.publishAnnexBBuffer(chunk, bufferInfo.presentationTimeUs)

                            val isCodecConfig =
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isCodecConfig) {
                                val totalFrames = frameCounter.incrementAndGet()
                                statsWindowFrames++
                                statsWindowBytes += bufferInfo.size

                                val nowMs = System.currentTimeMillis()
                                val elapsedMs = nowMs - statsWindowStartMs
                                if (elapsedMs >= 1000L) {
                                    val fps = (statsWindowFrames * 1000f) / elapsedMs
                                    val kbps = ((statsWindowBytes * 8L) / elapsedMs).toInt()
                                    onStatsUpdated(totalFrames, fps, kbps)
                                    statsWindowStartMs = nowMs
                                    statsWindowFrames = 0
                                    statsWindowBytes = 0L
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IllegalStateException) {
                if (!running.get()) break
            } catch (_: Throwable) {
                if (!running.get()) break
            }
        }
    }

    private suspend fun renderLoop(surface: Surface) {
        val framePeriodNs = 1_000_000_000L / config.fps.coerceAtLeast(1)
        val timeFormatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, 120, 180, 255)
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(148, 163, 184)
            textSize = 24f
            typeface = Typeface.MONOSPACE
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(52, 211, 153)
            textSize = 28f
            typeface = Typeface.MONOSPACE
        }
        val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val touchRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val touchCrossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 250, 204, 21)
            strokeWidth = 2f
        }

        val w = config.width.toFloat()
        val h = config.height.toFloat()
        bgPaint.shader = LinearGradient(
            0f,
            0f,
            w,
            h,
            intArrayOf(Color.rgb(9, 13, 24), Color.rgb(17, 24, 39), Color.rgb(12, 20, 38)),
            null,
            Shader.TileMode.CLAMP
        )

        var tick = 0L
        var nextFrameNs = System.nanoTime()

        while (encoderScope?.isActive == true && running.get()) {
            val canvas: Canvas? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    surface.lockHardwareCanvas()
                } else {
                    surface.lockCanvas(null)
                }
            } catch (_: Throwable) {
                null
            }

            if (canvas != null) {
                try {
                    val cur = config
                    val offX = (cur.marginWidth / 2).toFloat()
                    val offY = (cur.marginHeight / 2).toFloat()
                    val actW = cur.activeWidth.toFloat()
                    val actH = cur.activeHeight.toFloat()
                    if (cur.marginWidth > 0 || cur.marginHeight > 0) {
                        canvas.drawColor(Color.BLACK)
                    }
                    val saveCount = canvas.save()
                    canvas.translate(offX, offY)
                    canvas.clipRect(0f, 0f, actW, actH)
                    drawDiagnosticFrame(
                        canvas = canvas,
                        w = actW,
                        h = actH,
                        tick = tick++,
                        timeText = timeFormatter.format(Date()),
                        bgPaint = bgPaint,
                        gridPaint = gridPaint,
                        borderPaint = borderPaint,
                        titlePaint = titlePaint,
                        subtitlePaint = subtitlePaint,
                        accentPaint = accentPaint,
                        orbPaint = orbPaint,
                        touchRingPaint = touchRingPaint,
                        touchCrossPaint = touchCrossPaint
                    )
                    canvas.restoreToCount(saveCount)
                } finally {
                    runCatching { surface.unlockCanvasAndPost(canvas) }
                }
            }

            nextFrameNs += framePeriodNs
            val remainingMs = (nextFrameNs - System.nanoTime()) / 1_000_000L
            if (remainingMs > 1L) {
                delay(remainingMs)
            } else if (remainingMs < -framePeriodNs * 4) {
                nextFrameNs = System.nanoTime()
            }
        }
    }

    private fun drawDiagnosticFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        tick: Long,
        timeText: String,
        bgPaint: Paint,
        gridPaint: Paint,
        borderPaint: Paint,
        titlePaint: Paint,
        subtitlePaint: Paint,
        accentPaint: Paint,
        orbPaint: Paint,
        touchRingPaint: Paint,
        touchCrossPaint: Paint
    ) {
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Calibration grid (16x9 cells)
        val cols = 16
        val rows = 9
        for (c in 1 until cols) {
            val x = (w / cols) * c
            canvas.drawLine(x, 0f, x, h, gridPaint)
        }
        for (r in 1 until rows) {
            val y = (h / rows) * r
            canvas.drawLine(0f, y, w, y, gridPaint)
        }

        // Safe frame outline to verify zero cropping / letterboxing accuracy on Tesla display
        canvas.drawRect(8f, 8f, w - 8f, h - 8f, borderPaint)

        // Animated latency verification orb (proves smooth 60 FPS hardware encoding)
        val angle = tick * 0.06
        val orbX = w * 0.78f + (cos(angle) * 110f).toFloat()
        val orbY = h * 0.50f + (sin(angle * 1.3) * 110f).toFloat()
        orbPaint.color = Color.argb(60, 56, 189, 248)
        canvas.drawCircle(orbX, orbY, 68f, orbPaint)
        orbPaint.color = Color.rgb(56, 189, 248)
        canvas.drawCircle(orbX, orbY, 22f, orbPaint)

        // Status card
        val cardRect = RectF(48f, 48f, w * 0.58f, 270f)
        orbPaint.color = Color.argb(180, 15, 23, 42)
        canvas.drawRoundRect(cardRect, 24f, 24f, orbPaint)

        canvas.drawText("TESLA AA PROJECTION // FASE 1", 80f, 112f, titlePaint)
        canvas.drawText(
            "H.264 Annex-B Hardware Stream • ${config.width}x${config.height} @ ${config.fps}fps",
            80f,
            160f,
            subtitlePaint
        )
        canvas.drawText("CLOCK: $timeText  |  FRAME #$tick", 80f, 210f, accentPaint)
        canvas.drawText("Toca o arrastra en el navegador para probar el retorno tactil", 80f, 248f, subtitlePaint)

        // Prune & draw touch trail ripples
        val nowMs = System.currentTimeMillis()
        trailMarkers.removeAll { nowMs - it.createdAtMs > TRAIL_LIFETIME_MS }
        for (marker in trailMarkers) {
            val age = (nowMs - marker.createdAtMs).coerceIn(0L, TRAIL_LIFETIME_MS)
            val progress = age.toFloat() / TRAIL_LIFETIME_MS.toFloat()
            val alpha = ((1f - progress) * 220f).toInt().coerceIn(0, 255)
            val px = marker.normX.coerceIn(0f, 1f) * w
            val py = marker.normY.coerceIn(0f, 1f) * h
            touchRingPaint.color = Color.argb(alpha, 52, 211, 153)
            canvas.drawCircle(px, py, 24f + progress * 72f, touchRingPaint)
        }

        // Draw active pointer crosshairs
        val current = activePointers.get()
        for (pointer in current) {
            val px = pointer.normX.coerceIn(0f, 1f) * w
            val py = pointer.normY.coerceIn(0f, 1f) * h
            canvas.drawLine(0f, py, w, py, touchCrossPaint)
            canvas.drawLine(px, 0f, px, h, touchCrossPaint)
            touchRingPaint.color = Color.rgb(250, 204, 21)
            canvas.drawCircle(px, py, 36f, touchRingPaint)
            canvas.drawText(
                "ID:${pointer.pointerId} (${(pointer.normX * 100).toInt()}%, ${(pointer.normY * 100).toInt()}%)",
                (px + 42f).coerceAtMost(w - 280f),
                (py - 18f).coerceAtLeast(44f),
                accentPaint
            )
        }
    }

    private fun buildAvcFormat(includeBaselineProfile: Boolean): MediaFormat {
        return MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            config.width,
            config.height
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, config.iFrameIntervalSeconds)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setInteger(MediaFormat.KEY_LATENCY, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            if (includeBaselineProfile) {
                setInteger(
                    MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
                )
                setInteger(
                    MediaFormat.KEY_LEVEL,
                    MediaCodecInfo.CodecProfileLevel.AVCLevel31
                )
            }
        }
    }

    companion object {
        private const val TRAIL_LIFETIME_MS = 900L
        private const val MAX_TRAIL_MARKERS = 64
    }
}
