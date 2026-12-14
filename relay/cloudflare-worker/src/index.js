import { DurableObject } from "cloudflare:workers";

/*
 * Tesla AA relay (Cloudflare Worker + Durable Objects).
 *
 * Zero-Trust On-Demand Pairing Security Model
 * -------------------------------------------
 * - Every phone install owns a private room (`TeslaRelayRoom`) identified by a random room id.
 *   The phone authenticates with the app-wide RELAY_TOKEN (abuse gate) AND a per-install room
 *   secret that is pinned (SHA-256) on first use. Knowing the APK token is not enough to join
 *   someone else's room.
 * - Viewers (car browsers) are CLOSED BY DEFAULT. There is zero IP-based discovery and zero
 *   unsolicited push notifications to phones.
 * - To authorize a new car/browser for the first time, the phone owner explicitly taps
 *   "Vincular nuevo coche" in the mobile app, which opens a 2-minute single-use 6-digit code
 *   (`open_pair_window`). The code expires after 2 minutes, closes immediately once used or
 *   cancelled, and is rate-limited per IP and globally.
 * - Approved browsers receive a per-device random key (only its SHA-256 hash is stored) inside
 *   an HttpOnly + Secure + SameSite=Strict cookie (valid 400 days). Owners can revoke any
 *   linked browser at any time from the app, closing its WebSockets immediately.
 * - WebSocket upgrades and pairing POSTs require a same-origin `Origin` header (blocking
 *   cross-site WebSocket hijacking and CSRF). HTML is served with anti-framing headers.
 */

const CH_VIDEO_BINARY = 0x01;
const CH_VIDEO_TEXT = 0x02;
const CH_AUDIO_BINARY = 0x03;
const CH_INPUT_BINARY = 0x04;
const CH_INPUT_TEXT = 0x05;
const CH_CONTROL_JSON = 0x06;

const VIEWER_ROLES = ["video", "audio", "input"];
const ROOM_ID_RE = /^[A-Za-z0-9_-]{16,64}$/;
const ROOM_SECRET_RE = /^[A-Za-z0-9_-]{32,128}$/;
const DEVICE_ID_RE = /^[A-Za-z0-9_-]{12,32}$/;
const DEVICE_KEY_RE = /^[A-Za-z0-9_-]{32,64}$/;
const LOCAL_TOKEN_RE = /^[A-Za-z0-9_-]{16,64}$/;
const PAIR_CODE_RE = /^\d{6}$/;

const DEVICE_COOKIE = "tesla_aa_dev";
const DEVICE_COOKIE_MAX_AGE_S = 400 * 24 * 3600;
const PAIR_WINDOW_TTL_MS = 120_000;
const MAX_DEVICES_PER_ROOM = 10;
const RL_CODE_FAIL = { limit: 5, windowMs: 15 * 60_000 };
const RL_CODE_GLOBAL_FAIL = { limit: 100, windowMs: 60 * 60_000 };
const LAST_SEEN_WRITE_INTERVAL_MS = 10 * 60_000;

const textDecoder = new TextDecoder();
const textEncoder = new TextEncoder();

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

function timingSafeEqual(a, b) {
    if (typeof a !== "string" || typeof b !== "string") return false;
    const bytesA = textEncoder.encode(a);
    const bytesB = textEncoder.encode(b);
    const maxLen = Math.max(bytesA.length, bytesB.length);
    let diff = bytesA.length ^ bytesB.length;
    for (let i = 0; i < maxLen; i++) {
        const va = i < bytesA.length ? bytesA[i] : 0;
        const vb = i < bytesB.length ? bytesB[i] : 0;
        diff |= va ^ vb;
    }
    return diff === 0;
}

function base64Url(bytes) {
    let bin = "";
    for (const b of bytes) bin += String.fromCharCode(b);
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function randomToken(byteLength) {
    const bytes = new Uint8Array(byteLength);
    crypto.getRandomValues(bytes);
    return base64Url(bytes);
}

function randomDigits(count) {
    let out = "";
    const buf = new Uint8Array(1);
    while (out.length < count) {
        crypto.getRandomValues(buf);
        if (buf[0] < 250) out += String(buf[0] % 10);
    }
    return out;
}

async function sha256Hex(value) {
    const digest = await crypto.subtle.digest("SHA-256", textEncoder.encode(value));
    return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function parseCookies(cookieHeader) {
    const out = {};
    if (!cookieHeader) return out;
    for (const part of cookieHeader.split(";")) {
        const eqIdx = part.indexOf("=");
        if (eqIdx <= 0) continue;
        const k = part.slice(0, eqIdx).trim();
        const v = part.slice(eqIdx + 1).trim();
        try {
            out[k] = decodeURIComponent(v);
        } catch {
            out[k] = v;
        }
    }
    return out;
}

function extractBearerToken(request) {
    const authHeader = request.headers.get("Authorization") || "";
    if (authHeader.toLowerCase().startsWith("bearer ")) {
        return authHeader.slice(7).trim();
    }
    return "";
}

function clientIp(request) {
    return (request.headers.get("CF-Connecting-IP") || "").trim();
}

function describeBrowser(userAgent) {
    const ua = userAgent || "";
    if (/Tesla/i.test(ua)) return "Navegador Tesla";
    let browser = "Navegador";
    if (/Edg\//.test(ua)) browser = "Edge";
    else if (/OPR\//.test(ua)) browser = "Opera";
    else if (/Firefox\//.test(ua)) browser = "Firefox";
    else if (/Chrome\//.test(ua)) browser = "Chrome";
    else if (/Safari\//.test(ua)) browser = "Safari";
    let os = "";
    if (/Android/i.test(ua)) os = "Android";
    else if (/iPhone|iPad/i.test(ua)) os = "iOS";
    else if (/Windows/i.test(ua)) os = "Windows";
    else if (/Mac OS X/i.test(ua)) os = "macOS";
    else if (/CrOS/i.test(ua)) os = "ChromeOS";
    else if (/Linux/i.test(ua)) os = "Linux";
    return os ? `${browser} (${os})` : browser;
}

function describeLocation(request) {
    const cf = request.cf || {};
    const parts = [cf.city, cf.country].filter((p) => typeof p === "string" && p.trim());
    return parts.join(", ");
}

function isSameOrigin(request, url) {
    const origin = request.headers.get("Origin");
    return typeof origin === "string" && origin === url.origin;
}

function json(data, status = 200, extraHeaders = {}) {
    return new Response(JSON.stringify(data), {
        status,
        headers: {
            "Content-Type": "application/json; charset=utf-8",
            "Cache-Control": "no-store",
            ...extraHeaders
        }
    });
}

function withCookies(response, cookies) {
    const headers = new Headers(response.headers);
    for (const c of cookies) headers.append("Set-Cookie", c);
    return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
}

function buildCookie(name, value, maxAgeSeconds, isSecure = true) {
    const secureAttr = isSecure ? "; Secure" : "";
    return `${name}=${encodeURIComponent(value)}; HttpOnly${secureAttr}; SameSite=Strict; Path=/; Max-Age=${maxAgeSeconds}`;
}

function parseDeviceCookie(request) {
    const raw = parseCookies(request.headers.get("Cookie"))[DEVICE_COOKIE] || "";
    const parts = raw.split(".");
    if (parts.length !== 3) return null;
    const [roomId, deviceId, deviceKey] = parts;
    if (!ROOM_ID_RE.test(roomId) || !DEVICE_ID_RE.test(deviceId) || !DEVICE_KEY_RE.test(deviceKey)) {
        return null;
    }
    return { roomId, deviceId, deviceKey };
}

function prefixFrame(channelByte, rawBytes) {
    const payload = rawBytes instanceof Uint8Array ? rawBytes : new Uint8Array(rawBytes);
    const out = new Uint8Array(1 + payload.length);
    out[0] = channelByte;
    out.set(payload, 1);
    return out;
}

function controlFrame(obj) {
    return prefixFrame(CH_CONTROL_JSON, textEncoder.encode(JSON.stringify(obj)));
}

function roomStub(env, roomId) {
    return env.RELAY_ROOM.get(env.RELAY_ROOM.idFromName(roomId));
}

function directoryStub(env) {
    return env.RELAY_DIRECTORY.get(env.RELAY_DIRECTORY.idFromName("global"));
}

async function readJsonBody(request, maxBytes = 2048) {
    const text = await request.text();
    if (text.length > maxBytes) return null;
    try {
        return JSON.parse(text);
    } catch {
        return null;
    }
}

// ---------------------------------------------------------------------------
// Per-phone room
// ---------------------------------------------------------------------------

export class TeslaRelayRoom extends DurableObject {
    constructor(ctx, env) {
        super(ctx, env);
        this.env = env;
        this.localHint = null;
    }

    async getDevices() {
        return (await this.ctx.storage.get("devices")) || {};
    }

    phoneSockets() {
        return this.ctx.getWebSockets("phone");
    }

    isPhoneOnline() {
        return this.phoneSockets().length > 0;
    }

    sendToPhone(obj) {
        const frame = controlFrame(obj);
        for (const ws of this.phoneSockets()) {
            try {
                ws.send(frame);
            } catch {
                // Phone socket already closed
            }
        }
    }

    async publicDeviceList() {
        const devices = await this.getDevices();
        return Object.entries(devices)
            .map(([id, d]) => ({
                id,
                label: d.label,
                location: d.location || "",
                createdAt: d.createdAt,
                lastSeenAt: d.lastSeenAt || d.createdAt
            }))
            .sort((a, b) => b.lastSeenAt - a.lastSeenAt);
    }

    async pushDevicesToPhone() {
        this.sendToPhone({ type: "devices", devices: await this.publicDeviceList() });
    }

    async openPairWindow() {
        if (!this.isPhoneOnline()) return;
        const roomId = await this.ctx.storage.get("roomId");
        if (!roomId) return;
        const { code, expiresAt } = await directoryStub(this.env).allocateCode(roomId, PAIR_WINDOW_TTL_MS);
        await this.ctx.storage.put({ pairCode: code, pairCodeExpiresAt: expiresAt });
        this.sendToPhone({ type: "pair_window", code, expiresAt });
    }

    async closePairWindow(notifyPhone = true) {
        await this.ctx.storage.delete(["pairCode", "pairCodeExpiresAt"]);
        const roomId = await this.ctx.storage.get("roomId");
        if (roomId) {
            await directoryStub(this.env).revokeCode(roomId);
        }
        if (notifyPhone) {
            this.sendToPhone({ type: "pair_window", code: null, expiresAt: 0 });
        }
    }

    // ----- RPC used by the Worker -----

    async verifyDevice(deviceId, deviceKey) {
        if (!DEVICE_ID_RE.test(deviceId || "") || !DEVICE_KEY_RE.test(deviceKey || "")) return false;
        const devices = await this.getDevices();
        const device = devices[deviceId];
        if (!device) return false;
        return timingSafeEqual(await sha256Hex(deviceKey), device.keyHash);
    }

    async sessionInfo(deviceId, deviceKey) {
        const ok = await this.verifyDevice(deviceId, deviceKey);
        const online = ok ? this.isPhoneOnline() : false;
        return {
            authorized: ok,
            phoneOnline: online,
            localHint: ok && online ? this.localHint : null
        };
    }

    async redeemPairCode(code, label, location) {
        if (!this.isPhoneOnline()) return { ok: false };
        const current = await this.ctx.storage.get("pairCode");
        const expiresAt = (await this.ctx.storage.get("pairCodeExpiresAt")) || 0;
        if (!current || Date.now() > expiresAt) {
            if (current) await this.closePairWindow(true);
            return { ok: false };
        }
        if (!PAIR_CODE_RE.test(code || "") || !timingSafeEqual(current, code)) {
            return { ok: false };
        }
        const grant = await this.issueDevice(label, location);
        if (!grant) return { ok: false, reason: "full" };
        await this.closePairWindow(true);
        this.sendToPhone({ type: "device_added", label, location });
        return { ok: true, deviceId: grant.deviceId, deviceKey: grant.deviceKey };
    }

    async issueDevice(label, location) {
        const devices = await this.getDevices();
        if (Object.keys(devices).length >= MAX_DEVICES_PER_ROOM) {
            const oldest = Object.entries(devices).sort(
                (a, b) => (a[1].lastSeenAt || a[1].createdAt) - (b[1].lastSeenAt || b[1].createdAt)
            )[0];
            if (!oldest) return null;
            this.closeDeviceSockets(oldest[0]);
            delete devices[oldest[0]];
        }
        const deviceId = randomToken(12);
        const deviceKey = randomToken(32);
        const now = Date.now();
        devices[deviceId] = {
            keyHash: await sha256Hex(deviceKey),
            label,
            location,
            createdAt: now,
            lastSeenAt: now
        };
        await this.ctx.storage.put("devices", devices);
        await this.pushDevicesToPhone();
        return { deviceId, deviceKey };
    }

    closeDeviceSockets(deviceId) {
        for (const ws of this.ctx.getWebSockets(`dev:${deviceId}`)) {
            try {
                ws.close(4003, "Device revoked");
            } catch {
                // Already closed
            }
        }
    }

    async touchDevice(deviceId) {
        const devices = await this.getDevices();
        const device = devices[deviceId];
        if (!device) return;
        const now = Date.now();
        if (now - (device.lastSeenAt || 0) > LAST_SEEN_WRITE_INTERVAL_MS) {
            device.lastSeenAt = now;
            await this.ctx.storage.put("devices", devices);
        }
    }

    // ----- WebSocket entry -----

    async fetch(request) {
        const upgradeHeader = (request.headers.get("Upgrade") || "").toLowerCase();
        if (upgradeHeader !== "websocket") {
            return new Response("Expected WebSocket upgrade", { status: 426 });
        }

        const role = (request.headers.get("x-relay-role") || "").trim();
        if (role === "phone") {
            return this.acceptPhone(request);
        }
        if (VIEWER_ROLES.includes(role)) {
            return this.acceptViewer(request, role);
        }
        return new Response("Invalid relay role", { status: 400 });
    }

    async acceptPhone(request) {
        const roomId = (request.headers.get("x-room-id") || "").trim();
        const roomSecret = (request.headers.get("x-room-secret") || "").trim();
        if (!ROOM_ID_RE.test(roomId) || !ROOM_SECRET_RE.test(roomSecret)) {
            return new Response("Invalid room credentials", { status: 400 });
        }

        const secretHash = await sha256Hex(roomSecret);
        const storedHash = await this.ctx.storage.get("secretHash");
        if (!storedHash) {
            await this.ctx.storage.put({ secretHash, roomId });
        } else if (!timingSafeEqual(storedHash, secretHash)) {
            return new Response("Room secret mismatch", { status: 403 });
        } else if (!(await this.ctx.storage.get("roomId"))) {
            await this.ctx.storage.put("roomId", roomId);
        }

        for (const oldPhone of this.phoneSockets()) {
            try {
                oldPhone.close(1000, "Replaced by newer phone connection");
            } catch {
                // Ignore already closed socket
            }
        }

        const pair = new WebSocketPair();
        const [client, server] = Object.values(pair);
        this.ctx.acceptWebSocket(server, ["phone"]);

        // Closed by default: clear any previous temporary pairing window and stale local hint.
        this.localHint = null;
        await this.closePairWindow(false);
        this.sendClientsState(server, false);
        await this.pushDevicesToPhone();
        this.sendToPhone({ type: "pair_window", code: null, expiresAt: 0 });

        return new Response(null, { status: 101, webSocket: client });
    }

    async acceptViewer(request, role) {
        const deviceId = (request.headers.get("x-device-id") || "").trim();
        const deviceKey = (request.headers.get("x-device-key") || "").trim();
        if (!(await this.verifyDevice(deviceId, deviceKey))) {
            return new Response("Unauthorized", { status: 401 });
        }

        const pair = new WebSocketPair();
        const [client, server] = Object.values(pair);
        this.ctx.acceptWebSocket(server, [role, `dev:${deviceId}`]);
        await this.touchDevice(deviceId);
        this.notifyPhoneClientsChanged(role === "video");

        return new Response(null, { status: 101, webSocket: client });
    }

    async webSocketMessage(ws, message) {
        const tags = this.ctx.getTags(ws);
        const role = tags[0] || "";

        if (role === "phone") {
            const bytes = typeof message === "string" ? textEncoder.encode(message) : new Uint8Array(message);
            if (bytes.length < 1) return;

            const channel = bytes[0];
            const payload = bytes.subarray(1);

            switch (channel) {
                case CH_VIDEO_BINARY:
                    this.broadcast("video", payload);
                    break;
                case CH_VIDEO_TEXT:
                    this.broadcast("video", textDecoder.decode(payload));
                    break;
                case CH_AUDIO_BINARY:
                    this.broadcast("audio", payload);
                    break;
                case CH_INPUT_TEXT:
                    this.broadcast("input", textDecoder.decode(payload));
                    break;
                case CH_CONTROL_JSON:
                    await this.handlePhoneControl(payload);
                    break;
                default:
                    break;
            }
            return;
        }

        if (role === "input") {
            const outFrame = typeof message === "string"
                ? prefixFrame(CH_INPUT_TEXT, textEncoder.encode(message))
                : prefixFrame(CH_INPUT_BINARY, message);
            this.broadcast("phone", outFrame);
        }
    }

    async handlePhoneControl(payload) {
        let msg;
        try {
            msg = JSON.parse(textDecoder.decode(payload));
        } catch {
            return;
        }
        if (!msg || typeof msg.type !== "string") return;

        switch (msg.type) {
            case "open_pair_window":
            case "rotate_code":
                await this.openPairWindow();
                break;
            case "close_pair_window":
                await this.closePairWindow(true);
                break;
            case "local_hint": {
                const rawUrl = typeof msg.httpsUrl === "string" ? msg.httpsUrl.trim() : "";
                const rawToken = typeof msg.token === "string" ? msg.token.trim() : "";
                if (!rawUrl || !rawToken || rawUrl.length > 160 || !LOCAL_TOKEN_RE.test(rawToken)) {
                    this.localHint = null;
                    this.broadcastLocalHintUpdate();
                    break;
                }
                try {
                    const parsed = new URL(rawUrl);
                    if (parsed.protocol !== "https:") {
                        this.localHint = null;
                        this.broadcastLocalHintUpdate();
                        break;
                    }
                    this.localHint = {
                        httpsUrl: parsed.origin,
                        token: rawToken,
                        autoSwitch: msg.autoSwitch !== false
                    };
                    this.broadcastLocalHintUpdate();
                } catch {
                    this.localHint = null;
                    this.broadcastLocalHintUpdate();
                }
                break;
            }
            case "list_devices":
                await this.pushDevicesToPhone();
                break;
            case "revoke_device": {
                const deviceId = typeof msg.deviceId === "string" ? msg.deviceId : "";
                const devices = await this.getDevices();
                if (devices[deviceId]) {
                    delete devices[deviceId];
                    await this.ctx.storage.put("devices", devices);
                    this.closeDeviceSockets(deviceId);
                    this.notifyPhoneClientsChanged(false);
                }
                await this.pushDevicesToPhone();
                break;
            }
            case "revoke_all_devices": {
                const devices = await this.getDevices();
                await this.ctx.storage.put("devices", {});
                for (const deviceId of Object.keys(devices)) this.closeDeviceSockets(deviceId);
                this.notifyPhoneClientsChanged(false);
                await this.pushDevicesToPhone();
                break;
            }
            default:
                break;
        }
    }

    async webSocketClose(ws) {
        await this.handleSocketGone(ws);
    }

    async webSocketError(ws) {
        await this.handleSocketGone(ws);
    }

    async handleSocketGone(ws) {
        const role = this.ctx.getTags(ws)[0] || "";
        if (VIEWER_ROLES.includes(role)) {
            this.notifyPhoneClientsChanged(false, ws);
            return;
        }
        if (role === "phone") {
            const stillOnline = this.phoneSockets().some((s) => s !== ws);
            if (!stillOnline) {
                this.localHint = null;
                this.broadcastLocalHintUpdate();
                await this.closePairWindow(false);
            }
        }
    }

    broadcastLocalHintUpdate() {
        this.broadcast("input", JSON.stringify({ type: "local_hint_update", localHint: this.localHint }));
    }

    getCounts(excludeSocket = null) {
        const countRole = (tag) => this.ctx.getWebSockets(tag).filter((s) => s !== excludeSocket).length;
        return { video: countRole("video"), audio: countRole("audio"), input: countRole("input") };
    }

    sendClientsState(targetSocket, videoJoined) {
        const counts = this.getCounts();
        try {
            targetSocket.send(controlFrame({ type: "clients", ...counts }));
            if (videoJoined && counts.video > 0) {
                targetSocket.send(controlFrame({ type: "viewer_joined", ...counts }));
            }
        } catch {
            // Socket closed before send
        }
    }

    notifyPhoneClientsChanged(videoJoined, excludeSocket = null) {
        const counts = this.getCounts(excludeSocket);
        this.broadcast("phone", controlFrame({ type: "clients", ...counts }));
        if (videoJoined) {
            this.broadcast("phone", controlFrame({ type: "viewer_joined", ...counts }));
        }
    }

    broadcast(roleTag, payload) {
        for (const target of this.ctx.getWebSockets(roleTag)) {
            try {
                target.send(payload);
            } catch {
                // Ignore closed client sockets
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Global directory: temporary on-demand pairing codes (with TTL) + rate limits
// ---------------------------------------------------------------------------

export class TeslaRelayDirectory extends DurableObject {
    async allocateCode(roomId, ttlMs = PAIR_WINDOW_TTL_MS) {
        const previous = await this.ctx.storage.get(`room:${roomId}`);
        if (previous && previous.code) {
            await this.ctx.storage.delete(`code:${previous.code}`);
        }
        let code = "";
        const now = Date.now();
        for (let i = 0; i < 20; i++) {
            const candidate = randomDigits(6);
            const existing = await this.ctx.storage.get(`code:${candidate}`);
            if (!existing || now > existing.expiresAt) {
                code = candidate;
                break;
            }
        }
        if (!code) throw new Error("Could not allocate pairing code");
        const expiresAt = now + ttlMs;
        await this.ctx.storage.put(`code:${code}`, { roomId, expiresAt });
        await this.ctx.storage.put(`room:${roomId}`, { code, expiresAt });
        await this.ensureCleanupAlarm();
        return { code, expiresAt };
    }

    async revokeCode(roomId) {
        const entry = await this.ctx.storage.get(`room:${roomId}`);
        if (entry && entry.code) {
            await this.ctx.storage.delete([`code:${entry.code}`, `room:${roomId}`]);
        } else {
            await this.ctx.storage.delete(`room:${roomId}`);
        }
    }

    async consumeRate(key, { limit, windowMs }) {
        const now = Date.now();
        const entry = (await this.ctx.storage.get(`rl:${key}`)) || { count: 0, start: now };
        if (now - entry.start > windowMs) {
            entry.count = 0;
            entry.start = now;
        }
        if (entry.count >= limit) return false;
        entry.count += 1;
        entry.expiresAt = entry.start + windowMs;
        await this.ctx.storage.put(`rl:${key}`, entry);
        await this.ensureCleanupAlarm();
        return true;
    }

    async isRateLimited(key, { limit, windowMs }) {
        const entry = await this.ctx.storage.get(`rl:${key}`);
        if (!entry) return false;
        if (Date.now() - entry.start > windowMs) return false;
        return entry.count >= limit;
    }

    async lookupCode(code, ip) {
        if (await this.isRateLimited(`codefail:${ip}`, RL_CODE_FAIL)) return { limited: true };
        if (await this.isRateLimited("codefail:global", RL_CODE_GLOBAL_FAIL)) return { limited: true };
        if (!PAIR_CODE_RE.test(code || "")) return { roomId: null };
        const entry = await this.ctx.storage.get(`code:${code}`);
        if (!entry) return { roomId: null };
        if (Date.now() > entry.expiresAt) {
            await this.ctx.storage.delete(`code:${code}`);
            return { roomId: null };
        }
        return { roomId: entry.roomId || null };
    }

    async recordCodeFailure(ip) {
        await this.consumeRate(`codefail:${ip}`, RL_CODE_FAIL);
        await this.consumeRate("codefail:global", RL_CODE_GLOBAL_FAIL);
    }

    async ensureCleanupAlarm() {
        const current = await this.ctx.storage.getAlarm();
        if (current === null) {
            await this.ctx.storage.setAlarm(Date.now() + 15 * 60_000);
        }
    }

    async alarm() {
        const now = Date.now();
        const expiredKeys = [];
        for (const prefix of ["code:", "room:", "rl:"]) {
            const entries = await this.ctx.storage.list({ prefix });
            for (const [key, value] of entries) {
                if (value && typeof value.expiresAt === "number" && now > value.expiresAt) {
                    expiredKeys.push(key);
                }
            }
        }
        for (let i = 0; i < expiredKeys.length; i += 128) {
            await this.ctx.storage.delete(expiredKeys.slice(i, i + 128));
        }
        const remaining = await this.ctx.storage.list({ limit: 1 });
        if (remaining.size > 0) {
            await this.ctx.storage.setAlarm(now + 15 * 60_000);
        }
    }
}

// ---------------------------------------------------------------------------
// Worker routes
// ---------------------------------------------------------------------------

async function handlePhoneUpgrade(request, url, env) {
    const expectedToken = typeof env.RELAY_TOKEN === "string" ? env.RELAY_TOKEN.trim() : "";
    if (!expectedToken) {
        return new Response("RELAY_TOKEN secret is not configured", { status: 503 });
    }
    if (!timingSafeEqual(extractBearerToken(request), expectedToken)) {
        return new Response("Unauthorized", { status: 401 });
    }
    if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
        return new Response("Expected WebSocket upgrade", { status: 426 });
    }
    const roomId = (url.searchParams.get("room") || "").trim();
    const roomSecret = (request.headers.get("X-Tesla-Room-Secret") || "").trim();
    if (!ROOM_ID_RE.test(roomId) || !ROOM_SECRET_RE.test(roomSecret)) {
        return new Response("Actualiza la app: falta la identidad del móvil", { status: 426 });
    }

    const headers = new Headers(request.headers);
    headers.delete("Authorization");
    headers.delete("X-Tesla-Room-Secret");
    headers.set("x-relay-role", "phone");
    headers.set("x-room-id", roomId);
    headers.set("x-room-secret", roomSecret);
    return roomStub(env, roomId).fetch(new Request(request, { headers }));
}

async function handleViewerUpgrade(request, url, env, role) {
    if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
        return new Response("Expected WebSocket upgrade", { status: 426 });
    }
    if (!isSameOrigin(request, url)) {
        return new Response("Forbidden origin", { status: 403 });
    }
    const device = parseDeviceCookie(request);
    if (!device) {
        return new Response("Unauthorized", { status: 401 });
    }
    const headers = new Headers(request.headers);
    headers.delete("Cookie");
    headers.set("x-relay-role", role);
    headers.set("x-device-id", device.deviceId);
    headers.set("x-device-key", device.deviceKey);
    return roomStub(env, device.roomId).fetch(new Request(request, { headers }));
}

async function handleSession(request, url, env) {
    const isSecure = url.protocol === "https:";
    const device = parseDeviceCookie(request);
    if (!device) return json({ state: "unpaired" });
    const info = await roomStub(env, device.roomId).sessionInfo(device.deviceId, device.deviceKey);
    if (!info.authorized) {
        return json({ state: "unpaired" }, 200, { "Set-Cookie": buildCookie(DEVICE_COOKIE, "", 0, isSecure) });
    }
    return json({ state: "authorized", phoneOnline: info.phoneOnline, localHint: info.localHint || null });
}

async function handlePairCode(request, url, env) {
    if (request.method !== "POST") return json({ error: "method" }, 405);
    if (!isSameOrigin(request, url)) return json({ error: "origin" }, 403);
    const isSecure = url.protocol === "https:";
    const body = await readJsonBody(request);
    const code = typeof body?.code === "string" ? body.code.replace(/\D/g, "") : "";
    const ip = clientIp(request) || "unknown";
    const directory = directoryStub(env);

    const lookup = await directory.lookupCode(code, ip);
    if (lookup.limited) return json({ state: "rate_limited" }, 429);

    let result = { ok: false };
    if (lookup.roomId) {
        result = await roomStub(env, lookup.roomId).redeemPairCode(
            code,
            describeBrowser(request.headers.get("User-Agent")),
            describeLocation(request)
        );
    }
    if (!result.ok) {
        await directory.recordCodeFailure(ip);
        return json({ state: "invalid" }, 400);
    }

    return withCookies(json({ state: "authorized" }), [
        buildCookie(
            DEVICE_COOKIE,
            `${lookup.roomId}.${result.deviceId}.${result.deviceKey}`,
            DEVICE_COOKIE_MAX_AGE_S,
            isSecure
        )
    ]);
}

function applySecurityHeaders(response, isHtml) {
    const headers = new Headers(response.headers);
    headers.set("X-Content-Type-Options", "nosniff");
    headers.set("Referrer-Policy", "no-referrer");
    if (isHtml) {
        headers.set("Cache-Control", "no-store, no-cache, must-revalidate");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Content-Security-Policy", "frame-ancestors 'none'; base-uri 'none'; object-src 'none'");
    }
    return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
}

export default {
    async fetch(request, env) {
        const url = new URL(request.url);
        const path = url.pathname;

        if (path === "/api/health") {
            return new Response("ok", {
                status: 200,
                headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store" }
            });
        }

        try {
            if (path === "/relay/phone") return await handlePhoneUpgrade(request, url, env);

            const wsRole = { "/ws/video": "video", "/ws/audio": "audio", "/ws/input": "input" }[path];
            if (wsRole) return await handleViewerUpgrade(request, url, env, wsRole);

            if (path === "/api/session") return await handleSession(request, url, env);
            if (path === "/api/pair/code") return await handlePairCode(request, url, env);
            if (path.startsWith("/api/") || path.startsWith("/relay/") || path.startsWith("/ws/")) {
                return json({ error: "not_found" }, 404);
            }
        } catch (err) {
            console.error("relay error", err && err.stack ? err.stack : err);
            return json({ error: "internal" }, 500);
        }

        if (!env.ASSETS) {
            return new Response("Static ASSETS binding missing", { status: 500 });
        }
        const assetResp = await env.ASSETS.fetch(request);
        const contentType = assetResp.headers.get("Content-Type") || "";
        return applySecurityHeaders(assetResp, contentType.includes("text/html"));
    }
};
