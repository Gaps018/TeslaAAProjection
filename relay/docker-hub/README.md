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

### Opción B — Si gestionas los contenedores con Dockhand / Portainer (sin compilar imagen)

Si usas **Dockhand** o **Portainer**, ya incluimos el archivo [`docker-compose.dockhand.yml`](docker-compose.dockhand.yml) listo para pegar directamente (usa la imagen oficial `node:22-alpine` + `certbot/dns-cloudflare:latest`, sin necesitar `Dockerfile` ni build).

> **Aviso muy importante antes de pulsar Deploy**: si montas `/opt/tesla-aa-hub/server.js` sin que exista previamente como **archivo**, Docker creará una carpeta vacía llamada `server.js` y el contenedor fallará. Descarga los archivos en el host primero.

1. **Prepara la carpeta en tu host Docker** (Proxmox LXC / VM / Linux):
   ```bash
   sudo mkdir -p /opt/tesla-aa-hub/public
   cd /opt/tesla-aa-hub

   # Descarga server.js y los 4 archivos de public/ desde GitHub (rama main):
   curl -fsSL https://raw.githubusercontent.com/Gaps018/TeslaAAProjection/main/relay/docker-hub/server.js -o /opt/tesla-aa-hub/server.js
   for f in index.html style.css app.js jmuxer.min.js; do
     curl -fsSL "https://raw.githubusercontent.com/Gaps018/TeslaAAProjection/main/relay/docker-hub/public/$f" -o "/opt/tesla-aa-hub/public/$f"
   done

   # Comprueba que server.js es un ARCHIVO (empieza por '-', NO por 'd'):
   ls -la /opt/tesla-aa-hub/server.js /opt/tesla-aa-hub/public
   ```
   *(Si en tu servidor ya clonaste el repo, equivale a copiar `relay/docker-hub/server.js` y `relay/docker-hub/public/*` a `/opt/tesla-aa-hub/`.)*
2. **Crea el Stack en Dockhand / Portainer**:
   - Pega el contenido de [`docker-compose.dockhand.yml`](docker-compose.dockhand.yml) en el editor del Stack.
   - Si todavía no tienes un contenedor `cloudflared` aparte en ese host, puedes descomentar el bloque opcional `cloudflared:` al final de ese Compose y añadir `CLOUDFLARE_TUNNEL_TOKEN` en las variables.
3. **Añade las variables en el apartado Environment / `.env` de Dockhand**:
   - Pega las variables de la tabla de la **Sección 3** (`RELAY_TOKEN`, `PUBLIC_ORIGIN`, `VIEWER_SECRET_PATH`, `LOCAL_BASE_DOMAIN`, `CF_API_TOKEN`, `ACME_EMAIL`, etc.) y pulsa **Deploy**.
4. **Cómo actualizar cuando salga una nueva versión del visor o del Hub**:
   - Vuelve a ejecutar los `curl` del paso 1 (o copia los nuevos `server.js` y `public/*`) en `/opt/tesla-aa-hub/` y pulsa **Restart** sobre `tesla-aa-hub` en Dockhand.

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
