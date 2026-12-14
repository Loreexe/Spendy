"""Servizio MCP di Spendy: adattatore tra MCP e l'API v1 (DC-123).

Il servizio non accede al database: ogni tool inoltra la richiesta all'API
Spendy con l'header ``Authorization`` del client. Il backend applica token,
permessi per operazione, rate limit e audit.
"""
from __future__ import annotations

import asyncio
import base64
import ipaddress
import json
import os
import sys
import time
from contextvars import ContextVar
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlencode
from urllib.request import Request, urlopen

from mcp.server.mcpserver import Context, MCPServer

BACKEND_URL = os.environ.get("SPENDY_BACKEND_URL", "http://backend:8000").rstrip("/")
HOST = os.environ.get("MCP_HOST", "0.0.0.0")
PORT = int(os.environ.get("MCP_PORT", "8001"))
TIMEOUT = float(os.environ.get("SPENDY_MCP_BACKEND_TIMEOUT", "20"))
BACKEND_HOST_HEADER = os.environ.get("SPENDY_BACKEND_HOST_HEADER", "localhost")

_current_authorization: ContextVar[str] = ContextVar(
    "spendy_mcp_authorization", default=""
)
_current_forwarded_for: ContextVar[str] = ContextVar(
    "spendy_mcp_forwarded_for", default=""
)
TOOL_TO_OPERATION: dict[str, str] = {}


def _fetch_json(url: str, authorization: str = "") -> dict:
    request = Request(
        url,
        headers={"Accept": "application/json", "Host": BACKEND_HOST_HEADER},
    )
    if authorization:
        request.add_header("Authorization", authorization)
    with urlopen(request, timeout=TIMEOUT) as response:
        return json.loads(response.read().decode("utf-8"))


def load_operations(
    retries: int | None = None, delay: float | None = None
) -> list[dict]:
    """Carica il catalogo dal backend con retry e fallisce se vuoto.

    Un catalogo vuoto o non raggiungibile non deve degradare silenziosamente
    il servizio a zero tool: dopo i tentativi previsti l'avvio fallisce.
    """
    if retries is None:
        retries = int(os.environ.get("SPENDY_MCP_CATALOG_RETRIES", "5"))
    if delay is None:
        delay = float(os.environ.get("SPENDY_MCP_CATALOG_RETRY_DELAY", "2"))
    attempts = max(1, retries)
    last_error: Exception | None = None
    for attempt in range(1, attempts + 1):
        try:
            payload = _fetch_json(f"{BACKEND_URL}/api/v1/mcp/catalog/")
            if not isinstance(payload, dict):
                raise ValueError("risposta del catalogo non valida")
            operations = payload.get("operations")
            if not isinstance(operations, list) or not operations:
                raise ValueError("catalogo MCP vuoto o senza elenco operations")
            return list(operations)
        except (OSError, ValueError, URLError) as exc:
            last_error = exc
            print(
                "[mcp] catalogo non caricato "
                f"(tentativo {attempt}/{attempts}): {exc}",
                file=sys.stderr,
                flush=True,
            )
            if attempt < attempts and delay > 0:
                time.sleep(delay)
    raise RuntimeError(
        f"Catalogo MCP non caricato dopo {attempts} tentativi: {last_error}"
    )


def _bearer_value(authorization: str) -> str:
    parts = authorization.strip().split(None, 1)
    if len(parts) == 2 and parts[0].lower() == "bearer":
        return parts[1].strip()
    return ""


def fetch_enabled_operations(authorization: str) -> set[str]:
    """Return enabled operations; raise a clear MCP error on bad credentials."""
    try:
        payload = _fetch_json(
            f"{BACKEND_URL}/api/v1/mcp/context/", authorization
        )
    except HTTPError as exc:
        if exc.code == 401:
            raise ValueError(
                "Token MCP non valido o revocato (HTTP 401). Crea un nuovo "
                "token in Spendy → Impostazioni → MCP e aggiorna il client."
            ) from exc
        if exc.code == 403:
            raise ValueError(
                "Token MCP non autorizzato (HTTP 403). Controlla i permessi "
                "del token in Spendy → Impostazioni → MCP."
            ) from exc
        raise ValueError(
            f"Spendy non ha potuto verificare il token MCP (HTTP {exc.code})."
        ) from exc
    except (OSError, ValueError, URLError) as exc:
        raise ValueError(
            "Spendy non è raggiungibile per verificare il token MCP."
        ) from exc
    permissions = payload.get("permissions") or {}
    return set(permissions.keys())


def _authorization_from(ctx: Context) -> str:
    headers = ctx.headers or {}
    for key, value in headers.items():
        if str(key).lower() == "authorization":
            return str(value)
    return ""


def _sanitize_forwarded_for(value: object) -> str:
    """Keep only valid IP addresses from an X-Forwarded-For style header."""
    entries: list[str] = []
    for raw in str(value or "").split(","):
        candidate = raw.strip()
        if not candidate:
            continue
        if candidate.startswith("[") and candidate.endswith("]"):
            candidate = candidate[1:-1]
        try:
            address = ipaddress.ip_address(candidate)
        except ValueError:
            continue
        entries.append(str(address))
        if len(entries) >= 10:
            break
    return ", ".join(entries)


def _extract_forwarded_for(headers) -> str:
    xff = ""
    real_ip = ""
    items = headers.items() if hasattr(headers, "items") else headers or []
    for key, value in items:
        name = key.decode("latin-1") if isinstance(key, bytes) else str(key)
        name = name.lower()
        if isinstance(value, bytes):
            value = value.decode("latin-1", "replace")
        if name == "x-forwarded-for" and not xff:
            xff = _sanitize_forwarded_for(value)
        elif name == "x-real-ip" and not real_ip:
            real_ip = _sanitize_forwarded_for(value)
    return xff or real_ip


def _forwarded_for_from(ctx: Context) -> str:
    headers = ctx.headers or {}
    return _extract_forwarded_for(headers) or _current_forwarded_for.get()


def _call_backend(
    authorization: str,
    operation: dict,
    params: dict,
    forwarded_for: str = "",
):
    path = operation["path"]
    method = operation["method"]
    payload = dict(params or {})
    if operation.get("needs_id"):
        item_id = payload.pop("id", None)
        if item_id is None or not str(item_id).strip():
            raise ValueError("Parametro 'id' obbligatorio per questa operazione.")
        raw_id = str(item_id)
        if raw_id in {".", ".."}:
            raise ValueError("Parametro 'id' non valido.")
        path = path.replace("{id}", quote(raw_id, safe=""))
    url = f"{BACKEND_URL}{path}"
    headers = {
        "Accept": "application/json",
        "Authorization": authorization,
        "Host": BACKEND_HOST_HEADER,
    }
    client_chain = _sanitize_forwarded_for(forwarded_for)
    if client_chain:
        headers["X-Forwarded-For"] = client_chain
    data = None
    if method in {"GET", "DELETE"}:
        if payload:
            url += "?" + urlencode(payload, doseq=True)
    else:
        data = json.dumps(payload).encode("utf-8")
        headers["Content-Type"] = "application/json"
    request = Request(url, data=data, method=method, headers=headers)
    try:
        with urlopen(request, timeout=TIMEOUT) as response:
            content_type = response.headers.get("Content-Type", "")
            body = response.read()
    except HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")
        try:
            parsed = json.loads(detail)
            message = parsed.get("detail") or parsed
        except ValueError:
            message = detail[:500]
        if exc.code == 401:
            raise ValueError(
                "Token MCP non valido o revocato (HTTP 401). Crea un nuovo "
                "token in Spendy → Impostazioni → MCP."
            ) from exc
        if exc.code == 403:
            raise ValueError(
                f"Operazione non consentita per questo token MCP (HTTP 403): "
                f"{message}"
            ) from exc
        raise ValueError(f"Spendy API {exc.code}: {message}") from exc
    except URLError as exc:
        raise ValueError(f"Spendy API non raggiungibile: {exc.reason}") from exc
    if "application/json" in content_type:
        return json.loads(body.decode("utf-8"))
    return {
        "content_type": content_type or "application/octet-stream",
        "content_base64": base64.b64encode(body).decode("ascii"),
    }


def make_tool(operation: dict):
    async def tool(ctx: Context, params: dict | None = None) -> dict:
        authorization = _authorization_from(ctx)
        token = _bearer_value(authorization)
        if not token:
            raise ValueError(
                "Token MCP mancante: aggiungi l'header "
                "Authorization: Bearer mcp_… al client."
            )
        if not token.startswith("mcp_"):
            raise ValueError(
                "Il token configurato non è un token MCP: deve iniziare con "
                "mcp_. Non usare un token di Dispositivi; crealo in "
                "Spendy → Impostazioni → MCP."
            )
        return await asyncio.to_thread(
            _call_backend,
            authorization,
            operation,
            params or {},
            _forwarded_for_from(ctx),
        )

    tool.__name__ = operation["tool_name"]
    tool.__doc__ = (
        f"{operation['label']} — {operation['method']} {operation['path']}"
    )
    return tool


class SpendyMCPServer(MCPServer):
    async def list_tools(self):
        tools = await super().list_tools()
        authorization = _current_authorization.get()
        if not authorization:
            raise ValueError(
                "Token MCP mancante: configura Authorization: Bearer mcp_… "
                "nel client."
            )
        token = _bearer_value(authorization)
        if not token.startswith("mcp_"):
            raise ValueError(
                "Il token configurato non è un token MCP (deve iniziare con "
                "mcp_). Crealo in Spendy → Impostazioni → MCP; non usare un "
                "token di Dispositivi."
            )
        enabled = await asyncio.to_thread(
            fetch_enabled_operations, authorization
        )
        return [
            tool
            for tool in tools
            if TOOL_TO_OPERATION.get(tool.name) in enabled
        ]


class BearerMiddleware:
    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope.get("type") != "http":
            await self.app(scope, receive, send)
            return
        headers = dict(scope.get("headers", []))
        raw = headers.get(b"authorization", b"").decode("utf-8", "replace")
        forwarded_for = _extract_forwarded_for(scope.get("headers", []))
        context_token = _current_authorization.set(raw)
        forwarded_token = _current_forwarded_for.set(forwarded_for)
        try:
            await self.app(scope, receive, send)
        finally:
            _current_authorization.reset(context_token)
            _current_forwarded_for.reset(forwarded_token)


def health_payload(tool_count: int) -> tuple[dict, int]:
    if tool_count <= 0:
        return {"status": "error", "catalog": "not_loaded", "tools": 0}, 503
    return {"status": "ok", "catalog": "loaded", "tools": tool_count}, 200


def build_app():
    operations = load_operations()
    TOOL_TO_OPERATION.clear()
    mcp = SpendyMCPServer(
        "Spendy",
        version=os.environ.get("SPENDY_VERSION", "0.0.0"),
        instructions=(
            "Gestisci le finanze personali Spendy rispettando i permessi del "
            "token. Le scritture sono immediate e tracciate; i movimenti scritti "
            "via MCP ricevono il tag AI."
        ),
    )
    for operation in operations:
        TOOL_TO_OPERATION[operation["tool_name"]] = operation["id"]
        mcp.add_tool(
            make_tool(operation),
            name=operation["tool_name"],
            description=f"{operation['label']} ({operation['kind']})",
        )
    app = mcp.streamable_http_app(
        streamable_http_path="/mcp",
        json_response=True,
        stateless_http=True,
        host=HOST,
    )

    async def health(request):
        from starlette.responses import JSONResponse

        payload, status_code = health_payload(len(operations))
        return JSONResponse(payload, status_code=status_code)

    from starlette.routing import Route

    app.router.routes.append(Route("/health", health))
    return BearerMiddleware(app)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(build_app(), host=HOST, port=PORT)
