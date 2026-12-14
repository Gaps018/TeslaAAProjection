[English](README.md) | **Español**

# TeslaAAProjection

Proyecta **Android Auto** directamente en el navegador de tu **Tesla** — **sin necesidad de root** — usando una arquitectura **híbrida Local-First (0 MB de datos móviles por Hotspot Wi-Fi)** con respaldo automático por **Hub Relay autohospedado**.

> Creado y mantenido por **Gaps018** (`v1.5.3`) bajo licencia **GNU General Public License v3.0** ([LICENSE](LICENSE)).

---

## Características principales

- **Modo Híbrido Local-First (0 MB de datos) + Relay de respaldo**: Conecta automáticamente el navegador del Tesla directo a tu móvil por Hotspot Wi-Fi mediante DNS wildcard por usuario (`u-xxxxxxxxxx.l.example.com`) y certificado TLS wildcard servido por tu Hub, manteniendo el túnel WebSocket inverso listo cuando la conexión local directa no está disponible.
- **Indicador de conexión en vivo en el HUD**: La interfaz web en el Tesla muestra en tiempo real qué transporte está usando tanto en la píldora superior derecha como en la cabecera del HUD:
  - Verde: `Local 0 MB · HUD` (Hotspot Wi-Fi directo 0 MB)
  - Ámbar: `Relay Datos · HUD` (túnel WebSocket del Hub)
  - Rojo: `Móvil offline · HUD` (esperando conexión del móvil)
- **Vinculación multi-móvil (hasta 5 móviles por coche)**: La cookie del navegador del Tesla (`tesla_aa_dev`) guarda hasta 5 teléfonos vinculados, cambia automáticamente al teléfono que esté conectado en ese momento, permite añadir nuevos móviles sin borrar cookies (`+ Vincular móvil` / `+ Vincular otro móvil`) y ofrece `Cambiar móvil (N)` si hay varios online simultáneamente.
- **Modo sigilo (`VIEWER_SECRET_PATH`)**: Ruta secreta opcional de entrada (`https://tesla.example.com/<VIEWER_SECRET_PATH>`). Cualquier visitante externo sin autorización recibe un `404`; al abrir tu enlace secreto se emite la cookie de acceso y te redirige a `/?pair=1` conservando los teléfonos ya vinculados.
- **Código de 6 dígitos y protección frente a borrados accidentales**: Vinculación por código temporal con límite de intentos, más diálogos de confirmación (`AlertDialog`) en los Ajustes Android antes de revocar coches autorizados.
- **Vídeo y audio de baja latencia + táctil**: Decodificación H.264 con `WebCodecs` y fallback automático a `jMuxer` (MSE / fMP4), audio PCM por WebSocket y envío de gestos táctiles hacia Android Auto (`AAP`).
- **Automatización por Bluetooth**: Detección automática del Bluetooth del Tesla para iniciar la proyección y gestionar la conexión.

---

## Arquitectura

```mermaid
flowchart LR
    Phone["Móvil Android (App TeslaAAProjection)"]
    Hub["Docker Hub Autohospedado (Proxmox / VPS + Cloudflare Tunnel + Certbot)"]
    Tesla["Navegador del Tesla (HTTPS / WSS)"]

    Phone -- "WSS Control + Relay (/relay/phone)" --> Hub
    Hub -- "Visor HTTPS + WSS (/ws/video, /ws/audio, /ws/input)" --> Tesla
    Phone -. "Conexión directa Hotspot Wi-Fi (0 MB datos, *.l.example.com)" .-> Tesla
```

---

## Guía rápida de instalación

### 1. Desplegar el Docker Hub (Recomendado)

Consulta la guía paso a paso de Docker y Cloudflare Tunnel en [`relay/docker-hub/README.md`](relay/docker-hub/README.md).

Resumen:
1. Copia [`relay/docker-hub/.env.example`](relay/docker-hub/.env.example) a `.env` en tu servidor y configura:
   - `RELAY_TOKEN` (token secreto largo compartido con la app)
   - `PUBLIC_ORIGIN` (ej. `https://tesla.example.com`)
   - `VIEWER_SECRET_PATH` (ruta secreta recomendada para ocultar el visor)
   - `LOCAL_BASE_DOMAIN` (ej. `l.example.com` para el modo local 0 MB)
   - `CF_API_TOKEN` y `ACME_EMAIL` (permiso DNS Edit en Cloudflare + certificado wildcard Let's Encrypt)
   - `ALLOWED_ROOM_ID` opcional (déjalo vacío, o pon varios IDs separados por comas si quieres restringirlo)
2. Apunta `PUBLIC_ORIGIN` desde **Cloudflare Tunnel** hacia `HOST_PORT` (por defecto `8787`).
3. Levanta [`relay/docker-hub/docker-compose.yml`](relay/docker-hub/docker-compose.yml) y comprueba `https://tesla.example.com/api/health`.

> También existen alternativas en [`relay/cloudflare-worker/README.md`](relay/cloudflare-worker/README.md) y [`relay/node-relay/README.md`](relay/node-relay/README.md).

### 2. Compilar la app Android

1. Copia [`local.properties.example`](local.properties.example) a `local.properties` e indica tu ruta de Android SDK en `sdk.dir`:
   ```bash
   cp local.properties.example local.properties
   ```
   *(Opcional)* Puedes añadir `tesla.relay.url`, `tesla.local.domain` y `tesla.relay.token` en `local.properties` para que la APK salga preconfigurada, o dejarlo vacío y configurarlo luego desde los Ajustes de la app.
   > **Aviso de seguridad**: Nunca subas ni compartas públicamente una APK compilada si tu `local.properties` incluía tu `tesla.relay.token` personal.
2. Compila la APK:
   ```bash
   ./gradlew assembleDebug
   ```

### 3. Vincular el navegador del Tesla

1. Abre **TeslaAAProjection** en tu móvil y pulsa **Iniciar** (con el Hotspot Wi-Fi activo para usar el enlace local de 0 MB).
2. En el navegador del Tesla abre tu URL pública (o `https://tesla.example.com/<VIEWER_SECRET_PATH>` si activaste el modo sigilo).
3. Introduce el **código de 6 dígitos** que aparece en la app del móvil.
4. Para vincular un segundo móvil en el futuro sin perder el anterior, pulsa `+ Vincular otro móvil` desde el HUD o el banner de espera, o vuelve a abrir tu enlace secreto.

---

## Estructura del repositorio

| Ruta | Descripción |
| :--- | :--- |
| [`app/`](app/) | Aplicación Android en Kotlin / Jetpack Compose, protocolo AAP, servidor Ktor local y visor web |
| [`app/src/main/assets/web/`](app/src/main/assets/web/) | Reproductor web del HUD (`index.html`, `style.css`, `app.js`, `jmuxer.min.js`) |
| [`relay/docker-hub/`](relay/docker-hub/) | Docker Hub autohospedado recomendado (servidor Node.js sin dependencias externas + Certbot wildcard + tests) |
| [`relay/cloudflare-worker/`](relay/cloudflare-worker/) | Alternativa con Cloudflare Worker + Durable Objects |
| [`relay/node-relay/`](relay/node-relay/) | Relay Node.js autónomo minimalista |
| [`local.properties.example`](local.properties.example) | Plantilla de configuración local para compilar Android |

---

## Tests y desarrollo

**Tests del Docker Hub (vinculación multi-móvil, ruta secreta, poda de cookies, WebSocket relay):**
```bash
node relay/docker-hub/test.js
```

**Tests unitarios de Android:**
```bash
./gradlew testDebugUnitTest
```

Si modificas archivos en `app/src/main/assets/web/`, sincronízalos con el Docker Hub antes de probar o hacer commit:
```bash
bash relay/docker-hub/sync-assets.sh
```

---

## Autoría, atribuciones y licencia

- **Autor y Copyright**: Copyright (C) 2026 **Gaps018** ([github.com/Gaps018](https://github.com/Gaps018))
- **Licencia**: Distribuido bajo **GNU General Public License v3.0** — ver [LICENSE](LICENSE). Cualquier copia o derivado debe conservar los avisos de copyright/autoría y mantenerse bajo GPL-3.0.
- **Atribuciones de terceros**: Consulta [NOTICE](NOTICE) (`jMuxer`, `Ktor`, `AndroidX / Jetpack Compose`, `Kotlinx`, `Bouncy Castle`, `Protobuf JavaLite`, `JUnit 4`).
- **Contribuciones**: Consulta [CONTRIBUTING.md](CONTRIBUTING.md).

### Aviso legal

Tesla, Android Auto, Google, Cloudflare, Let's Encrypt y Docker son marcas registradas de sus respectivos propietarios. Este proyecto es independiente y no está afiliado ni respaldado por Tesla, Inc. ni Google LLC. Respeta siempre las normas de tráfico y prioriza la seguridad al volante.
