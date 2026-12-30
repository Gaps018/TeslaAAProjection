[English](README.md) | **Español**

# TeslaAAProjection

[![Invítame a un café en Ko-fi](https://img.shields.io/badge/Ko--fi-Inv%C3%ADtame%20a%20un%20caf%C3%A9-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/gaps018)

Proyecta **Android Auto** directamente en el navegador de tu **Tesla** — **sin necesidad de root** — usando una arquitectura **híbrida Local-First (0 MB de datos móviles por Hotspot Wi-Fi)** con respaldo automático por **Hub Relay autohospedado**.

> Creado y mantenido por **Gaps018** (`v1.8.1`) bajo licencia **GNU General Public License v3.0** ([LICENSE](LICENSE)).

---

## Características principales

- **Interfaz Obsidian OLED y fondo cockpit reactivo**: Estética oscura limpia con halo reactivo según estado, selector desplegable compacto en la barra superior (`Directo ▾` / `Hub Docker ▾`), detector en vivo de Hotspot Wi-Fi y botón de vista previa en el móvil.
- **Vídeo H.264 WASM Canvas (sin pantalla negra en HTTP)**: Decodificación `@yume-chan/h264bsd` (Apache 2.0) sobre WebGL `<canvas>` en Modo Directo HTTP (`http://169.254.18.1:8080`, 30 FPS óptimos), manteniendo `WebCodecs HW` en HTTPS Hub Docker (60 FPS).
  - **Modo Directo (Sin servidor / Sin Docker)**: Crea una VPN local aislada solo para esta app (`169.254.18.1:8080`, RFC 3927 — compatible con Android 15/16 y el navegador del Tesla sin tocar Maps, Waze ni tus datos móviles). Sin Docker, sin dominio y **0 MB de datos móviles** por tu Hotspot. El HUD permanece oculto para dejar la pantalla 100 % limpia (toque largo 2 s en la esquina superior derecha o `#hud` para mostrarlo).
  - **Modo Hub Docker (HTTPS + Relay)**: Dominio HTTPS propio, certificado wildcard (`*.l.example.com`) para **0 MB en local**, **respaldo automático por Relay**, **hasta 5 móviles por coche** y ruta sigilo `VIEWER_SECRET_PATH` (`404`).
  - La interfaz adapta automáticamente los ajustes visibles según el modo elegido.
- **Detector de permisos en vivo**: Comprueba automáticamente los permisos necesarios y recomendados del modo activo (VPN local, conflicto con otra VPN, Notificaciones, Batería sin restricciones, Bluetooth, Accesibilidad y Micrófono) con botón de activación directa en 1 toque.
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

## Guía completa paso a paso (elige tu modo)

### Opción A — Modo Directo (Sin servidor ni Docker — ~1 minuto)

Ideal si quieres Android Auto en el Tesla al instante, **sin servidor, sin dominio y con 0 MB de datos móviles**:

1. Descarga e instala la APK firmada desde [**Releases**](../../releases).
2. Abre **TeslaAAProjection** — el **Modo Directo (Sin servidor)** viene seleccionado por defecto en instalaciones limpias.
3. Pulsa los botones del **Detector de permisos** en pantalla para activar los que falten (**VPN local**, **Notificaciones**, **Batería sin restricciones**, y opcionalmente **Bluetooth** / **Accesibilidad**). Desconecta cualquier otra VPN (WireGuard/Tailscale) mientras uses este modo.
4. Activa el **Servidor de unidad principal** de Android Auto (*Ajustes → Android Auto → pulsa 10 veces en «Versión» → `⋮` → Iniciar servidor de unidad principal*) o deja que Accesibilidad lo gestione solo.
5. Enciende el **Hotspot Wi-Fi** del móvil, conecta el Tesla marcando **«Permanecer conectado en marcha»** (*Remain connected in Drive*), pulsa **INICIAR** y guarda en favoritos **`http://169.254.18.1:8080`** en el navegador del Tesla.

---

### Opción B — Modo Hub Docker (HTTPS + Relay + Multi-móvil — ~8 minutos)

Cambia a **Hub Docker · HTTPS + Relay** en la app si quieres HTTPS limpio, respaldo por datos móviles, hasta 5 móviles por coche, modo sigilo `404` y usar otras VPNs en el móvil al mismo tiempo.

### Paso 1 — Configurar tu servidor (Cloudflare + Docker)

1. **Requisitos en Cloudflare**:
   - Un dominio gestionado en Cloudflare (sirve el plan gratuito).
   - Un API Token de Cloudflare con la plantilla **Edit zone DNS** (`Zone · DNS · Edit` para tu dominio).
   - En **Cloudflare Tunnel**, crear un *Public Hostname* (ej. `https://tesla.example.com`) apuntando a `http://<IP_HOST_DOCKER>:8787`.
2. **Desplegar el Hub Docker**:
   - **Con `docker compose`**: copia [`relay/docker-hub/`](relay/docker-hub/), renombra `.env.example` a `.env`, rellena tus datos y ejecuta `docker compose up -d --build`.
   - **Con Dockhand / Portainer** (sin compilar imagen): sigue la **Opción B** de [`relay/docker-hub/README.md`](relay/docker-hub/README.md) usando [`docker-compose.dockhand.yml`](relay/docker-hub/docker-compose.dockhand.yml) (descarga primero `server.js` + `public/*` y luego pega el stack y las variables).
3. **Variables clave del `.env`**:
   - `RELAY_TOKEN`: token secreto largo compartido con tu móvil.
   - `PUBLIC_ORIGIN`: `https://tesla.example.com` (sin barra final).
   - `VIEWER_SECRET_PATH` *(recomendado)*: ruta secreta de acceso (cualquier visitante externo a la raíz recibirá `404`).
   - `LOCAL_BASE_DOMAIN`: subdominio separado para DNS local 0 MB y certificado wildcard (ej. `l.example.com`, distinto al dominio del túnel).
   - `CF_API_TOKEN` y `ACME_EMAIL`: solo viven en el servidor para DNS automáticos y Let's Encrypt `*.l.example.com`.
   - `ALLOWED_ROOM_ID` *(opcional)*: no hace falta ponerlo, o admite varios IDs separados por comas (`id1,id2`).
4. **Comprobar**: espera ~35 segundos la primera emisión del certificado y verifica que `curl https://tesla.example.com/api/health` devuelva `ok`.

> Guías detalladas y alternativas: [`relay/docker-hub/README.md`](relay/docker-hub/README.md), [`relay/cloudflare-worker/README.md`](relay/cloudflare-worker/README.md) y [`relay/node-relay/README.md`](relay/node-relay/README.md).

---

### Paso 2 — Configurar el móvil Android (1 sola vez)

1. **Instalar la APK**: descarga la última `TeslaAAProjection-vX.Y.Z.apk` firmada desde [**Releases**](../../releases).
2. **Conectar la app con tu Hub (solo 2 datos)**:
   - Abre la app y rellena la tarjeta **«Configura tu Hub Docker»** en la pantalla inicial:
     - **URL de tu Hub HTTPS**: `https://tesla.example.com`
     - **Token del Hub (`RELAY_TOKEN`)**: el mismo `RELAY_TOKEN` de tu `.env`
   - Pulsa **Probar conexión** (debe confirmar en verde) y después **Guardar** (activa automáticamente el modo **Híbrido Local 0 MB + Relay**).
3. **Activar el Servidor de unidad principal de Android Auto** *(obligatorio sin root)*:
   - Entra en **Ajustes del móvil → Android Auto → pulsa 10 veces en «Versión»** para activar las opciones de desarrollador.
   - Abre el menú `⋮` → **Iniciar servidor de unidad principal** *(o activa el servicio de Accesibilidad en Ajustes de la app para que lo arranque y detenga automáticamente junto con el Hotspot)*.
4. **Permisos recomendados**:
   - Acepta **Notificaciones** y **Bluetooth** (para que arranque solo al conectarse a tu Tesla).
   - Pon **Batería → Sin restricciones** para que Android no corte la proyección en segundo plano.

---

### Paso 3 — Configurar el Tesla y vincular (1 sola vez por móvil)

1. Activa el **Hotspot Wi-Fi** del móvil (o activa la auto-gestión por Bluetooth en Ajustes de la app).
2. En el Tesla, conéctate al Wi-Fi de tu móvil y marca **«Permanecer conectado en marcha»** (*Remain connected in Drive*) para que el coche no corte el Wi-Fi al poner `D` y siga usando el enlace local de **0 MB**.
3. Pulsa **INICIAR** en la app del móvil.
4. En el navegador del Tesla abre `https://tesla.example.com/<VIEWER_SECRET_PATH>` (o `https://tesla.example.com` si no activaste ruta secreta) e introduce el **código de 6 dígitos** que te muestra la app.
5. **Multi-móvil y estado en vivo en el HUD**:
   - El navegador del Tesla recuerda hasta **5 móviles vinculados** y cambia solo al móvil vinculado que esté conectado. Usa `+ Vincular móvil` o vuelve a abrir tu enlace secreto para añadir otro móvil sin perder los anteriores.
   - La píldora del HUD arriba a la derecha indica la conexión en vivo: **verde** (`Local 0 MB · HUD`), **ámbar** (`Relay Datos · HUD`) o **rojo** (`Móvil offline · HUD`).

---

### Solución rápida de problemas frecuentes

| Problema | Causa y solución |
| :--- | :--- |
| Se queda esperando vídeo / pantalla en negro | Activa **Iniciar servidor de unidad principal** en ajustes de desarrollador de Android Auto (o activa Accesibilidad en la app). |
| Al poner marcha (`D`) pasa de `Local 0 MB` a `Relay` | En los ajustes del Wi-Fi del Tesla marca **«Permanecer conectado en marcha»** (*Remain connected in Drive*). |
| El navegador del Tesla devuelve `404` | Tienes `VIEWER_SECRET_PATH` activo y falta la cookie: entra por `https://tesla.example.com/<VIEWER_SECRET_PATH>`. |
| Dockhand falla con `EISDIR` en `/app/server.js` | Docker creó una carpeta `server.js` al no existir el archivo antes de desplegar. Bórrala y descarga `server.js` primero (ver [`relay/docker-hub/README.md`](relay/docker-hub/README.md)). |

---

### Compilar desde el código fuente (Opcional)

1. Copia [`local.properties.example`](local.properties.example) a `local.properties` e indica `sdk.dir` (dejando vacíos `tesla.relay.url` y `tesla.relay.token` para compilaciones limpias):
   ```bash
   cp local.properties.example local.properties
   ./gradlew assembleDebug
   ```
   > **Aviso de seguridad**: Nunca subas ni compartas públicamente una APK compilada si tu `local.properties` incluía tu `tesla.relay.token` personal.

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

## Apoya el proyecto

Si **TeslaAAProjection** te resulta útil en tu Tesla y quieres apoyar su desarrollo, puedes invitarme a un café en Ko-fi:

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/gaps018)

---

## Autoría, atribuciones y licencia

- **Autor y Copyright**: Copyright (C) 2026 **Gaps018** ([github.com/Gaps018](https://github.com/Gaps018))
- **Licencia**: Distribuido bajo **GNU General Public License v3.0** — ver [LICENSE](LICENSE). Cualquier copia o derivado debe conservar los avisos de copyright/autoría y mantenerse bajo GPL-3.0.
- **Atribuciones de terceros**: Consulta [NOTICE](NOTICE) (`jMuxer`, `Ktor`, `AndroidX / Jetpack Compose`, `Kotlinx`, `Bouncy Castle`, `Protobuf JavaLite`, `JUnit 4`).
- **Contribuciones**: Consulta [CONTRIBUTING.md](CONTRIBUTING.md).

### Aviso legal

Tesla, Android Auto, Google, Cloudflare, Let's Encrypt y Docker son marcas registradas de sus respectivos propietarios. Este proyecto es independiente y no está afiliado ni respaldado por Tesla, Inc. ni Google LLC. Respeta siempre las normas de tráfico y prioriza la seguridad al volante.
