#!/usr/bin/env bash
#
# Test di regressione per scripts/update.sh.
# Crea un repository temporaneo con un remote locale e simula Docker/curl, poi
# esegue lo script via standard input (come nel bootstrap) per verificare che i
# comandi figli non consumino il resto dello script.
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
UPDATE_SCRIPT="$SCRIPT_DIR/update.sh"
BASE="$(mktemp -d)"
trap 'rm -rf "$BASE"' EXIT

fail() {
    echo "TEST FALLITO: $*" >&2
    exit 1
}

mkdir -p "$BASE/bin"
cat > "$BASE/bin/docker" <<'EOF'
#!/usr/bin/env bash
if [ -n "${DOCKER_LOG:-}" ]; then
    printf '%s\n' "$*" >> "$DOCKER_LOG"
fi
for arg in "$@"; do
    if [ "$arg" = "build" ]; then
        if [ "${FAIL_TARGET:-0}" = "1" ] && [ "$(cat VERSION)" = "0.6.0" ]; then
            exit 1
        fi
        exit 0
    fi
done
for arg in "$@"; do
    if [ "$arg" = "config" ]; then
        if [ "${ENABLE_MCP:-0}" = "1" ]; then
            printf 'mcp\n'
        fi
        exit 0
    fi
done
for arg in "$@"; do
    if [ "$arg" = "printenv" ]; then
        printf '%s\n' "${SPENDY_VERSION:-}"
        exit 0
    fi
done
for arg in "$@"; do
    if [ "$arg" = "exec" ]; then
        if printf '%s\n' "$@" | grep -q "8001/health"; then
            if [ "${MCP_HEALTH_FAIL:-0}" = "1" ] &&
                [ "$(cat VERSION)" = "${MCP_FAIL_VERSION:-0.7.0}" ]; then
                exit 1
            fi
        fi
        exit 0
    fi
done
exit 0
EOF
cat > "$BASE/bin/curl" <<'EOF'
#!/usr/bin/env bash
if [ -f maintenance/on ]; then
    printf 503
elif [ "${FAIL_FRONTEND_OK:-0}" = "1" ]; then
    printf 503
else
    printf 200
fi
EOF
chmod +x "$BASE/bin/docker" "$BASE/bin/curl"
export PATH="$BASE/bin:$PATH"
export SPENDY_UPDATE_LOCK="$BASE/update.lock"
export SPENDY_UPDATE_HEALTH_ATTEMPTS=2
export SPENDY_UPDATE_HEALTH_INTERVAL=0

git init -q --bare "$BASE/origin.git"
git init -q "$BASE/work"
cd "$BASE/work"
git config user.email test@example.com
git config user.name Test
mkdir -p scripts
cp "$UPDATE_SCRIPT" scripts/update.sh
chmod +x scripts/update.sh
printf '.env\nmaintenance/\nmcp-control/\n' > .gitignore
printf 'SPENDY_VERSION=0.5.0\n' > .env
printf '0.5.0\n' > VERSION
git add .gitignore VERSION scripts/update.sh
git commit -qm "release 0.5.0"
git tag -a v0.5.0 -m v0.5.0
git remote add origin "$BASE/origin.git"
git push -q origin HEAD:main --tags

echo "Test 1: aggiornamento via stdin ..."
SPENDY_ROOT="$BASE/work" bash -s -- --no-backup v0.5.0 < scripts/update.sh
[ -f maintenance/on ] && fail "manutenzione ancora attiva dopo il successo"
grep -q '^SPENDY_VERSION=0.5.0$' .env || fail ".env non aggiornato"
[ "$(git show HEAD:VERSION)" = "0.5.0" ] || fail "HEAD inatteso"

echo "Test 2: rollback dopo build fallita ..."
printf '0.6.0\n' > VERSION
git add VERSION
git commit -qm "release 0.6.0"
git tag -a v0.6.0 -m v0.6.0
git push -q origin HEAD:main --tags
git checkout -q v0.5.0
set +e
FAIL_TARGET=1 SPENDY_ROOT="$BASE/work" bash -s -- --no-backup v0.6.0 \
    < scripts/update.sh > "$BASE/rollback.log" 2>&1
code=$?
set -e
if [ "$code" -ne 1 ]; then
    cat "$BASE/rollback.log" >&2
    fail "exit code del rollback: $code (atteso 1)"
fi
grep -q "Rollback completato" "$BASE/rollback.log" ||
    fail "messaggio di rollback assente"
[ -f maintenance/on ] && fail "manutenzione ancora attiva dopo il rollback"
grep -q '^SPENDY_VERSION=0.5.0$' .env || fail ".env non ripristinato"
[ "$(git show HEAD:VERSION)" = "0.5.0" ] || fail "HEAD non ripristinato"

echo "Test 3: upgrade fallisce se il catalogo MCP non è pronto ..."
printf '0.7.0\n' > VERSION
git add VERSION
git commit -qm "release 0.7.0"
git tag -a v0.7.0 -m v0.7.0
git push -q origin "refs/tags/v0.7.0"
git checkout -q v0.5.0
mkdir -p mcp-control
printf '{"enabled": true}\n' > mcp-control/state.json
set +e
ENABLE_MCP=1 MCP_HEALTH_FAIL=1 DOCKER_LOG="$BASE/mcp-docker.log" \
    SPENDY_ROOT="$BASE/work" bash -s -- --no-backup v0.7.0 \
    < scripts/update.sh > "$BASE/mcp.log" 2>&1
code=$?
set -e
if [ "$code" -ne 1 ]; then
    cat "$BASE/mcp.log" >&2
    fail "exit code MCP non pronto: $code (atteso 1)"
fi
grep -q "MCP non risponde" "$BASE/mcp.log" ||
    fail "messaggio health MCP assente"
grep -q "8001/health" "$BASE/mcp-docker.log" ||
    fail "verifica del catalogo MCP assente"
grep -q "Rollback completato" "$BASE/mcp.log" ||
    fail "rollback dopo errore MCP assente"
[ -f maintenance/on ] && fail "manutenzione ancora attiva dopo rollback MCP"

echo "Test 4: update concorrente bloccato dal lock ..."
(
    exec 9>"$SPENDY_UPDATE_LOCK"
    flock -n 9
    sleep 3
) &
holder=$!
for _ in $(seq 1 50); do
    if ! flock -n "$SPENDY_UPDATE_LOCK" true 2>/dev/null; then
        break
    fi
    sleep 0.05
done
set +e
SPENDY_ROOT="$BASE/work" bash -s -- --no-backup v0.5.0 \
    < scripts/update.sh > "$BASE/lock.log" 2>&1
code=$?
set -e
kill "$holder" 2>/dev/null || true
wait "$holder" 2>/dev/null || true
if [ "$code" -eq 0 ]; then
    fail "update concorrente non bloccato dal lock"
fi
grep -q "un altro aggiornamento" "$BASE/lock.log" ||
    fail "messaggio lock update assente"

echo "Test 5: rollback verifica il frontend prima di chiudere la manutenzione ..."
set +e
FAIL_TARGET=1 FAIL_FRONTEND_OK=1 \
    SPENDY_ROOT="$BASE/work" bash -s -- --no-backup v0.6.0 \
    < scripts/update.sh > "$BASE/frontend.log" 2>&1
code=$?
set -e
if [ "$code" -ne 2 ]; then
    cat "$BASE/frontend.log" >&2
    fail "exit code rollback frontend: $code (atteso 2)"
fi
grep -q "Rollback completato" "$BASE/frontend.log" &&
    fail "rollback dichiarato completato con frontend 503"
grep -q "frontend non risponde con 200" "$BASE/frontend.log" ||
    fail "messaggio verifica frontend assente"
[ -f maintenance/on ] || fail "manutenzione rimossa nonostante il frontend 503"

echo "Test update.sh: OK"
