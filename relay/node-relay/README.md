# Node.js Self-Hosted Relay (0 dependencias externas)

Alternativa autohospedada en cualquier VPS o NAS para usar el modo **Túnel Inverso** en `https://tesla.example.com` (detrás de Nginx, Caddy, Traefik o Cloudflare Tunnel) sin instalar ningún paquete `npm`.

## Arranque rápido

```bash
cd relay/node-relay
RELAY_TOKEN="tu-token-secreto-largo" VIEWER_PIN="opcional-pin" PORT=8787 node server.js
```

Variables de entorno:
- `RELAY_TOKEN` (**obligatoria**): token secreto Bearer que debe coincidir con el de la app móvil.
- `VIEWER_PIN` (*opcional*): protege el acceso al navegador con `?k=<PIN>` y cookie `HttpOnly`.
- `PORT` (por defecto `8787`) y `HOST` (por defecto `0.0.0.0`).
- `WEB_DIR` (*opcional*): ruta a la carpeta con `index.html`, `app.js`, `style.css`, `jmuxer.min.js` (por defecto usa `../../app/src/main/assets/web`).

## Ejemplo Nginx / Caddy con HTTPS (puerto 443)

Con Caddy basta un bloque mínimo (TLS automático + soporte nativo WebSocket):
```caddy
tesla.example.com {
    reverse_proxy 127.0.0.1:8787
}
```
