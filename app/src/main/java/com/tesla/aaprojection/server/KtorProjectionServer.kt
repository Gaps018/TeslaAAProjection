package com.tesla.aaprojection.server

import android.content.Context
import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.contract.VideoFrameSource
import com.tesla.aaprojection.domain.model.CertificateMetadata
import com.tesla.aaprojection.domain.model.H264NalUnit
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.PcmAudioFrame
import com.tesla.aaprojection.domain.model.TouchAction
import com.tesla.aaprojection.domain.model.TouchEventPayload
import com.tesla.aaprojection.domain.model.TouchPointer
import com.tesla.aaprojection.media.H264StreamHub
import com.tesla.aaprojection.media.PcmAudioStreamHub
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@Serializable
data class StreamInfoMessage(
    val type: String = "stream_info",
    val codec: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val marginWidth: Int = 0,
    val marginHeight: Int = 0
)

@Serializable
data class ServerStatusResponse(
    val status: String,
    val codec: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoClients: Int,
    val inputClients: Int,
    val audioClients: Int = 0,
    val httpsEnabled: Boolean
)

@Serializable
private data class InputControlMessage(
    val type: String,
    val t: Long? = null,
    val key: String? = null,
    val dark: Boolean? = null,
    val mode: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val action: TouchAction? = null,
    val actionIndex: Int = 0,
    val pointers: List<TouchPointer> = emptyList()
)

/**
 * Embedded Ktor Netty HTTP + HTTPS/WSS WebSocket server running inside
 * [com.tesla.aaprojection.server.service.ProjectionForegroundService].
 *
 * Serves static web assets from `assets/web/` and exposes three low-latency binary WebSocket channels:
 * - `/ws/video` (Phone -> Tesla): Raw Annex-B H.264 NAL frames prefixed with a 9-byte header.
 * - `/ws/audio` (Phone -> Tesla): Raw 16-bit PCM audio frames prefixed with a 12-byte header.
 * - `/ws/input` (Tesla -> Phone): Compact binary multi-touch frames and latency/keyframe control messages.
 */
class KtorProjectionServer(
    private val context: Context,
    private val streamHub: H264StreamHub,
    private val audioStreamHub: PcmAudioStreamHub = PcmAudioStreamHub(),
    videoFrameSource: VideoFrameSource,
    touchInputSink: TouchInputSink,
    private val httpPort: Int = 8080,
    private val httpsPort: Int? = 8443,
    private val customDomain: String = "tesla.example.com",
    private val localClientsOnlyProvider: () -> Boolean = { true },
    private val ownDeviceIpsProvider: () -> Set<String> = { emptySet() },
    private val onTlsMetadataLoaded: (CertificateMetadata?) -> Unit = {},
    private val onClientCountChanged: (videoClients: Int, inputClients: Int, audioClients: Int) -> Unit = { _, _, _ -> },
    private val onMediaKeyReceived: (String) -> Unit = {},
    private val onNightModeMessage: (browserDark: Boolean?, overrideMode: String?) -> Pair<String, Boolean> =
        { dark, _ -> "auto" to (dark == true) },
    private val onViewportChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    private val allowedCorsOriginsProvider: () -> Set<String> = { emptySet() },
    private val localAccessTokenProvider: () -> String = { "" }
) {
    private val videoClients = AtomicInteger(0)
    private val inputClients = AtomicInteger(0)
    private val audioClients = AtomicInteger(0)

    private val activeVideoSource = AtomicReference(videoFrameSource)
    private val activeTouchSink = AtomicReference(touchInputSink)

    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
    private var loadedTlsIdentity: TlsCertificateManager.LoadedTlsIdentity? = null

    fun swapMediaPipeline(newVideoSource: VideoFrameSource, newTouchSink: TouchInputSink) {
        activeVideoSource.set(newVideoSource)
        activeTouchSink.set(newTouchSink)
    }

    fun start() {
        if (server != null) return

        val localIps = NetworkAddressResolver.resolveEndpoints(httpPort).map { it.ipAddress }
        val tlsIdentity = httpsPort?.let {
            runCatching {
                TlsCertificateManager(context).loadOrGenerateIdentity(
                    domain = customDomain,
                    localIps = localIps
                )
            }.getOrNull()
        }
        loadedTlsIdentity = tlsIdentity
        onTlsMetadataLoaded(tlsIdentity?.metadata)

        val engine = embeddedServer(
            factory = Netty,
            configure = {
                enableHttp2 = false
                tcpKeepAlive = true
                connector {
                    host = "0.0.0.0"
                    port = httpPort
                }
                if (httpsPort != null && tlsIdentity != null) {
                    val passChars = tlsIdentity.password.toCharArray()
                    sslConnector(
                        keyStore = tlsIdentity.keyStore,
                        keyAlias = tlsIdentity.keyAlias,
                        keyStorePassword = { passChars },
                        privateKeyPassword = { passChars }
                    ) {
                        host = "0.0.0.0"
                        port = httpsPort
                    }
                }
            },
            module = { configureModule() }
        )
        engine.start(wait = false)
        server = engine
    }

    fun stop() {
        server?.stop(gracePeriodMillis = 300L, timeoutMillis = 1000L)
        server = null
        loadedTlsIdentity = null
        videoClients.set(0)
        inputClients.set(0)
        audioClients.set(0)
        notifyClientCounts()
    }

    private fun notifyClientCounts() {
        onClientCountChanged(videoClients.get(), inputClients.get(), audioClients.get())
    }

    private fun Application.configureModule() {
        install(ContentNegotiation) {
            json(wireJson)
        }
        intercept(ApplicationCallPipeline.Plugins) {
            if (localClientsOnlyProvider()) {
                val remoteAddr = call.request.local.remoteAddress
                if (!NetworkAddressResolver.isAllowedLocalClient(remoteAddr, ownDeviceIpsProvider())) {
                    call.respondText(
                        "Acceso permitido solo desde el Hotspot / red local",
                        ContentType.Text.Plain,
                        HttpStatusCode.Forbidden
                    )
                    finish()
                    return@intercept
                }
            }

            val origin = call.request.headers[HttpHeaders.Origin]?.trim()
            val allowedOrigins = allowedCorsOriginsProvider()
            if (!origin.isNullOrEmpty() && origin in allowedOrigins) {
                call.response.header(HttpHeaders.AccessControlAllowOrigin, origin)
                call.response.header(HttpHeaders.AccessControlAllowMethods, "GET, OPTIONS")
                call.response.header(HttpHeaders.AccessControlAllowHeaders, "Content-Type")
                call.response.header("Access-Control-Allow-Private-Network", "true")
                call.response.header(HttpHeaders.Vary, HttpHeaders.Origin)
                if (call.request.httpMethod == HttpMethod.Options) {
                    call.respond(HttpStatusCode.NoContent)
                    finish()
                    return@intercept
                }
            }

            val reqPath = call.request.local.uri.substringBefore('?')
            if (reqPath.startsWith("/ws/") && !origin.isNullOrEmpty()) {
                val originHost = runCatching { URI(origin).host?.lowercase() }.getOrNull()
                val requestHost = call.request.headers[HttpHeaders.Host]?.substringBefore(':')?.lowercase()
                val isCrossOrigin = originHost == null || requestHost == null || originHost != requestHost
                if (isCrossOrigin) {
                    if (origin !in allowedOrigins) {
                        call.respondText(
                            "Origin no permitido",
                            ContentType.Text.Plain,
                            HttpStatusCode.Forbidden
                        )
                        finish()
                        return@intercept
                    }
                    val expectedLt = localAccessTokenProvider().trim()
                    val providedLt = call.request.queryParameters["lt"]?.trim().orEmpty()
                    if (expectedLt.isEmpty() || providedLt != expectedLt) {
                        call.respondText(
                            "Token local inválido",
                            ContentType.Text.Plain,
                            HttpStatusCode.Unauthorized
                        )
                        finish()
                        return@intercept
                    }
                }
            }
        }
        install(WebSockets) {
            pingPeriodMillis = 15_000L
            timeoutMillis = 30_000L
            maxFrameSize = Long.MAX_VALUE
            masking = false
        }

        routing {
            get("/") {
                serveWebAsset(call, "web/index.html", ContentType.Text.Html)
            }
            get("/index.html") {
                serveWebAsset(call, "web/index.html", ContentType.Text.Html)
            }
            get("/style.css") {
                serveWebAsset(call, "web/style.css", ContentType.Text.CSS)
            }
            get("/app.js") {
                serveWebAsset(call, "web/app.js", ContentType.Application.JavaScript)
            }
            head("/jmuxer.min.js") {
                val exists = withContext(Dispatchers.IO) {
                    runCatching { context.assets.open("web/jmuxer.min.js").close(); true }.getOrDefault(false)
                }
                call.respond(if (exists) HttpStatusCode.OK else HttpStatusCode.NotFound)
            }
            get("/jmuxer.min.js") {
                serveWebAsset(call, "web/jmuxer.min.js", ContentType.Application.JavaScript)
            }
            get("/h264bsd.mjs") {
                serveWebAsset(call, "web/h264bsd.mjs", ContentType.Application.JavaScript)
            }
            get("/h264bsd.wasm") {
                serveWebAsset(call, "web/h264bsd.wasm", ContentType("application", "wasm"))
            }
            get("/wasm-decoder-worker.js") {
                serveWebAsset(call, "web/wasm-decoder-worker.js", ContentType.Application.JavaScript)
            }
            get("/api/health") {
                call.respondText("ok", ContentType.Text.Plain, HttpStatusCode.OK)
            }
            get("/ca.crt") {
                val pem = loadedTlsIdentity?.certificatePem
                if (pem.isNullOrBlank()) {
                    call.respond(HttpStatusCode.NotFound, "Certificate not initialized")
                    return@get
                }
                call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"tesla-aa.crt\"")
                call.respondBytes(
                    pem.toByteArray(Charsets.UTF_8),
                    ContentType("application", "x-x509-ca-cert")
                )
            }
            get("/api/status") {
                val cfg = streamHub.streamConfig.value
                call.respond(
                    ServerStatusResponse(
                        status = if (activeVideoSource.get().isStreaming.value) "streaming" else "idle",
                        codec = cfg.codecProfile,
                        width = cfg.width,
                        height = cfg.height,
                        fps = cfg.fps,
                        videoClients = videoClients.get(),
                        inputClients = inputClients.get(),
                        audioClients = audioClients.get(),
                        httpsEnabled = loadedTlsIdentity != null
                    )
                )
            }

            webSocket("/ws/video") {
                videoClients.incrementAndGet()
                notifyClientCounts()
                var isPacedClient = false
                try {
                    val cfg = streamHub.streamConfig.value
                    val info = StreamInfoMessage(
                        codec = cfg.codecProfile,
                        width = cfg.width,
                        height = cfg.height,
                        fps = cfg.fps,
                        marginWidth = cfg.marginWidth,
                        marginHeight = cfg.marginHeight
                    )
                    send(Frame.Text(wireJson.encodeToString(info)))

                    coroutineScope {
                        val configJob = launch {
                            streamHub.streamConfig
                                .map { listOf(it.width, it.height, it.fps, it.codecProfile, it.marginWidth, it.marginHeight) }
                                .distinctUntilChanged()
                                .drop(1)
                                .collect {
                                    val updated = streamHub.streamConfig.value
                                    val updatedInfo = StreamInfoMessage(
                                        codec = updated.codecProfile,
                                        width = updated.width,
                                        height = updated.height,
                                        fps = updated.fps,
                                        marginWidth = updated.marginWidth,
                                        marginHeight = updated.marginHeight
                                    )
                                    send(Frame.Text(wireJson.encodeToString(updatedInfo)))
                                }
                        }
                        val sendQueue = Channel<H264NalUnit>(capacity = 10)
                        val writerJob = launch {
                            for (unit in sendQueue) {
                                send(Frame.Binary(true, WireProtocol.encodeVideoFrame(unit)))
                            }
                        }
                        val collectJob = launch {
                            var waitForIdr = true
                            var lastEnqueuedSeq = 0L
                            streamHub.nalFlow
                                .onSubscription {
                                    // Subscribe before reading bootstrap / requesting sync so fresh IDRs cannot be missed.
                                    val snapshot = streamHub.getBootstrapSnapshot()
                                    snapshot.configUnit?.let { cfgUnit ->
                                        sendQueue.trySend(cfgUnit)
                                    }
                                    val validIdr = snapshot.currentIdrUnit
                                    if (validIdr != null) {
                                        lastEnqueuedSeq = validIdr.sequenceId
                                        waitForIdr = false
                                        sendQueue.trySend(validIdr)
                                    } else {
                                        waitForIdr = true
                                        lastEnqueuedSeq = 0L
                                        activeVideoSource.get().requestSyncFrame()
                                    }
                                }
                                .collect { nalUnit ->
                                    if (nalUnit.isConfig) {
                                        sendQueue.trySend(nalUnit)
                                        return@collect
                                    }
                                    if (waitForIdr) {
                                        if (nalUnit.isKeyFrame) {
                                            waitForIdr = false
                                            lastEnqueuedSeq = nalUnit.sequenceId
                                            if (sendQueue.trySend(nalUnit).isFailure) {
                                                while (sendQueue.tryReceive().isSuccess) Unit
                                                sendQueue.trySend(nalUnit)
                                            }
                                        }
                                        return@collect
                                    }
                                    val seqGap = lastEnqueuedSeq > 0L &&
                                        nalUnit.sequenceId > 0L &&
                                        nalUnit.sequenceId != lastEnqueuedSeq + 1L
                                    if (seqGap && !nalUnit.isKeyFrame) {
                                        // Upstream dropped a delta frame: drop remaining queued deltas and wait for a fresh IDR.
                                        while (sendQueue.tryReceive().isSuccess) Unit
                                        waitForIdr = true
                                        lastEnqueuedSeq = 0L
                                        activeVideoSource.get().requestSyncFrame()
                                        return@collect
                                    }
                                    if (sendQueue.trySend(nalUnit).isFailure) {
                                        // Client TCP send is backed up: shed stale GOP cleanly to bound latency < ~300ms.
                                        while (sendQueue.tryReceive().isSuccess) Unit
                                        if (nalUnit.isKeyFrame) {
                                            lastEnqueuedSeq = nalUnit.sequenceId
                                            sendQueue.trySend(nalUnit)
                                        } else {
                                            waitForIdr = true
                                            lastEnqueuedSeq = 0L
                                            activeVideoSource.get().requestSyncFrame()
                                        }
                                        return@collect
                                    }
                                    if (nalUnit.sequenceId > 0L) {
                                        lastEnqueuedSeq = nalUnit.sequenceId
                                    }
                                }
                        }
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                when (frame.readText()) {
                                    "p1" -> if (!isPacedClient) {
                                        isPacedClient = true
                                        streamHub.registerPacedClient()
                                    }
                                    "p0" -> if (isPacedClient) {
                                        isPacedClient = false
                                        streamHub.unregisterPacedClient()
                                    }
                                    "a" -> if (isPacedClient) {
                                        streamHub.onPacedClientDecodedFrame()
                                    }
                                }
                            }
                        }
                        collectJob.cancel()
                        sendQueue.close()
                        writerJob.cancel()
                        configJob.cancel()
                    }
                } catch (_: CancellationException) {
                    // Normal WebSocket disconnect.
                } catch (_: Throwable) {
                    // Closed client socket or network reset.
                } finally {
                    if (isPacedClient) {
                        streamHub.unregisterPacedClient()
                    }
                    videoClients.updateAndGet { (it - 1).coerceAtLeast(0) }
                    notifyClientCounts()
                }
            }

            webSocket("/ws/audio") {
                audioClients.incrementAndGet()
                notifyClientCounts()
                try {
                    coroutineScope {
                        val sendJob = launch {
                            audioStreamHub.audioFlow.collect { audioFrame ->
                                send(Frame.Binary(true, WireProtocol.encodeAudioFrame(audioFrame)))
                            }
                        }
                        for (frame in incoming) {
                            // Drain incoming frames so silent-audio tabs unregister promptly on refresh/close.
                        }
                        sendJob.cancel()
                    }
                } catch (_: CancellationException) {
                    // Normal disconnect.
                } catch (_: Throwable) {
                    // Closed client socket.
                } finally {
                    audioClients.updateAndGet { (it - 1).coerceAtLeast(0) }
                    notifyClientCounts()
                }
            }

            webSocket("/ws/input") {
                inputClients.incrementAndGet()
                notifyClientCounts()
                try {
                    for (frame in incoming) {
                        when (frame) {
                            is Frame.Binary -> {
                                WireProtocol.decodeTouchBinaryFrame(frame.readBytes())
                                    ?.let { activeTouchSink.get().onTouchEvent(it) }
                            }

                            is Frame.Text -> {
                                    WireProtocol.handleInputControlText(
                                        rawText = frame.readText(),
                                        streamHub = streamHub,
                                        videoSource = activeVideoSource.get(),
                                        touchSink = activeTouchSink.get(),
                                        onMediaKeyReceived = onMediaKeyReceived,
                                        onNightModeMessage = onNightModeMessage,
                                        onViewportChanged = onViewportChanged
                                    )?.let { replyJson ->
                                        send(Frame.Text(replyJson))
                                    }
                            }

                            else -> Unit
                        }
                    }
                } catch (_: CancellationException) {
                    // Normal disconnect.
                } catch (_: Throwable) {
                    // Socket closed.
                } finally {
                    inputClients.updateAndGet { (it - 1).coerceAtLeast(0) }
                    notifyClientCounts()
                }
            }
        }
    }

    private suspend fun serveWebAsset(
        call: ApplicationCall,
        assetPath: String,
        contentType: ContentType
    ) {
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath).use { it.readBytes() }
            }.getOrNull()
        }
        if (bytes == null) {
            call.respond(HttpStatusCode.NotFound, "Asset not found: $assetPath")
            return
        }
        call.response.header(HttpHeaders.CacheControl, "no-store, no-cache, must-revalidate")
        call.respondBytes(bytes, contentType)
    }

    companion object {
        private val wireJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

/**
 * Binary wire codec shared identically between Kotlin [KtorProjectionServer] and JS `assets/web/app.js`.
 */
object WireProtocol {
    const val VIDEO_HEADER_BYTES = 9
    const val AUDIO_HEADER_BYTES = 12
    const val TOUCH_HEADER_BYTES = 4
    const val TOUCH_POINTER_BYTES = 6

    private val controlJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeStreamInfoJson(cfg: com.tesla.aaprojection.domain.model.VideoStreamConfig): String =
        controlJson.encodeToString(
            StreamInfoMessage(
                codec = cfg.codecProfile,
                width = cfg.width,
                height = cfg.height,
                fps = cfg.fps,
                marginWidth = cfg.marginWidth,
                marginHeight = cfg.marginHeight
            )
        )

    fun handleInputControlText(
        rawText: String,
        streamHub: H264StreamHub,
        videoSource: VideoFrameSource,
        touchSink: TouchInputSink,
        onMediaKeyReceived: (String) -> Unit,
        onNightModeMessage: (browserDark: Boolean?, overrideMode: String?) -> Pair<String, Boolean>,
        onViewportChanged: (width: Int, height: Int) -> Unit = { _, _ -> }
    ): String? {
        val msg = runCatching {
            controlJson.decodeFromString<InputControlMessage>(rawText)
        }.getOrNull() ?: return null

        return when (msg.type) {
            "request_keyframe" -> {
                if (!streamHub.getBootstrapSnapshot().needsFreshIdr) {
                    streamHub.reemitBootstrapUnits()
                } else {
                    videoSource.requestSyncFrame()
                }
                null
            }
            "viewport" -> {
                val vw = msg.width ?: 0
                val vh = msg.height ?: 0
                if (vw >= 200 && vh >= 200) {
                    val curCfg = streamHub.streamConfig.value
                    val (mw, mh) = com.tesla.aaprojection.domain.model.VideoStreamConfig.computeViewportMargins(
                        codecWidth = curCfg.width,
                        codecHeight = curCfg.height,
                        viewportWidth = vw,
                        viewportHeight = vh
                    )
                    videoSource.updateViewportMargins(mw, mh)
                    onViewportChanged(vw, vh)
                }
                null
            }
            "ping" -> """{"type":"pong","t":${msg.t ?: 0L}}"""
            "media_key" -> {
                val keycode = resolveMediaKeyCode(msg.key)
                if (keycode != null) {
                    onMediaKeyReceived(msg.key.orEmpty())
                    touchSink.onMediaKeyCommand(keycode)
                }
                null
            }
            "night_mode" -> {
                val (modeWire, effectiveDark) = onNightModeMessage(msg.dark, msg.mode)
                """{"type":"night_mode_state","mode":"$modeWire","dark":$effectiveDark}"""
            }
            "touch" -> {
                val action = msg.action
                if (action != null && msg.pointers.isNotEmpty()) {
                    touchSink.onTouchEvent(
                        TouchEventPayload(
                            action = action,
                            actionIndex = msg.actionIndex,
                            pointers = msg.pointers
                        )
                    )
                }
                null
            }
            else -> null
        }
    }

    fun encodeVideoFrame(nalUnit: H264NalUnit): ByteArray {
        val output = ByteArray(VIDEO_HEADER_BYTES + nalUnit.data.size)
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.BIG_ENDIAN)
        buffer.put(nalUnit.toWireFlags())
        buffer.putLong(nalUnit.timestampUs)
        buffer.put(nalUnit.data)
        return output
    }

    fun encodeAudioFrame(frame: PcmAudioFrame): ByteArray {
        val output = ByteArray(AUDIO_HEADER_BYTES + frame.pcmData.size)
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.BIG_ENDIAN)
        buffer.put(frame.streamType.wireId.toByte())
        buffer.put(frame.channelCount.toByte())
        buffer.putShort(frame.sampleRate.toShort())
        buffer.putLong(frame.timestampUs)
        buffer.put(frame.pcmData)
        return output
    }

    fun decodeTouchBinaryFrame(bytes: ByteArray): TouchEventPayload? {
        if (bytes.size < TOUCH_HEADER_BYTES) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val actionCode = buffer.get().toInt() and 0xFF
        val pointerCount = buffer.get().toInt() and 0xFF
        val actionIndex = buffer.get().toInt() and 0xFF
        buffer.get() // reserved

        val action = TouchAction.fromWireCode(actionCode) ?: return null
        if (pointerCount <= 0 || pointerCount > 16) return null
        if (bytes.size < TOUCH_HEADER_BYTES + pointerCount * TOUCH_POINTER_BYTES) return null

        val pointers = ArrayList<TouchPointer>(pointerCount)
        for (i in 0 until pointerCount) {
            val pointerId = buffer.short.toInt() and 0xFFFF
            val rawX = buffer.short.toInt() and 0xFFFF
            val rawY = buffer.short.toInt() and 0xFFFF
            pointers.add(
                TouchPointer(
                    pointerId = pointerId,
                    normalizedX = (rawX / 65535f).coerceIn(0f, 1f),
                    normalizedY = (rawY / 65535f).coerceIn(0f, 1f)
                )
            )
        }

        return TouchEventPayload(
            action = action,
            actionIndex = actionIndex.coerceIn(0, pointers.lastIndex),
            pointers = pointers
        )
    }

    fun resolveMediaKeyCode(key: String?): Int? = when (key?.lowercase()) {
        "play_pause", "toggle" -> 85 // KEYCODE_MEDIA_PLAY_PAUSE
        "play" -> 126                // KEYCODE_MEDIA_PLAY
        "pause" -> 127               // KEYCODE_MEDIA_PAUSE
        "next", "nexttrack" -> 87    // KEYCODE_MEDIA_NEXT
        "prev", "previoustrack" -> 88 // KEYCODE_MEDIA_PREVIOUS
        "voice", "assistant" -> 84   // KEYCODE_SEARCH
        else -> null
    }

    fun resolveNightModeSetting(mode: String?): NightModeSetting? = when (mode?.lowercase()) {
        "auto", "auto_tesla" -> NightModeSetting.AUTO_TESLA
        "day", "light" -> NightModeSetting.DAY
        "night", "dark" -> NightModeSetting.NIGHT
        else -> null
    }

    fun nightModeWireName(setting: NightModeSetting): String = when (setting) {
        NightModeSetting.AUTO_TESLA -> "auto"
        NightModeSetting.DAY -> "day"
        NightModeSetting.NIGHT -> "night"
    }
}
