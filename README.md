**English** | [Español](README.es.md)

# TeslaAAProjection

Project **Android Auto** directly onto your **Tesla** in-car browser — **no root required** — using a **hybrid Local-First (0 MB cellular data over Wi-Fi Hotspot)** architecture with automatic **Self-Hosted Relay** fallback.

> Created and maintained by **Gaps018** (`v1.5.3`) under the **GNU General Public License v3.0** ([LICENSE](LICENSE)).

---

## Features

- **Hybrid Local-First (0 MB Cellular Data) + Relay Fallback**: Automatically connects your Tesla browser directly to the phone over your mobile Hotspot using isolated per-user wildcard DNS (`u-xxxxxxxxxx.l.example.com`) and a wildcard TLS certificate served by your hub, while keeping the reverse WebSocket relay ready whenever direct local reachability isn't active.
- **Live HUD Transport Indicator**: The Tesla web viewer shows real-time connection status right on both the collapsed top-right HUD pill and expanded header:
  - Green: `Local 0 MB · HUD` (direct Wi-Fi Hotspot)
  - Amber: `Relay Datos · HUD` (hub WebSocket relay)
  - Red: `Móvil offline · HUD` (waiting for phone)
- **Multi-Phone Pairing (Up to 5 Phones per Car)**: One Tesla browser cookie (`tesla_aa_dev`) remembers up to 5 paired phones, automatically switches to whichever paired phone comes online, lets you add another phone anytime (`+ Vincular móvil` / `+ Vincular otro móvil`), and provides a manual `Cambiar móvil (N)` button if multiple phones are online at once.
- **Stealth Protection (`VIEWER_SECRET_PATH`)**: Optional secret URL entry path (`https://tesla.example.com/<VIEWER_SECRET_PATH>`). Unauthenticated visitors hitting the root domain receive `404`; opening your secret link sets the short-lived gate cookie and redirects to `/?pair=1` without wiping existing paired phones.
- **6-Digit Pairing & Revocation Safety**: Time-limited 6-digit pairing codes with rate limiting, plus accidental-revoke confirmation dialogs (`AlertDialog`) in the Android Settings screen under *Coches autorizados*.
- **Low-Latency Streaming & Input**: H.264 video playback via `WebCodecs` with automatic `jMuxer` (MSE / fMP4) fallback, PCM WebSocket audio routing, and multi-touch/gesture forwarding back to Android Auto (`AAP`).
- **Tesla Bluetooth Auto-Launch**: Automatically detects configured Tesla Bluetooth devices and starts projection / hotspot automation cleanly.

---

## Architecture

```mermaid
flowchart LR
    Phone["Android Phone (TeslaAAProjection App)"]
    Hub["Self-Hosted Docker Hub (Proxmox / VPS + Cloudflare Tunnel + Certbot)"]
    Tesla["Tesla In-Car Browser (HTTPS / WSS)"]

    Phone -- "WSS Control + Relay Stream (/relay/phone)" --> Hub
    Hub -- "HTTPS Viewer + WSS (/ws/video, /ws/audio, /ws/input)" --> Tesla
    Phone -. "Direct Local Wi-Fi Hotspot (0 MB cellular, *.l.example.com)" .-> Tesla
```

---

## Quick Start

### 1. Deploy the Docker Hub (Recommended)

See the complete Docker & Cloudflare Tunnel setup guide in [`relay/docker-hub/README.md`](relay/docker-hub/README.md).

Summary:
1. Copy [`relay/docker-hub/.env.example`](relay/docker-hub/.env.example) to `.env` on your server and set:
   - `RELAY_TOKEN` (long shared secret)
   - `PUBLIC_ORIGIN` (e.g., `https://tesla.example.com`)
   - `VIEWER_SECRET_PATH` (recommended secret entry slug)
   - `LOCAL_BASE_DOMAIN` (e.g., `l.example.com` for local 0 MB wildcard DNS)
   - `CF_API_TOKEN` & `ACME_EMAIL` (Cloudflare Zone DNS Edit + Let's Encrypt wildcard cert)
   - Optional `ALLOWED_ROOM_ID` (leave empty, or pass comma-separated room IDs to restrict access)
2. Route `PUBLIC_ORIGIN` through **Cloudflare Tunnel** to `HOST_PORT` (default `8787`).
3. Start the stack (`relay/docker-hub/docker-compose.yml`) and verify `https://tesla.example.com/api/health`.

> Alternative backends are also available in [`relay/cloudflare-worker/README.md`](relay/cloudflare-worker/README.md) and [`relay/node-relay/README.md`](relay/node-relay/README.md).

### 2. Build the Android App

1. Copy [`local.properties.example`](local.properties.example) to `local.properties` and point `sdk.dir` to your Android SDK:
   ```bash
   cp local.properties.example local.properties
   ```
   *(Optional)* You can also set `tesla.relay.url`, `tesla.local.domain`, and `tesla.relay.token` in `local.properties` to preconfigure builds, or leave them out and configure everything inside the app's Settings screen.
   > **Security warning**: Never publish a compiled APK whose `local.properties` contains your private `tesla.relay.token`.
2. Build the APK:
   ```bash
   ./gradlew assembleDebug
   ```

### 3. Pair Your Tesla Browser

1. Open **TeslaAAProjection** on your phone and tap **Iniciar** (enable your phone's Wi-Fi Hotspot for 0 MB local projection).
2. In your Tesla browser, open your public URL (or `https://tesla.example.com/<VIEWER_SECRET_PATH>` if configured).
3. Enter the **6-digit pairing code** shown in the Android app.
4. To pair a second driver's phone later without losing the first one, tap `+ Vincular otro móvil` in the HUD / waiting banner or reopen your secret entry URL.

---

## Repository Structure

| Path | Description |
| :--- | :--- |
| [`app/`](app/) | Android Kotlin / Jetpack Compose application, AAP protocol client, Ktor local server, and web viewer assets |
| [`app/src/main/assets/web/`](app/src/main/assets/web/) | Browser HUD player (`index.html`, `style.css`, `app.js`, `jmuxer.min.js`) |
| [`relay/docker-hub/`](relay/docker-hub/) | Recommended self-hosted Docker Hub (Node.js zero-npm-deps server + Certbot wildcard container + tests) |
| [`relay/cloudflare-worker/`](relay/cloudflare-worker/) | Cloudflare Worker + Durable Objects alternative relay |
| [`relay/node-relay/`](relay/node-relay/) | Minimal standalone Node.js reverse relay |
| [`local.properties.example`](local.properties.example) | Template for Android SDK and optional build-time defaults |

---

## Running Tests

**Docker Hub test suite (multi-phone pairing, stealth gate, cookie pruning, WS relay):**
```bash
node relay/docker-hub/test.js
```

**Android unit test suite:**
```bash
./gradlew testDebugUnitTest
```

If you modify files in `app/src/main/assets/web/`, sync them to the Docker Hub directory:
```bash
bash relay/docker-hub/sync-assets.sh
```

---

## Author, Attributions & License

- **Author & Copyright**: Copyright (C) 2026 **Gaps018** ([github.com/Gaps018](https://github.com/Gaps018))
- **License**: Distributed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Derivative works and forks must preserve copyright/attribution notices and remain GPL-3.0.
- **Third-Party Attributions**: See [NOTICE](NOTICE) for full open-source library credits (`jMuxer`, `Ktor`, `AndroidX / Jetpack Compose`, `Kotlinx`, `Bouncy Castle`, `Protobuf JavaLite`, `JUnit 4`).
- **Contributing**: See [CONTRIBUTING.md](CONTRIBUTING.md).

### Disclaimer

Tesla, Android Auto, Google, Cloudflare, Let's Encrypt, and Docker are trademarks of their respective owners. This project is not affiliated with or endorsed by Tesla, Inc. or Google LLC. Always obey local laws and prioritize driving safety.
