#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
LOCAL_PROPS="$REPO_ROOT/local.properties"

ensure_prop() {
    local key="$1"
    node -e '
const fs = require("fs");
const crypto = require("crypto");
const file = process.argv[1];
const key = process.argv[2];
let content = fs.existsSync(file) ? fs.readFileSync(file, "utf8") : "";
const lines = content.split(/\r?\n/);
const prefix = key + "=";
let value = "";
for (const line of lines) {
  if (line.startsWith(prefix)) {
    value = line.slice(prefix.length).trim();
    break;
  }
}
if (!value && key === "tesla.relay.token") {
  value = crypto.randomBytes(21).toString("base64url");
  if (content && !content.endsWith("\n")) content += "\n";
  if (!/^tesla\.relay\.url=/m.test(content)) {
    content += "tesla.relay.url=https://tesla.example.com\n";
  }
  content += `tesla.relay.token=${value}\n`;
  fs.writeFileSync(file, content, { mode: 0o600 });
}
process.stdout.write(value);
' "$LOCAL_PROPS" "$key"
}

cd "$SCRIPT_DIR"

RELAY_TOKEN="$(ensure_prop "tesla.relay.token")"
VIEWER_PIN="$(ensure_prop "tesla.relay.pin")"

if [[ -z "$RELAY_TOKEN" ]]; then
    echo "ERROR: No se pudo leer o generar tesla.relay.token en $LOCAL_PROPS" >&2
    exit 1
fi

echo "==> 1/5 Sincronizando assets web..."
./sync-assets.sh

# `wrangler whoami` devuelve código 0 incluso sin sesión, así que hay que leer su salida.
is_wrangler_authenticated() {
    if [[ -n "${CLOUDFLARE_API_TOKEN:-}" ]]; then
        return 0
    fi
    local out
    out="$(npx --yes wrangler whoami 2>&1 || true)"
    if grep -qiE "not authenticated|not logged in" <<<"$out"; then
        return 1
    fi
    if grep -qiE "you are logged in|associated with the email" <<<"$out"; then
        return 0
    fi
    return 1
}

echo "==> 2/5 Comprobando sesión de Cloudflare Wrangler..."
if ! is_wrangler_authenticated; then
    echo "Se abrirá el navegador para iniciar sesión en Cloudflare (solo la 1.ª vez)..."
    npx --yes wrangler login
    if ! is_wrangler_authenticated; then
        echo "ERROR: No se completó el inicio de sesión en Cloudflare. Vuelve a ejecutar ./deploy.sh" >&2
        exit 1
    fi
fi

# El Worker debe existir antes de poder subirle secretos. Mientras RELAY_TOKEN no
# esté definido, /relay/phone responde 503, así que no hay ventana sin autenticación.
echo "==> 3/5 Desplegando Worker + dominio tesla.example.com..."
if ! npx --yes wrangler deploy; then
    echo "" >&2
    echo "AVISO: El despliegue de wrangler falló." >&2
    echo "Si Cloudflare indica conflicto DNS con 'tesla.example.com', entra en:" >&2
    echo "  Cloudflare Dashboard -> example.com -> DNS -> Registros" >&2
    echo "y borra el registro A / AAAA / CNAME antiguo de 'tesla', luego vuelve a ejecutar ./deploy.sh" >&2
    exit 1
fi

echo "==> 4/5 Subiendo secreto RELAY_TOKEN desde local.properties..."
printf '%s' "$RELAY_TOKEN" | npx --yes wrangler secret put RELAY_TOKEN >/dev/null
if [[ -n "$VIEWER_PIN" ]]; then
    echo "Subiendo también VIEWER_PIN opcional..."
    printf '%s' "$VIEWER_PIN" | npx --yes wrangler secret put VIEWER_PIN >/dev/null
fi

echo "==> 5/5 Verificando https://tesla.example.com/api/health..."
if HEALTH="$(curl -fsS --max-time 8 https://tesla.example.com/api/health 2>/dev/null)" && [[ "$HEALTH" == "ok" ]]; then
    echo "OK: https://tesla.example.com/api/health respondió 'ok'. Ya puedes usar la app con 1 botón."
else
    echo "Desplegado correctamente. Si la propagación TLS del dominio tarda unos segundos, vuelve a comprobar:"
    echo "  curl -i https://tesla.example.com/api/health"
fi
