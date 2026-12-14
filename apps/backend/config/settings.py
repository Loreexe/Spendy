"""Django settings for Spendy.

Configuration comes from environment variables so the same image runs in
development, CI and the Docker Compose deployment.
"""
import importlib.util
import os
from pathlib import Path

from django.core.exceptions import ImproperlyConfigured

BASE_DIR = Path(__file__).resolve().parent.parent


def env_bool(name: str, default: bool = False) -> bool:
    value = os.environ.get(name)
    if value is None:
        return default
    return value.strip().lower() in {"1", "true", "yes", "on"}


def env_list(name: str, default: str = "") -> list[str]:
    return [item.strip() for item in os.environ.get(name, default).split(",") if item.strip()]


DEBUG = env_bool("DJANGO_DEBUG", False)
SECRET_KEY = os.environ.get("DJANGO_SECRET_KEY", "").strip()
if not SECRET_KEY:
    if DEBUG:
        SECRET_KEY = "dev-insecure-change-me"
    else:
        raise ImproperlyConfigured(
            "DJANGO_SECRET_KEY non impostata: è obbligatoria quando DJANGO_DEBUG=0."
        )
def read_version() -> str:
    """Versione applicativa: variabile d'ambiente o file VERSION del monorepo.

    In Docker Compose la variabile è sempre impostata dal compose; in sviluppo
    e nei test si legge il file `VERSION` alla radice, così non esiste un
    secondo valore hardcoded da tenere allineato (BUG-006).
    """
    value = os.environ.get("SPENDY_VERSION", "").strip()
    if value:
        return value
    for candidate in (BASE_DIR / "VERSION", BASE_DIR.parent.parent / "VERSION"):
        try:
            value = candidate.read_text(encoding="utf-8", errors="replace").strip()
        except OSError:
            continue
        if value:
            return value
    return "0.0.0"


SPENDY_VERSION = read_version()
AUDIT_RETENTION_DAYS = int(
    os.environ.get("SPENDY_AUDIT_RETENTION_DAYS", "180")
)
MCP_AUDIT_RETENTION_DAYS = int(
    os.environ.get("SPENDY_MCP_AUDIT_RETENTION_DAYS", "30")
)
MCP_RATE_LIMIT_PER_MINUTE = int(
    os.environ.get("SPENDY_MCP_RATE_LIMIT_PER_MINUTE", "60")
)
MCP_WRITE_RATE_LIMIT_PER_MINUTE = int(
    os.environ.get("SPENDY_MCP_WRITE_RATE_LIMIT_PER_MINUTE", "20")
)
MCP_CONTROL_FILE = os.environ.get(
    "SPENDY_MCP_CONTROL_FILE", str(BASE_DIR / "mcp-control" / "state.json")
)
BACKUP_STATUS_FILE = os.environ.get(
    "SPENDY_BACKUP_STATUS_FILE", str(BASE_DIR / "backup-status" / "status.json")
)
ALLOWED_HOSTS = env_list("DJANGO_ALLOWED_HOSTS", "localhost,127.0.0.1")
CSRF_TRUSTED_ORIGINS = env_list(
    "CSRF_TRUSTED_ORIGINS", "http://localhost:5173,http://localhost:8080"
)

INSTALLED_APPS = [
    "django.contrib.contenttypes",
    "django.contrib.auth",
    "django.contrib.sessions",
    "django.contrib.messages",
    "django.contrib.staticfiles",
    "rest_framework",
    "drf_spectacular",
    "accounts",
    "core",
    "finance",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.contrib.auth.middleware.AuthenticationMiddleware",
    "accounts.middleware.McpAuditMiddleware",
    "accounts.middleware.SessionIdleTimeoutMiddleware",
    "django.contrib.messages.middleware.MessageMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "config.urls"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
                "django.contrib.auth.context_processors.auth",
                "django.contrib.messages.context_processors.messages",
            ],
        },
    },
]

WSGI_APPLICATION = "config.wsgi.application"
ASGI_APPLICATION = "config.asgi.application"

if os.environ.get("POSTGRES_HOST"):
    DATABASES = {
        "default": {
            "ENGINE": "django.db.backends.postgresql",
            "NAME": os.environ.get("POSTGRES_DB", "spendy"),
            "USER": os.environ.get("POSTGRES_USER", "spendy"),
            "PASSWORD": os.environ.get("POSTGRES_PASSWORD", ""),
            "HOST": os.environ["POSTGRES_HOST"],
            "PORT": os.environ.get("POSTGRES_PORT", "5432"),
            "CONN_MAX_AGE": 60,
        }
    }
else:
    # Local fallback for quick tests; Docker Compose and CI use PostgreSQL.
    DATABASES = {
        "default": {
            "ENGINE": "django.db.backends.sqlite3",
            "NAME": BASE_DIR / "db.sqlite3",
        }
    }

AUTH_USER_MODEL = "accounts.User"
AUTHENTICATION_BACKENDS = ["accounts.backends.EmailOrUsernameBackend"]

AUTH_PASSWORD_VALIDATORS = [
    {"NAME": "django.contrib.auth.password_validation.UserAttributeSimilarityValidator"},
    {"NAME": "django.contrib.auth.password_validation.MinimumLengthValidator"},
    {"NAME": "django.contrib.auth.password_validation.CommonPasswordValidator"},
    {"NAME": "django.contrib.auth.password_validation.NumericPasswordValidator"},
]

LANGUAGE_CODE = "it-it"
TIME_ZONE = "Europe/Rome"
USE_I18N = True
USE_TZ = True

STATIC_URL = "static/"
STATIC_ROOT = BASE_DIR / "staticfiles"

DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

SESSION_COOKIE_HTTPONLY = True
SESSION_COOKIE_SAMESITE = "Lax"
# BUG-069: SESSION_COOKIE_AGE alone is sliding (Django refreshes the expiry
# on every session save); the absolute cap is enforced by
# SessionIdleTimeoutMiddleware via the abs_created marker (Fase S).
SESSION_COOKIE_AGE = int(os.environ.get("SESSION_COOKIE_AGE", "43200"))
SESSION_EXPIRE_AT_BROWSER_CLOSE = env_bool(
    "SESSION_EXPIRE_AT_BROWSER_CLOSE", False
)
SESSION_IDLE_TIMEOUT_SECONDS = int(
    os.environ.get("SPENDY_SESSION_IDLE_TIMEOUT_SECONDS", "7200")
)
CSRF_COOKIE_SAMESITE = "Lax"
# Secure by default outside development; set SECURE_COOKIES=0 only for local HTTP.
SECURE_COOKIES = env_bool("SECURE_COOKIES", not DEBUG)
SESSION_COOKIE_SECURE = SECURE_COOKIES
CSRF_COOKIE_SECURE = SECURE_COOKIES
SECURE_PROXY_SSL_HEADER = ("HTTP_X_FORWARDED_PROTO", "https")
SECURE_SSL_REDIRECT = env_bool("SECURE_SSL_REDIRECT", False)
SECURE_HSTS_SECONDS = int(os.environ.get("SECURE_HSTS_SECONDS", "0"))
SECURE_HSTS_INCLUDE_SUBDOMAINS = env_bool(
    "SECURE_HSTS_INCLUDE_SUBDOMAINS", False
)
SECURE_HSTS_PRELOAD = env_bool("SECURE_HSTS_PRELOAD", False)
SECURE_CONTENT_TYPE_NOSNIFF = True
SECURE_REFERRER_POLICY = "strict-origin-when-cross-origin"
SECURE_CROSS_ORIGIN_OPENER_POLICY = "same-origin"
X_FRAME_OPTIONS = "DENY"

REST_FRAMEWORK = {
    "DEFAULT_AUTHENTICATION_CLASSES": [
        "accounts.mcp_authentication.McpTokenAuthentication",
        "accounts.authentication.DeviceTokenAuthentication",
        "rest_framework.authentication.SessionAuthentication",
    ],
    "DEFAULT_PERMISSION_CLASSES": [
        "rest_framework.permissions.AllowAny",
    ],
    "DEFAULT_RENDERER_CLASSES": [
        "rest_framework.renderers.JSONRenderer",
    ],
    "DEFAULT_SCHEMA_CLASS": "drf_spectacular.openapi.AutoSchema",
    "EXCEPTION_HANDLER": "config.exceptions.spendy_exception_handler",
    "DEFAULT_THROTTLE_RATES": {
        "login": "10/min",
        "register": "5/hour",
        "pairing": "20/min",
        "two_factor": "10/min",
        # BUG-068: endpoints that verify the current password.
        "password": "15/hour",
    },
}

# BUG-064: login lockout and throttles must be shared across the gunicorn
# workers. With REDIS_URL (set in Compose) the cache lives in Redis;
# otherwise a larger per-process LocMemCache is used (local dev/tests).
REDIS_URL = os.environ.get("REDIS_URL", "").strip()
if REDIS_URL:
    if importlib.util.find_spec("redis") is None:
        raise ImproperlyConfigured(
            "REDIS_URL è impostato ma il pacchetto Python 'redis' non è "
            "installabile/importabile: installalo o rimuovi REDIS_URL per "
            "usare la cache locale."
        )
    CACHES = {
        "default": {
            "BACKEND": "django.core.cache.backends.redis.RedisCache",
            "LOCATION": REDIS_URL,
        }
    }
else:
    CACHES = {
        "default": {
            "BACKEND": "django.core.cache.backends.locmem.LocMemCache",
            "OPTIONS": {"MAX_ENTRIES": 10000},
        }
    }

# Per-IP and per-identifier failed-login lockout. This complements DRF's
# request throttling and is kept in the cache.
SPECTACULAR_SETTINGS = {
    "TITLE": "Spendy API",
    "DESCRIPTION": "Contratto dell'API v1 per il client nativo e il web.",
    "VERSION": SPENDY_VERSION,
    "SERVE_INCLUDE_SCHEMA": False,
    "COMPONENT_SPLIT_REQUEST": True,
}

LOGIN_MAX_ATTEMPTS = int(os.environ.get("SPENDY_LOGIN_MAX_ATTEMPTS", "5"))
LOGIN_LOCKOUT_SECONDS = int(os.environ.get("SPENDY_LOGIN_LOCKOUT_SECONDS", "900"))

# QR pairing: token monouso valido 5 minuti (DC-103).
DEVICE_PAIRING_TTL_SECONDS = int(
    os.environ.get("SPENDY_DEVICE_PAIRING_TTL_SECONDS", "300")
)

# Savings automation retry policy. The first version uses a bounded retry with
# growing waits; the values stay configurable because OQ-AUT-09 is not closed.
AUTOMATION_MAX_ATTEMPTS = int(
    os.environ.get("SPENDY_AUTOMATION_MAX_ATTEMPTS", "3")
)
AUTOMATION_RETRY_DELAYS = [
    int(value)
    for value in os.environ.get(
        "SPENDY_AUTOMATION_RETRY_DELAYS", "60,300,900"
    ).split(",")
    if value.strip()
]

# Proxies whose X-Forwarded-For header is trusted (frontend container / NPM).
# BUG-063: only localhost and the Docker network are trusted by default.
# Trusting the whole LAN lets a LAN client spoof X-Forwarded-For (and thus
# look like 127.0.0.1 to the setup gate). Add the exact NPM address here
# if NPM sits on the LAN.
TRUSTED_PROXY_CIDRS = env_list(
    "TRUSTED_PROXY_CIDRS",
    "127.0.0.0/8,172.16.0.0/12",
)

# Networks allowed to complete the first-run admin setup (DC-052):
# localhost and Tailscale (IPv4 CGNAT and IPv6 range).
SETUP_ALLOWED_CIDRS = env_list(
    "SETUP_ALLOWED_CIDRS",
    "127.0.0.0/8,::1/128,100.64.0.0/10,fd7a:115c:a1e0::/48",
)

LOGGING = {
    "version": 1,
    "disable_existing_loggers": False,
    "handlers": {"console": {"class": "logging.StreamHandler"}},
    "root": {"handlers": ["console"], "level": "INFO"},
}
