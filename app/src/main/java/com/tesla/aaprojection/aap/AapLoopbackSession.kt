package com.tesla.aaprojection.aap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.aap.protocol.AapChannelId
import com.tesla.aaprojection.aap.protocol.AapFrameHeader
import com.tesla.aaprojection.aap.protocol.AapProtobufWire
import com.tesla.aaprojection.aap.protocol.AapSessionContract
import com.tesla.aaprojection.aap.ssl.AapSslEngineProvider
import com.tesla.aaprojection.domain.model.AudioStreamType
import com.tesla.aaprojection.domain.model.PcmAudioFrame
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import com.tesla.aaprojection.media.H264StreamHub
import com.tesla.aaprojection.media.PcmAudioStreamHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLEngine

/**
 * Android Auto Protocol (AAP) Loopback Client connecting to Android Auto's internal
 * Head Unit Server (`127.0.0.1:5277` in Self-Mode).
 *
 * Extracts raw H.264 Annex-B NAL frames directly from Channel 3 (`VIDEO_SINK`) without
 * decoding on the phone screen, extracts 16-bit PCM audio frames from Channels 4/5/6 when
 * [audioStreamHub] is attached, and injects normalized browser touch events onto Channel 1 (`INPUT_SOURCE`).
 */
class AapLoopbackSession(
    context: Context,
    private val streamHub: H264StreamHub,
    @Volatile override var config: VideoStreamConfig = VideoStreamConfig(),
    private val host: String = AapSessionContract.DEFAULT_HOST,
    private val port: Int = AapSessionContract.DEFAULT_HEAD_UNIT_PORT,
    private val audioStreamHub: PcmAudioStreamHub? = null,
    private val includeMediaAudioSinks: Boolean = true,
    private val microphoneEnabled: Boolean = false,
    initialNightMode: Boolean = false,
    private val onStatusChanged: (String) -> Unit = {},
    private val onStatsUpdated: (frames: Long, fps: Float, bitrateKbps: Int) -> Unit = { _, _, _ -> },
    private val onTouchReceived: (TouchEventPayload) -> Unit = {},
    private val onMicRecordingChanged: (Boolean) -> Unit = {},
    private val isHeadUnitStarting: () -> Boolean = { false }
) : AapSessionContract {

    private val appContext: Context = context.applicationContext
    private val sslProvider = AapSslEngineProvider(appContext)

    private val _phase = MutableStateFlow(AapSessionContract.ConnectionPhase.IDLE)
    override val phase: StateFlow<AapSessionContract.ConnectionPhase> = _phase.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    override val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val running = AtomicBoolean(false)
    private val writeLock = Any()
    private val frameCounter = AtomicLong(0L)
    private val activeVideoSessionId = AtomicInteger(0)
    private val activeMicSessionId = AtomicInteger(0)
    private val activeAudioSessionIds = ConcurrentHashMap<Int, Int>()

    @Volatile
    private var activeSocket: Socket? = null
    @Volatile
    private var activeOutput: OutputStream? = null
    @Volatile
    private var activeSslEngine: SSLEngine? = null
    @Volatile
    private var encryptedChannelReady: Boolean = false
    @Volatile
    private var serviceDiscoverySent: Boolean = false
    @Volatile
    private var videoChannelReady: Boolean = false
    @Volatile
    private var negotiatedConfig: VideoStreamConfig = config
    @Volatile
    private var currentNightMode: Boolean = initialNightMode
    @Volatile
    private var sensorChannelActive: Boolean = false
    private val syncFrameInProgress = AtomicBoolean(false)
    private val gracefulReconnectRequested = AtomicBoolean(false)
    @Volatile
    private var lastSyncFrameRequestMs: Long = 0L

    private val touchQueue = Channel<TouchEventPayload>(
        capacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var sessionScope: CoroutineScope? = null
    private var connectionJob: Job? = null
    private var touchSenderJob: Job? = null
    private var micCaptureJob: Job? = null
    @Volatile
    private var reconnectWaitJob: Job? = null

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
        negotiatedConfig = initialCfg

        streamHub.clear()
        streamHub.updateStreamDimensions(initialCfg)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        sessionScope = scope

        touchSenderJob = scope.launch {
            for (touch in touchQueue) {
                if (!running.get() || !encryptedChannelReady) continue
                val curCfg = negotiatedConfig
                val payload = AapProtobufWire.buildTouchEventIndication(
                    event = touch,
                    videoWidth = curCfg.width,
                    videoHeight = curCfg.height,
                    marginWidth = curCfg.marginWidth,
                    marginHeight = curCfg.marginHeight
                )
                runCatching {
                    sendMessage(
                        channelId = AapChannelId.INPUT_SOURCE.id,
                        flags = AapFrameHeader.FLAG_BULK or AapFrameHeader.FLAG_ENCRYPTED,
                        plainMessage = payload
                    )
                }
            }
        }

        connectionJob = scope.launch {
            runConnectionLoop()
        }
    }

    fun nudgeReconnect() {
        val waitJob = reconnectWaitJob
        if (waitJob != null && waitJob.isActive) {
            logInfo("Nudging AAP reconnect loop after Head Unit Server startup")
            waitJob.cancel()
        }
    }

    override suspend fun stop() {
        if (!running.compareAndSet(true, false)) return
        _isStreaming.value = false
        _phase.value = AapSessionContract.ConnectionPhase.IDLE
        sensorChannelActive = false
        serviceDiscoverySent = false
        videoChannelReady = false
        syncFrameInProgress.set(false)
        gracefulReconnectRequested.set(false)
        reconnectWaitJob?.cancel()
        reconnectWaitJob = null
        stopMicCapture()
        onStatusChanged("Sesión AAP detenida")

        try {
            withContext(Dispatchers.IO) {
                if (sendGracefulByebyeIfReady()) {
                    delay(BYEBYE_FLUSH_DELAY_MS)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort BYEBYE flush during teardown.
        }

        encryptedChannelReady = false
        streamHub.releasePacingWaiters()
        runCatching { activeSocket?.close() }
        activeSocket = null
        activeOutput = null
        activeSslEngine = null

        connectionJob?.cancel()
        touchSenderJob?.cancel()
        sessionScope?.cancel()
        sessionScope = null
        streamHub.clear()
    }

    override fun requestSyncFrame() {
        if (!shouldAllowSyncFrameRequest(
                running = running.get(),
                encryptedReady = encryptedChannelReady,
                videoChannelReady = videoChannelReady,
                isStreaming = _isStreaming.value
            )
        ) {
            return
        }
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastSyncFrameRequestMs < SYNC_FRAME_COOLDOWN_MS) return
        if (!syncFrameInProgress.compareAndSet(false, true)) return

        lastSyncFrameRequestMs = nowMs
        val launched = sessionScope?.launch {
            try {
                // Cycle video focus NATIVE -> PROJECTED so Android Auto resets GOP and emits a fresh IDR.
                sendEncrypted(
                    AapChannelId.VIDEO_SINK.id,
                    AapProtobufWire.buildVideoFocusIndication(projected = false, unsolicited = true)
                )
                delay(VIDEO_FOCUS_CYCLE_DELAY_MS)
                if (shouldAllowSyncFrameRequest(
                        running = running.get(),
                        encryptedReady = encryptedChannelReady,
                        videoChannelReady = videoChannelReady,
                        isStreaming = _isStreaming.value
                    )
                ) {
                    sendEncrypted(
                        AapChannelId.VIDEO_SINK.id,
                        AapProtobufWire.buildVideoFocusIndication(projected = true, unsolicited = true)
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Socket may have closed mid-cycle; reconnect loop will handle it.
            } finally {
                syncFrameInProgress.set(false)
            }
        }
        if (launched == null) {
            syncFrameInProgress.set(false)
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
        if (kotlin.math.abs(cur.marginWidth - safeW) < 24 && kotlin.math.abs(cur.marginHeight - safeH) < 24) {
            return false
        }
        val next = cur.copy(marginWidth = safeW, marginHeight = safeH)
        config = next
        val hasSocket = activeSocket != null
        val isRunning = running.get()
        if (shouldReconnectOnViewportChange(isRunning, hasSocket, serviceDiscoverySent)) {
            // Defer updating streamHub/negotiatedConfig until Android Auto reconnects cleanly via BYEBYE.
            logInfo("Viewport margins changed ($safeW x $safeH) after discovery; sending BYEBYE and reconnecting")
            streamHub.clear()
            gracefulReconnectRequested.set(true)
            val scope = sessionScope
            if (scope != null && scope.isActive) {
                scope.launch(Dispatchers.IO) {
                    sendGracefulByebyeIfReady()
                    delay(BYEBYE_FLUSH_DELAY_MS)
                    runCatching { activeSocket?.close() }
                }
            } else {
                runCatching { activeSocket?.close() }
            }
        } else if (!isRunning || !hasSocket) {
            negotiatedConfig = next
            streamHub.updateStreamDimensions(next)
        } else {
            logInfo("Viewport margins updated ($safeW x $safeH) pre-discovery; keeping active handshake socket")
        }
        return true
    }

    override fun onTouchEvent(event: TouchEventPayload) {
        onTouchReceived(event)
        touchQueue.trySend(event)
    }

    override fun onMediaKeyCommand(keycode: Int) {
        // 1. Inject AAP ButtonEvent (DOWN + UP) into Channel 1 (INPUT_SOURCE)
        if (running.get() && encryptedChannelReady) {
            sessionScope?.launch {
                val nowUs = System.currentTimeMillis() * 1000L
                runCatching {
                    sendEncrypted(
                        AapChannelId.INPUT_SOURCE.id,
                        AapProtobufWire.buildButtonEventIndication(
                            keycode = keycode,
                            isPressed = true,
                            timestampUs = nowUs
                        )
                    )
                    delay(35L)
                    sendEncrypted(
                        AapChannelId.INPUT_SOURCE.id,
                        AapProtobufWire.buildButtonEventIndication(
                            keycode = keycode,
                            isPressed = false,
                            timestampUs = nowUs + 35_000L
                        )
                    )
                }
            }
        }
        // 2. Also dispatch to Android's AudioManager so active phone media sessions respond in Self-Mode
        runCatching {
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            if (audioManager != null) {
                val now = android.os.SystemClock.uptimeMillis()
                audioManager.dispatchMediaKeyEvent(
                    android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, keycode, 0)
                )
                audioManager.dispatchMediaKeyEvent(
                    android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, keycode, 0)
                )
            }
        }
    }

    override fun onNightModeChanged(isNight: Boolean) {
        currentNightMode = isNight
        if (!running.get() || !encryptedChannelReady || !sensorChannelActive) return
        sessionScope?.launch {
            try {
                sendEncrypted(
                    AapChannelId.SENSOR_SOURCE.id,
                    AapProtobufWire.buildNightModeSensorIndication(isNight)
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Socket may be reconnecting; initial SENSOR_MSG_START_REQUEST will sync currentNightMode.
            }
        }
    }

    private suspend fun runConnectionLoop() {
        while (running.get() && sessionScope?.isActive == true) {
            if (isHeadUnitStarting()) {
                _phase.value = AapSessionContract.ConnectionPhase.IDLE
                onStatusChanged("Esperando inicio automático de Head Unit AA...")
                logInfo("Waiting for automated Head Unit Server start before dialing $host:$port")
                val deadlineMs = System.currentTimeMillis() + HEAD_UNIT_START_WAIT_MAX_MS
                while (running.get() &&
                    sessionScope?.isActive == true &&
                    isHeadUnitStarting() &&
                    System.currentTimeMillis() < deadlineMs
                ) {
                    delay(150L)
                }
                if (!running.get() || sessionScope?.isActive != true) {
                    break
                }
            }

            _phase.value = AapSessionContract.ConnectionPhase.CONNECTING_SOCKET
            onStatusChanged("Conectando a Android Auto Head Unit Server ($host:$port)...")
            serviceDiscoverySent = false
            videoChannelReady = false

            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), SOCKET_CONNECT_TIMEOUT_MS)
                socket.soTimeout = HANDSHAKE_READ_TIMEOUT_MS
                activeSocket = socket
                activeOutput = socket.getOutputStream()

                val sslEngine = sslProvider.createEngine(clientMode = true)
                activeSslEngine = sslEngine
                encryptedChannelReady = false

                logInfo("TCP connected to $host:$port; sending VERSION_REQUEST")
                _phase.value = AapSessionContract.ConnectionPhase.VERSION_NEGOTIATION
                onStatusChanged("Negociando versión AAP...")
                sendMessage(
                    channelId = AapChannelId.CONTROL.id,
                    flags = AapFrameHeader.FLAG_BULK,
                    plainMessage = AapProtobufWire.buildVersionRequest()
                )

                readFramesLoop(
                    socket = socket,
                    input = DataInputStream(BufferedInputStream(socket.getInputStream(), 65_536))
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                val failedPhase = _phase.value
                _isStreaming.value = false
                encryptedChannelReady = false
                serviceDiscoverySent = false
                videoChannelReady = false
                _phase.value = AapSessionContract.ConnectionPhase.ERROR
                val msg = e.message.orEmpty()
                val isRefused = e is ConnectException || msg.contains("ECONNREFUSED", ignoreCase = true)
                val isTimeout = e is SocketTimeoutException
                if (!isRefused) {
                    logWarn("AAP session interrupted at phase $failedPhase: ${e::class.java.simpleName}: $msg", e)
                }
                onStatusChanged(
                    when {
                        isRefused ->
                            "Esperando Head Unit de Android Auto ($host:$port). Pulsa «Head Unit AA» e inicia el servidor."
                        isTimeout ->
                            "Sin respuesta de Android Auto ($host:$port), reintentando..."
                        else ->
                            "Reconectando con Android Auto ($host:$port)..."
                    }
                )
            } finally {
                stopMicCapture()
                runCatching { socket.close() }
                activeSocket = null
                activeOutput = null
                activeSslEngine = null
                encryptedChannelReady = false
                serviceDiscoverySent = false
                videoChannelReady = false
                sensorChannelActive = false
                syncFrameInProgress.set(false)
                activeAudioSessionIds.clear()
                _isStreaming.value = false
                if (gracefulReconnectRequested.get()) {
                    streamHub.clear()
                }
            }

            if (running.get()) {
                val waitMs = if (gracefulReconnectRequested.getAndSet(false)) {
                    GRACEFUL_RECONNECT_INTERVAL_MS
                } else {
                    RECONNECT_INTERVAL_MS
                }
                val waitJob = sessionScope?.launch { delay(waitMs) }
                reconnectWaitJob = waitJob
                try {
                    waitJob?.join()
                } catch (ce: CancellationException) {
                    if (!running.get()) throw ce
                } finally {
                    if (reconnectWaitJob === waitJob) {
                        reconnectWaitJob = null
                    }
                }
            }
        }
    }

    private fun readFramesLoop(socket: Socket, input: DataInputStream) {
        val reassemblyBuffers = HashMap<Int, ByteArrayOutputStream>()
        var statsWindowStartMs = System.currentTimeMillis()
        var statsWindowFrames = 0
        var statsWindowBytes = 0L
        val handshakeDeadlineMs = System.currentTimeMillis() + HANDSHAKE_TOTAL_TIMEOUT_MS
        var pingProbeSent = false

        while (running.get()) {
            if (!videoChannelReady && System.currentTimeMillis() > handshakeDeadlineMs) {
                logWarn("AAP handshake exceeded ${HANDSHAKE_TOTAL_TIMEOUT_MS}ms before video start (phase=${_phase.value}); closing")
                sendGracefulByebyeIfReady()
                throw SocketTimeoutException("AAP handshake timed out before video start")
            }

            val header = try {
                readNextFrameHeader(input)
            } catch (_: EOFException) {
                logInfo("AAP socket EOF from $host:$port at phase ${_phase.value}")
                break
            } catch (ste: SocketTimeoutException) {
                if (!videoChannelReady) {
                    logWarn("AAP socket read timeout during ${_phase.value} before video start")
                    sendGracefulByebyeIfReady()
                    throw ste
                }
                if (!pingProbeSent && encryptedChannelReady) {
                    pingProbeSent = true
                    runCatching { socket.soTimeout = PING_RESPONSE_TIMEOUT_MS }
                    logInfo("Streaming idle timeout; sending AAP PING keepalive")
                    sendEncrypted(AapChannelId.CONTROL.id, AapProtobufWire.buildPingRequest())
                    continue
                }
                logWarn("AAP PING keepalive timed out during streaming")
                throw ste
            }

            val rawPayload = ByteArray(header.payloadLength)
            input.readFully(rawPayload)
            if (pingProbeSent) {
                pingProbeSent = false
                runCatching { socket.soTimeout = STREAMING_READ_TIMEOUT_MS }
            }

            val payload = if (header.isEncrypted) {
                val engine = activeSslEngine
                    ?: throw IllegalStateException("Encrypted AAP frame received before SSLEngine init")
                sslProvider.decrypt(engine, rawPayload)
            } else {
                rawPayload
            }

            val channelBuffer = reassemblyBuffers.getOrPut(header.channelId) {
                ByteArrayOutputStream(header.totalMessageSize ?: payload.size)
            }
            if (header.isFirstFragment) {
                channelBuffer.reset()
            }
            channelBuffer.write(payload)

            if (header.isLastFragment) {
                val completeMessage = channelBuffer.toByteArray()
                channelBuffer.reset()

                val videoBytes = handleCompleteMessage(header.channelId, header.flags, completeMessage)
                if (videoBytes > 0) {
                    val total = frameCounter.incrementAndGet()
                    statsWindowFrames++
                    statsWindowBytes += videoBytes

                    val nowMs = System.currentTimeMillis()
                    val elapsedMs = nowMs - statsWindowStartMs
                    if (elapsedMs >= 1000L) {
                        val fps = (statsWindowFrames * 1000f) / elapsedMs
                        val kbps = ((statsWindowBytes * 8L) / elapsedMs).toInt()
                        onStatsUpdated(total, fps, kbps)
                        statsWindowStartMs = nowMs
                        statsWindowFrames = 0
                        statsWindowBytes = 0L
                    }
                }
            }
        }
    }

    private fun readNextFrameHeader(input: DataInputStream): AapFrameHeader {
        val shortHeader = ByteArray(AapFrameHeader.HEADER_SIZE_BYTES)
        input.readFully(shortHeader)

        val channelId = shortHeader[0].toInt() and 0xFF
        val flags = shortHeader[1].toInt() and 0xFF
        val payloadLength = ((shortHeader[2].toInt() and 0xFF) shl 8) or (shortHeader[3].toInt() and 0xFF)

        val totalSize = if ((flags and AapFrameHeader.FLAG_FIRST_FRAGMENT) != 0 &&
            (flags and AapFrameHeader.FLAG_LAST_FRAGMENT) == 0
        ) {
            input.readInt()
        } else {
            null
        }

        return AapFrameHeader(
            channelId = channelId,
            flags = flags,
            payloadLength = payloadLength,
            totalMessageSize = totalSize
        )
    }

    /**
     * Dispatches a fully reassembled AAP message.
     * @return Number of H.264 video payload bytes processed if this was a video frame, otherwise 0.
     */
    private fun handleCompleteMessage(channelId: Int, flags: Int, message: ByteArray): Int {
        if (message.size < 2) return 0
        val messageId = ((message[0].toInt() and 0xFF) shl 8) or (message[1].toInt() and 0xFF)
        val body = if (message.size > 2) message.copyOfRange(2, message.size) else ByteArray(0)
        val isControl = channelId == AapChannelId.CONTROL.id || (flags and AapFrameHeader.FLAG_CONTROL) != 0

        if (isControl) {
            handleControlMessage(channelId, messageId, body)
            return 0
        }

        return when (channelId) {
            AapChannelId.INPUT_SOURCE.id -> {
                if (messageId == AapSessionContract.INPUT_MSG_BINDING_REQUEST) {
                    sendEncrypted(channelId, AapProtobufWire.buildInputBindingResponse())
                }
                0
            }

            AapChannelId.SENSOR_SOURCE.id -> {
                if (messageId == AapSessionContract.SENSOR_MSG_START_REQUEST) {
                    sensorChannelActive = true
                    sendEncrypted(channelId, AapProtobufWire.buildSensorStartResponse())
                    sendEncrypted(
                        channelId,
                        AapProtobufWire.buildDrivingStatusUnrestrictedIndication(nightMode = currentNightMode)
                    )
                }
                0
            }

            AapChannelId.VIDEO_SINK.id -> handleVideoChannelMessage(channelId, messageId, body)

            AapChannelId.MEDIA_AUDIO_SINK.id,
            AapChannelId.SPEECH_AUDIO_SINK.id,
            AapChannelId.SYSTEM_AUDIO_SINK.id -> {
                handleAudioChannelMessage(channelId, messageId, body)
                0
            }

            AapChannelId.AV_INPUT_SOURCE.id -> {
                handleMicInputChannelMessage(channelId, messageId, body)
                0
            }

            else -> 0
        }
    }

    private fun handleControlMessage(channelId: Int, messageId: Int, body: ByteArray) {
        when (messageId) {
            AapSessionContract.CONTROL_MSG_VERSION_RESPONSE -> {
                _phase.value = AapSessionContract.ConnectionPhase.TLS_HANDSHAKE
                onStatusChanged("Ejecutando handshake TLS AAP...")
                val engine = activeSslEngine ?: return
                engine.beginHandshake()
                stepSslAndSend(engine)
            }

            AapSessionContract.CONTROL_MSG_SSL_HANDSHAKE -> {
                val engine = activeSslEngine ?: return
                stepSslAndSend(engine, body)
            }

            AapSessionContract.CONTROL_MSG_AUTH_COMPLETE -> {
                encryptedChannelReady = true
                _phase.value = AapSessionContract.ConnectionPhase.SERVICE_DISCOVERY
                onStatusChanged("Autenticación TLS completada; esperando Service Discovery...")
            }

            AapSessionContract.CONTROL_MSG_SERVICE_DISCOVERY_REQUEST -> {
                logInfo("Received SERVICE_DISCOVERY_REQUEST; sending capabilities (marginW=${config.marginWidth}, marginH=${config.marginHeight})")
                onStatusChanged(
                    if (includeMediaAudioSinks) {
                        "Enviando capacidades (Video H.264 + Audio PCM + Touch)..."
                    } else {
                        "Enviando capacidades (Video H.264 + Touch; Audio vía Bluetooth)..."
                    }
                )
                val base = config
                val (mw, mh) = VideoStreamConfig.clampAapMargins(
                    base.width,
                    base.height,
                    base.marginWidth,
                    base.marginHeight
                )
                val snap = base.copy(marginWidth = mw, marginHeight = mh)
                negotiatedConfig = snap
                streamHub.updateStreamDimensions(snap)
                serviceDiscoverySent = true
                sendEncrypted(
                    channelId = AapChannelId.CONTROL.id,
                    plainMessage = AapProtobufWire.buildServiceDiscoveryResponse(
                        width = snap.width,
                        height = snap.height,
                        fps = snap.fps,
                        includeMediaAudioSinks = includeMediaAudioSinks,
                        dpi = snap.dpi,
                        marginWidth = snap.marginWidth,
                        marginHeight = snap.marginHeight
                    )
                )
            }

            AapSessionContract.CONTROL_MSG_CHANNEL_OPEN_REQUEST -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val targetChannel = if (channelId == AapChannelId.CONTROL.id) {
                    fields[2]?.firstOrNull()?.toInt() ?: channelId
                } else {
                    channelId
                }
                sendMessage(
                    channelId = targetChannel,
                    flags = AapFrameHeader.FLAG_BULK or AapFrameHeader.FLAG_CONTROL or AapFrameHeader.FLAG_ENCRYPTED,
                    plainMessage = AapProtobufWire.buildChannelOpenResponse(0)
                )
            }

            AapSessionContract.CONTROL_MSG_PING_REQUEST -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val ts = fields[1]?.firstOrNull() ?: System.currentTimeMillis()
                sendEncrypted(AapChannelId.CONTROL.id, AapProtobufWire.buildPingResponse(ts))
            }

            AapSessionContract.CONTROL_MSG_PING_RESPONSE -> Unit

            AapSessionContract.CONTROL_MSG_AUDIO_FOCUS_REQUEST -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val requestType = fields[1]?.firstOrNull()?.toInt() ?: 1
                // AudioFocusRequestType: 1=GAIN, 2=GAIN_TRANSIENT, 3=GAIN_NAVI, 4=RELEASE
                // AudioFocusStateType:   1=GAIN, 2=GAIN_TRANSIENT, 3=LOSS
                val focusState = when (requestType) {
                    4 -> 3 // AUDIO_FOCUS_STATE_LOSS
                    2, 3 -> 2 // AUDIO_FOCUS_STATE_GAIN_TRANSIENT
                    else -> 1 // AUDIO_FOCUS_STATE_GAIN
                }
                sendEncrypted(AapChannelId.CONTROL.id, AapProtobufWire.buildAudioFocusNotification(focusState))
            }

            AapSessionContract.CONTROL_MSG_NAV_FOCUS_REQUEST -> {
                sendEncrypted(AapChannelId.CONTROL.id, AapProtobufWire.buildNavFocusNotification(2))
            }

            AapSessionContract.CONTROL_MSG_BYEBYE_REQUEST -> {
                sendEncrypted(
                    AapChannelId.CONTROL.id,
                    AapProtobufWire.prependMessageId(AapSessionContract.CONTROL_MSG_BYEBYE_RESPONSE)
                )
                runCatching { activeSocket?.close() }
            }
        }
    }

    private fun handleVideoChannelMessage(channelId: Int, messageId: Int, body: ByteArray): Int {
        when (messageId) {
            AapSessionContract.MEDIA_MSG_SETUP_REQUEST -> {
                val cfgCount = if (config.fps >= 60) 2 else 1
                sendEncrypted(channelId, AapProtobufWire.buildVideoSetupResponse(maxUnacked = 1, configCount = cfgCount))
                sendEncrypted(channelId, AapProtobufWire.buildVideoFocusIndication(projected = true))
            }

            AapSessionContract.VIDEO_MSG_FOCUS_REQUEST -> {
                if (!syncFrameInProgress.get()) {
                    sendEncrypted(channelId, AapProtobufWire.buildVideoFocusIndication(projected = true))
                }
            }

            AapSessionContract.MEDIA_MSG_START_INDICATION -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val sessionId = fields[1]?.firstOrNull()?.toInt() ?: 0
                activeVideoSessionId.set(sessionId)
                videoChannelReady = true
                runCatching { activeSocket?.soTimeout = STREAMING_READ_TIMEOUT_MS }
                _phase.value = AapSessionContract.ConnectionPhase.STREAMING
                _isStreaming.value = true
                logInfo("MEDIA_MSG_START_INDICATION session=#$sessionId; streaming H.264 live")
                onStatusChanged("Android Auto proyectando H.264 en vivo (sesión #$sessionId)")
                sendEncrypted(channelId, AapProtobufWire.buildVideoFocusIndication(projected = true))
            }

            AapSessionContract.MEDIA_MSG_STOP_INDICATION -> {
                if (!syncFrameInProgress.get()) {
                    _isStreaming.value = false
                    onStatusChanged("Stream de vídeo pausado por Android Auto")
                }
            }

            AapSessionContract.MEDIA_MSG_WITH_TIMESTAMP_INDICATION -> {
                if (body.size <= 8) return 0
                if (!videoChannelReady) {
                    videoChannelReady = true
                    runCatching { activeSocket?.soTimeout = STREAMING_READ_TIMEOUT_MS }
                }
                if (!_isStreaming.value) {
                    _isStreaming.value = true
                }
                val timestampUs = ByteBuffer.wrap(body, 0, 8).order(ByteOrder.BIG_ENDIAN).long
                val h264AnnexB = body.copyOfRange(8, body.size)
                streamHub.publishAnnexBBuffer(h264AnnexB, timestampUs)
                streamHub.awaitVideoAckSlot(timeoutMs = 150L)
                sendEncrypted(
                    channelId,
                    AapProtobufWire.buildVideoAckIndication(activeVideoSessionId.get(), ackCount = 1)
                )
                return h264AnnexB.size
            }

            AapSessionContract.MEDIA_MSG_INDICATION -> {
                if (body.isEmpty()) return 0
                if (!videoChannelReady) {
                    videoChannelReady = true
                    runCatching { activeSocket?.soTimeout = STREAMING_READ_TIMEOUT_MS }
                }
                if (!_isStreaming.value) {
                    _isStreaming.value = true
                }
                val timestampUs = System.nanoTime() / 1000L
                streamHub.publishAnnexBBuffer(body, timestampUs)
                streamHub.awaitVideoAckSlot(timeoutMs = 150L)
                sendEncrypted(
                    channelId,
                    AapProtobufWire.buildVideoAckIndication(activeVideoSessionId.get(), ackCount = 1)
                )
                return body.size
            }
        }
        return 0
    }

    private fun handleAudioChannelMessage(channelId: Int, messageId: Int, body: ByteArray) {
        when (messageId) {
            AapSessionContract.MEDIA_MSG_SETUP_REQUEST -> {
                sendEncrypted(channelId, AapProtobufWire.buildAudioSetupResponse(maxUnacked = 8))
            }

            AapSessionContract.MEDIA_MSG_START_INDICATION -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val sessionId = fields[1]?.firstOrNull()?.toInt() ?: 0
                activeAudioSessionIds[channelId] = sessionId
            }

            AapSessionContract.MEDIA_MSG_WITH_TIMESTAMP_INDICATION -> {
                val sessionId = activeAudioSessionIds[channelId] ?: 0
                sendEncrypted(
                    channelId,
                    AapProtobufWire.buildVideoAckIndication(sessionId = sessionId, ackCount = 1)
                )
                if (body.size > 8 && audioStreamHub != null) {
                    val timestampUs = ByteBuffer.wrap(body, 0, 8).order(ByteOrder.BIG_ENDIAN).long
                    val pcmData = body.copyOfRange(8, body.size)
                    publishPcmForChannel(channelId, timestampUs, pcmData)
                }
            }

            AapSessionContract.MEDIA_MSG_INDICATION -> {
                val sessionId = activeAudioSessionIds[channelId] ?: 0
                sendEncrypted(
                    channelId,
                    AapProtobufWire.buildVideoAckIndication(sessionId = sessionId, ackCount = 1)
                )
                if (body.isNotEmpty() && audioStreamHub != null) {
                    val timestampUs = System.nanoTime() / 1000L
                    publishPcmForChannel(channelId, timestampUs, body)
                }
            }
        }
    }

    private fun handleMicInputChannelMessage(channelId: Int, messageId: Int, body: ByteArray) {
        when (messageId) {
            AapSessionContract.MEDIA_MSG_SETUP_REQUEST -> {
                sendEncrypted(channelId, AapProtobufWire.buildAudioSetupResponse(maxUnacked = 8))
            }

            AapSessionContract.AV_INPUT_OPEN_REQUEST -> {
                val fields = AapProtobufWire.parseVarintFields(body)
                val open = (fields[1]?.firstOrNull() ?: 0L) != 0L
                val hasMicPermission = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

                if (open) {
                    if (microphoneEnabled && hasMicPermission) {
                        val sid = activeMicSessionId.incrementAndGet()
                        startMicCapture(channelId)
                        sendEncrypted(channelId, AapProtobufWire.buildAvInputOpenResponse(session = sid, status = 0))
                    } else {
                        sendEncrypted(
                            channelId,
                            AapProtobufWire.buildAvInputOpenResponse(session = activeMicSessionId.get(), status = 1)
                        )
                    }
                } else {
                    stopMicCapture()
                    sendEncrypted(
                        channelId,
                        AapProtobufWire.buildAvInputOpenResponse(session = activeMicSessionId.get(), status = 0)
                    )
                }
            }
        }
    }

    private fun startMicCapture(channelId: Int) {
        stopMicCapture()
        val scope = sessionScope ?: return
        micCaptureJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            try {
                val sampleRate = 16_000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) return@launch
                val bufferSize = maxOf(minBuf * 2, 4096)
                @Suppress("MissingPermission")
                val ar = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (ar.state != AudioRecord.STATE_INITIALIZED) {
                    ar.release()
                    return@launch
                }
                recorder = ar
                ar.startRecording()
                onMicRecordingChanged(true)

                val readBuf = ByteArray(2048)
                while (isActive && running.get() && encryptedChannelReady) {
                    val read = ar.read(readBuf, 0, readBuf.size)
                    if (read > 0) {
                        val pcm = if (read == readBuf.size) readBuf.copyOf() else readBuf.copyOf(read)
                        sendEncrypted(
                            channelId,
                            AapProtobufWire.buildAvInputMediaFrame(
                                timestampUs = System.nanoTime() / 1000L,
                                pcmData = pcm
                            )
                        )
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // AudioRecord or socket teardown handled in finally
            } finally {
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                onMicRecordingChanged(false)
            }
        }
    }

    private fun stopMicCapture() {
        micCaptureJob?.cancel()
        micCaptureJob = null
        onMicRecordingChanged(false)
    }

    private fun publishPcmForChannel(channelId: Int, timestampUs: Long, pcmData: ByteArray) {
        val hub = audioStreamHub ?: return
        val (streamType, sampleRate, channels) = when (channelId) {
            AapChannelId.MEDIA_AUDIO_SINK.id -> Triple(AudioStreamType.MEDIA, 48000, 2)
            AapChannelId.SPEECH_AUDIO_SINK.id -> Triple(AudioStreamType.SPEECH, 16000, 1)
            AapChannelId.SYSTEM_AUDIO_SINK.id -> Triple(AudioStreamType.SYSTEM, 16000, 1)
            else -> return
        }
        hub.publishAudioFrame(
            PcmAudioFrame(
                streamType = streamType,
                sampleRate = sampleRate,
                channelCount = channels,
                timestampUs = timestampUs,
                pcmData = pcmData
            )
        )
    }

    private fun stepSslAndSend(engine: SSLEngine, inboundTlsBytes: ByteArray = ByteArray(0)) {
        val handshakeCompleted = sslProvider.stepHandshake(engine, inboundTlsBytes) { tlsRecord ->
            sendMessage(
                channelId = AapChannelId.CONTROL.id,
                flags = AapFrameHeader.FLAG_BULK,
                plainMessage = AapProtobufWire.prependMessageId(
                    AapSessionContract.CONTROL_MSG_SSL_HANDSHAKE,
                    tlsRecord
                )
            )
        }
        if (handshakeCompleted && !encryptedChannelReady) {
            encryptedChannelReady = true
            _phase.value = AapSessionContract.ConnectionPhase.SERVICE_DISCOVERY
            onStatusChanged("Autenticación TLS completada; enviando AUTH_COMPLETE...")
            sendMessage(
                channelId = AapChannelId.CONTROL.id,
                flags = AapFrameHeader.FLAG_BULK,
                plainMessage = AapProtobufWire.buildAuthCompleteIndication(0)
            )
        }
    }

    private fun sendGracefulByebyeIfReady(): Boolean {
        if (!encryptedChannelReady || activeOutput == null) return false
        return runCatching {
            sendEncrypted(
                AapChannelId.CONTROL.id,
                AapProtobufWire.buildByebyeRequest(1)
            )
            true
        }.getOrDefault(false)
    }

    private fun sendEncrypted(channelId: Int, plainMessage: ByteArray) {
        sendMessage(
            channelId = channelId,
            flags = AapFrameHeader.FLAG_BULK or AapFrameHeader.FLAG_ENCRYPTED,
            plainMessage = plainMessage
        )
    }

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun logWarn(message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }

    private fun sendMessage(channelId: Int, flags: Int, plainMessage: ByteArray) {
        val output = activeOutput ?: return
        val isEncrypted = (flags and AapFrameHeader.FLAG_ENCRYPTED) != 0
        val engine = if (isEncrypted) activeSslEngine else null

        val maxChunk = AapFrameHeader.MAX_FRAGMENT_PAYLOAD_BYTES
        val totalLen = plainMessage.size
        var offset = 0

        synchronized(writeLock) {
            while (offset < totalLen || (totalLen == 0 && offset == 0)) {
                val end = (offset + maxChunk).coerceAtMost(totalLen)
                val slice = plainMessage.copyOfRange(offset, end)
                val isFirst = offset == 0
                val isLast = end >= totalLen

                var frameFlags = flags and (AapFrameHeader.FLAG_CONTROL or AapFrameHeader.FLAG_ENCRYPTED)
                if (isFirst) frameFlags = frameFlags or AapFrameHeader.FLAG_FIRST_FRAGMENT
                if (isLast) frameFlags = frameFlags or AapFrameHeader.FLAG_LAST_FRAGMENT

                val wirePayload = if (isEncrypted && engine != null) {
                    sslProvider.encrypt(engine, slice)
                } else {
                    slice
                }

                val includeTotalSize = isFirst && !isLast
                val headerSize = if (includeTotalSize) {
                    AapFrameHeader.EXTENDED_HEADER_SIZE_BYTES
                } else {
                    AapFrameHeader.HEADER_SIZE_BYTES
                }

                val packet = ByteBuffer.allocate(headerSize + wirePayload.size)
                    .order(ByteOrder.BIG_ENDIAN)
                packet.put(channelId.toByte())
                packet.put(frameFlags.toByte())
                packet.putShort(wirePayload.size.toShort())
                if (includeTotalSize) {
                    packet.putInt(totalLen)
                }
                packet.put(wirePayload)

                output.write(packet.array())
                offset = end
                if (totalLen == 0) break
            }
            output.flush()
        }
    }

    companion object {
        private const val TAG = "AapLoopbackSession"
        private const val SOCKET_CONNECT_TIMEOUT_MS = 3_000
        private const val HANDSHAKE_READ_TIMEOUT_MS = 8_000
        private const val HANDSHAKE_TOTAL_TIMEOUT_MS = 15_000L
        private const val STREAMING_READ_TIMEOUT_MS = 20_000
        private const val PING_RESPONSE_TIMEOUT_MS = 5_000
        private const val RECONNECT_INTERVAL_MS = 2_000L
        private const val GRACEFUL_RECONNECT_INTERVAL_MS = 1_000L
        private const val HEAD_UNIT_START_WAIT_MAX_MS = 12_000L
        private const val BYEBYE_FLUSH_DELAY_MS = 80L
        private const val VIDEO_FOCUS_CYCLE_DELAY_MS = 180L
        private const val SYNC_FRAME_COOLDOWN_MS = 5_000L

        fun isPhaseActive(phase: AapSessionContract.ConnectionPhase): Boolean =
            phase == AapSessionContract.ConnectionPhase.VERSION_NEGOTIATION ||
                phase == AapSessionContract.ConnectionPhase.TLS_HANDSHAKE ||
                phase == AapSessionContract.ConnectionPhase.SERVICE_DISCOVERY ||
                phase == AapSessionContract.ConnectionPhase.STREAMING

        fun shouldAllowSyncFrameRequest(
            running: Boolean,
            encryptedReady: Boolean,
            videoChannelReady: Boolean,
            isStreaming: Boolean
        ): Boolean = running && encryptedReady && videoChannelReady && isStreaming

        fun shouldReconnectOnViewportChange(
            running: Boolean,
            hasActiveSocket: Boolean,
            serviceDiscoverySent: Boolean
        ): Boolean = running && hasActiveSocket && serviceDiscoverySent
    }
}
