#!/usr/bin/env bash
# Accende/spegne solo il container MCP in base al flag scritto dal pannello.
set -euo pipefail

if [ -n "${SPENDY_ROOT:-}" ]; then
    ROOT="$(cd "$SPENDY_ROOT" && pwd)"
else
    ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
fi
cd "$ROOT"

STATE="${SPENDY_MCP_CONTROL_FILE:-$ROOT/mcp-control/state.json}"
DOCKER=(docker compose)
ENV_ARGS=()
if [ -n "${SPENDY_COMPOSE_ENV_FILE:-}" ]; then
    ENV_ARGS=(--env-file "$SPENDY_COMPOSE_ENV_FILE")
fi

command -v docker >/dev/null || { echo "docker non trovato" >&2; exit 1; }
command -v python3 >/dev/null || { echo "python3 non trovato" >&2; exit 1; }
command -v flock >/dev/null || { echo "flock non trovato" >&2; exit 1; }

LOCK_FILE="${SPENDY_MCP_LOCK:-/run/lock/spendy-mcp-toggle.lock}"
if ! { exec 9>"$LOCK_FILE"; } 2>/dev/null; then
    echo "Errore: impossibile aprire il lock $LOCK_FILE." >&2
    exit 1
fi
if ! flock -n 9; then
    echo "Errore: lock $LOCK_FILE non acquisibile (un altro toggle MCP è in corso)." >&2
    exit 1
fi

HEALTH_ATTEMPTS="${SPENDY_MCP_HEALTH_ATTEMPTS:-15}"
HEALTH_INTERVAL="${SPENDY_MCP_HEALTH_INTERVAL:-2}"
[[ "$HEALTH_ATTEMPTS" =~ ^[0-9]+$ ]] || HEALTH_ATTEMPTS=15
[[ "$HEALTH_INTERVAL" =~ ^[0-9]+$ ]] || HEALTH_INTERVAL=2

mcp_catalog_ok() {
    "${DOCKER[@]}" "${ENV_ARGS[@]}" --profile mcp exec -T mcp python -c \
        "import json, urllib.request; data=json.loads(urllib.request.urlopen('http://127.0.0.1:8001/health', timeout=3).read().decode('utf-8')); tools=int(data.get('tools') or 0); catalog=data.get('catalog', 'loaded'); raise SystemExit(0 if data.get('status') == 'ok' and tools > 0 and catalog == 'loaded' else 1)" \
        </dev/null >/dev/null 2>&1
}

enabled="$(python3 - "$STATE" <<'PY'
import json
import sys
try:
    with open(sys.argv[1], encoding="utf-8") as handle:
        data = json.load(handle)
except Exception:
    print("0")
else:
    print("1" if data.get("enabled") else "0")
PY
)"

if [ "$enabled" = "1" ]; then
    echo "MCP: attivo, avvio del container ..."
    "${DOCKER[@]}" "${ENV_ARGS[@]}" --profile mcp up -d --no-deps mcp
    for ((attempt = 1; attempt <= HEALTH_ATTEMPTS; attempt++)); do
        if mcp_catalog_ok; then
            echo "MCP: catalogo verificato e servizio pronto."
            exit 0
        fi
        if [ "$attempt" -lt "$HEALTH_ATTEMPTS" ]; then
            sleep "$HEALTH_INTERVAL"
        fi
    done
    echo "Errore: MCP non ha caricato un catalogo valido (nessun tool disponibile)." >&2
    exit 1
else
    echo "MCP: disattivato, stop del container ..."
    "${DOCKER[@]}" "${ENV_ARGS[@]}" stop mcp >/dev/null 2>&1 || true
fi
