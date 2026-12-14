# Cloudflare Worker Relay (Túnel Inverso para Tesla AA)

Este Worker de Cloudflare + Durable Object (`TeslaRelayRoom` con SQLite gratuito) sirve el reproductor web en `https://tesla.example.com` (puerto **443**) y puentea en tiempo real los streams H.264/PCM/Touch entre tu móvil (`/relay/phone`) y el navegador del Tesla (`/ws/video`, `/ws/audio`, `/ws/input`), funcionando **en cualquier red y sin root**.

> **Nota sobre tráfico**: En este modo el vídeo pasa por Internet a través del Worker (aprox. 1–1,5 GB/hora en 720p). Si tienes IP móvil no-RFC1918 en el coche y prefieres **0 MB de datos de vídeo**, usa el modo **Auto-DDNS Local** en *Avanzado y Conexión*.

## Despliegue en 1 comando (token compartido automáticamente con el APK)

El script `deploy.sh` lee automáticamente `tesla.relay.token` (y el opcional `tesla.relay.pin`) desde `local.properties` —el mismo token que ya queda pre-compilado dentro de tu APK **v1.3.0**— para que **no tengas que escribir ni copiar nada en el móvil**:

```bash
cd relay/cloudflare-worker
./deploy.sh
```

El script realiza todo automáticamente:
1. Sincroniza HTML/CSS/JS desde `app/src/main/assets/web/` a `./public/`.
2. Inicia sesión en Cloudflare (`wrangler login`) si aún no estás autenticado.
3. Despliega el Worker y vincula el dominio personalizado `tesla.example.com` con HTTPS :443 automático.
4. Sube el secreto `RELAY_TOKEN` (y `VIEWER_PIN` si lo definiste) sin imprimirlos por consola.
5. Verifica `https://tesla.example.com/api/health`.

> Si al desplegar Cloudflare avisa de que ya existe un registro DNS para `tesla.example.com`, entra en **Cloudflare Dashboard → `example.com` → DNS → Registros**, borra el registro `A`/`AAAA`/`CNAME` antiguo de `tesla` y vuelve a ejecutar `./deploy.sh`.

## Despliegue manual (si prefieres paso a paso)

```bash
cd relay/cloudflare-worker
./sync-assets.sh
npx wrangler login
npx wrangler deploy
npx wrangler secret put RELAY_TOKEN
# Opcional: npx wrangler secret put VIEWER_PIN
curl -i https://tesla.example.com/api/health
```
