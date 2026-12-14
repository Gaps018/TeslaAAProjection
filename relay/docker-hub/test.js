"use strict";

const assert = require("assert");
const crypto = require("crypto");
const fs = require("fs");
const net = require("net");
const os = require("os");
const path = require("path");
const { execFileSync } = require("child_process");
const { createHubServer, isRoutableCarrierIpv4, computeSubdomainForRoom } = require("./server");

async function main() {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "tesla-hub-test-"));
    const dataDir = path.join(tmpDir, "data");
    const webDir = path.join(tmpDir, "web");
    const certDir = path.join(tmpDir, "certs");
    fs.mkdirSync(dataDir, { recursive: true });
    fs.mkdirSync(webDir, { recursive: true });
    fs.mkdirSync(certDir, { recursive: true });
    fs.writeFileSync(path.join(webDir, "index.html"), "<html><body>OK</body></html>");

    // Generate self-signed cert in certDir so /api/local/cert can parse X.509 expiry cleanly
    execFileSync("openssl", [
        "req", "-x509", "-newkey", "rsa:2048", "-nodes",
        "-keyout", path.join(certDir, "privkey.pem"),
        "-out", path.join(certDir, "fullchain.pem"),
        "-days", "90",
        "-subj", "/CN=*.l.example.com"
    ], { stdio: "ignore" });

    const cfCalls = [];
    const mockCloudflareFetch = async (url, init = {}) => {
        cfCalls.push({ url, method: init.method || "GET", body: init.body ? JSON.parse(init.body) : null });
        if (url.includes("/zones?name=")) {
            return {
                json: async () => ({ success: true, result: [{ id: "zone123", name: "example.com" }] })
            };
        }
        if (url.includes("/dns_records?name=")) {
            return {
                json: async () => ({
                    success: true,
                    result: [{ id: "aaaa1", type: "AAAA", name: "x", content: "::1" }]
                })
            };
        }
        return {
            json: async () => ({ success: true, result: { id: "rec1" } })
        };
    };

    const hub = createHubServer({
        port: 0,
        host: "127.0.0.1",
        relayToken: "secret-hub-token-1234",
        publicOrigin: "https://tesla.example.com",
        localBaseDomain: "l.example.com",
        cfApiToken: "cf-server-token-xyz",
        localCertDir: certDir,
        dataDir,
        webDir,
        cloudflareFetch: mockCloudflareFetch
    });

    await hub.start();
    const { port } = hub.server.address();
    const baseUrl = `http://127.0.0.1:${port}`;

    try {
        // 1. Pure helpers
        assert.strictEqual(isRoutableCarrierIpv4("5.78.216.216"), true);
        assert.strictEqual(isRoutableCarrierIpv4("100.64.10.2"), true);
        assert.strictEqual(isRoutableCarrierIpv4("192.168.1.50"), false);
        assert.strictEqual(isRoutableCarrierIpv4("10.0.0.1"), false);
        assert.strictEqual(isRoutableCarrierIpv4("127.0.0.1"), false);
        assert.strictEqual(computeSubdomainForRoom("roomABCDEF12345678", "l.example.com").endsWith(".l.example.com"), true);

        // 2. Health & static security headers
        const healthResp = await fetch(`${baseUrl}/api/health`);
        assert.strictEqual(healthResp.status, 200);
        assert.strictEqual(await healthResp.text(), "ok");

        const indexResp = await fetch(`${baseUrl}/`);
        assert.strictEqual(indexResp.status, 200);
        assert.strictEqual(indexResp.headers.get("x-frame-options"), "DENY");
        assert.strictEqual(indexResp.headers.get("x-content-type-options"), "nosniff");

        // 3. Unpaired session
        const sessionResp = await fetch(`${baseUrl}/api/session`);
        assert.deepStrictEqual(await sessionResp.json(), { state: "unpaired" });

        // 4. Managed local DNS auth & validation
        const unauthDns = await fetch(`${baseUrl}/api/local/dns`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ ip: "5.78.216.216" })
        });
        assert.strictEqual(unauthDns.status, 401);

        const roomId = "RoomIdTest0123456789";
        const roomSecret = "RoomSecretTest0123456789abcdef012345";
        const privateIpDns = await fetch(`${baseUrl}/api/local/dns`, {
            method: "POST",
            headers: {
                "Content-Type": "application/json",
                Authorization: "Bearer secret-hub-token-1234",
                "X-Tesla-Room-Id": roomId,
                "X-Tesla-Room-Secret": roomSecret
            },
            body: JSON.stringify({ ip: "192.168.1.10" })
        });
        assert.strictEqual(privateIpDns.status, 400);

        const goodDns = await fetch(`${baseUrl}/api/local/dns`, {
            method: "POST",
            headers: {
                "Content-Type": "application/json",
                Authorization: "Bearer secret-hub-token-1234",
                "X-Tesla-Room-Id": roomId,
                "X-Tesla-Room-Secret": roomSecret
            },
            body: JSON.stringify({ ip: "5.78.216.216" })
        });
        assert.strictEqual(goodDns.status, 200);
        const dnsPayload = await goodDns.json();
        assert.strictEqual(dnsPayload.ok, true);
        assert.strictEqual(dnsPayload.ip, "5.78.216.216");
        assert.strictEqual(dnsPayload.certAvailable, true);
        assert.ok(dnsPayload.domain.startsWith("u-"));
        assert.ok(dnsPayload.domain.endsWith(".l.example.com"));
        assert.ok(cfCalls.some((c) => c.method === "DELETE" && c.url.includes("aaaa1")));
        assert.ok(cfCalls.some((c) => c.method === "POST" && c.body && c.body.content === "5.78.216.216" && c.body.proxied === false));

        // Wrong room secret must get 403 once room is pinned
        const wrongSecretDns = await fetch(`${baseUrl}/api/local/dns`, {
            method: "POST",
            headers: {
                "Content-Type": "application/json",
                Authorization: "Bearer secret-hub-token-1234",
                "X-Tesla-Room-Id": roomId,
                "X-Tesla-Room-Secret": "DifferentSecret0123456789abcdef01234"
            },
            body: JSON.stringify({ ip: "5.78.216.216" })
        });
        assert.strictEqual(wrongSecretDns.status, 403);

        // 5. Managed cert fetch
        const certResp = await fetch(`${baseUrl}/api/local/cert`, {
            headers: {
                Authorization: "Bearer secret-hub-token-1234",
                "X-Tesla-Room-Id": roomId,
                "X-Tesla-Room-Secret": roomSecret
            }
        });
        assert.strictEqual(certResp.status, 200);
        const certPayload = await certResp.json();
        assert.strictEqual(certPayload.ok, true);
        assert.strictEqual(certPayload.domain, "*.l.example.com");
        assert.ok(certPayload.expiresAtMs > Date.now());
        assert.ok(certPayload.fullchainPem.includes("BEGIN CERTIFICATE"));
        assert.ok(certPayload.privkeyPem.includes("BEGIN"));

        // 6. Stealth secret path, robots.txt, and ALLOWED_ROOM_ID lock
        const stealthDataDir = path.join(tmpDir, "stealth-data");
        fs.mkdirSync(stealthDataDir, { recursive: true });
        const allowedRoomId = "RoomAllowed0123456789";
        const allowedRoomSecret = "AllowedRoomSecret0123456789abcdef012";
        const seededDeviceId = "SeededDev0123456";
        const seededDeviceKey = "SeededDeviceKey0123456789abcdef0123456";
        fs.writeFileSync(
            path.join(stealthDataDir, "state.json"),
            JSON.stringify({
                rooms: {
                    [allowedRoomId]: {
                        secretHash: crypto.createHash("sha256").update(allowedRoomSecret, "utf8").digest("hex"),
                        devices: {
                            [seededDeviceId]: {
                                keyHash: crypto.createHash("sha256").update(seededDeviceKey, "utf8").digest("hex"),
                                label: "Navegador Tesla",
                                location: "Madrid, ES",
                                createdAt: Date.now(),
                                lastSeenAt: Date.now()
                            }
                        }
                    }
                }
            })
        );

        const stealthHub = createHubServer({
            port: 0,
            host: "127.0.0.1",
            relayToken: "secret-hub-token-1234",
            publicOrigin: "https://tesla.example.com",
            viewerSecretPath: "/g/mi-clave-94/",
            allowedRoomId,
            localBaseDomain: "l.example.com",
            cfApiToken: "cf-server-token-xyz",
            localCertDir: certDir,
            dataDir: stealthDataDir,
            webDir,
            cloudflareFetch: mockCloudflareFetch
        });

        await stealthHub.start();
        const stealthBase = `http://127.0.0.1:${stealthHub.server.address().port}`;
        try {
            const robotsResp = await fetch(`${stealthBase}/robots.txt`);
            assert.strictEqual(robotsResp.status, 200);
            assert.strictEqual(robotsResp.headers.get("x-robots-tag"), "noindex, nofollow");
            assert.ok((await robotsResp.text()).includes("Disallow: /"));

            for (const hiddenPath of ["/", "/index.html", "/api/session", "/app.js"]) {
                const resp = await fetch(`${stealthBase}${hiddenPath}`);
                assert.strictEqual(resp.status, 404, `Expected 404 for ${hiddenPath}`);
                assert.strictEqual(resp.headers.get("x-robots-tag"), "noindex, nofollow");
            }

            const hiddenPairResp = await fetch(`${stealthBase}/api/pair/code`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Origin: "https://tesla.example.com"
                },
                body: JSON.stringify({ code: "123456" })
            });
            assert.strictEqual(hiddenPairResp.status, 404);

            // Stale/wrong device cookie must also get 404 and clear cookie
            const staleCookieResp = await fetch(`${stealthBase}/`, {
                headers: {
                    Cookie: `tesla_aa_dev=${allowedRoomId}.${seededDeviceId}.WrongDeviceKey0123456789abcdef01234567`
                }
            });
            assert.strictEqual(staleCookieResp.status, 404);
            assert.ok((staleCookieResp.headers.get("set-cookie") || "").includes("Max-Age=0"));

            // Secret entry path sets short-lived gate cookie and redirects to /?pair=1
            const unlockResp = await fetch(`${stealthBase}/g/mi-clave-94`, { redirect: "manual" });
            assert.strictEqual(unlockResp.status, 302);
            assert.strictEqual(unlockResp.headers.get("location"), "/?pair=1");
            assert.strictEqual(unlockResp.headers.get("x-robots-tag"), "noindex, nofollow");
            const gateSetCookie = unlockResp.headers.get("set-cookie") || "";
            assert.ok(gateSetCookie.startsWith("tesla_aa_gate="));
            const gateCookiePair = gateSetCookie.split(";")[0];

            const unlockedRoot = await fetch(`${stealthBase}/`, {
                headers: { Cookie: gateCookiePair }
            });
            assert.strictEqual(unlockedRoot.status, 200);

            const unlockedSession = await fetch(`${stealthBase}/api/session`, {
                headers: { Cookie: gateCookiePair }
            });
            assert.strictEqual(unlockedSession.status, 200);
            assert.deepStrictEqual(await unlockedSession.json(), { state: "unpaired" });

            // Authorized car device cookie accesses / directly without needing secret URL again
            const validDeviceCookie = `tesla_aa_dev=${allowedRoomId}.${seededDeviceId}.${seededDeviceKey}`;
            const directCarRoot = await fetch(`${stealthBase}/`, {
                headers: { Cookie: validDeviceCookie }
            });
            assert.strictEqual(directCarRoot.status, 200);

            const directCarSession = await fetch(`${stealthBase}/api/session`, {
                headers: { Cookie: validDeviceCookie }
            });
            assert.strictEqual(directCarSession.status, 200);
            assert.deepStrictEqual(await directCarSession.json(), {
                state: "authorized",
                phoneOnline: false,
                activeRoomId: allowedRoomId,
                pairedRooms: [allowedRoomId],
                onlineRooms: [],
                localHint: null
            });

            // ALLOWED_ROOM_ID blocks other rooms even with valid RELAY_TOKEN
            const foreignRoomResp = await fetch(`${stealthBase}/api/local/dns`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Authorization: "Bearer secret-hub-token-1234",
                    "X-Tesla-Room-Id": "ForeignRoom0123456789",
                    "X-Tesla-Room-Secret": allowedRoomSecret
                },
                body: JSON.stringify({ ip: "5.78.216.216" })
            });
            assert.strictEqual(foreignRoomResp.status, 403);

            const allowedRoomResp = await fetch(`${stealthBase}/api/local/dns`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Authorization: "Bearer secret-hub-token-1234",
                    "X-Tesla-Room-Id": allowedRoomId,
                    "X-Tesla-Room-Secret": allowedRoomSecret
                },
                body: JSON.stringify({ ip: "5.78.216.216" })
            });
            assert.strictEqual(allowedRoomResp.status, 200);
        } finally {
            await stealthHub.stop();
        }

        // 7. Multi-phone pairing, auto-switch to online phone, comma ALLOWED_ROOM_ID, and partial cookie pruning
        const multiDataDir = path.join(tmpDir, "multi-data");
        fs.mkdirSync(multiDataDir, { recursive: true });
        const phone1RoomId = "PhoneOneRoom0123456789";
        const phone1DevId = "PhoneOneDev01234";
        const phone1DevKey = "PhoneOneKey0123456789abcdef0123456789ab";
        const phone2RoomId = "PhoneTwoRoom0123456789";
        const phone2Secret = "PhoneTwoSecret0123456789abcdef0123456";
        fs.writeFileSync(
            path.join(multiDataDir, "state.json"),
            JSON.stringify({
                rooms: {
                    [phone1RoomId]: {
                        secretHash: crypto.createHash("sha256").update(allowedRoomSecret, "utf8").digest("hex"),
                        devices: {
                            [phone1DevId]: {
                                keyHash: crypto.createHash("sha256").update(phone1DevKey, "utf8").digest("hex"),
                                label: "Navegador Tesla",
                                location: "Madrid, ES",
                                createdAt: Date.now(),
                                lastSeenAt: Date.now()
                            }
                        }
                    }
                }
            })
        );

        const multiHub = createHubServer({
            port: 0,
            host: "127.0.0.1",
            relayToken: "secret-hub-token-1234",
            publicOrigin: "https://tesla.example.com",
            viewerSecretPath: "g/mi-clave-94",
            allowedRoomId: `${phone1RoomId}, ${phone2RoomId}`,
            localBaseDomain: "l.example.com",
            cfApiToken: "cf-server-token-xyz",
            localCertDir: certDir,
            dataDir: multiDataDir,
            webDir,
            cloudflareFetch: mockCloudflareFetch
        });

        await multiHub.start();
        const multiPort = multiHub.server.address().port;
        const multiBase = `http://127.0.0.1:${multiPort}`;
        let phoneSocket = null;
        try {
            // Connect phone2 via WebSocket and open a pair window
            const pairCodePromise = new Promise((resolve, reject) => {
                phoneSocket = net.connect(multiPort, "127.0.0.1");
                phoneSocket.on("error", reject);
                const wsKey = crypto.randomBytes(16).toString("base64");
                phoneSocket.on("connect", () => {
                    phoneSocket.write(
                        `GET /relay/phone?room=${phone2RoomId} HTTP/1.1\r\n` +
                        `Host: 127.0.0.1:${multiPort}\r\n` +
                        `Upgrade: websocket\r\n` +
                        `Connection: Upgrade\r\n` +
                        `Sec-WebSocket-Key: ${wsKey}\r\n` +
                        `Sec-WebSocket-Version: 13\r\n` +
                        `Authorization: Bearer secret-hub-token-1234\r\n` +
                        `X-Tesla-Room-Secret: ${phone2Secret}\r\n\r\n`
                    );
                });
                let handshakeDone = false;
                let rx = Buffer.alloc(0);
                const sendMaskedBinary = (buf) => {
                    const mask = crypto.randomBytes(4);
                    const hdr = Buffer.alloc(6);
                    hdr[0] = 0x82;
                    hdr[1] = 0x80 | buf.length;
                    mask.copy(hdr, 2);
                    const masked = Buffer.from(buf);
                    for (let i = 0; i < masked.length; i++) masked[i] ^= mask[i & 3];
                    phoneSocket.write(Buffer.concat([hdr, masked]));
                };
                phoneSocket.on("data", (chunk) => {
                    rx = Buffer.concat([rx, chunk]);
                    if (!handshakeDone) {
                        const endIdx = rx.indexOf("\r\n\r\n");
                        if (endIdx < 0) return;
                        handshakeDone = true;
                        rx = rx.subarray(endIdx + 4);
                        const openFrame = Buffer.concat([
                            Buffer.from([0x06]),
                            Buffer.from(JSON.stringify({ type: "open_pair_window" }), "utf8")
                        ]);
                        sendMaskedBinary(openFrame);
                    }
                    while (rx.length >= 2) {
                        const len = rx[1] & 0x7f;
                        if (len >= 126 || rx.length < 2 + len) break;
                        const payload = rx.subarray(2, 2 + len);
                        rx = rx.subarray(2 + len);
                        if (payload.length > 1 && payload[0] === 0x06) {
                            const msg = JSON.parse(payload.subarray(1).toString("utf8"));
                            if (msg.type === "pair_window" && msg.code) {
                                resolve(msg.code);
                            }
                        }
                    }
                });
            });

            const livePairCode = await pairCodePromise;
            const phone1Cookie = `tesla_aa_dev=${phone1RoomId}.${phone1DevId}.${phone1DevKey}`;

            // Pair phone2 WITHOUT wiping phone1 from the browser cookie
            const pairResp = await fetch(`${multiBase}/api/pair/code`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Origin: "https://tesla.example.com",
                    Cookie: phone1Cookie
                },
                body: JSON.stringify({ code: livePairCode })
            });
            assert.strictEqual(pairResp.status, 200);
            const pairJson = await pairResp.json();
            assert.strictEqual(pairJson.state, "authorized");
            assert.strictEqual(pairJson.activeRoomId, phone2RoomId);
            assert.strictEqual(pairJson.pairedCount, 2);
            const setCookies = pairResp.headers.getSetCookie ? pairResp.headers.getSetCookie() : [pairResp.headers.get("set-cookie") || ""];
            const mergedDevCookie = setCookies.find((c) => c.startsWith("tesla_aa_dev=")).split(";")[0];
            assert.ok(mergedDevCookie.includes(phone1RoomId));
            assert.ok(mergedDevCookie.includes(phone2RoomId));

            // Even if preferring offline phone1, /api/session automatically switches to online phone2
            const autoSwitchSession = await fetch(`${multiBase}/api/session?room=${phone1RoomId}`, {
                headers: { Cookie: mergedDevCookie }
            });
            assert.strictEqual(autoSwitchSession.status, 200);
            const sessionData = await autoSwitchSession.json();
            assert.strictEqual(sessionData.state, "authorized");
            assert.strictEqual(sessionData.phoneOnline, true);
            assert.strictEqual(sessionData.activeRoomId, phone2RoomId);
            assert.deepStrictEqual(sessionData.pairedRooms, [phone1RoomId, phone2RoomId]);
            assert.deepStrictEqual(sessionData.onlineRooms, [phone2RoomId]);

            // Stale/revoked phone1 entry mixed with valid phone2 keeps phone2 working and prunes phone1
            const phone2OnlyPart = decodeURIComponent(mergedDevCookie.split("=")[1])
                .split(",")
                .find((p) => p.startsWith(`${phone2RoomId}.`));
            const mixedStaleCookie = `tesla_aa_dev=${encodeURIComponent(`${phone1RoomId}.${phone1DevId}.InvalidKey0123456789abcdef0123456789,${phone2OnlyPart}`)}`;
            const prunedResp = await fetch(`${multiBase}/api/session`, {
                headers: { Cookie: mixedStaleCookie }
            });
            assert.strictEqual(prunedResp.status, 200);
            const prunedJson = await prunedResp.json();
            assert.deepStrictEqual(prunedJson.pairedRooms, [phone2RoomId]);
            const prunedSetCookie = prunedResp.headers.get("set-cookie") || "";
            assert.ok(prunedSetCookie.includes(phone2RoomId));
            assert.ok(!prunedSetCookie.includes(phone1RoomId));

            // Comma-separated ALLOWED_ROOM_ID blocks third unknown room
            const blockedThirdResp = await fetch(`${multiBase}/api/local/dns`, {
                method: "POST",
                headers: {
                    "Content-Type": "application/json",
                    Authorization: "Bearer secret-hub-token-1234",
                    "X-Tesla-Room-Id": "ForeignRoom0123456789",
                    "X-Tesla-Room-Secret": allowedRoomSecret
                },
                body: JSON.stringify({ ip: "5.78.216.216" })
            });
            assert.strictEqual(blockedThirdResp.status, 403);
        } finally {
            if (phoneSocket) phoneSocket.destroy();
            await multiHub.stop();
        }

        console.log("ALL DOCKER HUB TESTS PASSED");
    } finally {
        await hub.stop();
        fs.rmSync(tmpDir, { recursive: true, force: true });
    }
}

main().catch((err) => {
    console.error(err);
    process.exit(1);
});
