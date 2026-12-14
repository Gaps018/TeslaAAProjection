# Tesla AA Projection — Hub Docker para Proxmox + Cloudflare Tunnel

Este contenedor sustituye por completo al Cloudflare Worker para que:
- **Tus usuarios (tú, tu familia y amigos)** no tengan que configurar **ningún token de Cloudflare, DNS ni certificado** en la app del móvil.
- **El vídeo H.264 viaje en Local (0 MB de datos móviles)** directo del móvil al Tesla por el Hotspot Wi-Fi, sin pasar tráfico de vídeo por tu casa ni por Cloudflare.
- **Tu Proxmox** gestione detrás de tu **Cloudflare Tunnel** (sin abrir puertos en el router):
  1. La página limpia `https://tesla.example.com` (sin `:8443`).
  2. El emparejamiento seguro por código de 6 dígitos (`TeslaAAProjection`).
  3. El DNS automático por usuario (`u-xxxx.l.example.com → IP móvil 4G/5G`).
  4. La renovación automática del certificado wildcard Let's Encrypt (`*.l.example.com`) con `certbot`.

---

## 1. Requisitos previos en Cloudflare (1 sola vez)

1. **API Token de Cloudflare** (en *My Profile → API Tokens → Create Token*):
   - Usa la plantilla **Edit zone DNS**.
   - **Permissions**: `Zone` · `DNS` · `Edit`.
   - **Zone Resources**: `Include` · `Specific zone` · `example.com`.
   - Guarda ese token para ponerlo en `.env` (ya **no** hace falta meterlo en los móviles).
2. **Desactivar la ruta antigua del Worker (si la usabas en `tesla.example.com`)**:
   - En Cloudflare → *Workers & Pages* (o *example.com → Workers Routes*), quita o desactiva el dominio personalizado / ruta `tesla.example.com/*` del Worker para que **Cloudflare Tunnel** pueda tomar el control de `tesla.example.com`.
3. **Public Hostname en tu Cloudflare Tunnel** (*Zero Trust → Networks → Tunnels → Tu Túnel → Public Hostname → Add a public hostname*):
   - **Subdomain**: `tesla` · **Domain**: `example.com` (`https://tesla.example.com`).
   - **Service Type**: `HTTP`.
   - **URL**: `<IP_DEL_CONTENEDOR_PROXMOX>:8787` (o `127.0.0.1:8787` si `cloudflared` corre en el mismo LXC/VM que Docker).
   - **WebSockets**: viene activo por defecto en Cloudflare Tunnel.

---

## 2. Despliegue en tu host Proxmox (LXC o VM con Docker)

1. Copia la carpeta `relay/docker-hub/` completa a tu servidor (por ejemplo `/opt/tesla-aa-hub`). Antes, desde tu PC asegúrate de haber ejecutado `bash relay/docker-hub/sync-assets.sh` para incluir la carpeta `public/`.
2. Entra en la carpeta y crea el archivo `.env`:
   ```bash
   cd /opt/tesla-aa-hub
   cp .env.example .env
   nano .env
   ```
   Rellena:
   - `RELAY_TOKEN`: tu token secreto (el mismo que pones en `tesla.relay.token` en `local.properties` cuando compilas la app).
   - `PUBLIC_ORIGIN`: `https://tesla.example.com`
   - `LOCAL_BASE_DOMAIN`: `l.example.com`
   - `CF_API_TOKEN`: tu API Token de Cloudflare (`Zone:DNS:Edit`).
   - `ACME_EMAIL`: tu correo para Let's Encrypt.
3. Levanta la pila Docker:
   ```bash
   docker compose up -d --build
   ```
4. Comprueba los logs del Hub y de Certbot (la primera emisión wildcard tarda ~35 segundos):
   ```bash
   docker compose logs -f
   ```
   Cuando Certbot termine verás que se generó `/etc/letsencrypt/live/l.example.com/fullchain.pem`.
5. Verifica salud local y pública:
   ```bash
   curl http://127.0.0.1:8787/api/health
   curl https://tesla.example.com/api/health
   ```
   Ambos deben responder `ok`.

---

## 3. Cómo lo usan tú, tu familia y tus amigos

1. En `local.properties` (al compilar el APK para ellos), deja **vacíos** `tesla.cf.api_token` y `tesla.cf.zone_id` y deja configurados únicamente:
   ```properties
   tesla.relay.url=https://tesla.example.com
   tesla.relay.token=EL_MISMO_RELAY_TOKEN_DEL_ENV
   ```
2. Cuando cualquier persona instale ese APK:
   - Al pulsar **Iniciar** (o al conectarse por Bluetooth al coche), la app detecta su IP móvil (`rmnet*`), pide automáticamente a tu Docker Hub `POST /api/local/dns` su subdominio único (`u-xxxxxxxxxx.l.example.com`), descarga una sola vez el certificado wildcard (`*.l.example.com`) desde `GET /api/local/cert` y le pasa al navegador del Tesla el salto local **0 MB** por Hotspot Wi-Fi.
   - El vídeo y los toques **no pasan por tu Proxmox**: van directo del teléfono al Tesla.
