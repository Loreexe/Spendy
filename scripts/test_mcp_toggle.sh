#!/usr/bin/env bash
# Test del toggle host-side MCP: verifica comandi Docker, catalogo e lock.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE="$(mktemp -d)"
trap 'rm -rf "$BASE"' EXIT

mkdir -p "$BASE/bin" "$BASE/repo/mcp-control"
cat > "$BASE/bin/docker" <<'DOCKER'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$DOCKER_LOG"
for arg in "$@"; do
    if [ "$arg" = "exec" ] && [ "${MCP_HEALTH_FAIL:-0}" = "1" ]; then
        exit 1
    fi
done
exit 0
DOCKER
chmod +x "$BASE/bin/docker"
cp "$SCRIPT_DIR/mcp_toggle.sh" "$BASE/repo/mcp_toggle.sh"
chmod +x "$BASE/repo/mcp_toggle.sh"
export SPENDY_MCP_LOCK="$BASE/mcp-toggle.lock"

fail() {
    echo "TEST FALLITO: $*" >&2
    exit 1
}

printf '{"enabled": true}\n' > "$BASE/repo/mcp-control/state.json"
DOCKER_LOG="$BASE/on.log" SPENDY_ROOT="$BASE/repo" \
    PATH="$BASE/bin:$PATH" SPENDY_MCP_CONTROL_FILE="$BASE/repo/mcp-control/state.json" \
    "$BASE/repo/mcp_toggle.sh"
grep -q -- "--profile mcp up -d --no-deps mcp" "$BASE/on.log" ||
    fail "avvio MCP assente"
grep -q -- "exec -T mcp" "$BASE/on.log" ||
    fail "verifica del catalogo MCP assente"

printf '{"enabled": false}\n' > "$BASE/repo/mcp-control/state.json"
DOCKER_LOG="$BASE/off.log" SPENDY_ROOT="$BASE/repo" \
    PATH="$BASE/bin:$PATH" SPENDY_MCP_CONTROL_FILE="$BASE/repo/mcp-control/state.json" \
    "$BASE/repo/mcp_toggle.sh"
grep -q -- "stop mcp" "$BASE/off.log" ||
    fail "stop MCP assente"

printf 'non-json\n' > "$BASE/repo/mcp-control/state.json"
DOCKER_LOG="$BASE/invalid.log" SPENDY_ROOT="$BASE/repo" \
    PATH="$BASE/bin:$PATH" SPENDY_MCP_CONTROL_FILE="$BASE/repo/mcp-control/state.json" \
    "$BASE/repo/mcp_toggle.sh"
grep -q -- "stop mcp" "$BASE/invalid.log" ||
    fail "flag non valido non spegne"

printf '{"enabled": true}\n' > "$BASE/repo/mcp-control/state.json"
set +e
DOCKER_LOG="$BASE/health.log" MCP_HEALTH_FAIL=1 \
    SPENDY_MCP_HEALTH_ATTEMPTS=1 SPENDY_MCP_HEALTH_INTERVAL=0 \
    SPENDY_ROOT="$BASE/repo" PATH="$BASE/bin:$PATH" \
    SPENDY_MCP_CONTROL_FILE="$BASE/repo/mcp-control/state.json" \
    "$BASE/repo/mcp_toggle.sh" > "$BASE/health.err" 2>&1
code=$?
set -e
if [ "$code" -eq 0 ]; then
    fail "catalogo MCP non caricato non ha fatto fallire il toggle"
fi
grep -q "catalogo valido" "$BASE/health.err" ||
    fail "errore catalogo MCP mancante"

(
    exec 9>"$SPENDY_MCP_LOCK"
    flock -n 9
    sleep 3
) &
holder=$!
for _ in $(seq 1 50); do
    if ! flock -n "$SPENDY_MCP_LOCK" true 2>/dev/null; then
        break
    fi
    sleep 0.05
done
set +e
DOCKER_LOG="$BASE/lock.log" SPENDY_ROOT="$BASE/repo" \
    PATH="$BASE/bin:$PATH" SPENDY_MCP_CONTROL_FILE="$BASE/repo/mcp-control/state.json" \
    "$BASE/repo/mcp_toggle.sh" > "$BASE/lock.err" 2>&1
code=$?
set -e
kill "$holder" 2>/dev/null || true
wait "$holder" 2>/dev/null || true
if [ "$code" -eq 0 ]; then
    fail "lock MCP occupato non ha fatto fallire il toggle"
fi
grep -q "non acquisibile" "$BASE/lock.err" ||
    fail "errore lock MCP assente"

echo "Test mcp_toggle.sh: OK"
