**English** | [Español](README.es.md)

# TeslaAAProjection

[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/gaps018)

Project **Android Auto** directly onto your **Tesla** in-car browser — **no root required** — using a **hybrid Local-First (0 MB cellular data over Wi-Fi Hotspot)** architecture with automatic **Self-Hosted Relay** fallback.

> Created and maintained by **Gaps018** (`v1.8.1`) under the **GNU General Public License v3.0** ([LICENSE](LICENSE)).

---

## Features

- **Minimal Obsidian OLED Interface & Reactive Cockpit Background**: Clean cockpit-inspired dark UI with a state-reactive ambient halo, compact top-bar mode selector (`Directo ▾` / `Hub Docker ▾`), live Hotspot Wi-Fi indicator, and 1-tap phone preview.
- **H.264 WASM Canvas Playback (No Black Screen on HTTP)**: Uses `@yume-chan/h264bsd` (Apache 2.0) rendering to WebGL `<canvas>` in HTTP Direct Mode (`http://169.254.18.1:8080`, 30 FPS optimal), keeping `WebCodecs HW` in HTTPS Hub Docker mode (60 FPS).
  - **Direct Mode (No Server / No Docker)**: Uses an app-scoped Link-Local VPN (`169.254.18.1:8080`, RFC 3927 — compatible with Android 15/16 and Tesla's browser without interfering with Maps, Waze, or mobile data). Zero Docker, zero domain, **0 MB cellular data** over your Hotspot. The HUD stays hidden for a 100% clean screen (long-press the top-right corner for 2 s or open `#hud` to reveal it).
  - **Self-Hosted Docker Hub Mode (HTTPS + Relay)**: Full HTTPS domain, wildcard TLS (`*.l.example.com`) for **0 MB local Wi-Fi**, automatic **Relay fallback**, **up to 5 phones per car**, and stealth `VIEWER_SECRET_PATH` (`404`).
  - The app automatically hides settings irrelevant to the selected mode to stay clean and uncluttered.
- **Built-In Live Permissions Detector**: Automatically checks required and recommended permissions for your active mode (Local VPN, conflicting external VPNs, Notifications, Unrestricted Battery, Bluetooth, Accessibility auto-management, Microphone) and offers 1-tap activation.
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

## Complete Setup Guide (Choose Your Mode)

### Option A — Direct Mode (No Server, No Docker — ~1 Minute)

Ideal if you just want Android Auto in your Tesla browser with **zero servers, zero domains, and 0 MB cellular data**:

1. Download and install the signed APK from [**Releases**](../../releases).
2. Open **TeslaAAProjection** — **Direct Mode (Sin servidor)** is selected by default.
3. Follow the built-in **Permissions Detector** at the top of the screen (approve **Local VPN**, **Notifications**, **Unrestricted Battery**, and optionally **Bluetooth** / **Accessibility**). Disconnect any other VPN (WireGuard/Tailscale) while driving.
4. Enable **Android Auto Head Unit Server** (Phone Settings → Android Auto → tap **Version** 10× → `⋮` → *Start head unit server*) or let Accessibility automate it.
5. Turn on your phone's **Wi-Fi Hotspot**, connect your Tesla to it with **"Remain connected in Drive"** checked, tap **INICIAR**, and bookmark **`http://169.254.18.1:8080`** in the Tesla browser.

---

### Option B — Self-Hosted Docker Hub Mode (HTTPS + Relay + Multi-Phone — ~8 Minutes)

Switch to **Hub Docker · HTTPS + Relay** in the app for clean HTTPS, cellular Relay fallback, up to 5 phones per car, stealth `404` URL protection, and compatibility with other VPNs on your phone.

### Step 1 — Server Setup (Cloudflare + Docker)

1. **Cloudflare prerequisites**:
   - Have a domain on Cloudflare (free plan works).
   - Create a Cloudflare API Token (**Edit zone DNS** template: `Zone · DNS · Edit` for your domain).
   - In **Cloudflare Tunnel**, point a public hostname (e.g. `https://tesla.example.com`) to `http://<DOCKER_HOST_IP>:8787`.
2. **Deploy the Docker Hub**:
   - **With `docker compose`**: copy [`relay/docker-hub/`](relay/docker-hub/), copy `.env.example` to `.env`, fill in your values, and run `docker compose up -d --build`.
   - **With Dockhand / Portainer** (no build needed): follow **Option B** in [`relay/docker-hub/README.md`](relay/docker-hub/README.md) using [`docker-compose.dockhand.yml`](relay/docker-hub/docker-compose.dockhand.yml) (download `server.js` + `public/*` first, then paste the stack and env vars).
3. **Key `.env` variables**:
   - `RELAY_TOKEN`: long random secret shared with your phone app.
   - `PUBLIC_ORIGIN`: `https://tesla.example.com` (no trailing slash).
   - `VIEWER_SECRET_PATH` *(recommended)*: secret entry slug (unauthorized root visitors receive `404`).
   - `LOCAL_BASE_DOMAIN`: dedicated subdomain for 0 MB local DNS & wildcard TLS (e.g. `l.example.com`, distinct from `tesla.example.com`).
   - `CF_API_TOKEN` & `ACME_EMAIL`: used only on the server for DNS updates + Let's Encrypt `*.l.example.com` cert.
   - `ALLOWED_ROOM_ID` *(optional)*: leave unset, or comma-separated room IDs (`id1,id2`).
4. **Verify**: wait ~35s for the first wildcard cert, then check `curl https://tesla.example.com/api/health` returns `ok`.

> Full Docker, Dockhand, and alternative backend guides: [`relay/docker-hub/README.md`](relay/docker-hub/README.md), [`relay/cloudflare-worker/README.md`](relay/cloudflare-worker/README.md), [`relay/node-relay/README.md`](relay/node-relay/README.md).

---

### Step 2 — Android Phone Setup (1-Time)

1. **Install the APK**: download the latest signed `TeslaAAProjection-vX.Y.Z.apk` from [**Releases**](../../releases).
2. **Connect to your Hub (2 fields)**:
   - Open the app and fill in the **Configure your Docker Hub** card on the home screen:
     - **Hub HTTPS URL**: `https://tesla.example.com`
     - **Hub Token (`RELAY_TOKEN`)**: exact same `RELAY_TOKEN` from your server `.env`
   - Tap **Probar conexión** (must show green `ok`), then **Guardar** (automatically enables **Hybrid Local-First 0 MB** mode).
3. **Enable Android Auto Head Unit Server** *(required without root)*:
   - Open **Phone Settings → Android Auto → tap "Version" 10 times** to unlock Developer settings.
   - Tap the `⋮` menu → **Start head unit server** *(or enable the Accessibility service inside the app's Settings so it starts/stops automatically with your Hotspot)*.
4. **Recommended permissions** (in Android Settings / app Settings):
   - Grant **Notifications** and **Bluetooth** (for auto-launch when connecting to your Tesla).
   - Set **Battery optimization → Unrestricted** so Android doesn't kill projection in the background.

---

### Step 3 — Tesla Browser & Wi-Fi Hotspot (1-Time per Phone)

1. Turn on your phone's **Wi-Fi Hotspot** (or enable auto-Hotspot in app Settings).
2. In your Tesla's Wi-Fi menu, connect to your phone's Hotspot and check **"Remain connected in Drive"** (*Permanecer conectado en marcha*) so the Tesla keeps Wi-Fi active when shifting into Drive (otherwise it falls back to cellular Relay).
3. Tap **INICIAR** in the Android app.
4. In the Tesla browser, open `https://tesla.example.com/<VIEWER_SECRET_PATH>` (or `https://tesla.example.com` if stealth mode is disabled) and enter the **6-digit pairing code** shown in the app.
5. **Multi-phone & live HUD**:
   - The Tesla browser remembers up to **5 paired phones** and auto-switches to whichever paired phone comes online. Use `+ Vincular móvil` or reopen your secret URL anytime to add another phone without losing previous ones.
   - The top-right HUD pill shows live transport: green (`Local 0 MB · HUD`), amber (`Relay Datos · HUD`), or red (`Móvil offline · HUD`).

---

### Quick Troubleshooting

| Symptom | Cause & Fix |
| :--- | :--- |
| App stays waiting for video / black screen | Start Android Auto's **Head Unit Server** (Developer settings → *Start head unit server*) or enable Accessibility auto-management. |
| Drops from `Local 0 MB` to `Relay` when shifting to Drive | In the Tesla Wi-Fi settings for your phone Hotspot, enable **"Remain connected in Drive"**. |
| Tesla browser shows `404` | `VIEWER_SECRET_PATH` is active and cookie isn't set yet — open `https://tesla.example.com/<VIEWER_SECRET_PATH>`. |
| `node: /app/server.js` fails on Dockhand (`EISDIR`) | Docker created an empty `server.js` folder because the file didn't exist before Deploy. Delete the folder and download `server.js` first (see [`relay/docker-hub/README.md`](relay/docker-hub/README.md)). |

---

### Build from Source (Optional)

1. Copy [`local.properties.example`](local.properties.example) to `local.properties` and set `sdk.dir` (leaving `tesla.relay.url` / `tesla.relay.token` empty for clean community builds, or set your own for personal builds):
   ```bash
   cp local.properties.example local.properties
   ./gradlew assembleDebug
   ```
   > **Security warning**: Never publish a compiled APK whose `local.properties` contains your private `tesla.relay.token`.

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

## Support the Project

If **TeslaAAProjection** is useful on your daily drives and you'd like to support future updates, you can buy me a coffee on Ko-fi:

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/gaps018)

---

## Author, Attributions & License

- **Author & Copyright**: Copyright (C) 2026 **Gaps018** ([github.com/Gaps018](https://github.com/Gaps018))
- **License**: Distributed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Derivative works and forks must preserve copyright/attribution notices and remain GPL-3.0.
- **Third-Party Attributions**: See [NOTICE](NOTICE) for full open-source library credits (`jMuxer`, `Ktor`, `AndroidX / Jetpack Compose`, `Kotlinx`, `Bouncy Castle`, `Protobuf JavaLite`, `JUnit 4`).
- **Contributing**: See [CONTRIBUTING.md](CONTRIBUTING.md).

### Disclaimer

Tesla, Android Auto, Google, Cloudflare, Let's Encrypt, and Docker are trademarks of their respective owners. This project is not affiliated with or endorsed by Tesla, Inc. or Google LLC. Always obey local laws and prioritize driving safety.
