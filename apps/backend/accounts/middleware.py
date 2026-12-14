"""Timeout di inattività delle sessioni web e registrazione della scadenza."""
from __future__ import annotations

import re
import time

from django.conf import settings
from django.contrib.auth import logout
from django.http import JsonResponse
from rest_framework.authentication import get_authorization_header

from .audit import record_audit
from .mcp_context import reset_current_mcp_token
from .models import AuditEvent, DeviceToken, McpToken, User

ACTIVITY_KEY = "last_activity"
ABSOLUTE_KEY = "abs_created"
UPDATE_INTERVAL_SECONDS = 60

_PUBLIC_AUTH_PATHS = frozenset(
    {
        "/api/auth/login",
        "/api/auth/2fa/verify",
        "/api/auth/setup",
        "/api/auth/register",
        "/api/auth/csrf",
        "/api/auth/setup-status",
        "/api/v1/auth/login",
        "/api/v1/auth/2fa/verify",
        "/api/v1/auth/setup",
        "/api/v1/auth/register",
        "/api/v1/auth/csrf",
        "/api/v1/auth/setup-status",
        "/api/health",
        "/api/v1/health",
    }
)
_PUBLIC_PAIRING_PATTERN = re.compile(
    r"^/api(?:/v1)?/auth/pairings/(?:claim|[^/]+/(?:status|complete))$"
)


def _is_public_auth_path(path: str) -> bool:
    normalized = path.rstrip("/")
    if normalized in _PUBLIC_AUTH_PATHS:
        return True
    return bool(_PUBLIC_PAIRING_PATTERN.match(normalized))


def _has_valid_bearer_token(request) -> bool:
    """True only when the request carries an active device or MCP token.

    A malformed or non-Bearer Authorization header must not exempt the
    session from the idle timeout; only credentials that DRF can actually
    authenticate with are accepted here.
    """
    header = get_authorization_header(request).split()
    if len(header) != 2 or header[0].lower() != b"bearer":
        return False
    try:
        raw_key = header[1].decode("utf-8")
    except UnicodeError:
        return False
    if not raw_key:
        return False
    key_hash = DeviceToken.hash_key(raw_key)
    active = {"revoked_at__isnull": True, "user__status": User.Status.ACTIVE}
    if DeviceToken.objects.filter(key_hash=key_hash, **active).exists():
        return True
    return McpToken.objects.filter(key_hash=key_hash, **active).exists()


class SessionIdleTimeoutMiddleware:
    """Chiude la sessione dopo ``SESSION_IDLE_TIMEOUT_SECONDS`` di inattività.

    BUG-069: la durata assoluta (``SESSION_COOKIE_AGE``) è applicata qui
    tramite il marcatore ``abs_created``, perché da sola sarebbe sliding.
    Le richieste con header Authorization Bearer valido (device token o token
    MCP attivo) sono esonerate: l'utente della sessione non deve bloccare
    l'autenticazione a token. Un header arbitrario o un token non valido non
    esenta la sessione. Gli endpoint pubblici di accesso non vengono bloccati
    da un vecchio cookie di sessione scaduto. Per le API
    la scadenza risponde ``401`` con codice ``session_expired``; il
    frontend reindirizza al login. L'attività viene aggiornata al massimo
    una volta al minuto per non scrivere la sessione a ogni richiesta.
    """

    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        user = getattr(request, "user", None)
        if user is not None and user.is_authenticated:
            if request.headers.get("Authorization") and _has_valid_bearer_token(
                request
            ):
                return self.get_response(request)
            now = time.time()
            last = request.session.get(ACTIVITY_KEY)
            try:
                last_value = float(last) if last is not None else None
            except (TypeError, ValueError):
                last_value = None
            absolute = request.session.get(ABSOLUTE_KEY)
            try:
                absolute_value = float(absolute) if absolute is not None else None
            except (TypeError, ValueError):
                absolute_value = None
            if absolute_value is None:
                request.session[ABSOLUTE_KEY] = now
                absolute_value = now

            timeout = int(
                getattr(settings, "SESSION_IDLE_TIMEOUT_SECONDS", 7200)
            )
            absolute_timeout = int(
                getattr(settings, "SESSION_COOKIE_AGE", 43200)
            )
            expired_idle = (
                last_value is not None and now - last_value > timeout
            )
            expired_absolute = now - absolute_value > absolute_timeout
            if expired_idle or expired_absolute:
                record_audit(
                    request,
                    AuditEvent.Action.SESSION_EXPIRED,
                    actor=user,
                )
                logout(request)
                if request.path.startswith("/api/") and not _is_public_auth_path(
                    request.path
                ):
                    return JsonResponse(
                        {
                            "detail": "Sessione scaduta per inattività.",
                            "code": "session_expired",
                        },
                        status=401,
                    )
                return self.get_response(request)

            if last_value is None or now - last_value > UPDATE_INTERVAL_SECONDS:
                request.session[ACTIVITY_KEY] = now

        return self.get_response(request)


class McpAuditMiddleware:
    """Registra l'esito delle chiamate MCP autorizzate (DC-123)."""

    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        started = time.monotonic()
        response = None
        try:
            response = self.get_response(request)
            return response
        finally:
            token = getattr(request, "_mcp_token", None)
            if token is not None:
                status = getattr(response, "status_code", 500)
                record_audit(
                    request,
                    AuditEvent.Action.MCP_CALL,
                    actor=token.user,
                    target=getattr(request, "_mcp_operation", ""),
                    metadata={
                        "result": "ok" if status < 400 else "error",
                        "status": status,
                        "duration_ms": int(
                            (time.monotonic() - started) * 1000
                        ),
                    },
                )
            context = getattr(request, "_mcp_context", None)
            if context is not None:
                reset_current_mcp_token(context)
