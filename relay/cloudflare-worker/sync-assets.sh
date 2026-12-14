#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SRC_DIR="$REPO_ROOT/app/src/main/assets/web"
DEST_DIR="$SCRIPT_DIR/public"

mkdir -p "$DEST_DIR"
cp "$SRC_DIR/index.html" "$SRC_DIR/style.css" "$SRC_DIR/app.js" "$SRC_DIR/jmuxer.min.js" "$DEST_DIR/"
echo "Assets web sincronizados en $DEST_DIR"
