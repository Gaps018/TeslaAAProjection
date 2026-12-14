# Tesla AA Projection — Guía completa del Hub Docker + App (Comunidad)

Esta guía explica paso a paso cómo desplegar tu propio servidor **Docker Hub** (en Proxmox, VPS, Raspberry Pi o PC Linux detrás de Cloudflare Tunnel) y conectarlo con la **APK pública de GitHub Releases** en **2 minutos y sin necesidad de compilar código ni usar Android Studio**.

Con esta arquitectura:
- **No necesitas tocar tokens de Cloudflare, DNS ni certificados en el móvil**.
- **El vídeo H.264 viaja en Local (0 MB de datos móviles)** directo del móvil al Tesla por tu Hotspot Wi-Fi siempre que estés conectado, sin pasar tráfico de vídeo por tu servidor.
- Si subes al coche sin encender el Hotspot, tienes **respaldo automático por Relay** a través de tu Hub.

---

## 1. Requisitos previos en Cloudflare (1 sola vez)

Necesitas un dominio propio gestionado en **Cloudflare DNS** (plan gratuito válido):

1. **Crear un API Token en Cloudflare** (*My Profile → API Tokens → Create Token*):
   - Usa la plantilla **Edit zone DNS**.
   - **Permissions**: `Zone` · `DNS` · `Edit`.
   - **Zone Resources**: `Include` · `Specific zone` · `tudominio.com`.
   - Copia el token generado: lo pondrás en `CF_API_TOKEN` dentro del `.env` del servidor (nunca en la app del móvil).
2. **Desactivar rutas antiguas de Workers (solo si venías de Cloudflare Worker)**:
   - En Cloudflare → *Workers & Pages* (o *tudominio.com → Workers Routes*), quita `tesla.tudominio.com/*` para que **Cloudflare Tunnel** tome el control.
3. **Crear el Public Hostname en Cloudflare Tunnel** (*Zero Trust → Networks → Tunnels → Tu Túnel → Public Hostname → Add a public hostname*):
   - **Subdomain**: `tesla` · **Domain**: `tudominio.com` (`https://tesla.tudominio.com`).
   - **Service Type**: `HTTP`.
   - **URL**: `http://<IP_DEL_HOST_DOCKER>:8787` (o `http://127.0.0.1:8787` si `cloudflared` corre en el mismo LXC/VM).
   - **WebSockets**: viene activado por defecto en Cloudflare Tunnel.

---

## 2. Despliegue del Hub Docker (Docker Compose o Dockhand)

### Opción A — Por consola con `docker compose` (recomendada)

1. Clona el repositorio o copia la carpeta `relay/docker-hub/` completa a tu servidor (por ejemplo `/opt/tesla-aa-hub`).
   > Si copias los archivos manualmente desde el repo, asegúrate de haber ejecutado antes `bash relay/docker-hub/sync-assets.sh` para que exista la carpeta `relay/docker-hub/public/`.
2. Entra en la carpeta y crea tu archivo `.env`:
   ```bash
   cd /opt/tesla-aa-hub
   cp .env.example .env
   nano .env
   ```
3. Levanta la pila Docker:
   ```bash
   docker compose up -d --build
   ```

### Opción B — Si gestionas los contenedores con Dockhand / Portainer

> **Aviso importante**: si montas `server.js` o `public/` como volúmenes en un compose adaptado para Dockhand, **crea/copia primero el archivo `server.js` y la carpeta `public/` en el host antes de pulsar Deploy/Start**. Si no existen todavía, Docker creará una carpeta vacía llamada `server.js` y Node fallará al arrancar.

Usando el `Dockerfile` incluido (`docker compose up -d --build`), `server.js` y `public/` quedan integrados en la propia imagen y evitas ese problema.

---

## 3. Referencia completa del archivo `.env`

| Variable | Obligatoria | Descripción y ejemplo |
| :--- | :--- | :--- |
| `RELAY_TOKEN` | **Sí** | Token secreto largo compartido entre tu servidor y la app Android (ej. cadena aleatoria de 32–64 caracteres). |
| `PUBLIC_ORIGIN` | **Sí** | URL pública HTTPS sin barra final (ej. `https://tesla.tudominio.com`). |
| `VIEWER_SECRET_PATH` | Recomendada | Ruta secreta para ocultar el visor (modo sigilo). Ejemplo: `mi-ruta-secreta-9x2k`. Quien entre a la raíz sin cookie autorizada recibirá un **404**; tú y tu coche entraréis por `https://tesla.tudominio.com/mi-ruta-secreta-9x2k`. |
| `LOCAL_BASE_DOMAIN` | **Sí (para 0 MB)** | Subdominio dedicado para DNS locales y certificado wildcard (ej. `l.tudominio.com`, **distinto** al subdominio del Tunnel). El Hub creará `u-xxxx.l.tudominio.com` automáticamente. |
| `CF_API_TOKEN` | **Sí (para 0 MB)** | API Token de Cloudflare con permiso `Zone:DNS:Edit`. Solo vive en el servidor. |
| `CF_ZONE_ID` | No | Opcional. Si lo dejas vacío, el Hub detecta el Zone ID automáticamente. |
| `ACME_EMAIL` | **Sí (para 0 MB)** | Correo para avisos de Let's Encrypt al emitir el certificado `*.l.tudominio.com`. |
| `ALLOWED_ROOM_ID` | No | Opcional y no obligatorio en `.env`. Si lo defines, restringe el Hub a uno o varios IDs de sala separados por comas (`id1,id2`). Si no está o queda vacío, cualquiera con tu `RELAY_TOKEN` puede usar el Hub. |
| `HOST_PORT` | No | Puerto local donde escucha el Hub (por defecto `8787`). |
| `BIND_IP` | No | IP de escucha del host (por defecto `0.0.0.0`). |

### Verificar que el servidor y Certbot han arrancado bien

1. Revisa los logs (la primera emisión del certificado wildcard `*.l.tudominio.com` tarda unos 35 segundos):
   ```bash
   docker compose logs -f
   ```
2. Comprueba salud local y pública (ambas deben devolver `ok`):
   ```bash
   curl http://127.0.0.1:8787/api/health
   curl https://tesla.tudominio.com/api/health
   ```

---

## 4. Configuración en la App Android (sin Android Studio)

1. Descarga e instala la **APK oficial** desde la pestaña **Releases** de GitHub (`TeslaAAProjection-vX.Y.Z.apk`).
2. Abre la app en tu móvil. En la pantalla principal verás la tarjeta **«Configura tu Hub Docker»** con solo **2 campos**:
   - **URL de tu Hub HTTPS**: `https://tesla.tudominio.com`
   - **Token del Hub (`RELAY_TOKEN`)**: pega exactamente el mismo valor que pusiste en tu `.env`.
3. Pulsa **«Probar conexión»** para verificar que la app llega a `/api/health` y responde en verde.
4. Pulsa **«Guardar»**. La app activará automáticamente el modo **Híbrido (Local 0 MB + Respaldo Relay)**.
5. Activa tu Hotspot Wi-Fi (o configura la automatización Bluetooth + Accesibilidad en *Ajustes*) y pulsa **INICIAR**.

---

## 5. Vincular el navegador del Tesla (multi-móvil + HUD en vivo)

1. En el navegador del Tesla abre:
   - Tu enlace secreto `https://tesla.tudominio.com/<VIEWER_SECRET_PATH>` (si activaste `VIEWER_SECRET_PATH`), o directamente `https://tesla.tudominio.com` si lo dejaste vacío.
2. Introduce el **código de 6 dígitos** que te muestra la app Android en ese momento.
3. **Usar varios móviles en el mismo coche (hasta 5 teléfonos)**:
   - La cookie del navegador del Tesla guarda hasta **5 móviles vinculados** sin pisar los anteriores.
   - Si en otro viaje conduces con otro móvil, el Hub cambia automáticamente al teléfono vinculado que esté online.
   - Si quieres añadir un segundo móvil más adelante o re-vincular uno revocado, pulsa `+ Vincular móvil` en el HUD / `+ Vincular otro móvil` en el banner de espera, o vuelve a abrir tu enlace secreto `https://tesla.tudominio.com/<VIEWER_SECRET_PATH>` (no borra los anteriores).
   - Si dos móviles vinculados están online a la vez, aparece el botón `Cambiar móvil (N)` en el HUD.
4. **Indicador de conexión en el HUD del Tesla**:
   - **Verde (`Local 0 MB · HUD`)**: vídeo viajando directo por Wi-Fi Hotspot sin consumir datos móviles.
   - **Ámbar (`Relay Datos · HUD`)**: usando el túnel WebSocket de tu Hub Docker.
   - **Rojo (`Móvil offline · HUD`)**: esperando a que un móvil vinculado inicie la proyección.

---

## Flujo interno de conexiones

- Cuando el móvil pulsa **INICIAR** (o se conecta al Bluetooth del Tesla), detecta su IP móvil, pide a tu Hub `POST /api/local/dns` su subdominio único (`u-xxxxxxxxxx.l.tudominio.com`), descarga una sola vez el certificado wildcard (`*.l.tudominio.com`) desde `GET /api/local/cert` y entrega al navegador del Tesla el salto directo **0 MB** por Hotspot Wi-Fi.
- El vídeo H.264 y los toques en local **no pasan por tu servidor Docker**: viajan directos del teléfono al navegador del Tesla.
