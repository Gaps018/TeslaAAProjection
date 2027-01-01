(() => {
    "use strict";

    // Wire constants shared with KtorProjectionServer.kt (WireProtocol)
    const VIDEO_HEADER_BYTES = 9;
    const AUDIO_HEADER_BYTES = 12;
    const FLAG_KEYFRAME = 0x01;
    const FLAG_CONFIG = 0x02;

    const AUDIO_JITTER_BUFFER_SEC = 0.045;
    const MAX_AUDIO_DRIFT_SEC = 0.35;

    const TOUCH_HEADER_BYTES = 4;
    const TOUCH_POINTER_BYTES = 6;
    const TOUCH_ACTION = {
        DOWN: 0,
        MOVE: 1,
        UP: 2,
        CANCEL: 3
    };

    const MAX_DECODE_QUEUE_SIZE = 24;
    const RECONNECT_DELAY_MS = 1200;
    const PING_INTERVAL_MS = 2000;
    const PONG_STALE_TIMEOUT_MS = 12000;
    const KEYFRAME_RETRY_INTERVAL_MS = 3000;

    // DOM Elements
    const stageEl = document.getElementById("stage");
    const canvas = document.getElementById("video-canvas");
    const ctx = canvas.getContext("2d", { alpha: false, desynchronized: true });
    const wasmCanvas = document.getElementById("wasm-canvas");
    const mseVideo = document.getElementById("mse-video");
    const mediaSessionAnchor = document.getElementById("media-session-anchor");
    const touchLayer = document.getElementById("touch-layer");
    const bannerEl = document.getElementById("connection-banner");
    const bannerSpinnerEl = document.getElementById("banner-spinner");
    const bannerTitleEl = document.getElementById("banner-title");
    const bannerSubtitleEl = document.getElementById("banner-subtitle");
    const bannerExtraActionsEl = document.getElementById("banner-extra-actions");
    const btnBannerPairAnother = document.getElementById("btn-banner-pair-another");
    const pairingPanelEl = document.getElementById("pairing-panel");
    const pairCodeFormEl = document.getElementById("pair-code-form");
    const pairCodeInputEl = document.getElementById("pair-code-input");
    const btnPairCodeSubmit = document.getElementById("btn-pair-code-submit");
    const btnPairCancel = document.getElementById("btn-pair-cancel");

    const hudEl = document.getElementById("hud");
    const hudToggleBtn = document.getElementById("hud-toggle");
    const hudCloseBtn = document.getElementById("hud-close");
    const hudToggleTransportEl = document.getElementById("hud-toggle-transport");
    const badgeTransportEl = document.getElementById("badge-transport");
    const badgeEngineEl = document.getElementById("badge-engine");
    const statTransportEl = document.getElementById("stat-transport");
    const statWsVideoEl = document.getElementById("stat-ws-video");
    const statWsAudioEl = document.getElementById("stat-ws-audio");
    const statWsInputEl = document.getElementById("stat-ws-input");
    const statResEl = document.getElementById("stat-res");
    const statCodecEl = document.getElementById("stat-codec");
    const statFpsEl = document.getElementById("stat-fps");
    const statQueueEl = document.getElementById("stat-queue");
    const statRttEl = document.getElementById("stat-rtt");
    const statTouchEl = document.getElementById("stat-touch");

    const btnAudio = document.getElementById("btn-audio");
    const btnTheme = document.getElementById("btn-theme");
    const btnFit = document.getElementById("btn-fit");
    const btnMediaPrev = document.getElementById("btn-media-prev");
    const btnMediaPlay = document.getElementById("btn-media-play");
    const btnMediaNext = document.getElementById("btn-media-next");
    const btnVoice = document.getElementById("btn-voice");
    const btnKeyframe = document.getElementById("btn-keyframe");
    const btnFullscreen = document.getElementById("btn-fullscreen");
    const btnTransport = document.getElementById("btn-transport");
    const btnSwitchEngine = document.getElementById("btn-switch-engine");
    const btnSwitchPhone = document.getElementById("btn-switch-phone");
    const btnPairAnother = document.getElementById("btn-pair-another");
    const localAvailableToastEl = document.getElementById("local-available-toast");
    const btnToastSwitchLocal = document.getElementById("btn-toast-switch-local");
    const btnToastDismiss = document.getElementById("btn-toast-dismiss");
    const srLiveRegionEl = document.getElementById("sr-live-region");

    // Stream & decoder state
    const streamInfo = {
        codec: "avc1.42E01F",
        width: 1280,
        height: 720,
        fps: 60,
        marginWidth: 0,
        marginHeight: 0
    };

    let activeEngineMode = "VideoDecoder" in window ? "webcodecs" : "wasm";
    let videoDecoder = null;
    let decoderConfigured = false;
    let hasReceivedKeyframe = false;
    let waitingForKeyframe = true;
    let cachedConfigBytes = null;
    let lastKeyframeRequestMs = 0;
    let webCodecsErrorCount = 0;

    let wasmWorker = null;
    let wasmWorkerSupported = typeof Worker === "function";
    let wasmWorkerInitFailed = false;
    let wasmLatestFrame = null;
    let wasmRenderRafId = 0;
    let wasmInFlightNals = 0;
    let wasmWaitForIdrMain = false;

    let wasmModulePromise = null;
    let wasmModule = null;
    let wasmDecoder = null;
    let wasmRenderer = null;
    let wasmPicId = 0;
    let wasmReady = false;
    let wasmHasReceivedKeyframe = false;
    let hasRenderedWasmFrame = false;
    let wasmErrorCount = 0;
    let wasmInitFailed = false;
    let wasmPendingQueue = [];

    let jmuxerInstance = null;
    let jmuxerLoadingPromise = null;
    let jmuxerReady = false;
    let mseHasReceivedKeyframe = false;

    let wsVideo = null;
    let wsAudio = null;
    let wsInput = null;
    let pingTimer = null;
    let videoReconnectTimer = null;
    let audioReconnectTimer = null;
    let inputReconnectTimer = null;
    let keyframeWatchdogTimer = null;
    let isAuthorizedToConnect = false;
    let consecutiveVideoFailures = 0;
    let localHint = null;
    let activeTransport = "direct";
    let activeRoomId = null;
    let pairedRooms = [];
    let onlineRooms = [];
    let hasRelaySessionEndpoint = false;
    let activePhoneOnline = true;
    let roomPollTimer = null;
    let isPairingModalOpen = false;
    let consecutiveLocalDrops = 0;
    let localRetryTimer = null;
    let localAutoSwitchBlockedUntilMs = 0;
    let localFallbackBackoffCount = 0;
    let localConnectedSinceMs = 0;
    let localProbeInFlight = false;
    let lastInputPongMs = 0;
    let waitingForKeyframeSinceMs = 0;
    let webCodecsErrorTimestamps = [];
    let lastSentViewportW = 0;
    let lastSentViewportH = 0;
    let manualRelayOverride = false;
    let dismissedLocalPromptToken = null;

    let audioCtx = null;
    let audioGainNode = null;
    let audioMuted = false;
    let lastAudioSampleRate = 0;
    let mediaSessionKeepAliveStarted = false;
    const nextAudioTimeByStream = { 1: 0, 2: 0, 3: 0 };

    let renderedFramesWindow = 0;
    let droppedFramesTotal = 0;
    let currentFps = 0;
    let hasRenderedCanvasFrame = false;
    let isMouseDragging = false;
    const touchSlotById = new Map();
    let currentNightModeSetting = "auto";
    let effectiveNightDark = false;
    let fitMode = localStorage.getItem("tesla_aa_fit_mode") === "cover" ? "cover" : "contain";
    let hudAutoCollapseTimer = null;
    let hudLongPressTimer = null;
    let hudLongPressStartX = 0;
    let hudLongPressStartY = 0;
    let viewportResizeTimer = null;
    const darkSchemeMedia = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;

    const wsProtocol = location.protocol === "https:" ? "wss:" : "ws:";
    const pageParams = new URLSearchParams(location.search);
    const wantsPairPromptOnBoot = pageParams.get("pair") === "1";
    const viewerAuthKey = (pageParams.get("k") || pageParams.get("token") || "").trim();

    function buildRelayWsSuffix() {
        const params = new URLSearchParams();
        if (viewerAuthKey) params.set("k", viewerAuthKey);
        if (activeRoomId) params.set("room", activeRoomId);
        const qs = params.toString();
        return qs ? `?${qs}` : "";
    }

    function getWsUrls() {
        if (activeTransport === "local" && localHint && localHint.httpsUrl && localHint.token) {
            const wsOrigin = localHint.httpsUrl.replace(/^https:/i, "wss:").replace(/^http:/i, "ws:");
            const lt = `?lt=${encodeURIComponent(localHint.token)}`;
            return {
                video: `${wsOrigin}/ws/video${lt}`,
                audio: `${wsOrigin}/ws/audio${lt}`,
                input: `${wsOrigin}/ws/input${lt}`
            };
        }
        const suffix = buildRelayWsSuffix();
        return {
            video: `${wsProtocol}//${location.host}/ws/video${suffix}`,
            audio: `${wsProtocol}//${location.host}/ws/audio${suffix}`,
            input: `${wsProtocol}//${location.host}/ws/input${suffix}`
        };
    }

    function updateTransportUi() {
        const isOffline = hasRelaySessionEndpoint && !activePhoneOnline;
        const isLocal = activeTransport === "local" || activeTransport === "direct";
        const modeClass = isOffline ? "is-offline" : isLocal ? "is-local" : "is-relay";
        const pillLabel = isOffline
            ? "Móvil offline"
            : activeTransport === "local"
              ? "Local 0 MB"
              : activeTransport === "direct"
                ? "Local Directo"
                : "Relay Datos";

        if (statTransportEl) {
            if (isOffline) {
                setStatStatus(statTransportEl, "Móvil desconectado", "err");
            } else if (activeTransport === "local") {
                setStatStatus(statTransportEl, "Local 0 MB (Wi-Fi)", "ok");
            } else if (activeTransport === "relay") {
                setStatStatus(statTransportEl, "Relay (Datos)", "warn");
            } else {
                setStatStatus(statTransportEl, "Local directo (0 MB)", "ok");
            }
        }
        if (hudToggleTransportEl) {
            hudToggleTransportEl.textContent = pillLabel;
        }
        if (hudToggleBtn) {
            hudToggleBtn.classList.remove("is-local", "is-relay", "is-offline");
            hudToggleBtn.classList.add(modeClass);
        }
        if (badgeTransportEl) {
            badgeTransportEl.textContent = pillLabel;
            badgeTransportEl.classList.remove("is-local", "is-relay", "is-offline");
            badgeTransportEl.classList.add(modeClass);
        }
        if (btnTransport) {
            if (activeTransport === "local") {
                btnTransport.classList.remove("hidden");
                btnTransport.textContent = "Usar Relay";
            } else if (activeTransport === "relay" && localHint && localHint.httpsUrl && localHint.token) {
                btnTransport.classList.remove("hidden");
                btnTransport.textContent = "Probar Local 0 MB";
            } else {
                btnTransport.classList.add("hidden");
            }
        }
        if (btnPairAnother) {
            btnPairAnother.classList.toggle("hidden", !hasRelaySessionEndpoint);
        }
        if (btnSwitchPhone) {
            if (hasRelaySessionEndpoint && onlineRooms.length > 1) {
                btnSwitchPhone.classList.remove("hidden");
                btnSwitchPhone.textContent = `Cambiar móvil (${onlineRooms.length})`;
            } else {
                btnSwitchPhone.classList.add("hidden");
            }
        }
    }

    function clearLocalRetryTimer() {
        if (localRetryTimer) {
            clearTimeout(localRetryTimer);
            localRetryTimer = null;
        }
    }

    async function probeLocalEndpoint(httpsUrl, timeoutMs = 1800) {
        if (!httpsUrl) return false;
        const controller = typeof AbortController === "function" ? new AbortController() : null;
        const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;
        try {
            const resp = await fetch(`${httpsUrl}/api/health`, {
                method: "GET",
                mode: "cors",
                cache: "no-store",
                credentials: "omit",
                signal: controller ? controller.signal : undefined
            });
            return Boolean(resp && resp.ok);
        } catch (_) {
            return false;
        } finally {
            if (timer) clearTimeout(timer);
        }
    }

    async function refreshLocalHintFromSession() {
        try {
            const roomSuffix = activeRoomId ? `?room=${encodeURIComponent(activeRoomId)}` : "";
            const resp = await fetch(`/api/session${roomSuffix}`, {
                method: "GET",
                cache: "no-store",
                credentials: "same-origin"
            });
            if (!resp.ok) return Boolean(localHint && localHint.httpsUrl && localHint.token);
            const data = await resp.json();
            if (data.state === "unpaired") {
                showLockedPairingScreen();
                return false;
            }
            if (data.state === "authorized") {
                hasRelaySessionEndpoint = true;
                activeRoomId = data.activeRoomId || activeRoomId;
                pairedRooms = Array.isArray(data.pairedRooms) ? data.pairedRooms : pairedRooms;
                onlineRooms = Array.isArray(data.onlineRooms) ? data.onlineRooms : onlineRooms;
                activePhoneOnline = data.phoneOnline !== false;
                localHint = (data.localHint && data.localHint.httpsUrl && data.localHint.token)
                    ? data.localHint
                    : null;
                updateTransportUi();
            }
            return Boolean(localHint && localHint.httpsUrl && localHint.token);
        } catch (_) {
            // Keep cached localHint if session check transiently fails
            return Boolean(localHint && localHint.httpsUrl && localHint.token);
        }
    }

    function announceStatus(text) {
        if (typeof document.ariaNotify === "function") {
            try {
                document.ariaNotify(text);
                return;
            } catch (_) {
                // Fallback to live region
            }
        }
        if (srLiveRegionEl) {
            srLiveRegionEl.textContent = "";
            setTimeout(() => {
                if (srLiveRegionEl) srLiveRegionEl.textContent = text;
            }, 20);
        }
    }

    function showLocalAvailableToast() {
        if (!localAvailableToastEl) return;
        try {
            if (typeof localAvailableToastEl.showPopover === "function") {
                if (!localAvailableToastEl.matches(":popover-open")) {
                    localAvailableToastEl.showPopover();
                }
            } else {
                localAvailableToastEl.classList.add("is-open");
            }
        } catch (_) {
            localAvailableToastEl.classList.add("is-open");
        }
        announceStatus("Wi-Fi Local 0 MB disponible. Acciones disponibles");
    }

    function hideLocalAvailableToast() {
        if (!localAvailableToastEl) return;
        try {
            if (typeof localAvailableToastEl.hidePopover === "function") {
                if (localAvailableToastEl.matches(":popover-open")) {
                    localAvailableToastEl.hidePopover();
                }
            }
        } catch (_) {
            // Ignore
        }
        localAvailableToastEl.classList.remove("is-open");
    }

    async function handleLocalHintBecameAvailable(hint) {
        if (!isAuthorizedToConnect || manualRelayOverride || activeTransport !== "relay") return false;
        if (localProbeInFlight || Date.now() < localAutoSwitchBlockedUntilMs) return false;
        if (!hint || !hint.httpsUrl || !hint.token) {
            hideLocalAvailableToast();
            return false;
        }
        localProbeInFlight = true;
        let reachable = false;
        try {
            reachable = await probeLocalEndpoint(hint.httpsUrl, 1800);
        } finally {
            localProbeInFlight = false;
        }
        if (!reachable || !isAuthorizedToConnect || manualRelayOverride || activeTransport !== "relay") {
            return false;
        }
        if (hint.autoSwitch !== false) {
            hideLocalAvailableToast();
            reconnectWithTransport("local", "Wi-Fi local detectado · cambiando a 0 MB...");
            return true;
        }
        if (dismissedLocalPromptToken !== hint.token) {
            showLocalAvailableToast();
        }
        return false;
    }

    function scheduleLocalRetryProbe(delayMs = 45_000) {
        clearLocalRetryTimer();
        if (manualRelayOverride || activeTransport !== "relay") return;
        const waitMs = Math.max(delayMs, localAutoSwitchBlockedUntilMs - Date.now(), 5_000);
        localRetryTimer = setTimeout(async () => {
            localRetryTimer = null;
            if (!isAuthorizedToConnect || manualRelayOverride || activeTransport !== "relay") return;
            await refreshLocalHintFromSession();
            if (!isAuthorizedToConnect || manualRelayOverride || activeTransport !== "relay") return;
            const switched = await handleLocalHintBecameAvailable(localHint);
            if (!switched && isAuthorizedToConnect && !manualRelayOverride && activeTransport === "relay") {
                scheduleLocalRetryProbe(Math.max(delayMs, 45_000));
            }
        }, waitMs);
    }

    function setStatStatus(el, text, level) {
        el.textContent = text;
        el.classList.remove("status-ok", "status-warn", "status-err");
        if (level === "ok") el.classList.add("status-ok");
        else if (level === "warn") el.classList.add("status-warn");
        else if (level === "err") el.classList.add("status-err");
    }

    function getActiveStreamDimensions() {
        const mw = Math.max(0, Math.min(streamInfo.width - 2, streamInfo.marginWidth || 0));
        const mh = Math.max(0, Math.min(streamInfo.height - 2, streamInfo.marginHeight || 0));
        return {
            cropX: Math.floor(mw * 0.5),
            cropY: Math.floor(mh * 0.5),
            activeWidth: Math.max(1, streamInfo.width - mw),
            activeHeight: Math.max(1, streamInfo.height - mh)
        };
    }

    function getMseGeometry() {
        const fw = (mseVideo && mseVideo.videoWidth) || streamInfo.width;
        const fh = (mseVideo && mseVideo.videoHeight) || streamInfo.height;
        const scaleX = fw / Math.max(1, streamInfo.width);
        const scaleY = fh / Math.max(1, streamInfo.height);
        const mw = Math.max(0, Math.min(streamInfo.width - 2, streamInfo.marginWidth || 0));
        const mh = Math.max(0, Math.min(streamInfo.height - 2, streamInfo.marginHeight || 0));
        const cropX = Math.round(mw * 0.5 * scaleX);
        const cropY = Math.round(mh * 0.5 * scaleY);
        const activeWidth = Math.max(1, fw - Math.round(mw * scaleX));
        const activeHeight = Math.max(1, fh - Math.round(mh * scaleY));
        return { fw, fh, cropX, cropY, activeWidth, activeHeight };
    }

    function layoutMseVideo() {
        if (!mseVideo || !stageEl) return;
        const rect = stageEl.getBoundingClientRect();
        const stageW = Math.max(1, rect.width);
        const stageH = Math.max(1, rect.height);
        const { fw, fh, cropX, cropY, activeWidth, activeHeight } = getMseGeometry();
        const scale = fitMode === "cover"
            ? Math.max(stageW / activeWidth, stageH / activeHeight)
            : Math.min(stageW / activeWidth, stageH / activeHeight);
        const fullW = fw * scale;
        const fullH = fh * scale;
        const activeRenderW = activeWidth * scale;
        const activeRenderH = activeHeight * scale;
        const activeLeft = (stageW - activeRenderW) * 0.5;
        const activeTop = (stageH - activeRenderH) * 0.5;
        mseVideo.style.width = `${Math.round(fullW)}px`;
        mseVideo.style.height = `${Math.round(fullH)}px`;
        mseVideo.style.left = `${Math.round(activeLeft - cropX * scale)}px`;
        mseVideo.style.top = `${Math.round(activeTop - cropY * scale)}px`;
    }

    function sendViewportDimensions(force = false) {
        if (!wsInput || wsInput.readyState !== WebSocket.OPEN || !stageEl) return;
        if (document.visibilityState && document.visibilityState !== "visible") return;
        const rect = stageEl.getBoundingClientRect();
        const w = Math.round(rect.width);
        const h = Math.round(rect.height);
        if (w >= 200 && h >= 200) {
            if (!force &&
                lastSentViewportW > 0 &&
                Math.abs(w - lastSentViewportW) < 40 &&
                Math.abs(h - lastSentViewportH) < 40
            ) {
                return;
            }
            lastSentViewportW = w;
            lastSentViewportH = h;
            wsInput.send(JSON.stringify({ type: "viewport", width: w, height: h }));
        }
    }

    function applyFitMode() {
        const isCover = fitMode === "cover";
        canvas.classList.toggle("fit-cover", isCover);
        if (wasmCanvas) wasmCanvas.classList.toggle("fit-cover", isCover);
        mseVideo.classList.toggle("fit-cover", isCover);
        layoutMseVideo();
        if (btnFit) {
            btnFit.textContent = isCover ? "⛶ Llenar" : "⛶ Ajustar";
            btnFit.setAttribute("aria-pressed", String(isCover));
        }
    }

    function updateHudMetadata() {
        const { activeWidth, activeHeight } = getActiveStreamDimensions();
        statResEl.textContent = `${activeWidth}×${activeHeight}`;
        statCodecEl.textContent = streamInfo.codec;
        badgeEngineEl.textContent = activeEngineMode === "webcodecs"
            ? "WebCodecs HW"
            : activeEngineMode === "wasm"
              ? (wasmWorker ? "WASM Worker" : "WASM Inline")
              : "JMuxer MSE";
        const isRawIpv4 = /^\d{1,3}(\.\d{1,3}){3}$/.test(location.hostname);
        btnSwitchEngine.textContent = activeEngineMode === "webcodecs"
            ? "Modo WASM"
            : activeEngineMode === "wasm"
              ? "Modo MSE"
              : (!window.isSecureContext && location.protocol === "http:" && !isRawIpv4
                  ? "WebCodecs (HTTPS :8443)"
                  : ("VideoDecoder" in window ? "Modo WebCodecs" : "Modo WASM"));
        layoutMseVideo();
    }

    function syncBannerExtraActionsVisibility() {
        if (!bannerExtraActionsEl) return;
        const pairingVisible = pairingPanelEl && !pairingPanelEl.classList.contains("hidden");
        const bannerVisible = bannerEl && !bannerEl.classList.contains("is-hidden");
        const shouldShow = Boolean(hasRelaySessionEndpoint && bannerVisible && !pairingVisible);
        bannerExtraActionsEl.classList.toggle("hidden", !shouldShow);
    }

    function showBanner(message) {
        bannerSubtitleEl.textContent = message;
        bannerEl.classList.remove("is-hidden");
        syncBannerExtraActionsVisibility();
    }

    function hideBanner() {
        bannerEl.classList.add("is-hidden");
        syncBannerExtraActionsVisibility();
    }

    function setWaitingForKeyframe(flag) {
        waitingForKeyframe = flag;
        if (flag) {
            if (!waitingForKeyframeSinceMs) waitingForKeyframeSinceMs = Date.now();
        } else {
            waitingForKeyframeSinceMs = 0;
        }
    }

    function requestKeyframeThrottled(minIntervalMs = 650) {
        const now = performance.now();
        if (now - lastKeyframeRequestMs < minIntervalMs) return;
        lastKeyframeRequestMs = now;
        if (wsInput && wsInput.readyState === WebSocket.OPEN) {
            wsInput.send(JSON.stringify({ type: "request_keyframe" }));
        }
    }

    // Extract avc1.XXYYZZ from Annex-B SPS if present
    function extractCodecFromSps(annexB) {
        for (let i = 0; i <= annexB.length - 8; i++) {
            const is4Byte =
                annexB[i] === 0 && annexB[i + 1] === 0 && annexB[i + 2] === 0 && annexB[i + 3] === 1;
            const is3Byte =
                !is4Byte && annexB[i] === 0 && annexB[i + 1] === 0 && annexB[i + 2] === 1;
            if (!is4Byte && !is3Byte) continue;

            const hdrIdx = i + (is4Byte ? 4 : 3);
            if ((annexB[hdrIdx] & 0x1f) === 7 && hdrIdx + 3 < annexB.length) {
                const p = annexB[hdrIdx + 1].toString(16).padStart(2, "0").toUpperCase();
                const c = annexB[hdrIdx + 2].toString(16).padStart(2, "0").toUpperCase();
                const l = annexB[hdrIdx + 3].toString(16).padStart(2, "0").toUpperCase();
                return `avc1.${p}${c}${l}`;
            }
        }
        return null;
    }

    function startsWithSpsNal(annexB) {
        if (annexB.length >= 5 && annexB[0] === 0 && annexB[1] === 0 && annexB[2] === 0 && annexB[3] === 1) {
            return (annexB[4] & 0x1f) === 7;
        }
        if (annexB.length >= 4 && annexB[0] === 0 && annexB[1] === 0 && annexB[2] === 1) {
            return (annexB[3] & 0x1f) === 7;
        }
        return false;
    }

    function concatUint8Arrays(first, second) {
        const out = new Uint8Array(first.length + second.length);
        out.set(first, 0);
        out.set(second, first.length);
        return out;
    }

    function resetWebCodecsDecoder() {
        if (videoDecoder) {
            try {
                if (videoDecoder.state !== "closed") {
                    videoDecoder.close();
                }
            } catch (_) {
                // Ignore close errors during teardown
            }
        }
        videoDecoder = null;
        decoderConfigured = false;
        hasReceivedKeyframe = false;
        setWaitingForKeyframe(true);
        hasRenderedCanvasFrame = false;
    }

    function recordWebCodecsError() {
        const now = Date.now();
        webCodecsErrorCount++;
        webCodecsErrorTimestamps.push(now);
        webCodecsErrorTimestamps = webCodecsErrorTimestamps.filter((ts) => now - ts < 15_000);
        if (webCodecsErrorTimestamps.length >= 5 && activeEngineMode === "webcodecs") {
            switchToMseFallback("Fallback automático a JMuxer MSE...", true);
        } else {
            resetWebCodecsDecoder();
            requestKeyframeThrottled();
        }
    }

    function ensureWebCodecsConfiguredSync() {
        if (decoderConfigured && videoDecoder && videoDecoder.state === "configured") {
            return true;
        }
        if (!("VideoDecoder" in window)) {
            switchToMseFallback("WebCodecs no disponible en este navegador", true);
            return false;
        }

        resetWebCodecsDecoder();

        const config = {
            codec: streamInfo.codec,
            codedWidth: streamInfo.width,
            codedHeight: streamInfo.height,
            optimizeForLatency: true,
            hardwareAcceleration: "no-preference"
        };

        videoDecoder = new VideoDecoder({
            output: (frame) => {
                try {
                    const fw = frame.displayWidth || streamInfo.width;
                    const fh = frame.displayHeight || streamInfo.height;
                    const scaleX = fw / Math.max(1, streamInfo.width);
                    const scaleY = fh / Math.max(1, streamInfo.height);
                    const mw = Math.max(0, Math.min(streamInfo.width - 2, streamInfo.marginWidth || 0));
                    const mh = Math.max(0, Math.min(streamInfo.height - 2, streamInfo.marginHeight || 0));
                    const cropX = Math.round(mw * 0.5 * scaleX);
                    const cropY = Math.round(mh * 0.5 * scaleY);
                    const activeW = Math.max(1, fw - Math.round(mw * scaleX));
                    const activeH = Math.max(1, fh - Math.round(mh * scaleY));
                    if (canvas.width !== activeW || canvas.height !== activeH) {
                        canvas.width = activeW;
                        canvas.height = activeH;
                    }
                    ctx.drawImage(frame, cropX, cropY, activeW, activeH, 0, 0, activeW, activeH);
                    hasRenderedCanvasFrame = true;
                    webCodecsErrorCount = 0;
                    webCodecsErrorTimestamps = [];
                    renderedFramesWindow++;
                    hideBanner();
                } finally {
                    frame.close();
                }
            },
            error: (err) => {
                console.error("WebCodecs VideoDecoder error:", err);
                decoderConfigured = false;
                hasReceivedKeyframe = false;
                setWaitingForKeyframe(true);
                recordWebCodecsError();
            }
        });

        try {
            videoDecoder.configure(config);
            decoderConfigured = true;
            return true;
        } catch (err) {
            console.warn("WebCodecs configure failed, switching to MSE:", err);
            switchToMseFallback("Fallback automático a JMuxer MSE...", true);
            return false;
        }
    }

    function handleFrameWebCodecs(flags, timestampUs, nalPayload) {
        const isConfig = (flags & FLAG_CONFIG) !== 0;
        const isKey = (flags & FLAG_KEYFRAME) !== 0;

        if (isConfig) {
            cachedConfigBytes = nalPayload.slice();
            const parsedCodec = extractCodecFromSps(cachedConfigBytes);
            if (parsedCodec && parsedCodec !== streamInfo.codec) {
                streamInfo.codec = parsedCodec;
                updateHudMetadata();
                resetWebCodecsDecoder();
            }
            return;
        }

        const ready = ensureWebCodecsConfiguredSync();
        if (!ready || !videoDecoder || videoDecoder.state !== "configured") return;

        // Prevent decode queue bloat on slow hardware or temporary Wi-Fi stalls
        if (!isKey && videoDecoder.decodeQueueSize > MAX_DECODE_QUEUE_SIZE) {
            droppedFramesTotal++;
            setWaitingForKeyframe(true);
            requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
            return;
        }

        if (!isKey && (!hasReceivedKeyframe || waitingForKeyframe)) {
            droppedFramesTotal++;
            requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
            return;
        }

        const isFirstKeyframe = isKey && !hasReceivedKeyframe;
        let chunkBytes = nalPayload;
        if (isKey) {
            // Chromium WebCodecs Annex-B mode REQUIRES inline SPS+PPS before IDR on every key chunk
            if (!startsWithSpsNal(nalPayload)) {
                if (!cachedConfigBytes) {
                    requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
                    return;
                }
                chunkBytes = concatUint8Arrays(cachedConfigBytes, nalPayload);
            }
            hasReceivedKeyframe = true;
            setWaitingForKeyframe(false);
            if (keyframeWatchdogTimer) {
                clearTimeout(keyframeWatchdogTimer);
                keyframeWatchdogTimer = null;
            }
        }

        try {
            const chunk = new EncodedVideoChunk({
                type: isKey ? "key" : "delta",
                timestamp: timestampUs,
                data: chunkBytes
            });
            videoDecoder.decode(chunk);
            if (isFirstKeyframe) {
                const flushChunk = new EncodedVideoChunk({
                    type: "key",
                    timestamp: timestampUs + 1,
                    data: chunkBytes
                });
                videoDecoder.decode(flushChunk);
            }
        } catch (err) {
            console.warn("Decode chunk error, requesting IDR:", err);
            recordWebCodecsError();
        }
    }

    function createWasmYuvRenderer(targetCanvas) {
        if (!targetCanvas) return null;

        let gl = null;
        try {
            gl = targetCanvas.getContext("webgl", {
                alpha: false,
                antialias: false,
                depth: false,
                stencil: false,
                preserveDrawingBuffer: false,
                powerPreference: "high-performance"
            }) || targetCanvas.getContext("experimental-webgl", { alpha: false, depth: false });
        } catch (_) {
            gl = null;
        }

        if (gl) {
            const vertSrc = `
                attribute vec2 a_pos;
                attribute vec2 a_uv;
                varying vec2 v_uv;
                void main() {
                    gl_Position = vec4(a_pos, 0.0, 1.0);
                    v_uv = a_uv;
                }
            `;
            const fragSrc = `
                precision mediump float;
                varying vec2 v_uv;
                uniform sampler2D u_y;
                uniform sampler2D u_u;
                uniform sampler2D u_v;
                void main() {
                    float y = texture2D(u_y, v_uv).r;
                    float u = texture2D(u_u, v_uv).r - 0.5;
                    float v = texture2D(u_v, v_uv).r - 0.5;
                    float r = y + 1.402 * v;
                    float g = y - 0.344136 * u - 0.714136 * v;
                    float b = y + 1.772 * u;
                    gl_FragColor = vec4(r, g, b, 1.0);
                }
            `;
            const compileShader = (type, src) => {
                const sh = gl.createShader(type);
                gl.shaderSource(sh, src);
                gl.compileShader(sh);
                if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
                    gl.deleteShader(sh);
                    return null;
                }
                return sh;
            };
            const vs = compileShader(gl.VERTEX_SHADER, vertSrc);
            const fs = compileShader(gl.FRAGMENT_SHADER, fragSrc);
            if (vs && fs) {
                const program = gl.createProgram();
                gl.attachShader(program, vs);
                gl.attachShader(program, fs);
                gl.linkProgram(program);
                if (gl.getProgramParameter(program, gl.LINK_STATUS)) {
                    gl.useProgram(program);
                    const posBuf = gl.createBuffer();
                    gl.bindBuffer(gl.ARRAY_BUFFER, posBuf);
                    gl.bufferData(
                        gl.ARRAY_BUFFER,
                        new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]),
                        gl.STATIC_DRAW
                    );
                    const posLoc = gl.getAttribLocation(program, "a_pos");
                    gl.enableVertexAttribArray(posLoc);
                    gl.vertexAttribPointer(posLoc, 2, gl.FLOAT, false, 0, 0);

                    const uvBuf = gl.createBuffer();
                    const uvLoc = gl.getAttribLocation(program, "a_uv");
                    gl.enableVertexAttribArray(uvLoc);

                    const makeTex = (unit, uniformName) => {
                        const tex = gl.createTexture();
                        gl.activeTexture(gl.TEXTURE0 + unit);
                        gl.bindTexture(gl.TEXTURE_2D, tex);
                        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
                        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
                        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
                        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
                        gl.uniform1i(gl.getUniformLocation(program, uniformName), unit);
                        return tex;
                    };

                    const texY = makeTex(0, "u_y");
                    const texU = makeTex(1, "u_u");
                    const texV = makeTex(2, "u_v");
                    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);

                    let lastCropKey = "";
                    let allocFw = 0;
                    let allocFh = 0;
                    const uvArray = new Float32Array(8);

                    return {
                        type: "webgl",
                        draw(picture) {
                            const info = picture.info;
                            const fw = info.picWidth;
                            const fh = info.picHeight;
                            if (fw <= 0 || fh <= 0) return false;
                            const cw = fw >> 1;
                            const ch = fh >> 1;
                            const yLen = fw * fh;
                            const cLen = cw * ch;
                            if (!picture.bytes || picture.bytes.length < yLen + cLen * 2) return false;

                            const baseCrop = info.croppingFlag && info.cropParams
                                ? info.cropParams
                                : { cropLeftOffset: 0, cropTopOffset: 0, cropOutWidth: fw, cropOutHeight: fh };
                            const cropLeft = Math.max(0, baseCrop.cropLeftOffset || 0);
                            const cropTop = Math.max(0, baseCrop.cropTopOffset || 0);
                            const cropW = Math.max(1, Math.min(fw - cropLeft, baseCrop.cropOutWidth || fw));
                            const cropH = Math.max(1, Math.min(fh - cropTop, baseCrop.cropOutHeight || fh));

                            const scaleX = cropW / Math.max(1, streamInfo.width);
                            const scaleY = cropH / Math.max(1, streamInfo.height);
                            const mw = Math.max(0, Math.min(streamInfo.width - 2, streamInfo.marginWidth || 0));
                            const mh = Math.max(0, Math.min(streamInfo.height - 2, streamInfo.marginHeight || 0));
                            const marginLeft = Math.round(mw * 0.5 * scaleX);
                            const marginTop = Math.round(mh * 0.5 * scaleY);
                            const activeW = Math.max(1, Math.min(cropW, cropW - Math.round(mw * scaleX)));
                            const activeH = Math.max(1, Math.min(cropH, cropH - Math.round(mh * scaleY)));

                            if (targetCanvas.width !== activeW || targetCanvas.height !== activeH) {
                                targetCanvas.width = activeW;
                                targetCanvas.height = activeH;
                                gl.viewport(0, 0, activeW, activeH);
                            }

                            const uMin = (cropLeft + marginLeft) / fw;
                            const uMax = (cropLeft + marginLeft + activeW) / fw;
                            const vTop = (cropTop + marginTop) / fh;
                            const vBot = (cropTop + marginTop + activeH) / fh;
                            const cropKey = `${uMin.toFixed(4)},${uMax.toFixed(4)},${vTop.toFixed(4)},${vBot.toFixed(4)}`;
                            if (cropKey !== lastCropKey) {
                                lastCropKey = cropKey;
                                uvArray[0] = uMin; uvArray[1] = vBot;
                                uvArray[2] = uMax; uvArray[3] = vBot;
                                uvArray[4] = uMin; uvArray[5] = vTop;
                                uvArray[6] = uMax; uvArray[7] = vTop;
                                gl.bindBuffer(gl.ARRAY_BUFFER, uvBuf);
                                gl.bufferData(gl.ARRAY_BUFFER, uvArray, gl.STATIC_DRAW);
                                gl.vertexAttribPointer(uvLoc, 2, gl.FLOAT, false, 0, 0);
                            }

                            const bytes = picture.bytes;
                            const needsAlloc = fw !== allocFw || fh !== allocFh;
                            const ySlice = bytes.subarray(0, yLen);
                            const uSlice = bytes.subarray(yLen, yLen + cLen);
                            const vSlice = bytes.subarray(yLen + cLen, yLen + cLen * 2);

                            if (needsAlloc) {
                                allocFw = fw;
                                allocFh = fh;
                                gl.activeTexture(gl.TEXTURE0);
                                gl.bindTexture(gl.TEXTURE_2D, texY);
                                gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, fw, fh, 0, gl.LUMINANCE, gl.UNSIGNED_BYTE, ySlice);

                                gl.activeTexture(gl.TEXTURE1);
                                gl.bindTexture(gl.TEXTURE_2D, texU);
                                gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, cw, ch, 0, gl.LUMINANCE, gl.UNSIGNED_BYTE, uSlice);

                                gl.activeTexture(gl.TEXTURE2);
                                gl.bindTexture(gl.TEXTURE_2D, texV);
                                gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, cw, ch, 0, gl.LUMINANCE, gl.UNSIGNED_BYTE, vSlice);
                            } else {
                                gl.activeTexture(gl.TEXTURE0);
                                gl.bindTexture(gl.TEXTURE_2D, texY);
                                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, fw, fh, gl.LUMINANCE, gl.UNSIGNED_BYTE, ySlice);

                                gl.activeTexture(gl.TEXTURE1);
                                gl.bindTexture(gl.TEXTURE_2D, texU);
                                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, cw, ch, gl.LUMINANCE, gl.UNSIGNED_BYTE, uSlice);

                                gl.activeTexture(gl.TEXTURE2);
                                gl.bindTexture(gl.TEXTURE_2D, texV);
                                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, cw, ch, gl.LUMINANCE, gl.UNSIGNED_BYTE, vSlice);
                            }

                            gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
                            return true;
                        },
                        dispose() {
                            try {
                                gl.deleteTexture(texY);
                                gl.deleteTexture(texU);
                                gl.deleteTexture(texV);
                                gl.deleteBuffer(posBuf);
                                gl.deleteBuffer(uvBuf);
                                gl.deleteProgram(program);
                                gl.deleteShader(vs);
                                gl.deleteShader(fs);
                            } catch (_) {}
                        }
                    };
                }
            }
        }

        // Software 2D YUV420 -> RGBA fallback if WebGL is unavailable
        const ctx2d = targetCanvas.getContext("2d", { alpha: false });
        if (!ctx2d) return null;
        let imageData = null;
        return {
            type: "2d",
            draw(picture) {
                const info = picture.info;
                const fw = info.picWidth;
                const fh = info.picHeight;
                if (fw <= 0 || fh <= 0) return false;
                const cw = fw >> 1;
                const ch = fh >> 1;
                const yLen = fw * fh;
                const cLen = cw * ch;
                const bytes = picture.bytes;
                if (!bytes || bytes.length < yLen + cLen * 2) return false;

                const baseCrop = info.croppingFlag && info.cropParams
                    ? info.cropParams
                    : { cropLeftOffset: 0, cropTopOffset: 0, cropOutWidth: fw, cropOutHeight: fh };
                const cropLeft = Math.max(0, baseCrop.cropLeftOffset || 0);
                const cropTop = Math.max(0, baseCrop.cropTopOffset || 0);
                const cropW = Math.max(1, Math.min(fw - cropLeft, baseCrop.cropOutWidth || fw));
                const cropH = Math.max(1, Math.min(fh - cropTop, baseCrop.cropOutHeight || fh));

                const scaleX = cropW / Math.max(1, streamInfo.width);
                const scaleY = cropH / Math.max(1, streamInfo.height);
                const mw = Math.max(0, Math.min(streamInfo.width - 2, streamInfo.marginWidth || 0));
                const mh = Math.max(0, Math.min(streamInfo.height - 2, streamInfo.marginHeight || 0));
                const startX = cropLeft + Math.round(mw * 0.5 * scaleX);
                const startY = cropTop + Math.round(mh * 0.5 * scaleY);
                const activeW = Math.max(1, Math.min(fw - startX, cropW - Math.round(mw * scaleX)));
                const activeH = Math.max(1, Math.min(fh - startY, cropH - Math.round(mh * scaleY)));

                if (targetCanvas.width !== activeW || targetCanvas.height !== activeH || !imageData) {
                    targetCanvas.width = activeW;
                    targetCanvas.height = activeH;
                    imageData = ctx2d.createImageData(activeW, activeH);
                }
                const out = imageData.data;
                const uBase = yLen;
                const vBase = yLen + cLen;
                let dst = 0;
                for (let row = 0; row < activeH; row++) {
                    const yRow = (startY + row) * fw;
                    const cRow = ((startY + row) >> 1) * cw;
                    for (let col = 0; col < activeW; col++) {
                        const sx = startX + col;
                        const y = bytes[yRow + sx];
                        const cIdx = cRow + (sx >> 1);
                        const u = bytes[uBase + cIdx] - 128;
                        const v = bytes[vBase + cIdx] - 128;
                        out[dst++] = Math.min(255, Math.max(0, y + ((359 * v) >> 8)));
                        out[dst++] = Math.min(255, Math.max(0, y - ((88 * u + 183 * v) >> 8)));
                        out[dst++] = Math.min(255, Math.max(0, y + ((454 * u) >> 8)));
                        out[dst++] = 255;
                    }
                }
                ctx2d.putImageData(imageData, 0, 0);
                return true;
            },
            dispose() {
                imageData = null;
            }
        };
    }

    function sendVideoPacingMode(enabled) {
        if (!wsVideo || wsVideo.readyState !== WebSocket.OPEN) return;
        if (activeTransport !== "direct") return;
        try {
            wsVideo.send(enabled ? "p1" : "p0");
        } catch (_) {}
    }

    function sendVideoDecodeAck() {
        if (!wsVideo || wsVideo.readyState !== WebSocket.OPEN) return;
        if (activeEngineMode !== "wasm" || activeTransport !== "direct") return;
        try {
            wsVideo.send("a");
        } catch (_) {}
    }

    function scheduleWasmFrameRender() {
        if (wasmRenderRafId) return;
        wasmRenderRafId = requestAnimationFrame(() => {
            wasmRenderRafId = 0;
            const frame = wasmLatestFrame;
            wasmLatestFrame = null;
            let recycleBuf = null;
            if (frame) {
                if (activeEngineMode === "wasm") {
                    drawWasmPicture({ info: frame.info, bytes: frame.bytes });
                }
                if (frame.bytes && frame.bytes.buffer && frame.bytes.buffer.byteLength > 0) {
                    recycleBuf = frame.bytes.buffer;
                }
            }
            if (wasmWorker) {
                if (recycleBuf) {
                    wasmWorker.postMessage({ type: "ready", buffer: recycleBuf }, [recycleBuf]);
                } else {
                    wasmWorker.postMessage({ type: "ready" });
                }
            }
        });
    }

    function ensureWasmWorker() {
        if (!wasmWorkerSupported || wasmWorkerInitFailed) return null;
        if (wasmWorker) return wasmWorker;
        if (!wasmRenderer && wasmCanvas) {
            wasmRenderer = createWasmYuvRenderer(wasmCanvas);
            if (!wasmRenderer) {
                wasmWorkerInitFailed = true;
                return null;
            }
        }
        try {
            const w = new Worker("/wasm-decoder-worker.js", { type: "module" });
            w.onmessage = (event) => {
                if (wasmWorker !== w) return;
                const msg = event.data;
                if (!msg || !msg.type) return;
                if (msg.type === "frame") {
                    wasmLatestFrame = { info: msg.info, bytes: new Uint8Array(msg.buffer) };
                    scheduleWasmFrameRender();
                } else if (msg.type === "nal_done") {
                    wasmInFlightNals = Math.max(0, wasmInFlightNals - 1);
                    sendVideoDecodeAck();
                } else if (msg.type === "keyframe_ok") {
                    wasmHasReceivedKeyframe = true;
                    wasmWaitForIdrMain = false;
                    setWaitingForKeyframe(false);
                    if (keyframeWatchdogTimer) {
                        clearTimeout(keyframeWatchdogTimer);
                        keyframeWatchdogTimer = null;
                    }
                } else if (msg.type === "dropped") {
                    droppedFramesTotal++;
                } else if (msg.type === "need_keyframe") {
                    wasmHasReceivedKeyframe = false;
                    wasmWaitForIdrMain = true;
                    setWaitingForKeyframe(true);
                    requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
                } else if (msg.type === "unsupported") {
                    if (activeEngineMode === "wasm") {
                        switchToMseFallback("Perfil H.264 no compatible con WASM · usando MSE...", true);
                    }
                } else if (msg.type === "init_error") {
                    console.warn("WASM worker init failed, falling back to inline WASM:", msg.message);
                    disposeWasmWorker();
                    wasmWorkerInitFailed = true;
                    updateHudMetadata();
                    if (activeEngineMode === "wasm") {
                        ensureWasmDecoderReady().then((ok) => {
                            if (!ok && activeEngineMode === "wasm") {
                                switchToMseFallback("Fallback automático a JMuxer MSE...", true);
                            }
                        });
                    }
                }
            };
            w.onerror = (err) => {
                console.warn("WASM worker error, falling back to inline WASM:", err);
                disposeWasmWorker();
                wasmWorkerInitFailed = true;
                updateHudMetadata();
            };
            wasmWorker = w;
            wasmInFlightNals = 0;
            wasmWaitForIdrMain = false;
            updateHudMetadata();
            if (cachedConfigBytes) {
                const cfgCopy = cachedConfigBytes.slice();
                w.postMessage({ type: "config", buffer: cfgCopy.buffer }, [cfgCopy.buffer]);
            }
            return w;
        } catch (err) {
            console.warn("Module Worker unavailable, falling back to inline WASM:", err);
            wasmWorkerInitFailed = true;
            updateHudMetadata();
            return null;
        }
    }

    function disposeWasmWorker() {
        if (wasmRenderRafId) {
            cancelAnimationFrame(wasmRenderRafId);
            wasmRenderRafId = 0;
        }
        wasmLatestFrame = null;
        wasmInFlightNals = 0;
        wasmWaitForIdrMain = false;
        if (wasmWorker) {
            try { wasmWorker.postMessage({ type: "dispose" }); } catch (_) {}
            try { wasmWorker.terminate(); } catch (_) {}
            wasmWorker = null;
        }
    }

    function resetWasmDecoder() {
        if (wasmRenderRafId) {
            cancelAnimationFrame(wasmRenderRafId);
            wasmRenderRafId = 0;
        }
        wasmLatestFrame = null;
        wasmInFlightNals = 0;
        wasmWaitForIdrMain = false;
        if (wasmWorker) {
            wasmWorker.postMessage({ type: "reset" });
        }
        if (wasmDecoder) {
            try {
                wasmDecoder.delete();
            } catch (_) {}
            wasmDecoder = null;
        }
        wasmPicId = 0;
        wasmHasReceivedKeyframe = false;
        hasRenderedWasmFrame = false;
        wasmPendingQueue = [];
        if (wasmModule && wasmReady && !wasmInitFailed) {
            try {
                wasmDecoder = new wasmModule.Decoder();
            } catch (err) {
                console.warn("WASM Decoder re-init failed:", err);
                wasmDecoder = null;
            }
        }
    }

    async function ensureWasmDecoderReady() {
        if (wasmInitFailed) return false;
        if (wasmReady && wasmDecoder) return true;
        if (!wasmRenderer && wasmCanvas) {
            wasmRenderer = createWasmYuvRenderer(wasmCanvas);
            if (!wasmRenderer) {
                wasmInitFailed = true;
                return false;
            }
        }
        if (!wasmModulePromise) {
            wasmModulePromise = import("/h264bsd.mjs")
                .then(async (mod) => {
                    const factory = mod && (mod.default || mod);
                    if (typeof factory !== "function") {
                        throw new Error("h264bsd factory missing");
                    }
                    const instance = await factory({
                        locateFile: (p) => `/${p}`
                    });
                    wasmModule = instance;
                    wasmDecoder = new wasmModule.Decoder();
                    wasmReady = true;
                    return true;
                })
                .catch((err) => {
                    console.warn("h264bsd WASM load failed, falling back to MSE:", err);
                    wasmInitFailed = true;
                    wasmReady = false;
                    return false;
                });
        }
        const ok = await wasmModulePromise;
        if (ok && wasmPendingQueue.length > 0 && activeEngineMode === "wasm") {
            const pending = wasmPendingQueue.splice(0, wasmPendingQueue.length);
            for (const item of pending) {
                handleFrameWasm(item.flags, item.payload);
            }
        }
        return ok;
    }

    function drawWasmPicture(picture) {
        if (!picture || !wasmRenderer) return false;
        const drawn = wasmRenderer.draw(picture);
        if (drawn) {
            hasRenderedWasmFrame = true;
            wasmErrorCount = 0;
            renderedFramesWindow++;
            hideBanner();
        }
        return drawn;
    }

    function feedBytesToWasmDecoder(chunkBytes) {
        if (!wasmDecoder || !wasmModule || !chunkBytes || chunkBytes.length === 0) return;
        const resultCodes = wasmModule.DecodeResultCode || { Error: 3, ParamSetError: 4, MemoryError: 5 };
        let offset = 0;
        let guard = 0;
        while (offset < chunkBytes.length && guard < 128) {
            guard++;
            const slice = offset === 0 ? chunkBytes : chunkBytes.subarray(offset);
            let res;
            try {
                res = wasmDecoder.decode(slice, wasmPicId++);
            } catch (err) {
                console.warn("WASM decode threw:", err);
                wasmErrorCount++;
                break;
            }
            if (!res) break;
            if (res.picture) {
                drawWasmPicture(res.picture);
                const extra = res.extraPictureCount || 0;
                for (let i = 0; i < extra; i++) {
                    const nextPic = wasmDecoder.getNextPicture();
                    if (nextPic) drawWasmPicture(nextPic);
                }
            }
            if (res.code === resultCodes.Error || res.code === resultCodes.ParamSetError || res.code === resultCodes.MemoryError) {
                wasmErrorCount++;
            }
            const consumed = typeof res.read === "number" ? res.read : 0;
            if (consumed <= 0) break;
            offset += consumed;
        }
    }

    function handleFrameWasm(flags, nalPayload) {
        const isConfig = (flags & FLAG_CONFIG) !== 0;
        const isKey = (flags & FLAG_KEYFRAME) !== 0;

        if (isConfig) {
            cachedConfigBytes = nalPayload.slice();
            const parsedCodec = extractCodecFromSps(cachedConfigBytes);
            if (parsedCodec && parsedCodec !== streamInfo.codec) {
                streamInfo.codec = parsedCodec;
                updateHudMetadata();
            }
            const worker = ensureWasmWorker();
            if (worker) {
                const cfgCopy = cachedConfigBytes.slice();
                worker.postMessage({ type: "config", buffer: cfgCopy.buffer }, [cfgCopy.buffer]);
            } else if (wasmReady && wasmDecoder) {
                feedBytesToWasmDecoder(cachedConfigBytes);
            }
            return;
        }

        const worker = ensureWasmWorker();
        if (worker) {
            // Gate IPC mailbox depth strictly on the main thread so slow CPUs never accumulate lag in Worker inbox.
            if (!isKey && (wasmWaitForIdrMain || wasmInFlightNals >= 3)) {
                droppedFramesTotal++;
                wasmWaitForIdrMain = true;
                requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
                sendVideoDecodeAck();
                return;
            }
            if (isKey) {
                wasmWaitForIdrMain = false;
            }
            wasmInFlightNals++;
            const copy = nalPayload.slice();
            worker.postMessage({ type: "nal", flags, buffer: copy.buffer }, [copy.buffer]);
            return;
        }

        if (!wasmReady || !wasmDecoder) {
            if (!wasmInitFailed) {
                if (isKey) {
                    wasmPendingQueue = [{ flags, payload: nalPayload.slice() }];
                } else if (wasmPendingQueue.length > 0 && wasmPendingQueue.length < 15) {
                    wasmPendingQueue.push({ flags, payload: nalPayload.slice() });
                }
                ensureWasmDecoderReady().then((ok) => {
                    if (!ok && activeEngineMode === "wasm") {
                        switchToMseFallback("Fallback automático a JMuxer MSE...", true);
                    }
                });
            }
            return;
        }

        if (!isKey && !wasmHasReceivedKeyframe) {
            droppedFramesTotal++;
            requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
            sendVideoDecodeAck();
            return;
        }

        let chunkBytes = nalPayload;
        if (isKey) {
            if (!startsWithSpsNal(nalPayload)) {
                if (!cachedConfigBytes) {
                    requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
                    sendVideoDecodeAck();
                    return;
                }
                chunkBytes = concatUint8Arrays(cachedConfigBytes, nalPayload);
            }
            wasmHasReceivedKeyframe = true;
            setWaitingForKeyframe(false);
            if (keyframeWatchdogTimer) {
                clearTimeout(keyframeWatchdogTimer);
                keyframeWatchdogTimer = null;
            }
        }

        feedBytesToWasmDecoder(chunkBytes);
        sendVideoDecodeAck();

        if (!hasRenderedWasmFrame && wasmErrorCount >= 8 && activeEngineMode === "wasm") {
            console.warn("WASM decoder failed on current stream profile, switching to MSE");
            switchToMseFallback("Perfil H.264 no compatible con WASM · usando MSE...", true);
        } else if (wasmErrorCount >= 16) {
            wasmErrorCount = 0;
            wasmHasReceivedKeyframe = false;
            setWaitingForKeyframe(true);
            requestKeyframeThrottled();
        }
    }

    async function switchToWasm(reason, force = false) {
        if (!force && activeEngineMode === "wasm") return;
        activeEngineMode = "wasm";
        resetWebCodecsDecoder();
        if (jmuxerInstance) {
            try { jmuxerInstance.destroy(); } catch (_) {}
            jmuxerInstance = null;
        }
        jmuxerReady = false;
        mseHasReceivedKeyframe = false;
        canvas.classList.add("hidden");
        mseVideo.classList.add("hidden");
        if (wasmCanvas) wasmCanvas.classList.remove("hidden");
        wasmErrorCount = 0;
        wasmHasReceivedKeyframe = false;
        hasRenderedWasmFrame = false;
        setWaitingForKeyframe(true);
        updateHudMetadata();
        if (reason) showBanner(reason);
        sendVideoPacingMode(true);
        const worker = ensureWasmWorker();
        if (worker) {
            requestKeyframeThrottled();
            return;
        }
        const ok = await ensureWasmDecoderReady();
        if (!ok) {
            await switchToMseFallback("Fallback automático a JMuxer MSE...", true);
            return;
        }
        if (cachedConfigBytes && wasmDecoder) {
            feedBytesToWasmDecoder(cachedConfigBytes);
        }
        requestKeyframeThrottled();
    }

    function loadOptionalJMuxerScript() {
        if (typeof window.JMuxer === "function") return Promise.resolve(true);
        if (jmuxerLoadingPromise) return jmuxerLoadingPromise;

        jmuxerLoadingPromise = new Promise((resolve) => {
            fetch("/jmuxer.min.js", { method: "HEAD" })
                .then((res) => {
                    if (!res.ok) {
                        resolve(false);
                        return;
                    }
                    const script = document.createElement("script");
                    script.src = "/jmuxer.min.js";
                    script.onload = () => resolve(typeof window.JMuxer === "function");
                    script.onerror = () => resolve(false);
                    document.head.appendChild(script);
                })
                .catch(() => resolve(false));
        });
        return jmuxerLoadingPromise;
    }

    function createJMuxerInstance() {
        if (typeof window.JMuxer !== "function") return false;
        jmuxerReady = false;
        mseHasReceivedKeyframe = false;
        jmuxerInstance = new window.JMuxer({
            node: "mse-video",
            mode: "video",
            flushingTime: 0,
            maxDelay: 250,
            fps: streamInfo.fps,
            clearBuffer: true,
            debug: false,
            onReady: () => {
                jmuxerReady = true;
                mseHasReceivedKeyframe = false;
                requestKeyframeThrottled();
            },
            onError: (err) => {
                console.warn("JMuxer error:", err);
                mseHasReceivedKeyframe = false;
                requestKeyframeThrottled();
            }
        });
        return true;
    }

    async function ensureJMuxerReady() {
        if (jmuxerInstance) return true;
        if (createJMuxerInstance()) return true;
        const available = await loadOptionalJMuxerScript();
        if (!available) {
            showBanner("Falta /jmuxer.min.js en assets/web/ para el modo fallback MSE.");
            return false;
        }
        return createJMuxerInstance();
    }

    function handleFrameJMuxer(flags, nalPayload) {
        if ((flags & FLAG_CONFIG) !== 0) {
            cachedConfigBytes = nalPayload.slice();
            return;
        }
        if (!jmuxerInstance || !jmuxerReady) {
            requestKeyframeThrottled();
            return;
        }

        const isKey = (flags & FLAG_KEYFRAME) !== 0;
        if (!isKey && !mseHasReceivedKeyframe) {
            droppedFramesTotal++;
            requestKeyframeThrottled();
            return;
        }

        const isFirstKeyframe = isKey && !mseHasReceivedKeyframe;
        let payload = nalPayload;
        if (isKey) {
            if (!startsWithSpsNal(nalPayload)) {
                if (!cachedConfigBytes) {
                    requestKeyframeThrottled();
                    return;
                }
                payload = concatUint8Arrays(cachedConfigBytes, nalPayload);
            }
            mseHasReceivedKeyframe = true;
        }

        const frameDuration = Math.round(1000 / Math.max(1, streamInfo.fps));
        jmuxerInstance.feed({
            video: payload,
            duration: frameDuration
        });
        if (isFirstKeyframe) {
            jmuxerInstance.feed({
                video: payload,
                duration: frameDuration
            });
        }

        if (mseVideo.paused) {
            mseVideo.play().catch(() => {});
        }
        if (mseVideo.buffered && mseVideo.buffered.length > 0) {
            const end = mseVideo.buffered.end(mseVideo.buffered.length - 1);
            if (end - mseVideo.currentTime > 0.35) {
                mseVideo.currentTime = end - 0.02;
            }
        }

        if (mseVideo.readyState >= 2 && mseVideo.videoWidth > 0) {
            renderedFramesWindow++;
            hideBanner();
        }
    }

    async function switchToMseFallback(reason, force = false) {
        if (!force && activeEngineMode === "mse") return;
        activeEngineMode = "mse";
        sendVideoPacingMode(false);
        resetWebCodecsDecoder();
        wasmHasReceivedKeyframe = false;
        hasRenderedWasmFrame = false;
        canvas.classList.add("hidden");
        if (wasmCanvas) wasmCanvas.classList.add("hidden");
        mseVideo.classList.remove("hidden");
        updateHudMetadata();
        if (reason) showBanner(reason);
        await ensureJMuxerReady();
        requestKeyframeThrottled();
    }

    async function switchToWebCodecs() {
        if (!("VideoDecoder" in window)) {
            const isRawIpv4 = /^\d{1,3}(\.\d{1,3}){3}$/.test(location.hostname);
            if (location.protocol === "http:" && !isRawIpv4) {
                const httpsUrl = `https://${location.hostname}:8443${location.pathname}${location.search}`;
                showBanner(`Abriendo HTTPS (:8443) para habilitar WebCodecs hardware...`);
                location.href = httpsUrl;
                return;
            }
            showBanner(
                isRawIpv4
                    ? "En IP directa HTTP se usa WASM Canvas (sin HTTPS)."
                    : "Este navegador no soporta WebCodecs VideoDecoder."
            );
            return;
        }
        activeEngineMode = "webcodecs";
        sendVideoPacingMode(false);
        webCodecsErrorCount = 0;
        if (jmuxerInstance) {
            try {
                jmuxerInstance.destroy();
            } catch (_) {
                // Ignore teardown error
            }
            jmuxerInstance = null;
        }
        jmuxerReady = false;
        mseHasReceivedKeyframe = false;
        wasmHasReceivedKeyframe = false;
        hasRenderedWasmFrame = false;
        mseVideo.classList.add("hidden");
        if (wasmCanvas) wasmCanvas.classList.add("hidden");
        canvas.classList.remove("hidden");
        updateHudMetadata();
        resetWebCodecsDecoder();
        requestKeyframeThrottled();
    }

    function readTimestampMicros(view) {
        if (typeof view.getBigInt64 === "function") {
            return Number(view.getBigInt64(1, false));
        }
        const high = view.getUint32(1, false);
        const low = view.getUint32(5, false);
        return high * 4294967296 + low;
    }

    function connectVideoSocket() {
        if (!isAuthorizedToConnect) return;
        if (wsVideo && (wsVideo.readyState === WebSocket.OPEN || wsVideo.readyState === WebSocket.CONNECTING)) {
            return;
        }
        setStatStatus(statWsVideoEl, "Conectando...", "warn");
        const socket = new WebSocket(getWsUrls().video);
        wsVideo = socket;
        socket.binaryType = "arraybuffer";

        socket.onopen = () => {
            if (wsVideo !== socket) return;
            consecutiveVideoFailures = 0;
            consecutiveLocalDrops = 0;
            if (activeTransport === "local") {
                localConnectedSinceMs = Date.now();
            }
            if (videoReconnectTimer) {
                clearTimeout(videoReconnectTimer);
                videoReconnectTimer = null;
            }
            if (keyframeWatchdogTimer) {
                clearTimeout(keyframeWatchdogTimer);
                keyframeWatchdogTimer = null;
            }
            setStatStatus(statWsVideoEl, "Conectado", "ok");
            setWaitingForKeyframe(true);
            hasReceivedKeyframe = false;
            wasmHasReceivedKeyframe = false;
            wasmInFlightNals = 0;
            wasmWaitForIdrMain = false;
            mseHasReceivedKeyframe = false;
            sendVideoPacingMode(activeEngineMode === "wasm");
            keyframeWatchdogTimer = setTimeout(() => {
                keyframeWatchdogTimer = null;
                const gotKey = activeEngineMode === "webcodecs"
                    ? hasReceivedKeyframe
                    : activeEngineMode === "wasm"
                      ? hasRenderedWasmFrame
                      : mseHasReceivedKeyframe;
                if (!gotKey && wsVideo === socket && socket.readyState === WebSocket.OPEN) {
                    lastKeyframeRequestMs = 0;
                    requestKeyframeThrottled();
                }
            }, 1500);
        };

        socket.onmessage = (event) => {
            if (wsVideo !== socket) return;
            if (typeof event.data === "string") {
                try {
                    const msg = JSON.parse(event.data);
                    if (msg.type === "stream_info") {
                        const nextCodec = msg.codec || streamInfo.codec;
                        const nextWidth = msg.width || streamInfo.width;
                        const nextHeight = msg.height || streamInfo.height;
                        const nextFps = msg.fps || streamInfo.fps;
                        const nextMarginW = typeof msg.marginWidth === "number" ? msg.marginWidth : 0;
                        const nextMarginH = typeof msg.marginHeight === "number" ? msg.marginHeight : 0;
                        const codecOrResChanged = nextCodec !== streamInfo.codec ||
                            nextWidth !== streamInfo.width ||
                            nextHeight !== streamInfo.height ||
                            nextFps !== streamInfo.fps;
                        const marginsChanged = nextMarginW !== streamInfo.marginWidth ||
                            nextMarginH !== streamInfo.marginHeight;
                        streamInfo.codec = nextCodec;
                        streamInfo.width = nextWidth;
                        streamInfo.height = nextHeight;
                        streamInfo.fps = nextFps;
                        streamInfo.marginWidth = nextMarginW;
                        streamInfo.marginHeight = nextMarginH;
                        updateHudMetadata();
                        if (codecOrResChanged) {
                            if (activeEngineMode === "webcodecs") {
                                resetWebCodecsDecoder();
                            } else if (activeEngineMode === "wasm") {
                                resetWasmDecoder();
                            } else if (jmuxerInstance) {
                                try {
                                    jmuxerInstance.destroy();
                                } catch (_) {
                                    // Ignore teardown error
                                }
                                jmuxerInstance = null;
                                jmuxerReady = false;
                                mseHasReceivedKeyframe = false;
                                ensureJMuxerReady();
                            }
                            requestKeyframeThrottled();
                        } else if (marginsChanged) {
                            requestKeyframeThrottled();
                        }
                    }
                } catch (_) {
                    // Ignore malformed JSON
                }
                return;
            }

            if (!(event.data instanceof ArrayBuffer) || event.data.byteLength <= VIDEO_HEADER_BYTES) {
                return;
            }

            const view = new DataView(event.data);
            const flags = view.getUint8(0);
            const timestampUs = readTimestampMicros(view);
            const nalPayload = new Uint8Array(event.data, VIDEO_HEADER_BYTES);

            if (activeEngineMode === "webcodecs") {
                handleFrameWebCodecs(flags, timestampUs, nalPayload);
            } else if (activeEngineMode === "wasm") {
                handleFrameWasm(flags, nalPayload);
            } else {
                handleFrameJMuxer(flags, nalPayload);
            }
        };

        socket.onclose = (evt) => {
            if (wsVideo !== socket) return;
            consecutiveVideoFailures += 1;
            setStatStatus(statWsVideoEl, "Reconectando...", "err");
            if (keyframeWatchdogTimer) {
                clearTimeout(keyframeWatchdogTimer);
                keyframeWatchdogTimer = null;
            }
            resetWebCodecsDecoder();
            if ((evt && evt.code === 4003) || consecutiveVideoFailures >= 2) {
                verifyStillAuthorized();
            }
            if (!isAuthorizedToConnect) return;
            if (activeTransport === "local") {
                consecutiveLocalDrops += 1;
                if (consecutiveLocalDrops >= 2) {
                    if (localConnectedSinceMs > 0 && Date.now() - localConnectedSinceMs > 60_000) {
                        localFallbackBackoffCount = 0;
                    }
                    localConnectedSinceMs = 0;
                    const cooldownMs = Math.min(180_000, 45_000 * Math.pow(2, localFallbackBackoffCount));
                    localFallbackBackoffCount = Math.min(3, localFallbackBackoffCount + 1);
                    localAutoSwitchBlockedUntilMs = Date.now() + cooldownMs;
                    reconnectWithTransport("relay", "Local no disponible · cambiando a Relay...");
                    scheduleLocalRetryProbe(cooldownMs);
                    return;
                }
            }
            showBanner("Reconectando stream de vídeo...");
            if (!videoReconnectTimer) {
                videoReconnectTimer = setTimeout(() => {
                    videoReconnectTimer = null;
                    connectVideoSocket();
                }, RECONNECT_DELAY_MS);
            }
        };

        socket.onerror = () => {
            if (wsVideo !== socket) return;
            try {
                socket.close();
            } catch (_) {
                // Ignore
            }
        };
    }

    function updateAudioHudStatus() {
        if (!wsAudio || wsAudio.readyState !== WebSocket.OPEN) return;
        if (audioMuted) {
            setStatStatus(statWsAudioEl, "Silenciado", "warn");
            return;
        }
        if (audioCtx && audioCtx.state === "suspended") {
            setStatStatus(statWsAudioEl, "Toca pantalla (Autoplay)", "warn");
            return;
        }
        if (lastAudioSampleRate > 0) {
            const khz = Math.round(lastAudioSampleRate / 1000);
            setStatStatus(statWsAudioEl, `Activo (${khz}kHz)`, "ok");
        } else {
            setStatStatus(statWsAudioEl, "Conectado", "ok");
        }
    }

    function ensureAudioContext() {
        const AudioCtxCtor = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtxCtor) {
            setStatStatus(statWsAudioEl, "Sin WebAudio", "err");
            return null;
        }
        if (!audioCtx) {
            audioCtx = new AudioCtxCtor({ latencyHint: "interactive" });
            audioGainNode = audioCtx.createGain();
            audioGainNode.gain.value = audioMuted ? 0 : 1;
            audioGainNode.connect(audioCtx.destination);
            audioCtx.onstatechange = () => updateAudioHudStatus();
            startMediaSessionAudioAnchor(audioCtx);
        }
        if (audioCtx.state === "suspended") {
            audioCtx.resume().then(() => updateAudioHudStatus()).catch(() => {});
        }
        return audioCtx;
    }

    function startMediaSessionAudioAnchor(ctxAudio) {
        if (mediaSessionKeepAliveStarted || !mediaSessionAnchor) return;
        if (typeof ctxAudio.createMediaStreamDestination !== "function") return;
        try {
            const dest = ctxAudio.createMediaStreamDestination();
            const osc = ctxAudio.createOscillator();
            const tinyGain = ctxAudio.createGain();
            osc.frequency.value = 20;
            tinyGain.gain.value = 0.00005;
            osc.connect(tinyGain);
            tinyGain.connect(dest);
            osc.start();
            mediaSessionAnchor.srcObject = dest.stream;
            mediaSessionAnchor.play().catch(() => {});
            if ("mediaSession" in navigator) {
                navigator.mediaSession.playbackState = "playing";
            }
            mediaSessionKeepAliveStarted = true;
        } catch (_) {
            // Browser does not support MediaStreamDestination media anchor
        }
    }

    function setupAudioAutoplayUnlock() {
        const unlock = () => {
            const ctxAudio = ensureAudioContext();
            if (ctxAudio && ctxAudio.state === "suspended") {
                ctxAudio.resume().then(() => updateAudioHudStatus()).catch(() => {});
            } else {
                updateAudioHudStatus();
            }
        };
        ["touchstart", "pointerdown", "mousedown", "keydown", "click"].forEach((evt) => {
            window.addEventListener(evt, unlock, { capture: true, passive: true });
        });
    }

    function playPcmAudioFrame(arrayBuffer) {
        if (!(arrayBuffer instanceof ArrayBuffer) || arrayBuffer.byteLength <= AUDIO_HEADER_BYTES) {
            return;
        }
        const ctxAudio = ensureAudioContext();
        if (!ctxAudio || !audioGainNode) return;

        const view = new DataView(arrayBuffer);
        const streamType = view.getUint8(0);
        const channels = Math.min(2, Math.max(1, view.getUint8(1)));
        const sampleRate = view.getUint16(2, false);
        if (sampleRate < 8000 || sampleRate > 96000) return;

        lastAudioSampleRate = sampleRate;
        updateAudioHudStatus();

        if (ctxAudio.state !== "running") {
            return;
        }

        const pcmBytes = arrayBuffer.byteLength - AUDIO_HEADER_BYTES;
        const frameCount = Math.floor(pcmBytes / (2 * channels));
        if (frameCount <= 0) return;

        const audioBuffer = ctxAudio.createBuffer(channels, frameCount, sampleRate);
        if (channels === 1) {
            const ch0 = audioBuffer.getChannelData(0);
            for (let i = 0; i < frameCount; i++) {
                ch0[i] = view.getInt16(AUDIO_HEADER_BYTES + i * 2, true) / 32768;
            }
        } else {
            const ch0 = audioBuffer.getChannelData(0);
            const ch1 = audioBuffer.getChannelData(1);
            for (let i = 0; i < frameCount; i++) {
                const byteOffset = AUDIO_HEADER_BYTES + i * 4;
                ch0[i] = view.getInt16(byteOffset, true) / 32768;
                ch1[i] = view.getInt16(byteOffset + 2, true) / 32768;
            }
        }

        const now = ctxAudio.currentTime;
        let scheduledTime = nextAudioTimeByStream[streamType] || 0;
        if (scheduledTime < now || scheduledTime - now > MAX_AUDIO_DRIFT_SEC) {
            scheduledTime = now + AUDIO_JITTER_BUFFER_SEC;
        }

        const source = ctxAudio.createBufferSource();
        source.buffer = audioBuffer;
        source.connect(audioGainNode);
        source.onended = () => {
            try {
                source.disconnect();
            } catch (_) {
                // Ignore disconnect errors after teardown
            }
        };
        source.start(scheduledTime);
        nextAudioTimeByStream[streamType] = scheduledTime + audioBuffer.duration;
    }

    function connectAudioSocket() {
        if (!isAuthorizedToConnect) return;
        if (wsAudio && (wsAudio.readyState === WebSocket.OPEN || wsAudio.readyState === WebSocket.CONNECTING)) {
            return;
        }
        setStatStatus(statWsAudioEl, "Conectando...", "warn");
        const socket = new WebSocket(getWsUrls().audio);
        wsAudio = socket;
        socket.binaryType = "arraybuffer";

        socket.onopen = () => {
            if (wsAudio !== socket) return;
            if (audioReconnectTimer) {
                clearTimeout(audioReconnectTimer);
                audioReconnectTimer = null;
            }
            lastAudioSampleRate = 0;
            nextAudioTimeByStream[1] = 0;
            nextAudioTimeByStream[2] = 0;
            nextAudioTimeByStream[3] = 0;
            updateAudioHudStatus();
        };

        socket.onmessage = (event) => {
            if (wsAudio !== socket) return;
            playPcmAudioFrame(event.data);
        };

        socket.onclose = () => {
            if (wsAudio !== socket) return;
            if (!isAuthorizedToConnect) return;
            setStatStatus(statWsAudioEl, "Reconectando...", "err");
            if (!audioReconnectTimer) {
                audioReconnectTimer = setTimeout(() => {
                    audioReconnectTimer = null;
                    connectAudioSocket();
                }, RECONNECT_DELAY_MS);
            }
        };

        socket.onerror = () => {
            if (wsAudio !== socket) return;
            try {
                socket.close();
            } catch (_) {
                // Ignore
            }
        };
    }

    function connectInputSocket() {
        if (!isAuthorizedToConnect) return;
        if (wsInput && (wsInput.readyState === WebSocket.OPEN || wsInput.readyState === WebSocket.CONNECTING)) {
            return;
        }
        setStatStatus(statWsInputEl, "Conectando...", "warn");
        const socket = new WebSocket(getWsUrls().input);
        wsInput = socket;

        socket.onopen = () => {
            if (wsInput !== socket) return;
            if (inputReconnectTimer) {
                clearTimeout(inputReconnectTimer);
                inputReconnectTimer = null;
            }
            lastInputPongMs = Date.now();
            lastSentViewportW = 0;
            lastSentViewportH = 0;
            setStatStatus(statWsInputEl, "Conectado", "ok");
            sendNightMode();
            sendViewportDimensions(true);
            if (pingTimer) clearInterval(pingTimer);
            pingTimer = setInterval(() => {
                if (wsInput !== socket || socket.readyState !== WebSocket.OPEN) return;
                if (lastInputPongMs > 0 && Date.now() - lastInputPongMs > PONG_STALE_TIMEOUT_MS) {
                    lastInputPongMs = 0;
                    setStatStatus(statWsInputEl, "Timeout ping · reconectando...", "err");
                    showBanner("Conexión perdida · reconectando...");
                    try { socket.close(); } catch (_) {}
                    try { if (wsVideo && wsVideo.readyState === WebSocket.OPEN) wsVideo.close(); } catch (_) {}
                    try { if (wsAudio && wsAudio.readyState === WebSocket.OPEN) wsAudio.close(); } catch (_) {}
                    return;
                }
                socket.send(JSON.stringify({ type: "ping", t: Date.now() }));
            }, PING_INTERVAL_MS);
        };

        socket.onmessage = (event) => {
            if (wsInput !== socket) return;
            lastInputPongMs = Date.now();
            if (typeof event.data !== "string") return;
            try {
                const msg = JSON.parse(event.data);
                if (msg.type === "pong" && typeof msg.t === "number") {
                    const rtt = Math.max(0, Date.now() - msg.t);
                    statRttEl.textContent = `${rtt} ms`;
                } else if (msg.type === "night_mode_state") {
                    if (typeof msg.mode === "string") {
                        currentNightModeSetting = msg.mode;
                    }
                    if (typeof msg.dark === "boolean") {
                        effectiveNightDark = msg.dark;
                    }
                    updateThemeButtonLabel();
                } else if (msg.type === "local_hint_update") {
                    const nextHint = msg.localHint && msg.localHint.httpsUrl && msg.localHint.token
                        ? msg.localHint
                        : null;
                    const prevToken = localHint ? localHint.token : null;
                    localHint = nextHint;
                    if (!localHint || (prevToken && localHint.token !== prevToken)) {
                        if (!localHint) hideLocalAvailableToast();
                        dismissedLocalPromptToken = null;
                    }
                    updateTransportUi();
                    if (localHint) {
                        handleLocalHintBecameAvailable(localHint);
                    }
                }
            } catch (_) {
                // Ignore
            }
        };

        socket.onclose = () => {
            if (wsInput !== socket) return;
            if (pingTimer) {
                clearInterval(pingTimer);
                pingTimer = null;
            }
            if (!isAuthorizedToConnect) return;
            setStatStatus(statWsInputEl, "Reconectando...", "err");
            if (!inputReconnectTimer) {
                inputReconnectTimer = setTimeout(() => {
                    inputReconnectTimer = null;
                    connectInputSocket();
                }, RECONNECT_DELAY_MS);
            }
        };

        socket.onerror = () => {
            if (wsInput !== socket) return;
            try {
                socket.close();
            } catch (_) {
                // Ignore
            }
        };
    }

    /**
     * Computes the exact rendered video rectangle inside `touchLayer` accounting for
     * `object-fit: contain` or `object-fit: cover` on any Tesla screen aspect ratio.
     */
    function getActiveVideoRect() {
        const rect = touchLayer.getBoundingClientRect();
        let streamW;
        let streamH;
        if (activeEngineMode === "webcodecs" && hasRenderedCanvasFrame && canvas.width > 0 && canvas.height > 0) {
            streamW = canvas.width;
            streamH = canvas.height;
        } else if (activeEngineMode === "wasm" && hasRenderedWasmFrame && wasmCanvas && wasmCanvas.width > 0 && wasmCanvas.height > 0) {
            streamW = wasmCanvas.width;
            streamH = wasmCanvas.height;
        } else if (activeEngineMode === "mse") {
            const mseGeom = getMseGeometry();
            streamW = mseGeom.activeWidth;
            streamH = mseGeom.activeHeight;
        } else {
            const activeDims = getActiveStreamDimensions();
            streamW = activeDims.activeWidth;
            streamH = activeDims.activeHeight;
        }
        const streamAspect = streamW / Math.max(1, streamH);
        const boxAspect = rect.width / Math.max(1, rect.height);
        const fitWidth = fitMode === "cover" ? boxAspect > streamAspect : boxAspect <= streamAspect;

        if (!fitWidth) {
            const activeWidth = rect.height * streamAspect;
            const left = rect.left + (rect.width - activeWidth) * 0.5;
            return { left, top: rect.top, width: activeWidth, height: rect.height };
        }
        const activeHeight = rect.width / streamAspect;
        const top = rect.top + (rect.height - activeHeight) * 0.5;
        return { left: rect.left, top, width: rect.width, height: activeHeight };
    }

    function normalizeClientCoords(clientX, clientY, activeRect) {
        const nx = Math.min(1, Math.max(0, (clientX - activeRect.left) / Math.max(1, activeRect.width)));
        const ny = Math.min(1, Math.max(0, (clientY - activeRect.top) / Math.max(1, activeRect.height)));
        return { nx, ny };
    }

    function sendBinaryTouch(actionCode, actionIndex, pointers) {
        if (!wsInput || wsInput.readyState !== WebSocket.OPEN) return;
        if (actionCode === TOUCH_ACTION.MOVE && wsInput.bufferedAmount > 4096) return;

        const count = Math.min(16, pointers.length);
        if (count === 0) return;

        const buffer = new ArrayBuffer(TOUCH_HEADER_BYTES + count * TOUCH_POINTER_BYTES);
        const view = new DataView(buffer);
        view.setUint8(0, actionCode);
        view.setUint8(1, count);
        view.setUint8(2, Math.min(count - 1, Math.max(0, actionIndex)));
        view.setUint8(3, 0);

        for (let i = 0; i < count; i++) {
            const p = pointers[i];
            const offset = TOUCH_HEADER_BYTES + i * TOUCH_POINTER_BYTES;
            view.setUint16(offset, p.id & 0xffff, false);
            view.setUint16(offset + 2, Math.round(p.nx * 65535), false);
            view.setUint16(offset + 4, Math.round(p.ny * 65535), false);
        }

        wsInput.send(buffer);
        const primary = pointers[Math.min(actionIndex, pointers.length - 1)];
        statTouchEl.textContent =
            `${Object.keys(TOUCH_ACTION)[actionCode]} (${Math.round(primary.nx * 100)}%, ${Math.round(primary.ny * 100)}%)`;
    }

    function getOrAssignTouchSlot(rawId) {
        if (touchSlotById.has(rawId)) {
            return touchSlotById.get(rawId);
        }
        const used = new Set(touchSlotById.values());
        let slot = 0;
        while (used.has(slot) && slot < 15) {
            slot++;
        }
        touchSlotById.set(rawId, slot);
        return slot;
    }

    function releaseTouchSlots(touchList, remainingCount) {
        if (remainingCount === 0) {
            touchSlotById.clear();
            return;
        }
        if (!touchList) return;
        for (let i = 0; i < touchList.length; i++) {
            touchSlotById.delete(touchList[i].identifier);
        }
    }

    function buildTouchPointers(touchList, extraPointer, activeRect) {
        const pointers = [];
        for (let i = 0; i < touchList.length; i++) {
            const t = touchList[i];
            const { nx, ny } = normalizeClientCoords(t.clientX, t.clientY, activeRect);
            pointers.push({ id: getOrAssignTouchSlot(t.identifier), rawId: t.identifier, nx, ny });
        }
        if (extraPointer) {
            const exists = pointers.some((p) => p.rawId === extraPointer.identifier);
            if (!exists) {
                const { nx, ny } = normalizeClientCoords(extraPointer.clientX, extraPointer.clientY, activeRect);
                pointers.push({
                    id: getOrAssignTouchSlot(extraPointer.identifier),
                    rawId: extraPointer.identifier,
                    nx,
                    ny
                });
            }
        }
        return pointers;
    }

    function cancelHudLongPress() {
        if (hudLongPressTimer) {
            clearTimeout(hudLongPressTimer);
            hudLongPressTimer = null;
        }
    }

    function maybeStartHudLongPress(clientX, clientY, activePointersCount) {
        cancelHudLongPress();
        if (activePointersCount !== 1) return;
        const rect = touchLayer.getBoundingClientRect();
        if (clientX < rect.right - 72 || clientY > rect.top + 72) return;
        hudLongPressStartX = clientX;
        hudLongPressStartY = clientY;
        hudLongPressTimer = setTimeout(() => {
            hudLongPressTimer = null;
            isMouseDragging = false;
            sendBinaryTouch(TOUCH_ACTION.CANCEL, 0, [{ id: 0, nx: 1, ny: 0 }]);
            touchSlotById.clear();
            openHudPanel();
        }, 2000);
    }

    function checkHudLongPressMove(clientX, clientY) {
        if (!hudLongPressTimer) return;
        const dx = clientX - hudLongPressStartX;
        const dy = clientY - hudLongPressStartY;
        if (dx * dx + dy * dy > 24 * 24) {
            cancelHudLongPress();
        }
    }

    function setupTouchAndMouseInput() {
        touchLayer.addEventListener(
            "touchstart",
            (ev) => {
                ev.preventDefault();
                if (!hudEl.classList.contains("is-collapsed")) {
                    closeHudPanel();
                    return;
                }
                const activeRect = getActiveVideoRect();
                const changed = ev.changedTouches[0];
                if (changed) {
                    maybeStartHudLongPress(changed.clientX, changed.clientY, ev.touches.length);
                }
                const pointers = buildTouchPointers(ev.touches, null, activeRect);
                const actionIndex = changed
                    ? Math.max(0, pointers.findIndex((p) => p.rawId === changed.identifier))
                    : 0;
                sendBinaryTouch(TOUCH_ACTION.DOWN, actionIndex, pointers);
            },
            { passive: false }
        );

        touchLayer.addEventListener(
            "touchmove",
            (ev) => {
                ev.preventDefault();
                if (ev.touches.length !== 1) {
                    cancelHudLongPress();
                } else {
                    checkHudLongPressMove(ev.touches[0].clientX, ev.touches[0].clientY);
                }
                const activeRect = getActiveVideoRect();
                const pointers = buildTouchPointers(ev.touches, null, activeRect);
                sendBinaryTouch(TOUCH_ACTION.MOVE, 0, pointers);
            },
            { passive: false }
        );

        const handleTouchEndOrCancel = (actionCode) => (ev) => {
            ev.preventDefault();
            cancelHudLongPress();
            const activeRect = getActiveVideoRect();
            const changed = ev.changedTouches[0] || null;
            const pointers = buildTouchPointers(ev.touches, changed, activeRect);
            const actionIndex = changed
                ? Math.max(0, pointers.findIndex((p) => p.rawId === changed.identifier))
                : 0;
            sendBinaryTouch(actionCode, actionIndex, pointers);
            releaseTouchSlots(ev.changedTouches, ev.touches ? ev.touches.length : 0);
        };

        touchLayer.addEventListener("touchend", handleTouchEndOrCancel(TOUCH_ACTION.UP), { passive: false });
        touchLayer.addEventListener("touchcancel", handleTouchEndOrCancel(TOUCH_ACTION.CANCEL), { passive: false });

        // Mouse fallback for desktop PC testing over Hotspot
        touchLayer.addEventListener("mousedown", (ev) => {
            if (ev.button !== 0) return;
            if (!hudEl.classList.contains("is-collapsed")) {
                closeHudPanel();
                return;
            }
            maybeStartHudLongPress(ev.clientX, ev.clientY, 1);
            isMouseDragging = true;
            const activeRect = getActiveVideoRect();
            const { nx, ny } = normalizeClientCoords(ev.clientX, ev.clientY, activeRect);
            sendBinaryTouch(TOUCH_ACTION.DOWN, 0, [{ id: 0, nx, ny }]);
        });

        window.addEventListener("mousemove", (ev) => {
            if (!isMouseDragging) return;
            checkHudLongPressMove(ev.clientX, ev.clientY);
            const activeRect = getActiveVideoRect();
            const { nx, ny } = normalizeClientCoords(ev.clientX, ev.clientY, activeRect);
            sendBinaryTouch(TOUCH_ACTION.MOVE, 0, [{ id: 0, nx, ny }]);
        });

        window.addEventListener("mouseup", (ev) => {
            cancelHudLongPress();
            if (!isMouseDragging) return;
            isMouseDragging = false;
            const activeRect = getActiveVideoRect();
            const { nx, ny } = normalizeClientCoords(ev.clientX, ev.clientY, activeRect);
            sendBinaryTouch(TOUCH_ACTION.UP, 0, [{ id: 0, nx, ny }]);
        });
    }

    function updateThemeButtonLabel() {
        if (!btnTheme) return;
        if (currentNightModeSetting === "day") {
            btnTheme.textContent = "☀️ Día";
        } else if (currentNightModeSetting === "night") {
            btnTheme.textContent = "🌙 Noche";
        } else {
            btnTheme.textContent = effectiveNightDark ? "🌓 Auto (Noche)" : "🌓 Auto (Día)";
        }
    }

    function sendNightMode(overrideMode = null) {
        if (!wsInput || wsInput.readyState !== WebSocket.OPEN) return;
        const browserDark = darkSchemeMedia ? Boolean(darkSchemeMedia.matches) : false;
        const payload = overrideMode
            ? { type: "night_mode", dark: browserDark, mode: overrideMode }
            : { type: "night_mode", dark: browserDark };
        wsInput.send(JSON.stringify(payload));
    }

    function setupThemeSync() {
        updateThemeButtonLabel();
        if (!darkSchemeMedia) return;
        const onSchemeChange = () => sendNightMode();
        if (typeof darkSchemeMedia.addEventListener === "function") {
            darkSchemeMedia.addEventListener("change", onSchemeChange);
        } else if (typeof darkSchemeMedia.addListener === "function") {
            darkSchemeMedia.addListener(onSchemeChange);
        }
    }

    function sendMediaKey(keyName) {
        if (!wsInput || wsInput.readyState !== WebSocket.OPEN) return;
        wsInput.send(JSON.stringify({ type: "media_key", key: keyName }));
        statTouchEl.textContent = `MEDIA: ${keyName.toUpperCase()}`;
    }

    function setupMediaSession() {
        if ("mediaSession" in navigator) {
            try {
                if (typeof window.MediaMetadata === "function") {
                    navigator.mediaSession.metadata = new window.MediaMetadata({
                        title: "Android Auto",
                        artist: "Tesla AA Projection",
                        album: "Wireless Stream"
                    });
                }
                const actions = {
                    play: () => sendMediaKey("play"),
                    pause: () => sendMediaKey("pause"),
                    previoustrack: () => sendMediaKey("prev"),
                    nexttrack: () => sendMediaKey("next"),
                    stop: () => sendMediaKey("pause")
                };
                Object.entries(actions).forEach(([action, handler]) => {
                    try {
                        navigator.mediaSession.setActionHandler(action, handler);
                    } catch (_) {
                        // Unsupported action in this browser
                    }
                });
            } catch (_) {
                // MediaSession not supported
            }
        }

        window.addEventListener("keydown", (ev) => {
            if (ev.key === "MediaTrackPrevious") {
                sendMediaKey("prev");
            } else if (ev.key === "MediaTrackNext") {
                sendMediaKey("next");
            } else if (ev.key === "MediaPlayPause") {
                sendMediaKey("play_pause");
            } else if (ev.key === "MediaPlay") {
                sendMediaKey("play");
            } else if (ev.key === "MediaPause") {
                sendMediaKey("pause");
            }
        });
    }

    function isHudHashEnabled() {
        const h = (location.hash || "").toLowerCase();
        return h === "#hud" || pageParams.get("hud") === "1";
    }

    function syncHudVisibilityMode() {
        const showToggle = isHudHashEnabled();
        if (hudToggleBtn) hudToggleBtn.classList.toggle("hidden", !showToggle);
        if (hudEl) hudEl.classList.toggle("is-stealth-top", !showToggle);
    }

    function openHudPanel() {
        if (!hudEl) return;
        hudEl.classList.remove("is-collapsed");
        if (hudToggleBtn) hudToggleBtn.setAttribute("aria-expanded", "true");
        scheduleHudAutoCollapse();
    }

    function closeHudPanel() {
        if (!hudEl) return;
        hudEl.classList.add("is-collapsed");
        if (hudToggleBtn) hudToggleBtn.setAttribute("aria-expanded", "false");
        clearHudAutoCollapse();
    }

    function clearHudAutoCollapse() {
        if (hudAutoCollapseTimer) {
            clearTimeout(hudAutoCollapseTimer);
            hudAutoCollapseTimer = null;
        }
    }

    function scheduleHudAutoCollapse() {
        clearHudAutoCollapse();
        if (hudEl.classList.contains("is-collapsed")) return;
        hudAutoCollapseTimer = setTimeout(() => {
            hudAutoCollapseTimer = null;
            if (!hudEl.classList.contains("is-collapsed")) {
                closeHudPanel();
            }
        }, 10_000);
    }

    function setupHudControls() {
        syncHudVisibilityMode();
        if (isHudHashEnabled()) {
            openHudPanel();
        }
        window.addEventListener("hashchange", () => {
            syncHudVisibilityMode();
            if (isHudHashEnabled()) {
                openHudPanel();
            }
        });

        hudToggleBtn.addEventListener("click", () => {
            if (hudEl.classList.contains("is-collapsed")) {
                openHudPanel();
            } else {
                closeHudPanel();
            }
        });

        if (hudCloseBtn) {
            hudCloseBtn.addEventListener("click", () => closeHudPanel());
        }

        hudEl.addEventListener("pointerdown", scheduleHudAutoCollapse, { passive: true });
        hudEl.addEventListener("click", scheduleHudAutoCollapse);

        btnAudio.addEventListener("click", () => {
            audioMuted = !audioMuted;
            const ctxAudio = ensureAudioContext();
            if (audioGainNode && ctxAudio) {
                audioGainNode.gain.setValueAtTime(audioMuted ? 0 : 1, ctxAudio.currentTime);
            }
            btnAudio.textContent = audioMuted ? "🔇 Audio: OFF" : "🔊 Audio: ON";
            updateAudioHudStatus();
        });

        if (btnTheme) {
            btnTheme.addEventListener("click", () => {
                const nextMode =
                    currentNightModeSetting === "auto"
                        ? "day"
                        : currentNightModeSetting === "day"
                          ? "night"
                          : "auto";
                sendNightMode(nextMode);
            });
        }

        if (btnFit) {
            btnFit.addEventListener("click", () => {
                fitMode = fitMode === "contain" ? "cover" : "contain";
                try {
                    localStorage.setItem("tesla_aa_fit_mode", fitMode);
                } catch (_) {
                    // Ignore storage quota errors
                }
                applyFitMode();
            });
        }

        btnMediaPrev.addEventListener("click", () => sendMediaKey("prev"));
        btnMediaPlay.addEventListener("click", () => sendMediaKey("play_pause"));
        btnMediaNext.addEventListener("click", () => sendMediaKey("next"));
        if (btnVoice) {
            btnVoice.addEventListener("click", () => sendMediaKey("voice"));
        }

        btnKeyframe.addEventListener("click", () => {
            if (activeEngineMode === "webcodecs") {
                resetWebCodecsDecoder();
            } else if (activeEngineMode === "wasm") {
                resetWasmDecoder();
                setWaitingForKeyframe(true);
            } else {
                mseHasReceivedKeyframe = false;
            }
            lastKeyframeRequestMs = 0;
            requestKeyframeThrottled();
        });

        btnFullscreen.addEventListener("click", async () => {
            try {
                if (!document.fullscreenElement) {
                    await stageEl.requestFullscreen();
                } else {
                    await document.exitFullscreen();
                }
            } catch (err) {
                console.warn("Fullscreen request failed:", err);
            }
        });

        if (btnTransport) {
            btnTransport.addEventListener("click", async () => {
                if (activeTransport === "local") {
                    manualRelayOverride = true;
                    clearLocalRetryTimer();
                    reconnectWithTransport("relay", "Cambiando a Relay...");
                } else if (activeTransport === "relay") {
                    manualRelayOverride = false;
                    localAutoSwitchBlockedUntilMs = 0;
                    localFallbackBackoffCount = 0;
                    if (statTransportEl) {
                        setStatStatus(statTransportEl, "Probando Local...", "warn");
                    }
                    await refreshLocalHintFromSession();
                    if (localHint && await probeLocalEndpoint(localHint.httpsUrl, 1800)) {
                        hideLocalAvailableToast();
                        reconnectWithTransport("local", "Conectando en Local (0 MB)...");
                    } else {
                        updateTransportUi();
                        if (statTransportEl) {
                            setStatStatus(statTransportEl, "Local no accesible (Relay)", "warn");
                        }
                    }
                }
            });
        }

        if (btnToastSwitchLocal) {
            btnToastSwitchLocal.addEventListener("click", async () => {
                hideLocalAvailableToast();
                manualRelayOverride = false;
                localAutoSwitchBlockedUntilMs = 0;
                localFallbackBackoffCount = 0;
                await refreshLocalHintFromSession();
                if (localHint && await probeLocalEndpoint(localHint.httpsUrl, 1800)) {
                    reconnectWithTransport("local", "Cambiando a Local (0 MB)...");
                } else if (statTransportEl) {
                    setStatStatus(statTransportEl, "Local no accesible (Relay)", "warn");
                }
            });
        }

        if (btnToastDismiss) {
            btnToastDismiss.addEventListener("click", () => {
                dismissedLocalPromptToken = localHint ? localHint.token : null;
                hideLocalAvailableToast();
            });
        }

        btnSwitchEngine.addEventListener("click", () => {
            if (activeEngineMode === "webcodecs") {
                switchToWasm("Cambiando a WASM Canvas...", true);
            } else if (activeEngineMode === "wasm") {
                switchToMseFallback("Cambiando a JMuxer MSE...", true);
            } else if ("VideoDecoder" in window) {
                switchToWebCodecs();
            } else {
                wasmInitFailed = false;
                switchToWasm("Cambiando a WASM Canvas...", true);
            }
        });

        const triggerPairAnother = () => {
            if (hudEl && !hudEl.classList.contains("is-collapsed")) {
                hudEl.classList.add("is-collapsed");
                if (hudToggleBtn) hudToggleBtn.setAttribute("aria-expanded", "false");
                clearHudAutoCollapse();
            }
            openAddPhonePairingPanel();
        };
        if (btnPairAnother) {
            btnPairAnother.addEventListener("click", triggerPairAnother);
        }
        if (btnBannerPairAnother) {
            btnBannerPairAnother.addEventListener("click", triggerPairAnother);
        }
        if (btnPairCancel) {
            btnPairCancel.addEventListener("click", async () => {
                isPairingModalOpen = false;
                if (pairCodeInputEl) pairCodeInputEl.value = "";
                await checkRelaySessionAndBoot(activeRoomId);
            });
        }
        if (btnSwitchPhone) {
            btnSwitchPhone.addEventListener("click", async () => {
                if (onlineRooms.length < 2) return;
                const currentIdx = onlineRooms.indexOf(activeRoomId);
                const nextRoom = onlineRooms[(currentIdx + 1 + onlineRooms.length) % onlineRooms.length];
                manualRelayOverride = false;
                localAutoSwitchBlockedUntilMs = 0;
                localFallbackBackoffCount = 0;
                activeRoomId = nextRoom;
                await checkRelaySessionAndBoot(nextRoom);
            });
        }
    }

    function clearRoomPollTimer() {
        if (roomPollTimer) {
            clearTimeout(roomPollTimer);
            roomPollTimer = null;
        }
    }

    function scheduleRoomPoll(delayMs = 4000) {
        clearRoomPollTimer();
        if (!hasRelaySessionEndpoint || isPairingModalOpen || pairedRooms.length === 0) return;
        const hasVideoFlowing = activeEngineMode === "webcodecs"
            ? hasRenderedCanvasFrame
            : activeEngineMode === "wasm"
              ? hasRenderedWasmFrame
              : mseHasReceivedKeyframe;
        if (activePhoneOnline && hasVideoFlowing) return;
        roomPollTimer = setTimeout(async () => {
            roomPollTimer = null;
            if (!hasRelaySessionEndpoint || isPairingModalOpen || pairedRooms.length === 0) return;
            if (document.visibilityState && document.visibilityState !== "visible") {
                scheduleRoomPoll(delayMs);
                return;
            }
            const videoFlowingNow = activeEngineMode === "webcodecs"
                ? hasRenderedCanvasFrame
                : activeEngineMode === "wasm"
                  ? hasRenderedWasmFrame
                  : mseHasReceivedKeyframe;
            if (activePhoneOnline && videoFlowingNow) return;
            try {
                const roomSuffix = activeRoomId ? `?room=${encodeURIComponent(activeRoomId)}` : "";
                const resp = await fetch(`/api/session${roomSuffix}`, {
                    method: "GET",
                    cache: "no-store",
                    credentials: "same-origin"
                });
                if (resp.ok) {
                    const data = await resp.json();
                    if (data.state === "unpaired") {
                        showLockedPairingScreen();
                        return;
                    }
                    if (data.state === "authorized") {
                        pairedRooms = Array.isArray(data.pairedRooms) ? data.pairedRooms : pairedRooms;
                        onlineRooms = Array.isArray(data.onlineRooms) ? data.onlineRooms : onlineRooms;
                        const prevRoom = activeRoomId;
                        const wasOnline = activePhoneOnline;
                        activeRoomId = data.activeRoomId || activeRoomId;
                        activePhoneOnline = Boolean(data.phoneOnline);
                        localHint = (data.localHint && data.localHint.httpsUrl && data.localHint.token)
                            ? data.localHint
                            : null;
                        updateTransportUi();
                        if (activePhoneOnline && (!wasOnline || (prevRoom && activeRoomId !== prevRoom))) {
                            await checkRelaySessionAndBoot(activeRoomId);
                            return;
                        }
                    }
                }
            } catch (_) {
                // Keep retrying quietly
            }
            scheduleRoomPoll(delayMs);
        }, delayMs);
    }

    function startStatsLoop() {
        setInterval(() => {
            currentFps = renderedFramesWindow;
            renderedFramesWindow = 0;
            statFpsEl.textContent = String(currentFps);
            const qSize = videoDecoder && videoDecoder.state === "configured" ? videoDecoder.decodeQueueSize : 0;
            statQueueEl.textContent = `${qSize} / ${droppedFramesTotal}`;
            if (
                isAuthorizedToConnect &&
                (activeEngineMode === "webcodecs" || activeEngineMode === "wasm") &&
                waitingForKeyframe &&
                waitingForKeyframeSinceMs > 0 &&
                Date.now() - waitingForKeyframeSinceMs >= 2000 &&
                wsVideo &&
                wsVideo.readyState === WebSocket.OPEN
            ) {
                requestKeyframeThrottled(KEYFRAME_RETRY_INTERVAL_MS);
            }
        }, 1000);
    }

    function closeMediaSocketsOnly() {
        lastInputPongMs = 0;
        if (videoReconnectTimer) {
            clearTimeout(videoReconnectTimer);
            videoReconnectTimer = null;
        }
        if (audioReconnectTimer) {
            clearTimeout(audioReconnectTimer);
            audioReconnectTimer = null;
        }
        if (inputReconnectTimer) {
            clearTimeout(inputReconnectTimer);
            inputReconnectTimer = null;
        }
        if (pingTimer) {
            clearInterval(pingTimer);
            pingTimer = null;
        }
        if (keyframeWatchdogTimer) {
            clearTimeout(keyframeWatchdogTimer);
            keyframeWatchdogTimer = null;
        }
        const prevVideo = wsVideo;
        const prevAudio = wsAudio;
        const prevInput = wsInput;
        wsVideo = null;
        wsAudio = null;
        wsInput = null;
        try { if (prevVideo) prevVideo.close(); } catch (_) {}
        try { if (prevAudio) prevAudio.close(); } catch (_) {}
        try { if (prevInput) prevInput.close(); } catch (_) {}
        touchSlotById.clear();
        resetWebCodecsDecoder();
        if (wasmRenderRafId) {
            cancelAnimationFrame(wasmRenderRafId);
            wasmRenderRafId = 0;
        }
        wasmLatestFrame = null;
        if (wasmWorker) {
            wasmWorker.postMessage({ type: "reset" });
        }
        wasmHasReceivedKeyframe = false;
        hasRenderedWasmFrame = false;
        wasmPendingQueue = [];
        mseHasReceivedKeyframe = false;
    }

    function stopAllSocketsForPairing() {
        isAuthorizedToConnect = false;
        clearLocalRetryTimer();
        clearRoomPollTimer();
        hideLocalAvailableToast();
        closeMediaSocketsOnly();
    }

    function reconnectWithTransport(targetTransport, bannerMessage) {
        clearLocalRetryTimer();
        hideLocalAvailableToast();
        dismissedLocalPromptToken = null;
        closeMediaSocketsOnly();
        activeTransport = targetTransport;
        consecutiveLocalDrops = 0;
        consecutiveVideoFailures = 0;
        updateTransportUi();
        startAllStreams(bannerMessage);
    }

    function startAllStreams(bannerMessage = null) {
        isPairingModalOpen = false;
        isAuthorizedToConnect = true;
        if (pairingPanelEl) pairingPanelEl.classList.add("hidden");
        if (btnPairCancel) btnPairCancel.classList.add("hidden");
        if (bannerSpinnerEl) bannerSpinnerEl.classList.remove("hidden");
        if (bannerTitleEl) bannerTitleEl.textContent = "Tesla AA Projection";
        const defaultMsg = hasRelaySessionEndpoint && !activePhoneOnline
            ? "Esperando a que un móvil vinculado inicie proyección..."
            : activeTransport === "local"
              ? "Conectando en Local Wi-Fi (0 MB)..."
              : "Conectando al stream H.264 del teléfono...";
        showBanner(bannerMessage || defaultMsg);
        updateTransportUi();
        connectVideoSocket();
        connectAudioSocket();
        connectInputSocket();
        scheduleRoomPoll();
    }

    function showLockedPairingScreen(
        title = "Acceso restringido",
        subtitle = "Abre la app Tesla AA en tu móvil, pulsa «Vincular nuevo coche» e introduce el código de 6 dígitos:",
        allowCancel = false
    ) {
        isPairingModalOpen = true;
        stopAllSocketsForPairing();
        if (pairingPanelEl) pairingPanelEl.classList.remove("hidden");
        if (btnPairCancel) btnPairCancel.classList.toggle("hidden", !allowCancel);
        if (bannerSpinnerEl) bannerSpinnerEl.classList.add("hidden");
        if (bannerTitleEl) bannerTitleEl.textContent = title;
        if (bannerSubtitleEl) bannerSubtitleEl.textContent = subtitle;
        bannerEl.classList.remove("is-hidden");
        syncBannerExtraActionsVisibility();
        if (pairCodeInputEl) {
            try { pairCodeInputEl.focus(); } catch (_) {}
        }
    }

    function openAddPhonePairingPanel() {
        showLockedPairingScreen(
            "Vincular otro teléfono",
            "Abre Tesla AA en el nuevo móvil, pulsa «Vincular nuevo coche (2 min)» e introduce aquí el código de 6 dígitos (tu móvil anterior seguirá guardado):",
            pairedRooms.length > 0
        );
    }

    async function submitPairCode(rawCode) {
        const cleanCode = (rawCode || "").replace(/\D/g, "");
        if (cleanCode.length !== 6) {
            showLockedPairingScreen(
                "Código incompleto",
                "Introduce los 6 dígitos temporales que aparecen en tu móvil tras pulsar «Vincular nuevo coche».",
                pairedRooms.length > 0
            );
            return;
        }
        if (btnPairCodeSubmit) btnPairCodeSubmit.disabled = true;
        try {
            const resp = await fetch("/api/pair/code", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                credentials: "same-origin",
                body: JSON.stringify({ code: cleanCode })
            });
            if (resp.status === 404) {
                showLockedPairingScreen(
                    "Sesión cerrada por seguridad",
                    "Abre tu enlace privado secreto en el navegador para volver a vincular un móvil.",
                    false
                );
                return;
            }
            const data = await resp.json().catch(() => ({}));
            if (resp.ok && data.state === "authorized") {
                if (pairCodeInputEl) pairCodeInputEl.value = "";
                isPairingModalOpen = false;
                manualRelayOverride = false;
                localAutoSwitchBlockedUntilMs = 0;
                localFallbackBackoffCount = 0;
                activeRoomId = data.activeRoomId || activeRoomId;
                await checkRelaySessionAndBoot(activeRoomId);
            } else if (resp.status === 429 || data.state === "rate_limited") {
                showLockedPairingScreen(
                    "Demasiados intentos",
                    "Por seguridad se ha bloqueado temporalmente la entrada de códigos tras varios intentos fallidos.",
                    pairedRooms.length > 0
                );
            } else {
                showLockedPairingScreen(
                    "Código no válido o caducado",
                    "Abre la ventana de vinculación en la app del móvil («Vincular nuevo coche») y escribe el código de 6 dígitos vigente.",
                    pairedRooms.length > 0
                );
            }
        } catch (_) {
            showLockedPairingScreen(
                "Error de conexión",
                "No se pudo verificar el código. Comprueba la conexión a Internet del navegador.",
                pairedRooms.length > 0
            );
        } finally {
            if (btnPairCodeSubmit) btnPairCodeSubmit.disabled = false;
        }
    }

    async function verifyStillAuthorized() {
        try {
            const roomSuffix = activeRoomId ? `?room=${encodeURIComponent(activeRoomId)}` : "";
            const resp = await fetch(`/api/session${roomSuffix}`, {
                method: "GET",
                cache: "no-store",
                credentials: "same-origin"
            });
            if (resp.status === 404) return;
            if (!resp.ok) return;
            const data = await resp.json();
            if (data.state === "unpaired") {
                pairedRooms = [];
                onlineRooms = [];
                activeRoomId = null;
                showLockedPairingScreen();
            } else if (data.state === "authorized") {
                pairedRooms = Array.isArray(data.pairedRooms) ? data.pairedRooms : pairedRooms;
                onlineRooms = Array.isArray(data.onlineRooms) ? data.onlineRooms : onlineRooms;
                activePhoneOnline = data.phoneOnline !== false;
                if (data.activeRoomId && data.activeRoomId !== activeRoomId) {
                    activeRoomId = data.activeRoomId;
                    await checkRelaySessionAndBoot(activeRoomId);
                } else {
                    updateTransportUi();
                }
            }
        } catch (_) {
            // Keep retrying sockets on transient offline errors
        }
    }

    async function checkRelaySessionAndBoot(preferredRoomId = activeRoomId) {
        try {
            const roomSuffix = preferredRoomId ? `?room=${encodeURIComponent(preferredRoomId)}` : "";
            const resp = await fetch(`/api/session${roomSuffix}`, {
                method: "GET",
                cache: "no-store",
                credentials: "same-origin"
            });
            if (resp.status === 404) {
                // Direct local Ktor server on the phone (no relay pairing endpoint)
                hasRelaySessionEndpoint = false;
                activePhoneOnline = true;
                activeRoomId = null;
                pairedRooms = [];
                onlineRooms = [];
                clearLocalRetryTimer();
                clearRoomPollTimer();
                localHint = null;
                activeTransport = "direct";
                updateTransportUi();
                startAllStreams();
                return;
            }
            hasRelaySessionEndpoint = true;
            const data = await resp.json();
            if (data.state === "authorized") {
                activeRoomId = data.activeRoomId || null;
                pairedRooms = Array.isArray(data.pairedRooms) ? data.pairedRooms : [];
                onlineRooms = Array.isArray(data.onlineRooms) ? data.onlineRooms : [];
                activePhoneOnline = data.phoneOnline !== false;
                localHint = (data.localHint && data.localHint.httpsUrl && data.localHint.token)
                    ? data.localHint
                    : null;
                if (localHint && !manualRelayOverride && activePhoneOnline) {
                    showBanner("Comprobando conexión local (0 MB)...");
                    const ok = await probeLocalEndpoint(localHint.httpsUrl, 1800);
                    activeTransport = ok ? "local" : "relay";
                    if (!ok) {
                        scheduleLocalRetryProbe(45_000);
                    }
                } else {
                    activeTransport = "relay";
                    if (!manualRelayOverride && activePhoneOnline) {
                        scheduleLocalRetryProbe(12_000);
                    }
                }
                updateTransportUi();
                startAllStreams();
            } else {
                activeRoomId = null;
                pairedRooms = [];
                onlineRooms = [];
                activePhoneOnline = false;
                updateTransportUi();
                showLockedPairingScreen();
            }
        } catch (_) {
            // Fallback to direct connection if /api/session is unreachable
            hasRelaySessionEndpoint = false;
            activePhoneOnline = true;
            activeTransport = "direct";
            localHint = null;
            updateTransportUi();
            startAllStreams();
        }
    }

    function setupPairingControls() {
        if (pairCodeFormEl) {
            pairCodeFormEl.addEventListener("submit", (evt) => {
                evt.preventDefault();
                submitPairCode(pairCodeInputEl ? pairCodeInputEl.value : "");
            });
        }
    }

    async function init() {
        if (wantsPairPromptOnBoot && typeof window.history?.replaceState === "function") {
            const cleanedParams = new URLSearchParams(location.search);
            cleanedParams.delete("pair");
            const qs = cleanedParams.toString();
            window.history.replaceState(null, "", qs ? `${location.pathname}?${qs}` : location.pathname);
        }
        applyFitMode();
        updateHudMetadata();
        if (mseVideo) {
            mseVideo.addEventListener("loadedmetadata", layoutMseVideo);
            mseVideo.addEventListener("resize", layoutMseVideo);
            mseVideo.addEventListener("loadeddata", () => {
                if (activeEngineMode === "mse" && mseVideo.videoWidth > 0) {
                    hideBanner();
                }
            });
            mseVideo.addEventListener("playing", () => {
                if (activeEngineMode === "mse" && mseVideo.videoWidth > 0) {
                    hideBanner();
                }
            });
        }
        setupHudControls();
        setupPairingControls();
        setupAudioAutoplayUnlock();
        setupMediaSession();
        setupThemeSync();
        setupTouchAndMouseInput();
        startStatsLoop();
        if (activeEngineMode === "wasm") {
            switchToWasm("Inicializando decodificador WASM...", true);
        } else if (activeEngineMode === "mse") {
            switchToMseFallback("Inicializando reproductor MSE...", true);
        }
        document.addEventListener("visibilitychange", () => {
            if (document.visibilityState !== "visible") return;
            if (isPairingModalOpen) return;
            if (!isAuthorizedToConnect) {
                checkRelaySessionAndBoot();
                return;
            }
            connectVideoSocket();
            connectAudioSocket();
            connectInputSocket();
            if (activeEngineMode === "webcodecs") {
                setWaitingForKeyframe(true);
            } else if (activeEngineMode === "wasm") {
                wasmHasReceivedKeyframe = false;
                setWaitingForKeyframe(true);
            } else {
                mseHasReceivedKeyframe = false;
            }
            lastKeyframeRequestMs = 0;
            requestKeyframeThrottled();
            scheduleRoomPoll(1000);
        });
        window.addEventListener("resize", () => {
            layoutMseVideo();
            if (viewportResizeTimer) clearTimeout(viewportResizeTimer);
            viewportResizeTimer = setTimeout(() => {
                viewportResizeTimer = null;
                sendViewportDimensions();
            }, 350);
        });
        window.addEventListener("pagehide", () => {
            try { if (wsVideo) wsVideo.close(); } catch (_) {}
            try { if (wsAudio) wsAudio.close(); } catch (_) {}
            try { if (wsInput) wsInput.close(); } catch (_) {}
            resetWebCodecsDecoder();
            disposeWasmWorker();
            if (wasmDecoder) {
                try { wasmDecoder.delete(); } catch (_) {}
                wasmDecoder = null;
            }
            if (wasmRenderer && typeof wasmRenderer.dispose === "function") {
                wasmRenderer.dispose();
                wasmRenderer = null;
            }
        });
        await checkRelaySessionAndBoot();
        if (wantsPairPromptOnBoot && pairedRooms.length > 0 && !isPairingModalOpen) {
            openAddPhonePairingPanel();
        }
    }

    init();
})();
