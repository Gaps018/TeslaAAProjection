"use strict";

const http = require("http");
const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const { URL } = require("url");

const CH_VIDEO_BINARY = 0x01;
const CH_VIDEO_TEXT = 0x02;
const CH_AUDIO_BINARY = 0x03;
const CH_INPUT_BINARY = 0x04;
const CH_INPUT_TEXT = 0x05;
const CH_CONTROL_JSON = 0x06;

const VIEWER_ROLES = new Set(["video", "audio", "input"]);
const ROOM_ID_RE = /^[A-Za-z0-9_-]{16,64}$/;
const ROOM_SECRET_RE = /^[A-Za-z0-9_-]{32,128}$/;
const DEVICE_ID_RE = /^[A-Za-z0-9_-]{12,32}$/;
const DEVICE_KEY_RE = /^[A-Za-z0-9_-]{32,64}$/;
const LOCAL_TOKEN_RE = /^[A-Za-z0-9_-]{16,64}$/;
const PAIR_CODE_RE = /^\d{6}$/;
const DOMAIN_RE = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$/;

const DEVICE_COOKIE = "tesla_aa_dev";
const DEVICE_COOKIE_MAX_AGE_S = 400 * 24 * 3600;
const MAX_PAIRED_ROOMS_IN_COOKIE = 5;
const GATE_COOKIE = "tesla_aa_gate";
const GATE_COOKIE_MAX_AGE_S = 15 * 60;
const PAIR_WINDOW_TTL_MS = 120_000;
const MAX_DEVICES_PER_ROOM = 10;
const RL_CODE_FAIL = { limit: 5, windowMs: 15 * 60_000 };
const RL_CODE_GLOBAL_FAIL = { limit: 100, windowMs: 60 * 60_000 };
const LAST_SEEN_WRITE_INTERVAL_MS = 10 * 60_000;
const MAX_WS_FRAME_BYTES = 8 * 1024 * 1024;
const WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
const WS_PING_INTERVAL_MS = 25_000;
const WS_PONG_TIMEOUT_MS = 60_000;

const MIME_TYPES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".mjs": "application/javascript; charset=utf-8",
    ".wasm": "application/wasm",
    ".json": "application/json; charset=utf-8",
    ".png": "image/png",
    ".svg": "image/svg+xml"
};

function timingSafeEqualStr(a, b) {
    if (typeof a !== "string" || typeof b !== "string") return false;
    const bufA = Buffer.from(a, "utf8");
    const bufB = Buffer.from(b, "utf8");
    const maxLen = Math.max(bufA.length, bufB.length);
    let diff = bufA.length ^ bufB.length;
    for (let i = 0; i < maxLen; i++) {
        diff |= (bufA[i] || 0) ^ (bufB[i] || 0);
    }
    return diff === 0;
}

function sha256Hex(value) {
    return crypto.createHash("sha256").update(value, "utf8").digest("hex");
}

function randomToken(byteLength) {
    return crypto.randomBytes(byteLength).toString("base64url");
}

function randomDigits(count) {
    let out = "";
    while (out.length < count) {
        const b = crypto.randomBytes(1)[0];
        if (b < 250) out += String(b % 10);
    }
    return out;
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

function extractBearerToken(req) {
    const authHeader = req.headers.authorization || "";
    if (authHeader.toLowerCase().startsWith("bearer ")) {
        return authHeader.slice(7).trim();
    }
    return "";
}

function parseDeviceCookies(req) {
    const raw = (parseCookies(req.headers.cookie)[DEVICE_COOKIE] || "").trim();
    if (!raw) return [];
    const byRoom = new Map();
    for (const token of raw.split(",")) {
        const parts = token.trim().split(".");
        if (parts.length !== 3) continue;
        const [roomId, deviceId, deviceKey] = parts;
        if (!ROOM_ID_RE.test(roomId) || !DEVICE_ID_RE.test(deviceId) || !DEVICE_KEY_RE.test(deviceKey)) {
            continue;
        }
        // Keep newest entry for each roomId in insertion order
        byRoom.delete(roomId);
        byRoom.set(roomId, { roomId, deviceId, deviceKey });
    }
    const list = Array.from(byRoom.values());
    return list.length > MAX_PAIRED_ROOMS_IN_COOKIE ? list.slice(-MAX_PAIRED_ROOMS_IN_COOKIE) : list;
}

function serializeDeviceCookies(entries) {
    const capped = entries.slice(-MAX_PAIRED_ROOMS_IN_COOKIE);
    return capped.map((e) => `${e.roomId}.${e.deviceId}.${e.deviceKey}`).join(",");
}

function buildCookie(name, value, maxAgeSeconds, isSecure = true, sameSite = "Strict") {
    const secureAttr = isSecure ? "; Secure" : "";
    return `${name}=${encodeURIComponent(value)}; HttpOnly${secureAttr}; SameSite=${sameSite}; Path=/; Max-Age=${maxAgeSeconds}`;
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

function describeLocation(req) {
    const city = (req.headers["cf-ipcity"] || "").toString().trim();
    const country = (req.headers["cf-ipcountry"] || "").toString().trim();
    return [city, country].filter((p) => p && p !== "XX").join(", ");
}

function getClientIp(req) {
    const cfIp = (req.headers["cf-connecting-ip"] || "").toString().trim();
    if (cfIp) return cfIp;
    const xff = (req.headers["x-forwarded-for"] || "").toString().split(",")[0].trim();
    if (xff) return xff;
    return (req.socket && req.socket.remoteAddress) || "unknown";
}

function isRoutableCarrierIpv4(rawIp) {
    if (typeof rawIp !== "string") return false;
    const trimmed = rawIp.trim();
    const parts = trimmed.split(".");
    if (parts.length !== 4) return false;
    const octets = [];
    for (const part of parts) {
        if (!/^\d{1,3}$/.test(part)) return false;
        const n = Number.parseInt(part, 10);
        if (n < 0 || n > 255) return false;
        octets.push(n);
    }
    const [a, b] = octets;
    if (a === 0 || a === 10 || a === 127 || a >= 224) return false;
    if (a === 169 && b === 254) return false;
    if (a === 172 && b >= 16 && b <= 31) return false;
    if (a === 192 && b === 168) return false;
    return true;
}

function computeSubdomainForRoom(roomId, baseDomain) {
    const hashPrefix = sha256Hex(roomId).slice(0, 10);
    return `u-${hashPrefix}.${baseDomain}`;
}

function prefixFrame(channelByte, payloadBuffer) {
    const buf = Buffer.isBuffer(payloadBuffer) ? payloadBuffer : Buffer.from(payloadBuffer);
    const out = Buffer.allocUnsafe(1 + buf.length);
    out[0] = channelByte;
    buf.copy(out, 1);
    return out;
}

function controlFrame(obj) {
    return prefixFrame(CH_CONTROL_JSON, Buffer.from(JSON.stringify(obj), "utf8"));
}

function encodeWsFrame(opcode, payloadBuffer) {
    const payload = Buffer.isBuffer(payloadBuffer) ? payloadBuffer : Buffer.from(payloadBuffer);
    const len = payload.length;
    let header;
    if (len < 126) {
        header = Buffer.allocUnsafe(2);
        header[0] = 0x80 | (opcode & 0x0f);
        header[1] = len;
    } else if (len <= 0xffff) {
        header = Buffer.allocUnsafe(4);
        header[0] = 0x80 | (opcode & 0x0f);
        header[1] = 126;
        header.writeUInt16BE(len, 2);
    } else {
        header = Buffer.allocUnsafe(10);
        header[0] = 0x80 | (opcode & 0x0f);
        header[1] = 127;
        header.writeBigUInt64BE(BigInt(len), 2);
    }
    return Buffer.concat([header, payload]);
}

function sendWsBinary(client, payloadBuffer) {
    if (!client || client.closed || !client.socket.writable) return;
    try {
        client.socket.write(encodeWsFrame(0x02, payloadBuffer));
    } catch {
        // Broken sockets are cleaned up on close/error
    }
}

function sendWsText(client, text) {
    if (!client || client.closed || !client.socket.writable) return;
    try {
        client.socket.write(encodeWsFrame(0x01, Buffer.from(text, "utf8")));
    } catch {
        // Ignore broken sockets
    }
}

function closeWsClient(client, code = 1000, reason = "") {
    if (!client || client.closed) return;
    client.closed = true;
    try {
        const reasonBuf = Buffer.from(reason, "utf8");
        const payload = Buffer.allocUnsafe(2 + reasonBuf.length);
        payload.writeUInt16BE(code, 0);
        reasonBuf.copy(payload, 2);
        client.socket.end(encodeWsFrame(0x08, payload));
    } catch {
        try {
            client.socket.destroy();
        } catch {
            // Ignore
        }
    }
}

function rejectUpgrade(socket, statusCode, statusText) {
    try {
        socket.end(
            `HTTP/1.1 ${statusCode} ${statusText}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`
        );
    } catch {
        socket.destroy();
    }
}

function readJsonBody(req, maxBytes = 4096) {
    return new Promise((resolve) => {
        const chunks = [];
        let size = 0;
        let overflowed = false;
        req.on("data", (chunk) => {
            size += chunk.length;
            if (size > maxBytes) {
                overflowed = true;
                req.destroy();
                resolve(null);
                return;
            }
            chunks.push(chunk);
        });
        req.on("end", () => {
            if (overflowed) return;
            try {
                const raw = Buffer.concat(chunks).toString("utf8");
                resolve(JSON.parse(raw));
            } catch {
                resolve(null);
            }
        });
        req.on("error", () => resolve(null));
    });
}

function sendJson(res, data, status = 200, extraHeaders = {}) {
    res.writeHead(status, {
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": "no-store",
        "X-Robots-Tag": "noindex, nofollow",
        ...extraHeaders
    });
    res.end(JSON.stringify(data));
}

function sendNotFound(res, extraHeaders = {}) {
    res.writeHead(404, {
        "Content-Type": "text/plain; charset=utf-8",
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "X-Robots-Tag": "noindex, nofollow",
        ...extraHeaders
    });
    res.end("Not Found");
}

function createHubServer(options = {}) {
    const port = options.port ?? Number.parseInt(process.env.PORT || "8787", 10);
    const host = options.host ?? (process.env.HOST || "0.0.0.0");
    const relayToken = (options.relayToken ?? process.env.RELAY_TOKEN ?? "").trim();
    const publicOrigin = (options.publicOrigin ?? process.env.PUBLIC_ORIGIN ?? "").trim().replace(/\/+$/, "");
    const rawViewerSecretPath = (options.viewerSecretPath ?? process.env.VIEWER_SECRET_PATH ?? "").trim();
    const normalizedViewerSecretPath = rawViewerSecretPath.replace(/^\/+|\/+$/g, "");
    const viewerSecretPathname = normalizedViewerSecretPath ? `/${normalizedViewerSecretPath}` : "";
    const rawAllowedRoomIds = (options.allowedRoomId ?? process.env.ALLOWED_ROOM_ID ?? "").trim();
    const allowedRoomIds = new Set(
        rawAllowedRoomIds
            .split(",")
            .map((v) => v.trim())
            .filter(Boolean)
    );
    const gateSecretSeed = relayToken || randomToken(32);
    const expectedGateToken = viewerSecretPathname
        ? sha256Hex(`gate:${viewerSecretPathname}:${gateSecretSeed}`)
        : "";
    const localBaseDomain = (options.localBaseDomain ?? process.env.LOCAL_BASE_DOMAIN ?? "")
        .trim()
        .toLowerCase()
        .replace(/^\.+|\.+$/g, "");
    const cfApiToken = (options.cfApiToken ?? process.env.CF_API_TOKEN ?? "").trim();
    let cachedCfZoneId = (options.cfZoneId ?? process.env.CF_ZONE_ID ?? "").trim();
    const localCertDir = options.localCertDir ?? (
        process.env.LOCAL_CERT_DIR ||
        (localBaseDomain ? path.join("/certs/live", localBaseDomain) : "/certs/live/local")
    );
    const dataDir = path.resolve(options.dataDir ?? (process.env.DATA_DIR || "/data"));
    const webDir = path.resolve(options.webDir ?? (process.env.WEB_DIR || path.join(__dirname, "public")));
    const fetchImpl = options.cloudflareFetch || globalThis.fetch;

    fs.mkdirSync(dataDir, { recursive: true });
    const stateFile = path.join(dataDir, "state.json");

    // Persisted structure: { rooms: { [roomId]: { secretHash, devices: { [id]: { ... } } } } }
    let persisted = { rooms: {} };
    if (fs.existsSync(stateFile)) {
        try {
            const parsed = JSON.parse(fs.readFileSync(stateFile, "utf8"));
            if (parsed && typeof parsed.rooms === "object" && parsed.rooms !== null) {
                persisted = { rooms: parsed.rooms };
            }
        } catch (err) {
            console.warn(`[WARN] No se pudo leer ${stateFile}: ${err.message}`);
        }
    }

    function saveState() {
        const tmpFile = `${stateFile}.tmp`;
        fs.writeFileSync(tmpFile, JSON.stringify(persisted, null, 2), { mode: 0o600 });
        fs.renameSync(tmpFile, stateFile);
    }

    // Live runtime sockets & pairing codes per room
    const liveRooms = new Map();
    const pairCodes = new Map(); // code -> { roomId, expiresAt }
    const roomActiveCode = new Map(); // roomId -> code
    const rateCounters = new Map(); // key -> { count, start }
    const dnsCache = new Map(); // fqdn -> ip

    function getOrCreateRoomState(roomId) {
        if (!persisted.rooms[roomId]) {
            persisted.rooms[roomId] = { secretHash: null, devices: {} };
        }
        return persisted.rooms[roomId];
    }

    function getLiveRoom(roomId) {
        let lr = liveRooms.get(roomId);
        if (!lr) {
            lr = {
                phone: new Set(),
                video: new Set(),
                audio: new Set(),
                input: new Set(),
                localHint: null
            };
            liveRooms.set(roomId, lr);
        }
        return lr;
    }

    function isPhoneOnline(roomId) {
        const lr = liveRooms.get(roomId);
        return Boolean(lr && lr.phone.size > 0);
    }

    function verifyAndPinRoom(roomId, roomSecret) {
        if (!ROOM_ID_RE.test(roomId || "") || !ROOM_SECRET_RE.test(roomSecret || "")) {
            return { ok: false, status: 400, error: "Invalid room credentials" };
        }
        if (allowedRoomIds.size > 0 && ![...allowedRoomIds].some((id) => timingSafeEqualStr(roomId, id))) {
            return { ok: false, status: 403, error: "Room not allowed" };
        }
        const roomState = getOrCreateRoomState(roomId);
        const secretHash = sha256Hex(roomSecret);
        if (!roomState.secretHash) {
            roomState.secretHash = secretHash;
            saveState();
        } else if (!timingSafeEqualStr(roomState.secretHash, secretHash)) {
            return { ok: false, status: 403, error: "Room secret mismatch" };
        }
        return { ok: true, roomState };
    }

    function publicDeviceList(roomId) {
        const roomState = persisted.rooms[roomId];
        if (!roomState || !roomState.devices) return [];
        return Object.entries(roomState.devices)
            .map(([id, d]) => ({
                id,
                label: d.label,
                location: d.location || "",
                createdAt: d.createdAt,
                lastSeenAt: d.lastSeenAt || d.createdAt
            }))
            .sort((a, b) => b.lastSeenAt - a.lastSeenAt);
    }

    function sendToPhone(roomId, obj) {
        const lr = liveRooms.get(roomId);
        if (!lr) return;
        const frame = controlFrame(obj);
        for (const p of lr.phone) {
            sendWsBinary(p, frame);
        }
    }

    function pushDevicesToPhone(roomId) {
        sendToPhone(roomId, { type: "devices", devices: publicDeviceList(roomId) });
    }

    function getCounts(roomId) {
        const lr = liveRooms.get(roomId);
        if (!lr) return { video: 0, audio: 0, input: 0 };
        return { video: lr.video.size, audio: lr.audio.size, input: lr.input.size };
    }

    function notifyPhoneClientsChanged(roomId, videoJoined) {
        const counts = getCounts(roomId);
        sendToPhone(roomId, { type: "clients", ...counts });
        if (videoJoined && counts.video > 0) {
            sendToPhone(roomId, { type: "viewer_joined", ...counts });
        }
    }

    function broadcastRole(roomId, role, isBinary, payload) {
        const lr = liveRooms.get(roomId);
        if (!lr || !lr[role]) return;
        for (const target of lr[role]) {
            if (isBinary) {
                sendWsBinary(target, payload);
            } else {
                sendWsText(target, payload);
            }
        }
    }

    function broadcastLocalHintUpdate(roomId) {
        const lr = liveRooms.get(roomId);
        if (!lr) return;
        broadcastRole(roomId, "input", false, JSON.stringify({
            type: "local_hint_update",
            localHint: lr.localHint
        }));
    }

    function closeDeviceSockets(roomId, deviceId) {
        const lr = liveRooms.get(roomId);
        if (!lr) return;
        for (const role of VIEWER_ROLES) {
            for (const client of [...lr[role]]) {
                if (client.deviceId === deviceId) {
                    lr[role].delete(client);
                    closeWsClient(client, 4003, "Device revoked");
                }
            }
        }
    }

    function closePairWindow(roomId, notifyPhone = true) {
        const prev = roomActiveCode.get(roomId);
        if (prev) {
            pairCodes.delete(prev);
            roomActiveCode.delete(roomId);
        }
        if (notifyPhone) {
            sendToPhone(roomId, { type: "pair_window", code: null, expiresAt: 0 });
        }
    }

    function openPairWindow(roomId) {
        if (!isPhoneOnline(roomId)) return;
        closePairWindow(roomId, false);
        const now = Date.now();
        let code = "";
        for (let i = 0; i < 24; i++) {
            const candidate = randomDigits(6);
            const existing = pairCodes.get(candidate);
            if (!existing || now > existing.expiresAt) {
                code = candidate;
                break;
            }
        }
        if (!code) return;
        const expiresAt = now + PAIR_WINDOW_TTL_MS;
        pairCodes.set(code, { roomId, expiresAt });
        roomActiveCode.set(roomId, code);
        sendToPhone(roomId, { type: "pair_window", code, expiresAt });
    }

    function isRateLimited(key, { limit, windowMs }) {
        const entry = rateCounters.get(key);
        if (!entry) return false;
        if (Date.now() - entry.start > windowMs) return false;
        return entry.count >= limit;
    }

    function consumeRate(key, { limit, windowMs }) {
        const now = Date.now();
        const entry = rateCounters.get(key) || { count: 0, start: now };
        if (now - entry.start > windowMs) {
            entry.count = 0;
            entry.start = now;
        }
        entry.count += 1;
        rateCounters.set(key, entry);
        return entry.count <= limit;
    }

    function redeemPairCode(code, label, location) {
        if (!PAIR_CODE_RE.test(code || "")) return { ok: false };
        const entry = pairCodes.get(code);
        if (!entry) return { ok: false };
        const now = Date.now();
        if (now > entry.expiresAt) {
            closePairWindow(entry.roomId, true);
            return { ok: false };
        }
        const roomId = entry.roomId;
        if (!isPhoneOnline(roomId)) return { ok: false };

        const roomState = getOrCreateRoomState(roomId);
        const deviceIds = Object.keys(roomState.devices);
        if (deviceIds.length >= MAX_DEVICES_PER_ROOM) {
            const oldest = Object.entries(roomState.devices).sort(
                (a, b) => (a[1].lastSeenAt || a[1].createdAt) - (b[1].lastSeenAt || b[1].createdAt)
            )[0];
            if (!oldest) return { ok: false, reason: "full" };
            closeDeviceSockets(roomId, oldest[0]);
            delete roomState.devices[oldest[0]];
        }

        const deviceId = randomToken(12);
        const deviceKey = randomToken(32);
        roomState.devices[deviceId] = {
            keyHash: sha256Hex(deviceKey),
            label,
            location,
            createdAt: now,
            lastSeenAt: now
        };
        saveState();
        closePairWindow(roomId, true);
        pushDevicesToPhone(roomId);
        sendToPhone(roomId, { type: "device_added", label, location });
        return { ok: true, roomId, deviceId, deviceKey };
    }

    function verifyDevice(roomId, deviceId, deviceKey) {
        const roomState = persisted.rooms[roomId];
        if (!roomState || !roomState.devices) return false;
        const dev = roomState.devices[deviceId];
        if (!dev || !DEVICE_KEY_RE.test(deviceKey || "")) return false;
        return timingSafeEqualStr(sha256Hex(deviceKey), dev.keyHash);
    }

    function touchDevice(roomId, deviceId) {
        const roomState = persisted.rooms[roomId];
        const dev = roomState && roomState.devices && roomState.devices[deviceId];
        if (!dev) return;
        const now = Date.now();
        if (now - (dev.lastSeenAt || 0) > LAST_SEEN_WRITE_INTERVAL_MS) {
            dev.lastSeenAt = now;
            saveState();
        }
    }

    function getValidDeviceEntries(req) {
        return parseDeviceCookies(req).filter((dev) =>
            verifyDevice(dev.roomId, dev.deviceId, dev.deviceKey)
        );
    }

    function selectActiveDeviceEntry(validEntries, preferredRoomId = "") {
        if (!validEntries || validEntries.length === 0) return null;
        if (preferredRoomId) {
            const preferredOnline = validEntries.find(
                (e) => e.roomId === preferredRoomId && isPhoneOnline(e.roomId)
            );
            if (preferredOnline) return preferredOnline;
        }
        for (let i = validEntries.length - 1; i >= 0; i--) {
            if (isPhoneOnline(validEntries[i].roomId)) {
                return validEntries[i];
            }
        }
        if (preferredRoomId) {
            const preferredAny = validEntries.find((e) => e.roomId === preferredRoomId);
            if (preferredAny) return preferredAny;
        }
        return validEntries[validEntries.length - 1];
    }

    function hasValidGateCookie(req) {
        if (!expectedGateToken) return false;
        const gateVal = parseCookies(req.headers.cookie)[GATE_COOKIE] || "";
        return timingSafeEqualStr(gateVal, expectedGateToken);
    }

    function hasAuthorizedDeviceCookie(req) {
        return getValidDeviceEntries(req).length > 0;
    }

    function canAccessViewerUi(req) {
        if (!viewerSecretPathname) return true;
        return hasAuthorizedDeviceCookie(req) || hasValidGateCookie(req);
    }

    function isRequestHttps(req) {
        const proto = (req.headers["x-forwarded-proto"] || "").toString().toLowerCase().split(",")[0].trim();
        return Boolean(req.socket && req.socket.encrypted) || proto === "https" || publicOrigin.startsWith("https://");
    }

    function isSameOrigin(req) {
        const origin = (req.headers.origin || "").toString().trim();
        if (!origin) return false;
        if (publicOrigin && origin === publicOrigin) return true;
        const proto = isRequestHttps(req) ? "https" : "http";
        const hostHdr = (req.headers["x-forwarded-host"] || req.headers.host || "").toString().split(",")[0].trim();
        return Boolean(hostHdr && origin === `${proto}://${hostHdr}`);
    }

    async function resolveCloudflareZoneId() {
        if (cachedCfZoneId) return cachedCfZoneId;
        const labels = localBaseDomain.split(".");
        for (let i = Math.max(0, labels.length - 4); i <= labels.length - 2; i++) {
            const candidate = labels.slice(i).join(".");
            const resp = await fetchImpl(
                `https://api.cloudflare.com/client/v4/zones?name=${encodeURIComponent(candidate)}`,
                {
                    headers: {
                        Authorization: `Bearer ${cfApiToken}`,
                        "Content-Type": "application/json"
                    }
                }
            );
            const jsonBody = await resp.json();
            if (jsonBody && jsonBody.success && Array.isArray(jsonBody.result) && jsonBody.result.length > 0) {
                cachedCfZoneId = jsonBody.result[0].id;
                return cachedCfZoneId;
            }
        }
        throw new Error(`No se encontró zona Cloudflare para ${localBaseDomain}`);
    }

    async function upsertCloudflareDnsRecord(fqdn, ip) {
        if (dnsCache.get(fqdn) === ip) {
            return;
        }
        const zoneId = await resolveCloudflareZoneId();
        const cfHeaders = {
            Authorization: `Bearer ${cfApiToken}`,
            "Content-Type": "application/json"
        };

        const listResp = await fetchImpl(
            `https://api.cloudflare.com/client/v4/zones/${encodeURIComponent(zoneId)}/dns_records?name=${encodeURIComponent(fqdn)}`,
            { headers: cfHeaders }
        );
        const listData = await listResp.json();
        if (!listData || !listData.success) {
            throw new Error("Error al consultar registros DNS en Cloudflare");
        }

        const records = Array.isArray(listData.result) ? listData.result : [];
        let existingA = null;
        for (const rec of records) {
            if (rec.type === "AAAA") {
                await fetchImpl(
                    `https://api.cloudflare.com/client/v4/zones/${encodeURIComponent(zoneId)}/dns_records/${encodeURIComponent(rec.id)}`,
                    { method: "DELETE", headers: cfHeaders }
                );
            } else if (rec.type === "A" && !existingA) {
                existingA = rec;
            }
        }

        if (existingA && existingA.content === ip && existingA.proxied === false) {
            dnsCache.set(fqdn, ip);
            return;
        }

        const writeUrl = existingA
            ? `https://api.cloudflare.com/client/v4/zones/${encodeURIComponent(zoneId)}/dns_records/${encodeURIComponent(existingA.id)}`
            : `https://api.cloudflare.com/client/v4/zones/${encodeURIComponent(zoneId)}/dns_records`;
        const writeResp = await fetchImpl(writeUrl, {
            method: existingA ? "PUT" : "POST",
            headers: cfHeaders,
            body: JSON.stringify({
                type: "A",
                name: fqdn,
                content: ip,
                ttl: 60,
                proxied: false
            })
        });
        const writeData = await writeResp.json();
        if (!writeData || !writeData.success) {
            const msg = writeData && writeData.errors && writeData.errors[0] && writeData.errors[0].message;
            throw new Error(msg || "No se pudo actualizar el registro A en Cloudflare");
        }
        dnsCache.set(fqdn, ip);
    }

    function readWildcardCertBundle() {
        const fullchainPath = path.join(localCertDir, "fullchain.pem");
        const privkeyPath = path.join(localCertDir, "privkey.pem");
        if (!fs.existsSync(fullchainPath) || !fs.existsSync(privkeyPath)) {
            return null;
        }
        const fullchainPem = fs.readFileSync(fullchainPath, "utf8");
        const privkeyPem = fs.readFileSync(privkeyPath, "utf8");
        let expiresAtMs = 0;
        try {
            const x509 = new crypto.X509Certificate(fullchainPem);
            const parsedMs = Date.parse(x509.validTo);
            if (!Number.isNaN(parsedMs)) {
                expiresAtMs = parsedMs;
            }
        } catch {
            // Leave 0 if non-standard PEM metadata
        }
        return {
            domain: localBaseDomain ? `*.${localBaseDomain}` : "",
            expiresAtMs,
            fullchainPem,
            privkeyPem
        };
    }

    function authenticateManagedApiRequest(req) {
        if (!relayToken) {
            return { ok: false, status: 503, error: "RELAY_TOKEN no configurado" };
        }
        if (!timingSafeEqualStr(extractBearerToken(req), relayToken)) {
            return { ok: false, status: 401, error: "Unauthorized" };
        }
        const roomId = (req.headers["x-tesla-room-id"] || "").toString().trim();
        const roomSecret = (req.headers["x-tesla-room-secret"] || "").toString().trim();
        const pinned = verifyAndPinRoom(roomId, roomSecret);
        if (!pinned.ok) {
            return pinned;
        }
        return { ok: true, roomId };
    }

    async function handlePhoneControl(roomId, payloadBuffer) {
        let msg;
        try {
            msg = JSON.parse(payloadBuffer.toString("utf8"));
        } catch {
            return;
        }
        if (!msg || typeof msg.type !== "string") return;

        switch (msg.type) {
            case "open_pair_window":
            case "rotate_code":
                openPairWindow(roomId);
                break;
            case "close_pair_window":
                closePairWindow(roomId, true);
                break;
            case "local_hint": {
                const lr = getLiveRoom(roomId);
                const rawUrl = typeof msg.httpsUrl === "string" ? msg.httpsUrl.trim() : "";
                const rawToken = typeof msg.token === "string" ? msg.token.trim() : "";
                let nextHint = null;
                if (rawUrl && rawToken && rawUrl.length <= 160 && LOCAL_TOKEN_RE.test(rawToken)) {
                    try {
                        const parsed = new URL(rawUrl);
                        if (parsed.protocol === "https:") {
                            nextHint = {
                                httpsUrl: parsed.origin,
                                token: rawToken,
                                autoSwitch: msg.autoSwitch !== false
                            };
                        }
                    } catch {
                        nextHint = null;
                    }
                }
                const prev = lr.localHint;
                const unchanged = prev === nextHint || (
                    prev !== null &&
                    nextHint !== null &&
                    prev.httpsUrl === nextHint.httpsUrl &&
                    prev.token === nextHint.token &&
                    prev.autoSwitch === nextHint.autoSwitch
                );
                if (!unchanged) {
                    lr.localHint = nextHint;
                    broadcastLocalHintUpdate(roomId);
                }
                break;
            }
            case "list_devices":
                pushDevicesToPhone(roomId);
                break;
            case "revoke_device": {
                const deviceId = typeof msg.deviceId === "string" ? msg.deviceId : "";
                const roomState = persisted.rooms[roomId];
                if (roomState && roomState.devices && roomState.devices[deviceId]) {
                    delete roomState.devices[deviceId];
                    saveState();
                    closeDeviceSockets(roomId, deviceId);
                    notifyPhoneClientsChanged(roomId, false);
                }
                pushDevicesToPhone(roomId);
                break;
            }
            case "revoke_all_devices": {
                const roomState = persisted.rooms[roomId];
                if (roomState && roomState.devices) {
                    const ids = Object.keys(roomState.devices);
                    roomState.devices = {};
                    saveState();
                    for (const id of ids) closeDeviceSockets(roomId, id);
                    notifyPhoneClientsChanged(roomId, false);
                }
                pushDevicesToPhone(roomId);
                break;
            }
            default:
                break;
        }
    }

    function handleRelayMessage(roomId, role, opcode, payloadBuffer) {
        if (role === "phone") {
            if (payloadBuffer.length < 1) return;
            const channel = payloadBuffer[0];
            const payload = payloadBuffer.subarray(1);
            switch (channel) {
                case CH_VIDEO_BINARY:
                    broadcastRole(roomId, "video", true, payload);
                    break;
                case CH_VIDEO_TEXT:
                    broadcastRole(roomId, "video", false, payload.toString("utf8"));
                    break;
                case CH_AUDIO_BINARY:
                    broadcastRole(roomId, "audio", true, payload);
                    break;
                case CH_INPUT_TEXT:
                    broadcastRole(roomId, "input", false, payload.toString("utf8"));
                    break;
                case CH_CONTROL_JSON:
                    void handlePhoneControl(roomId, payload);
                    break;
                default:
                    break;
            }
            return;
        }

        if (role === "input") {
            const channel = opcode === 0x01 ? CH_INPUT_TEXT : CH_INPUT_BINARY;
            const frame = prefixFrame(channel, payloadBuffer);
            broadcastRole(roomId, "phone", true, frame);
        }
    }

    function attachWebSocketClient(socket, head, { roomId, role, deviceId = null }) {
        socket.setNoDelay(true);
        socket.setKeepAlive(true, 15000);

        const lr = getLiveRoom(roomId);
        const client = {
            roomId,
            role,
            deviceId,
            socket,
            closed: false,
            lastActivityAt: Date.now(),
            cleanup: null,
            rxBuffer: head && head.length ? Buffer.from(head) : Buffer.alloc(0),
            fragOpcode: null,
            fragChunks: [],
            fragTotalLen: 0
        };

        if (role === "phone") {
            for (const existing of [...lr.phone]) {
                lr.phone.delete(existing);
                closeWsClient(existing, 1000, "Replaced by newer phone connection");
            }
            lr.phone.add(client);
            lr.localHint = null;
            closePairWindow(roomId, false);
            sendWsBinary(client, controlFrame({ type: "clients", ...getCounts(roomId) }));
            pushDevicesToPhone(roomId);
            sendToPhone(roomId, { type: "pair_window", code: null, expiresAt: 0 });
        } else {
            lr[role].add(client);
            touchDevice(roomId, deviceId);
            notifyPhoneClientsChanged(roomId, role === "video");
        }

        let cleanedUp = false;
        const cleanup = () => {
            if (cleanedUp) return;
            cleanedUp = true;
            client.closed = true;
            const removed = lr[role].delete(client);
            if (!removed) return;
            if (role === "phone") {
                if (lr.phone.size === 0) {
                    lr.localHint = null;
                    broadcastLocalHintUpdate(roomId);
                    closePairWindow(roomId, false);
                }
            } else {
                notifyPhoneClientsChanged(roomId, false);
            }
        };
        client.cleanup = cleanup;

        const processBuffer = () => {
            while (client.rxBuffer.length >= 2 && !client.closed) {
                const b0 = client.rxBuffer[0];
                const b1 = client.rxBuffer[1];
                const fin = (b0 & 0x80) !== 0;
                const opcode = b0 & 0x0f;
                const masked = (b1 & 0x80) !== 0;
                let payloadLen = b1 & 0x7f;
                let offset = 2;

                if (payloadLen === 126) {
                    if (client.rxBuffer.length < 4) return;
                    payloadLen = client.rxBuffer.readUInt16BE(2);
                    offset = 4;
                } else if (payloadLen === 127) {
                    if (client.rxBuffer.length < 10) return;
                    const bigLen = client.rxBuffer.readBigUInt64BE(2);
                    if (bigLen > BigInt(MAX_WS_FRAME_BYTES)) {
                        closeWsClient(client, 1009, "Frame too large");
                        cleanup();
                        return;
                    }
                    payloadLen = Number(bigLen);
                    offset = 10;
                }

                if (payloadLen > MAX_WS_FRAME_BYTES) {
                    closeWsClient(client, 1009, "Frame too large");
                    cleanup();
                    return;
                }

                const maskLen = masked ? 4 : 0;
                const frameTotal = offset + maskLen + payloadLen;
                if (client.rxBuffer.length < frameTotal) return;

                let payload = client.rxBuffer.subarray(offset + maskLen, frameTotal);
                if (masked) {
                    const mask = client.rxBuffer.subarray(offset, offset + 4);
                    const unmasked = Buffer.allocUnsafe(payloadLen);
                    for (let i = 0; i < payloadLen; i++) {
                        unmasked[i] = payload[i] ^ mask[i & 3];
                    }
                    payload = unmasked;
                } else {
                    payload = Buffer.from(payload);
                }

                client.rxBuffer = client.rxBuffer.subarray(frameTotal);

                if (opcode === 0x08) {
                    closeWsClient(client, 1000, "");
                    cleanup();
                    return;
                }
                if (opcode === 0x09) {
                    try {
                        socket.write(encodeWsFrame(0x0a, payload));
                    } catch {
                        cleanup();
                        return;
                    }
                    continue;
                }
                if (opcode === 0x0a) {
                    continue;
                }

                if (opcode === 0x01 || opcode === 0x02) {
                    if (fin) {
                        handleRelayMessage(roomId, role, opcode, payload);
                    } else {
                        client.fragOpcode = opcode;
                        client.fragChunks = [payload];
                        client.fragTotalLen = payload.length;
                    }
                } else if (opcode === 0x00 && client.fragOpcode !== null) {
                    client.fragTotalLen += payload.length;
                    if (client.fragTotalLen > MAX_WS_FRAME_BYTES) {
                        closeWsClient(client, 1009, "Fragmented frame too large");
                        cleanup();
                        return;
                    }
                    client.fragChunks.push(payload);
                    if (fin) {
                        const assembled = Buffer.concat(client.fragChunks, client.fragTotalLen);
                        const finalOpcode = client.fragOpcode;
                        client.fragOpcode = null;
                        client.fragChunks = [];
                        client.fragTotalLen = 0;
                        handleRelayMessage(roomId, role, finalOpcode, assembled);
                    }
                }
            }
        };

        socket.on("data", (chunk) => {
            client.lastActivityAt = Date.now();
            client.rxBuffer = client.rxBuffer.length ? Buffer.concat([client.rxBuffer, chunk]) : chunk;
            processBuffer();
        });
        socket.on("close", cleanup);
        socket.on("end", cleanup);
        socket.on("error", cleanup);

        if (client.rxBuffer.length > 0) {
            processBuffer();
        }
    }

    const server = http.createServer(async (req, res) => {
        const reqUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
        const pathname = reqUrl.pathname;
        const cleanPathname = pathname.length > 1 ? pathname.replace(/\/+$/, "") : pathname;

        if (pathname === "/robots.txt" && (req.method === "GET" || req.method === "HEAD")) {
            res.writeHead(200, {
                "Content-Type": "text/plain; charset=utf-8",
                "Cache-Control": "no-store",
                "X-Robots-Tag": "noindex, nofollow"
            });
            res.end(req.method === "HEAD" ? undefined : "User-agent: *\nDisallow: /\n");
            return;
        }

        if (pathname === "/api/health") {
            res.writeHead(200, {
                "Content-Type": "text/plain; charset=utf-8",
                "Cache-Control": "no-store",
                "X-Robots-Tag": "noindex, nofollow"
            });
            res.end("ok");
            return;
        }

        try {
            if (
                viewerSecretPathname &&
                (req.method === "GET" || req.method === "HEAD") &&
                timingSafeEqualStr(cleanPathname, viewerSecretPathname)
            ) {
                const isSecure = isRequestHttps(req);
                res.writeHead(302, {
                    Location: "/?pair=1",
                    "Cache-Control": "no-store",
                    "X-Robots-Tag": "noindex, nofollow",
                    "Referrer-Policy": "no-referrer",
                    "Set-Cookie": buildCookie(GATE_COOKIE, expectedGateToken, GATE_COOKIE_MAX_AGE_S, isSecure, "Lax")
                });
                res.end();
                return;
            }

            if (pathname === "/api/session") {
                const isSecure = isRequestHttps(req);
                const rawEntries = parseDeviceCookies(req);
                const validEntries = getValidDeviceEntries(req);
                if (viewerSecretPathname && validEntries.length === 0 && !hasValidGateCookie(req)) {
                    const extraHeaders = rawEntries.length > 0
                        ? { "Set-Cookie": buildCookie(DEVICE_COOKIE, "", 0, isSecure) }
                        : {};
                    sendNotFound(res, extraHeaders);
                    return;
                }
                if (validEntries.length === 0) {
                    const extraHeaders = rawEntries.length > 0
                        ? { "Set-Cookie": buildCookie(DEVICE_COOKIE, "", 0, isSecure) }
                        : {};
                    sendJson(res, { state: "unpaired" }, 200, extraHeaders);
                    return;
                }
                const preferredRoomId = (reqUrl.searchParams.get("room") || "").trim();
                const selected = selectActiveDeviceEntry(validEntries, preferredRoomId);
                const lr = liveRooms.get(selected.roomId);
                const online = isPhoneOnline(selected.roomId);
                const pairedRooms = validEntries.map((e) => e.roomId);
                const onlineRooms = validEntries
                    .filter((e) => isPhoneOnline(e.roomId))
                    .map((e) => e.roomId);
                const extraHeaders = rawEntries.length !== validEntries.length
                    ? {
                        "Set-Cookie": buildCookie(
                            DEVICE_COOKIE,
                            serializeDeviceCookies(validEntries),
                            DEVICE_COOKIE_MAX_AGE_S,
                            isSecure
                        )
                    }
                    : {};
                sendJson(
                    res,
                    {
                        state: "authorized",
                        phoneOnline: online,
                        activeRoomId: selected.roomId,
                        pairedRooms,
                        onlineRooms,
                        localHint: online && lr ? lr.localHint : null
                    },
                    200,
                    extraHeaders
                );
                return;
            }

            if (pathname === "/api/pair/code") {
                if (viewerSecretPathname && !canAccessViewerUi(req)) {
                    sendNotFound(res);
                    return;
                }
                if (req.method !== "POST") {
                    sendJson(res, { error: "method" }, 405);
                    return;
                }
                if (!isSameOrigin(req)) {
                    sendJson(res, { error: "origin" }, 403);
                    return;
                }
                const ip = getClientIp(req);
                if (isRateLimited(`codefail:${ip}`, RL_CODE_FAIL) || isRateLimited("codefail:global", RL_CODE_GLOBAL_FAIL)) {
                    sendJson(res, { state: "rate_limited" }, 429);
                    return;
                }
                const body = await readJsonBody(req);
                const code = typeof body?.code === "string" ? body.code.replace(/\D/g, "") : "";
                const granted = redeemPairCode(
                    code,
                    describeBrowser(req.headers["user-agent"]),
                    describeLocation(req)
                );
                if (!granted.ok) {
                    consumeRate(`codefail:${ip}`, RL_CODE_FAIL);
                    consumeRate("codefail:global", RL_CODE_GLOBAL_FAIL);
                    sendJson(res, { state: "invalid" }, 400);
                    return;
                }
                const isSecure = isRequestHttps(req);
                const existingValid = getValidDeviceEntries(req).filter((e) => e.roomId !== granted.roomId);
                const merged = [
                    ...existingValid,
                    { roomId: granted.roomId, deviceId: granted.deviceId, deviceKey: granted.deviceKey }
                ].slice(-MAX_PAIRED_ROOMS_IN_COOKIE);
                const deviceCookie = buildCookie(
                    DEVICE_COOKIE,
                    serializeDeviceCookies(merged),
                    DEVICE_COOKIE_MAX_AGE_S,
                    isSecure
                );
                const setCookieHeader = viewerSecretPathname
                    ? [deviceCookie, buildCookie(GATE_COOKIE, "", 0, isSecure, "Lax")]
                    : deviceCookie;
                sendJson(
                    res,
                    { state: "authorized", activeRoomId: granted.roomId, pairedCount: merged.length },
                    200,
                    { "Set-Cookie": setCookieHeader }
                );
                return;
            }

            if (pathname === "/api/local/dns") {
                if (req.method !== "POST") {
                    sendJson(res, { ok: false, error: "method" }, 405);
                    return;
                }
                const auth = authenticateManagedApiRequest(req);
                if (!auth.ok) {
                    sendJson(res, { ok: false, error: auth.error }, auth.status);
                    return;
                }
                if (!localBaseDomain || !DOMAIN_RE.test(localBaseDomain) || !cfApiToken) {
                    sendJson(
                        res,
                        { ok: false, error: "Servidor sin LOCAL_BASE_DOMAIN o CF_API_TOKEN configurado" },
                        503
                    );
                    return;
                }
                const body = await readJsonBody(req);
                const carrierIp = typeof body?.ip === "string" ? body.ip.trim() : "";
                if (!isRoutableCarrierIpv4(carrierIp)) {
                    sendJson(res, { ok: false, error: "IP móvil IPv4 inválida o privada" }, 400);
                    return;
                }
                const fqdn = computeSubdomainForRoom(auth.roomId, localBaseDomain);
                await upsertCloudflareDnsRecord(fqdn, carrierIp);
                const certAvailable = Boolean(readWildcardCertBundle());
                sendJson(res, { ok: true, domain: fqdn, ip: carrierIp, certAvailable });
                return;
            }

            if (pathname === "/api/local/cert") {
                if (req.method !== "GET") {
                    sendJson(res, { ok: false, error: "method" }, 405);
                    return;
                }
                const auth = authenticateManagedApiRequest(req);
                if (!auth.ok) {
                    sendJson(res, { ok: false, error: auth.error }, auth.status);
                    return;
                }
                const bundle = readWildcardCertBundle();
                if (!bundle) {
                    sendJson(res, { ok: false, error: "cert_not_ready" }, 404);
                    return;
                }
                sendJson(res, { ok: true, ...bundle });
                return;
            }

            if (pathname.startsWith("/api/") || pathname.startsWith("/relay/") || pathname.startsWith("/ws/")) {
                sendJson(res, { error: "not_found" }, 404);
                return;
            }
        } catch (err) {
            console.error("[ERROR] API route failed:", err && err.stack ? err.stack : err);
            sendJson(res, { ok: false, error: err && err.message ? err.message : "internal" }, 500);
            return;
        }

        if (viewerSecretPathname && !canAccessViewerUi(req)) {
            const isSecure = isRequestHttps(req);
            const hasStaleCookie = parseDeviceCookies(req).length > 0;
            const extraHeaders = hasStaleCookie
                ? { "Set-Cookie": buildCookie(DEVICE_COOKIE, "", 0, isSecure) }
                : {};
            sendNotFound(res, extraHeaders);
            return;
        }

        const relativePath = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
        const resolvedPath = path.resolve(webDir, relativePath);
        if (!resolvedPath.startsWith(webDir + path.sep) && resolvedPath !== path.join(webDir, "index.html")) {
            res.writeHead(403, { "Content-Type": "text/plain; charset=utf-8" });
            res.end("Forbidden");
            return;
        }

        fs.readFile(resolvedPath, (err, data) => {
            if (err) {
                res.writeHead(err.code === "ENOENT" ? 404 : 500, {
                    "Content-Type": "text/plain; charset=utf-8",
                    "X-Robots-Tag": "noindex, nofollow"
                });
                res.end(err.code === "ENOENT" ? "Not found" : "Internal error");
                return;
            }
            const ext = path.extname(resolvedPath).toLowerCase();
            const headers = {
                "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
                "Cache-Control": "no-store, no-cache, must-revalidate",
                "X-Content-Type-Options": "nosniff",
                "X-Robots-Tag": "noindex, nofollow",
                "Referrer-Policy": "no-referrer"
            };
            if (ext === ".html") {
                headers["X-Frame-Options"] = "DENY";
                headers["Content-Security-Policy"] = "frame-ancestors 'none'; base-uri 'none'; object-src 'none'";
            }
            res.writeHead(200, headers);
            res.end(data);
        });
    });

    server.on("upgrade", (req, socket, head) => {
        const reqUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
        const pathname = reqUrl.pathname;
        const wsKey = req.headers["sec-websocket-key"];
        if (!wsKey || (req.headers.upgrade || "").toLowerCase() !== "websocket") {
            rejectUpgrade(socket, 400, "Bad Request");
            return;
        }

        let upgradeAuth;
        if (pathname === "/relay/phone") {
            if (!relayToken) {
                rejectUpgrade(socket, 503, "RELAY_TOKEN Not Configured");
                return;
            }
            if (!timingSafeEqualStr(extractBearerToken(req), relayToken)) {
                rejectUpgrade(socket, 401, "Unauthorized");
                return;
            }
            const roomId = (reqUrl.searchParams.get("room") || "").trim();
            const roomSecret = (req.headers["x-tesla-room-secret"] || "").toString().trim();
            const pinned = verifyAndPinRoom(roomId, roomSecret);
            if (!pinned.ok) {
                rejectUpgrade(socket, pinned.status === 400 ? 426 : pinned.status, pinned.error);
                return;
            }
            upgradeAuth = { roomId, role: "phone" };
        } else {
            const role = { "/ws/video": "video", "/ws/audio": "audio", "/ws/input": "input" }[pathname];
            if (!role) {
                rejectUpgrade(socket, 404, "Not Found");
                return;
            }
            if (!isSameOrigin(req)) {
                rejectUpgrade(socket, 403, "Forbidden origin");
                return;
            }
            const validEntries = getValidDeviceEntries(req);
            const preferredRoomId = (reqUrl.searchParams.get("room") || "").trim();
            const dev = selectActiveDeviceEntry(validEntries, preferredRoomId);
            if (!dev) {
                rejectUpgrade(socket, 401, "Unauthorized");
                return;
            }
            upgradeAuth = { roomId: dev.roomId, role, deviceId: dev.deviceId };
        }

        const accept = crypto
            .createHash("sha1")
            .update(String(wsKey).trim() + WS_GUID)
            .digest("base64");

        socket.write(
            "HTTP/1.1 101 Switching Protocols\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                `Sec-WebSocket-Accept: ${accept}\r\n` +
                "\r\n"
        );
        attachWebSocketClient(socket, head, upgradeAuth);
    });

    const cleanupTimer = setInterval(() => {
        const now = Date.now();
        for (const [code, info] of pairCodes.entries()) {
            if (now > info.expiresAt) {
                pairCodes.delete(code);
                if (roomActiveCode.get(info.roomId) === code) {
                    roomActiveCode.delete(info.roomId);
                }
            }
        }
        for (const [key, entry] of rateCounters.entries()) {
            if (now - entry.start > 60 * 60_000) {
                rateCounters.delete(key);
            }
        }
    }, 5 * 60_000);
    cleanupTimer.unref();

    const wsKeepaliveTimer = setInterval(() => {
        const now = Date.now();
        const pingFrame = encodeWsFrame(0x09, Buffer.alloc(0));
        for (const lr of liveRooms.values()) {
            for (const set of [lr.phone, lr.video, lr.audio, lr.input]) {
                for (const c of [...set]) {
                    if (c.closed) continue;
                    if (now - c.lastActivityAt > WS_PONG_TIMEOUT_MS) {
                        closeWsClient(c, 1001, "Ping timeout");
                        if (typeof c.cleanup === "function") c.cleanup();
                        continue;
                    }
                    try {
                        if (c.socket.writable) {
                            c.socket.write(pingFrame);
                        }
                    } catch {
                        if (typeof c.cleanup === "function") c.cleanup();
                    }
                }
            }
        }
    }, WS_PING_INTERVAL_MS);
    wsKeepaliveTimer.unref();

    function start() {
        return new Promise((resolve, reject) => {
            server.once("error", reject);
            server.listen(port, host, () => {
                server.removeListener("error", reject);
                resolve(server);
            });
        });
    }

    function stop() {
        clearInterval(cleanupTimer);
        clearInterval(wsKeepaliveTimer);
        for (const lr of liveRooms.values()) {
            for (const set of [lr.phone, lr.video, lr.audio, lr.input]) {
                for (const c of set) closeWsClient(c, 1001, "Server shutting down");
            }
        }
        return new Promise((resolve) => server.close(() => resolve()));
    }

    return {
        server,
        start,
        stop,
        computeSubdomainForRoom: (roomId) => computeSubdomainForRoom(roomId, localBaseDomain)
    };
}

if (require.main === module) {
    const hub = createHubServer();
    hub.start()
        .then(() => {
            const addr = hub.server.address();
            console.log(`Tesla AA Docker Hub escuchando en http://${addr.address}:${addr.port}`);
        })
        .catch((err) => {
            console.error("No se pudo iniciar Tesla AA Docker Hub:", err);
            process.exit(1);
        });

    const shutdown = () => {
        void hub.stop().then(() => process.exit(0));
    };
    process.on("SIGTERM", shutdown);
    process.on("SIGINT", shutdown);
}

module.exports = {
    createHubServer,
    isRoutableCarrierIpv4,
    computeSubdomainForRoom
};
