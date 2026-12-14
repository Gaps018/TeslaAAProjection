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

const PORT = Number.parseInt(process.env.PORT || "8787", 10);
const HOST = process.env.HOST || "0.0.0.0";
const RELAY_TOKEN = (process.env.RELAY_TOKEN || "").trim();
const VIEWER_PIN = (process.env.VIEWER_PIN || "").trim();
const WEB_DIR = path.resolve(process.env.WEB_DIR || path.join(__dirname, "../../app/src/main/assets/web"));

const MAX_WS_FRAME_BYTES = 8 * 1024 * 1024;
const WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

const MIME_TYPES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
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

function extractBearerOrQueryToken(req, url) {
    const auth = req.headers.authorization || "";
    if (auth.toLowerCase().startsWith("bearer ")) {
        return auth.slice(7).trim();
    }
    return (url.searchParams.get("token") || "").trim();
}

function checkViewerAuthorization(req, url) {
    if (!VIEWER_PIN) {
        return { authorized: true, shouldSetCookie: false };
    }
    const queryKey = (url.searchParams.get("k") || url.searchParams.get("token") || "").trim();
    if (queryKey && timingSafeEqualStr(queryKey, VIEWER_PIN)) {
        return { authorized: true, shouldSetCookie: true, pin: VIEWER_PIN };
    }
    const cookies = parseCookies(req.headers.cookie);
    const cookieKey = (cookies.tesla_aa_key || "").trim();
    if (cookieKey && timingSafeEqualStr(cookieKey, VIEWER_PIN)) {
        return { authorized: true, shouldSetCookie: false };
    }
    return { authorized: false, shouldSetCookie: false };
}

function isRequestHttps(req) {
    const proto = (req.headers["x-forwarded-proto"] || "").toString().toLowerCase();
    return Boolean(req.socket && req.socket.encrypted) || proto === "https";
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
        // Ignore broken sockets; close listener handles cleanup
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

function prefixFrame(channelByte, payloadBuffer) {
    const out = Buffer.allocUnsafe(1 + payloadBuffer.length);
    out[0] = channelByte;
    payloadBuffer.copy(out, 1);
    return out;
}

const room = {
    phone: new Set(),
    video: new Set(),
    audio: new Set(),
    input: new Set()
};

function notifyPhoneClientsChanged(videoJoined = false) {
    const countsMsg = JSON.stringify({
        type: "clients",
        video: room.video.size,
        audio: room.audio.size,
        input: room.input.size
    });
    const countsFrame = prefixFrame(CH_CONTROL_JSON, Buffer.from(countsMsg, "utf8"));
    for (const p of room.phone) {
        sendWsBinary(p, countsFrame);
    }

    if (videoJoined) {
        const joinedMsg = JSON.stringify({
            type: "viewer_joined",
            video: room.video.size,
            audio: room.audio.size,
            input: room.input.size
        });
        const joinedFrame = prefixFrame(CH_CONTROL_JSON, Buffer.from(joinedMsg, "utf8"));
        for (const p of room.phone) {
            sendWsBinary(p, joinedFrame);
        }
    }
}

function handleRelayMessage(role, opcode, payloadBuffer) {
    if (role === "phone") {
        if (payloadBuffer.length < 1) return;
        const channel = payloadBuffer[0];
        const payload = payloadBuffer.subarray(1);
        switch (channel) {
            case CH_VIDEO_BINARY:
                for (const v of room.video) sendWsBinary(v, payload);
                break;
            case CH_VIDEO_TEXT: {
                const text = payload.toString("utf8");
                for (const v of room.video) sendWsText(v, text);
                break;
            }
            case CH_AUDIO_BINARY:
                for (const a of room.audio) sendWsBinary(a, payload);
                break;
            case CH_INPUT_TEXT: {
                const text = payload.toString("utf8");
                for (const i of room.input) sendWsText(i, text);
                break;
            }
            default:
                break;
        }
        return;
    }

    if (role === "input") {
        const channel = opcode === 0x01 ? CH_INPUT_TEXT : CH_INPUT_BINARY;
        const frame = prefixFrame(channel, payloadBuffer);
        for (const p of room.phone) {
            sendWsBinary(p, frame);
        }
    }
}

function attachWebSocketClient(socket, head, role) {
    socket.setNoDelay(true);
    socket.setKeepAlive(true, 15000);

    const client = {
        role,
        socket,
        closed: false,
        rxBuffer: head && head.length ? Buffer.from(head) : Buffer.alloc(0),
        fragOpcode: null,
        fragChunks: [],
        fragTotalLen: 0
    };

    if (role === "phone") {
        for (const existing of [...room.phone]) {
            room.phone.delete(existing);
            closeWsClient(existing, 1000, "Replaced by newer phone connection");
        }
        room.phone.add(client);
        const countsFrame = prefixFrame(
            CH_CONTROL_JSON,
            Buffer.from(
                JSON.stringify({
                    type: "clients",
                    video: room.video.size,
                    audio: room.audio.size,
                    input: room.input.size
                }),
                "utf8"
            )
        );
        sendWsBinary(client, countsFrame);
    } else {
        room[role].add(client);
        notifyPhoneClientsChanged(role === "video");
    }

    let cleanedUp = false;
    const cleanup = () => {
        if (cleanedUp) return;
        cleanedUp = true;
        client.closed = true;
        const removed = room[role].delete(client);
        if (removed && role !== "phone") {
            notifyPhoneClientsChanged(false);
        }
    };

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

            // Control frames (Close, Ping, Pong) can appear between fragments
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
                    handleRelayMessage(role, opcode, payload);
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
                    handleRelayMessage(role, finalOpcode, assembled);
                }
            }
        }
    };

    socket.on("data", (chunk) => {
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

function rejectUpgrade(socket, statusCode, statusText) {
    try {
        socket.end(
            `HTTP/1.1 ${statusCode} ${statusText}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`
        );
    } catch {
        socket.destroy();
    }
}

const server = http.createServer((req, res) => {
    const reqUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
    const pathname = reqUrl.pathname;

    if (pathname === "/api/health") {
        res.writeHead(200, {
            "Content-Type": "text/plain; charset=utf-8",
            "Cache-Control": "no-store"
        });
        res.end("ok");
        return;
    }

    const isEntryPage = pathname === "/" || pathname === "/index.html";
    const viewerAuth = isEntryPage ? checkViewerAuthorization(req, reqUrl) : { authorized: true };
    if (isEntryPage && !viewerAuth.authorized) {
        res.writeHead(401, { "Content-Type": "text/html; charset=utf-8" });
        res.end(
            "<!DOCTYPE html><html lang='es'><body style='font-family:sans-serif;background:#0b111a;color:#e6edf3;display:grid;place-items:center;height:100vh;margin:0'><div style='text-align:center;max-width:420px;padding:24px'><h2>Acceso restringido</h2><p>Abre la URL con tu parámetro PIN <code>?k=TU_PIN</code> desde la app Tesla AA.</p></div></body></html>"
        );
        return;
    }

    const relativePath = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
    const resolvedPath = path.resolve(WEB_DIR, relativePath);
    if (!resolvedPath.startsWith(WEB_DIR + path.sep) && resolvedPath !== path.join(WEB_DIR, "index.html")) {
        res.writeHead(403, { "Content-Type": "text/plain; charset=utf-8" });
        res.end("Forbidden");
        return;
    }

    fs.readFile(resolvedPath, (err, data) => {
        if (err) {
            res.writeHead(err.code === "ENOENT" ? 404 : 500, {
                "Content-Type": "text/plain; charset=utf-8"
            });
            res.end(err.code === "ENOENT" ? "Not found" : "Internal error");
            return;
        }
        const ext = path.extname(resolvedPath).toLowerCase();
        const headers = {
            "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
            "Cache-Control": "no-store, no-cache, must-revalidate"
        };
        if (viewerAuth.shouldSetCookie && viewerAuth.pin) {
            const secureAttr = isRequestHttps(req) ? "; Secure" : "";
            headers["Set-Cookie"] =
                `tesla_aa_key=${encodeURIComponent(viewerAuth.pin)}; HttpOnly${secureAttr}; SameSite=Lax; Path=/; Max-Age=2592000`;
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

    let role = null;
    if (pathname === "/relay/phone") {
        if (!RELAY_TOKEN) {
            rejectUpgrade(socket, 503, "RELAY_TOKEN Not Configured");
            return;
        }
        const provided = extractBearerOrQueryToken(req, reqUrl);
        if (!timingSafeEqualStr(provided, RELAY_TOKEN)) {
            rejectUpgrade(socket, 401, "Unauthorized");
            return;
        }
        role = "phone";
    } else if (pathname === "/ws/video") {
        role = "video";
    } else if (pathname === "/ws/audio") {
        role = "audio";
    } else if (pathname === "/ws/input") {
        role = "input";
    } else {
        rejectUpgrade(socket, 404, "Not Found");
        return;
    }

    if (role !== "phone") {
        const viewerAuth = checkViewerAuthorization(req, reqUrl);
        if (!viewerAuth.authorized) {
            rejectUpgrade(socket, 401, "Unauthorized");
            return;
        }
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

    attachWebSocketClient(socket, head, role);
});

server.listen(PORT, HOST, () => {
    console.log(`Tesla AA Node Relay escuchando en http://${HOST}:${PORT}`);
    console.log(`Web assets desde: ${WEB_DIR}`);
    if (!RELAY_TOKEN) {
        console.warn("[AVISO] RELAY_TOKEN no está definido: /relay/phone devolverá 503 hasta configurarlo.");
    }
    if (VIEWER_PIN) {
        console.log("Protección PIN del navegador activa (?k=...)");
    }
});
