package com.tesla.aaprojection.server

import com.tesla.aaprojection.domain.contract.TouchInputSink
import com.tesla.aaprojection.domain.contract.VideoFrameSource
import com.tesla.aaprojection.domain.model.PairedViewerDevice
import com.tesla.aaprojection.domain.model.PendingPairRequest
import com.tesla.aaprojection.domain.model.SyncHealth
import com.tesla.aaprojection.media.H264StreamHub
import com.tesla.aaprojection.media.PcmAudioStreamHub
import io.netty.bootstrap.Bootstrap
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.WriteBufferWaterMark
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.codec.http.DefaultHttpHeaders
import io.netty.handler.codec.http.FullHttpResponse
import io.netty.handler.codec.http.HttpClientCodec
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshaker
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakerFactory
import io.netty.handler.codec.http.websocketx.WebSocketFrame
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator
import io.netty.handler.codec.http.websocketx.WebSocketHandshakeException
import io.netty.handler.codec.http.websocketx.WebSocketVersion
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslProvider
import io.netty.util.CharsetUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel as CoroutineChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Outbound WebSocket uplink connecting the phone directly to a public Cloudflare Worker or
 * self-hosted Node.js reverse relay (`wss://<domain>/relay/phone`).
 *
 * Uses Netty's WebSocket client (`netty-codec-http` already bundled via `ktor-server-netty`)
 * with zero idle traffic: video and audio frames are sent only when at least one viewer socket
 * is attached on the relay.
 */
class ReverseRelayClient(
    private val streamHub: H264StreamHub,
    private val audioStreamHub: PcmAudioStreamHub,
    videoFrameSource: VideoFrameSource,
    touchInputSink: TouchInputSink,
    private val relayBaseUrl: String,
    private val authToken: String,
    private val roomId: String = "",
    private val roomSecret: String = "",
    private val onStatusChanged: (connected: Boolean, health: SyncHealth, statusText: String) -> Unit = { _, _, _ -> },
    private val onClientCountChanged: (videoClients: Int, inputClients: Int, audioClients: Int) -> Unit = { _, _, _ -> },
    private val onMediaKeyReceived: (String) -> Unit = {},
    private val onNightModeMessage: (browserDark: Boolean?, overrideMode: String?) -> Pair<String, Boolean> =
        { dark, _ -> "auto" to (dark == true) },
    private val onViewportChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    private val onPairCodeChanged: (code: String?, expiresAtMs: Long) -> Unit = { _, _ -> },
    private val onPairRequestReceived: (PendingPairRequest) -> Unit = {},
    private val onPairRequestResolved: (requestId: String) -> Unit = {},
    private val onPairedDevicesChanged: (List<PairedViewerDevice>) -> Unit = {}
) {
    private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val eventLoopGroup = NioEventLoopGroup(1)

    private val activeVideoSource = AtomicReference(videoFrameSource)
    private val activeTouchSink = AtomicReference(touchInputSink)

    private val remoteVideoClients = AtomicInteger(0)
    private val remoteAudioClients = AtomicInteger(0)
    private val remoteInputClients = AtomicInteger(0)

    @Volatile
    private var runnerJob: Job? = null

    @Volatile
    private var activeChannel: Channel? = null

    private data class LocalHintConfig(
        val httpsUrl: String,
        val token: String,
        val autoSwitch: Boolean
    )

    @Volatile
    private var currentLocalHint: LocalHintConfig? = null

    fun swapMediaPipeline(newVideoSource: VideoFrameSource, newTouchSink: TouchInputSink) {
        activeVideoSource.set(newVideoSource)
        activeTouchSink.set(newTouchSink)
    }

    fun start() {
        if (runnerJob != null) return

        val phoneUri = RelayWireCodec.normalizeRelayPhoneUri(relayBaseUrl, roomId)
        if (phoneUri == null) {
            onStatusChanged(false, SyncHealth.ERROR, "URL del Relay no válida")
            return
        }
        val cleanToken = authToken.trim()
        if (cleanToken.isEmpty()) {
            onStatusChanged(false, SyncHealth.WARNING, "Falta el token secreto del Relay")
            return
        }

        runnerJob = clientScope.launch {
            runReconnectLoop(phoneUri, cleanToken)
        }
    }

    fun respondToPairRequest(requestId: String, approve: Boolean) {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodePairResponseFrame(requestId, approve))
    }

    fun revokeDevice(deviceId: String) {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodeRevokeDeviceFrame(deviceId))
    }

    fun revokeAllDevices() {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodeRevokeAllDevicesFrame())
    }

    fun rotatePairCode() {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodeRotateCodeFrame())
    }

    fun openPairWindow() {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodeOpenPairWindowFrame())
    }

    fun closePairWindow() {
        val ch = activeChannel ?: return
        writeBinaryRelayFrame(ch, RelayWireCodec.encodeClosePairWindowFrame())
    }

    fun updateLocalHint(httpsUrl: String?, token: String?, autoSwitch: Boolean = true) {
        val cleanUrl = httpsUrl?.trim().orEmpty()
        val cleanToken = token?.trim().orEmpty()
        val nextHint = if (cleanUrl.isNotEmpty() && cleanToken.isNotEmpty()) {
            LocalHintConfig(cleanUrl, cleanToken, autoSwitch)
        } else {
            null
        }
        if (nextHint == currentLocalHint) {
            return
        }
        currentLocalHint = nextHint
        val ch = activeChannel ?: return
        if (ch.isActive) {
            writeBinaryRelayFrame(ch, RelayWireCodec.encodeLocalHintFrame(cleanUrl, cleanToken, autoSwitch))
        }
    }

    fun stop() {
        runnerJob?.cancel()
        runnerJob = null
        val ch = activeChannel
        activeChannel = null
        if (ch != null && ch.isOpen) {
            runCatching {
                ch.writeAndFlush(CloseWebSocketFrame())
                ch.close()
            }
        }
        resetRemoteClientCounts()
        onStatusChanged(false, SyncHealth.IDLE, "Desconectado")
        runCatching {
            eventLoopGroup.shutdownGracefully(50L, 300L, TimeUnit.MILLISECONDS)
        }
        clientScope.cancel()
    }

    private fun resetRemoteClientCounts() {
        remoteVideoClients.set(0)
        remoteAudioClients.set(0)
        remoteInputClients.set(0)
        onClientCountChanged(0, 0, 0)
        onPairCodeChanged(null, 0L)
    }

    private suspend fun runReconnectLoop(uri: URI, cleanToken: String) {
        val backoffDelaysMs = longArrayOf(1500L, 3000L, 6000L, 10_000L)
        var attempt = 0

        val isWss = uri.scheme.equals("wss", ignoreCase = true)
        val sslContext: SslContext? = if (isWss) {
            runCatching {
                SslContextBuilder.forClient()
                    .sslProvider(SslProvider.JDK)
                    .endpointIdentificationAlgorithm("HTTPS")
                    .build()
            }.getOrElse { err ->
                onStatusChanged(false, SyncHealth.ERROR, "Error TLS cliente: ${err.message}")
                return
            }
        } else {
            null
        }

        while (clientScope.isActive) {
            val connectedAtMs = System.currentTimeMillis()
            var authRejected = false
            onStatusChanged(false, SyncHealth.SYNCING, "Conectando a ${uri.host}...")

            try {
                connectAndServeOnce(uri, cleanToken, sslContext)
            } catch (ce: CancellationException) {
                throw ce
            } catch (authErr: RelayAuthException) {
                authRejected = true
                onStatusChanged(false, SyncHealth.ERROR, authErr.message ?: "Token del Relay rechazado")
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                onStatusChanged(false, SyncHealth.WARNING, "Reconectando Relay ($msg)...")
            } finally {
                resetRemoteClientCounts()
            }

            if (!clientScope.isActive) break

            val elapsedMs = System.currentTimeMillis() - connectedAtMs
            if (elapsedMs > 5_000L && !authRejected) {
                attempt = 0
            }
            val delayMs = if (authRejected) {
                12_000L
            } else {
                backoffDelaysMs[attempt.coerceAtMost(backoffDelaysMs.lastIndex)]
            }
            attempt = (attempt + 1).coerceAtMost(backoffDelaysMs.lastIndex)
            delay(delayMs)
        }
    }

    private suspend fun connectAndServeOnce(
        uri: URI,
        cleanToken: String,
        sslContext: SslContext?
    ) = coroutineScope {
        val headers = DefaultHttpHeaders().apply {
            set(HttpHeaderNames.AUTHORIZATION, "Bearer $cleanToken")
            set("X-Tesla-Relay-Version", "2")
            val cleanSecret = roomSecret.trim()
            if (cleanSecret.isNotEmpty()) {
                set("X-Tesla-Room-Secret", cleanSecret)
            }
        }
        val handshaker: WebSocketClientHandshaker = WebSocketClientHandshakerFactory.newHandshaker(
            uri,
            WebSocketVersion.V13,
            null,
            true,
            headers,
            MAX_WS_FRAME_BYTES
        )

        val handshakeDeferred = CompletableDeferred<Channel>()
        val closedDeferred = CompletableDeferred<Unit>()
        val inboundQueue = CoroutineChannel<suspend () -> Unit>(CoroutineChannel.UNLIMITED)

        val sendMutex = Mutex()
        var waitForIdr = true

        suspend fun pushBootstrapToRelay(ch: Channel) {
            if (!ch.isActive) return
            sendMutex.withLock {
                if (!ch.isActive) return@withLock
                val infoJson = WireProtocol.encodeStreamInfoJson(streamHub.streamConfig.value)
                writeBinaryRelayFrame(
                    ch,
                    RelayWireCodec.encodeTextFrame(RelayWireCodec.CHANNEL_VIDEO_TEXT, infoJson)
                )

                val snapshot = streamHub.getBootstrapSnapshot()
                snapshot.configUnit?.let { cfgUnit ->
                    writeBinaryRelayFrame(
                        ch,
                        RelayWireCodec.encodeFrame(
                            RelayWireCodec.CHANNEL_VIDEO_BINARY,
                            WireProtocol.encodeVideoFrame(cfgUnit)
                        )
                    )
                }

                val validIdr = snapshot.currentIdrUnit
                if (validIdr != null) {
                    writeBinaryRelayFrame(
                        ch,
                        RelayWireCodec.encodeFrame(
                            RelayWireCodec.CHANNEL_VIDEO_BINARY,
                            WireProtocol.encodeVideoFrame(validIdr)
                        )
                    )
                    waitForIdr = false
                } else {
                    waitForIdr = true
                    activeVideoSource.get().requestSyncFrame()
                }
            }
        }

        val handler = RelayNettyHandler(
            handshaker = handshaker,
            handshakeDeferred = handshakeDeferred,
            closedDeferred = closedDeferred,
            onRelayFrame = { ch, frame ->
                when (frame.channel) {
                    RelayWireCodec.CHANNEL_INPUT_BINARY -> {
                        val touchEvent = WireProtocol.decodeTouchBinaryFrame(frame.payload)
                        if (touchEvent != null) {
                            inboundQueue.trySend {
                                activeTouchSink.get().onTouchEvent(touchEvent)
                            }
                        }
                    }

                    RelayWireCodec.CHANNEL_INPUT_TEXT -> {
                        val rawText = frame.payload.toString(Charsets.UTF_8)
                        inboundQueue.trySend {
                            WireProtocol.handleInputControlText(
                                rawText = rawText,
                                streamHub = streamHub,
                                videoSource = activeVideoSource.get(),
                                touchSink = activeTouchSink.get(),
                                onMediaKeyReceived = onMediaKeyReceived,
                                onNightModeMessage = onNightModeMessage,
                                onViewportChanged = onViewportChanged
                            )?.let { replyJson ->
                                if (ch.isActive) {
                                    writeBinaryRelayFrame(
                                        ch,
                                        RelayWireCodec.encodeTextFrame(
                                            RelayWireCodec.CHANNEL_INPUT_TEXT,
                                            replyJson
                                        )
                                    )
                                }
                            }
                        }
                    }

                    RelayWireCodec.CHANNEL_CONTROL_JSON -> {
                        val ctrl = RelayWireCodec.parseControlMessage(frame.payload) ?: return@RelayNettyHandler
                        when (ctrl.type) {
                            "clients" -> {
                                val prevVideo = remoteVideoClients.getAndSet(ctrl.video.coerceAtLeast(0))
                                val audioCount = ctrl.audio.coerceAtLeast(0)
                                val inputCount = ctrl.input.coerceAtLeast(0)
                                remoteAudioClients.set(audioCount)
                                remoteInputClients.set(inputCount)
                                onClientCountChanged(ctrl.video.coerceAtLeast(0), inputCount, audioCount)
                                if (prevVideo == 0 && ctrl.video > 0) {
                                    inboundQueue.trySend { pushBootstrapToRelay(ch) }
                                }
                            }

                            "viewer_joined" -> {
                                val vCount = remoteVideoClients.updateAndGet { current ->
                                    if (ctrl.video > 0) ctrl.video else maxOf(1, current)
                                }
                                onClientCountChanged(
                                    vCount,
                                    remoteInputClients.get(),
                                    remoteAudioClients.get()
                                )
                                inboundQueue.trySend { pushBootstrapToRelay(ch) }
                            }

                            "pair_window", "pair_code" -> {
                                val cleanCode = ctrl.code?.trim()?.takeIf { it.isNotEmpty() }
                                val expiresAt = if (cleanCode != null) ctrl.expiresAt else 0L
                                onPairCodeChanged(cleanCode, expiresAt)
                            }

                            "pair_request" -> {
                                val reqId = ctrl.requestId?.trim().orEmpty()
                                val vCode = ctrl.code?.trim().orEmpty()
                                if (reqId.isNotEmpty() && vCode.isNotEmpty()) {
                                    onPairRequestReceived(
                                        PendingPairRequest(
                                            requestId = reqId,
                                            verifyCode = vCode,
                                            label = ctrl.label?.trim()?.ifBlank { "Navegador" } ?: "Navegador",
                                            location = ctrl.location?.trim().orEmpty(),
                                            expiresAtMs = ctrl.expiresAt
                                        )
                                    )
                                }
                            }

                            "pair_resolved" -> {
                                val reqId = ctrl.requestId?.trim().orEmpty()
                                if (reqId.isNotEmpty()) {
                                    onPairRequestResolved(reqId)
                                }
                            }

                            "devices" -> {
                                val mapped = ctrl.devices.map { d ->
                                    PairedViewerDevice(
                                        id = d.id,
                                        label = d.label.ifBlank { "Navegador" },
                                        location = d.location,
                                        createdAtMs = d.createdAt,
                                        lastSeenAtMs = d.lastSeenAt
                                    )
                                }
                                onPairedDevicesChanged(mapped)
                            }

                            "error" -> {
                                ctrl.message?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                    onStatusChanged(true, SyncHealth.WARNING, "Relay: $errMsg")
                                }
                            }
                        }
                    }
                }
            }
        )

        val effectivePort = when {
            uri.port > 0 -> uri.port
            sslContext != null -> 443
            else -> 80
        }

        val bootstrap = Bootstrap()
            .group(eventLoopGroup)
            .channel(NioSocketChannel::class.java)
            .option(ChannelOption.TCP_NODELAY, true)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, CONNECT_TIMEOUT_MS)
            .option(ChannelOption.WRITE_BUFFER_WATER_MARK, WriteBufferWaterMark(512 * 1024, 1024 * 1024))
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val pipeline = ch.pipeline()
                    if (sslContext != null) {
                        pipeline.addLast("ssl", sslContext.newHandler(ch.alloc(), uri.host, effectivePort))
                    }
                    pipeline.addLast("httpCodec", HttpClientCodec())
                    pipeline.addLast("httpAggregator", HttpObjectAggregator(256 * 1024))
                    pipeline.addLast("relayHandler", handler)
                }
            })

        val connectFuture = bootstrap.connect(uri.host, effectivePort)
        val connectReady = CompletableDeferred<Channel>()
        connectFuture.addListener(ChannelFutureListener { future ->
            if (future.isSuccess) {
                connectReady.complete(future.channel())
            } else {
                connectReady.completeExceptionally(
                    future.cause() ?: IllegalStateException("No se pudo conectar TCP a ${uri.host}:$effectivePort")
                )
            }
        })

        var channel: Channel? = null
        try {
            channel = connectReady.await()
            activeChannel = channel
            handshakeDeferred.await()

            onStatusChanged(true, SyncHealth.CONNECTED, "Conectado al Relay (${uri.host})")

            currentLocalHint?.let { hint ->
                if (channel.isActive) {
                    writeBinaryRelayFrame(
                        channel,
                        RelayWireCodec.encodeLocalHintFrame(hint.httpsUrl, hint.token, hint.autoSwitch)
                    )
                }
            }

            val inboundWorker = launch {
                for (task in inboundQueue) {
                    runCatching { task() }
                }
            }

            val pingJob = launch {
                while (isActive && channel.isActive) {
                    delay(PING_INTERVAL_MS)
                    if (channel.isActive) {
                        channel.writeAndFlush(PingWebSocketFrame())
                    }
                }
            }

            val configJob = launch {
                streamHub.streamConfig
                    .map { listOf(it.width, it.height, it.fps, it.codecProfile, it.marginWidth, it.marginHeight) }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect {
                        if (!channel.isActive || remoteVideoClients.get() <= 0) return@collect
                        sendMutex.withLock {
                            if (channel.isActive && remoteVideoClients.get() > 0) {
                                val json = WireProtocol.encodeStreamInfoJson(streamHub.streamConfig.value)
                                writeBinaryRelayFrame(
                                    channel,
                                    RelayWireCodec.encodeTextFrame(RelayWireCodec.CHANNEL_VIDEO_TEXT, json)
                                )
                            }
                        }
                    }
            }

            val videoJob = launch {
                streamHub.nalFlow.collect { nalUnit ->
                    if (!channel.isActive || remoteVideoClients.get() <= 0) return@collect
                    sendMutex.withLock {
                        if (!channel.isActive || remoteVideoClients.get() <= 0) return@withLock
                        if (waitForIdr) {
                            if (nalUnit.isConfig) {
                                writeBinaryRelayFrame(
                                    channel,
                                    RelayWireCodec.encodeFrame(
                                        RelayWireCodec.CHANNEL_VIDEO_BINARY,
                                        WireProtocol.encodeVideoFrame(nalUnit)
                                    )
                                )
                            } else if (nalUnit.isKeyFrame) {
                                waitForIdr = false
                                writeBinaryRelayFrame(
                                    channel,
                                    RelayWireCodec.encodeFrame(
                                        RelayWireCodec.CHANNEL_VIDEO_BINARY,
                                        WireProtocol.encodeVideoFrame(nalUnit)
                                    )
                                )
                            }
                            return@withLock
                        }

                        if (!channel.isWritable && !nalUnit.isConfig && !nalUnit.isKeyFrame) {
                            waitForIdr = true
                            activeVideoSource.get().requestSyncFrame()
                            return@withLock
                        }

                        writeBinaryRelayFrame(
                            channel,
                            RelayWireCodec.encodeFrame(
                                RelayWireCodec.CHANNEL_VIDEO_BINARY,
                                WireProtocol.encodeVideoFrame(nalUnit)
                            )
                        )
                    }
                }
            }

            val audioJob = launch {
                audioStreamHub.audioFlow.collect { audioFrame ->
                    if (!channel.isActive || remoteAudioClients.get() <= 0 || !channel.isWritable) {
                        return@collect
                    }
                    writeBinaryRelayFrame(
                        channel,
                        RelayWireCodec.encodeFrame(
                            RelayWireCodec.CHANNEL_AUDIO_BINARY,
                            WireProtocol.encodeAudioFrame(audioFrame)
                        )
                    )
                }
            }

            closedDeferred.await()

            inboundWorker.cancel()
            pingJob.cancel()
            configJob.cancel()
            videoJob.cancel()
            audioJob.cancel()
        } finally {
            inboundQueue.close()
            if (activeChannel === channel) {
                activeChannel = null
            }
            if (channel != null && channel.isOpen) {
                runCatching { channel.close() }
            }
        }
    }

    private fun writeBinaryRelayFrame(channel: Channel, frameBytes: ByteArray) {
        if (!channel.isActive) return
        channel.writeAndFlush(BinaryWebSocketFrame(Unpooled.wrappedBuffer(frameBytes)))
    }

    private class RelayAuthException(message: String) : IllegalStateException(message)

    private class RelayNettyHandler(
        private val handshaker: WebSocketClientHandshaker,
        private val handshakeDeferred: CompletableDeferred<Channel>,
        private val closedDeferred: CompletableDeferred<Unit>,
        private val onRelayFrame: (Channel, RelayFrame) -> Unit
    ) : SimpleChannelInboundHandler<Any>() {

        override fun channelActive(ctx: ChannelHandlerContext) {
            handshaker.handshake(ctx.channel())
        }

        override fun channelInactive(ctx: ChannelHandlerContext) {
            if (!handshakeDeferred.isCompleted) {
                handshakeDeferred.completeExceptionally(
                    IllegalStateException("Conexión cerrada antes del handshake")
                )
            }
            closedDeferred.complete(Unit)
        }

        override fun channelRead0(ctx: ChannelHandlerContext, msg: Any) {
            val ch = ctx.channel()
            if (!handshaker.isHandshakeComplete) {
                if (msg is FullHttpResponse) {
                    try {
                        handshaker.finishHandshake(ch, msg)
                        if (ctx.pipeline().get("wsAggregator") == null) {
                            ctx.pipeline().addBefore(
                                ctx.name(),
                                "wsAggregator",
                                WebSocketFrameAggregator(MAX_WS_FRAME_BYTES)
                            )
                        }
                        handshakeDeferred.complete(ch)
                    } catch (e: WebSocketHandshakeException) {
                        val code = msg.status().code()
                        val failure = if (code == 401 || code == 403) {
                            RelayAuthException("Token del Relay rechazado (HTTP $code)")
                        } else {
                            IllegalStateException(
                                "Handshake WebSocket falló (HTTP $code): ${msg.content().toString(CharsetUtil.UTF_8).take(120)}"
                            )
                        }
                        handshakeDeferred.completeExceptionally(failure)
                        ch.close()
                    }
                }
                return
            }

            if (msg is FullHttpResponse) {
                throw IllegalStateException("Respuesta HTTP inesperada (${msg.status()})")
            }

            when (msg) {
                is BinaryWebSocketFrame -> {
                    val bytes = ByteBufUtil.getBytes(msg.content())
                    RelayWireCodec.decodeFrame(bytes)?.let { frame ->
                        onRelayFrame(ch, frame)
                    }
                }

                is TextWebSocketFrame -> {
                    val textBytes = msg.text().toByteArray(Charsets.UTF_8)
                    RelayWireCodec.decodeFrame(textBytes)?.let { frame ->
                        onRelayFrame(ch, frame)
                    }
                }

                is PingWebSocketFrame -> {
                    ch.writeAndFlush(PongWebSocketFrame(msg.content().retainedDuplicate()))
                }

                is PongWebSocketFrame -> Unit

                is CloseWebSocketFrame -> {
                    ch.close()
                }
            }
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            if (!handshakeDeferred.isCompleted) {
                handshakeDeferred.completeExceptionally(cause)
            }
            ctx.close()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val PING_INTERVAL_MS = 15_000L
        private const val MAX_WS_FRAME_BYTES = 4 * 1024 * 1024
    }
}
