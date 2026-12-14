"""Profile archive: ZIP of CSV files for personal backup and migration (DC-074).

The archive is intentionally simple and self-describing: six CSV files plus a
JSON manifest with counts and SHA-256 checksums. ``build_archive`` exports a
profile; ``analyze_archive`` validates an uploaded archive; ``restore_archive``
writes it back into an empty profile inside a single transaction. Archives with
``schema`` 1 (before investments) are still analyzed and restored.

The CSV files use the same Italian conventions as the movements export: UTF-8
with BOM, ``;`` delimiter, CRLF and comma decimals. Dates are ISO-8601 so the
archive stays unambiguous; the register export keeps its human format.
"""
from __future__ import annotations

import base64
import csv
import hashlib
import hmac
import io
import json
import re
import uuid
import zipfile
import zlib
from collections import defaultdict
from datetime import date, datetime, time
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation

from django.conf import settings
from django.core.exceptions import ValidationError as DjangoValidationError
from django.core.validators import validate_email
from django.db import connection
from django.db import transaction as db_transaction
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .csv_safety import restore_csv_text, sanitize_csv_text
from .models import (
    ZERO,
    CATEGORY_ICONS,
    DEFAULT_CATEGORIES,
    DEFAULT_CATEGORY_ICON,
    DEFAULT_CATEGORY_NAME,
    Account,
    Automation,
    AutomationExecution,
    Category,
    InvestmentOperation,
    InvestmentPosition,
    Line,
    Profile,
    SavingsAccount,
    Tag,
    Transaction,
    default_category_icon,
    ensure_default_categories,
)

SCHEMA = 7
SUPPORTED_SCHEMAS = {1, 2, 3, 4, 5, 6, 7}
DEFAULT_MOVEMENT_TIME = time(12, 0)
PROFILE_NAME = "profilo.json"
UUID_NAMESPACE = uuid.UUID("6b6e4c7e-2f1a-4f3e-9d6f-7c3f0a2b9d11")
SCOPE = "backup-profilo"
DELIMITER = ";"
BOM = b"\xef\xbb\xbf"
MANIFEST_NAME = "manifest.json"
MONEY_PLACES = Decimal("0.01")
QUANTITY_PLACES = Decimal("0.00000001")

MAX_ARCHIVE_BYTES = 25 * 1024 * 1024
MAX_UNCOMPRESSED_BYTES = 100 * 1024 * 1024
MAX_ENTRIES = 16

ACCOUNT_HEADER = (
    "id",
    "nome",
    "tipo_codice",
    "tipo_etichetta",
    "saldo_iniziale",
    "valuta",
    "archiviato",
    "creato_il",
    "aggiornato_il",
)
SAVINGS_HEADER = (
    "id",
    "nome",
    "conto_appoggio_id",
    "conto_appoggio",
    "creato_il",
    "aggiornato_il",
)
TRANSACTION_HEADER = (
    "id",
    "tipo_codice",
    "tipo_etichetta",
    "data",
    "descrizione",
    "importo",
    "creato_il",
    "aggiornato_il",
)
SCHEMA3_TRANSACTION_HEADER = TRANSACTION_HEADER + (
    "categoria_id",
    "categoria_nome",
)
SCHEMA4_TRANSACTION_HEADER = SCHEMA3_TRANSACTION_HEADER + ("uuid",)
SCHEMA5_TRANSACTION_HEADER = SCHEMA4_TRANSACTION_HEADER + ("ora",)
CATEGORY_HEADER = (
    "id",
    "nome",
    "predefinita",
    "iniziale",
)
SCHEMA4_CATEGORY_HEADER = CATEGORY_HEADER + ("uuid",)
SCHEMA5_CATEGORY_HEADER = SCHEMA4_CATEGORY_HEADER + ("icona",)
TAG_HEADER = (
    "id",
    "nome",
)
MOVTAG_HEADER = (
    "movimento_id",
    "tag_id",
)
LINE_HEADER = (
    "id",
    "movimento_id",
    "conto_id",
    "conto",
    "salvadanaio_id",
    "salvadanaio",
    "ruolo_codice",
    "ruolo_etichetta",
    "importo_firmato",
)
POSITION_HEADER = (
    "id",
    "nome",
    "categoria_codice",
    "categoria_etichetta",
    "identificativo",
    "prezzo_corrente",
    "data_prezzo",
    "archiviata",
    "creato_il",
    "aggiornato_il",
)
INVESTMENT_OPERATION_HEADER = (
    "id",
    "posizione_id",
    "posizione",
    "tipo_codice",
    "tipo_etichetta",
    "data",
    "quantita",
    "prezzo_unitario",
    "controvalore_lordo",
    "commissione",
    "importo_contante",
    "movimento_id",
    "conto_id",
    "conto",
    "descrizione",
    "creato_il",
    "aggiornato_il",
)

AUTOMATION_HEADER = (
    "id",
    "uuid",
    "tipo_codice",
    "tipo_etichetta",
    "salvadanaio_id",
    "salvadanaio_uuid",
    "salvadanaio",
    "conto_id",
    "conto_uuid",
    "conto",
    "importo",
    "descrizione",
    "ogni",
    "unita_codice",
    "unita_etichetta",
    "giorno_ancora",
    "preavviso_giorni",
    "prossima_esecuzione",
    "stato_codice",
    "stato_etichetta",
    "creato_il",
    "aggiornato_il",
)
EXECUTION_HEADER = (
    "id",
    "uuid",
    "automazione_uuid",
    "automazione_riferimento",
    "automazione_nome",
    "tipo_codice",
    "tipo_etichetta",
    "descrizione",
    "data_prevista",
    "importo",
    "conto_uuid",
    "conto",
    "salvadanaio_uuid",
    "salvadanaio",
    "stato_codice",
    "stato_etichetta",
    "tentativi",
    "prossimo_retry",
    "codice_errore",
    "messaggio_errore",
    "corretta",
    "movimento_uuid",
    "creato_il",
    "aggiornato_il",
)

CSV_HEADERS = {
    "conti.csv": ACCOUNT_HEADER,
    "salvadanai.csv": SAVINGS_HEADER,
    "movimenti.csv": SCHEMA3_TRANSACTION_HEADER,
    "righe.csv": LINE_HEADER,
    "posizioni.csv": POSITION_HEADER,
    "operazioni_investimenti.csv": INVESTMENT_OPERATION_HEADER,
    "categorie.csv": CATEGORY_HEADER,
    "tag.csv": TAG_HEADER,
    "movimento_tag.csv": MOVTAG_HEADER,
}
SCHEMA4_CSV_HEADERS = {
    "conti.csv": ACCOUNT_HEADER + ("uuid",),
    "salvadanai.csv": SAVINGS_HEADER + ("uuid",),
    "movimenti.csv": SCHEMA4_TRANSACTION_HEADER,
    "righe.csv": LINE_HEADER,
    "posizioni.csv": POSITION_HEADER + ("uuid",),
    "operazioni_investimenti.csv": INVESTMENT_OPERATION_HEADER + ("uuid",),
    "categorie.csv": SCHEMA4_CATEGORY_HEADER,
    "tag.csv": TAG_HEADER + ("uuid",),
    "movimento_tag.csv": MOVTAG_HEADER,
    "automazioni.csv": AUTOMATION_HEADER,
    "esecuzioni_automazioni.csv": EXECUTION_HEADER,
}
# Schema 5 (DC-116/DC-117): ora dei movimenti e icona delle categorie.
SCHEMA5_CSV_HEADERS = {
    **SCHEMA4_CSV_HEADERS,
    "movimenti.csv": SCHEMA5_TRANSACTION_HEADER,
    "categorie.csv": SCHEMA5_CATEGORY_HEADER,
}
# Schema 6 (BUG-062): colore decorativo del conto (DC-128).
SCHEMA6_CSV_HEADERS = {
    **SCHEMA5_CSV_HEADERS,
    "conti.csv": SCHEMA5_CSV_HEADERS["conti.csv"] + ("colore",),
}
# Schema 7 (BE-DATA-04): stato eliminato dei salvadanai referenziati da righe
# attive (es. trasferimento di chiusura) e riferimento alla transazione di
# chiusura, per ripristinarli nel cestino senza perderne saldo e storico.
SCHEMA7_CSV_HEADERS = {
    **SCHEMA6_CSV_HEADERS,
    "salvadanai.csv": SCHEMA6_CSV_HEADERS["salvadanai.csv"]
    + ("eliminato", "eliminato_il", "transazione_chiusura_uuid"),
}
SCHEMA1_CSV = frozenset(
    {"conti.csv", "salvadanai.csv", "movimenti.csv", "righe.csv"}
)
SCHEMA2_CSV = frozenset(
    {
        "conti.csv",
        "salvadanai.csv",
        "movimenti.csv",
        "righe.csv",
        "posizioni.csv",
        "operazioni_investimenti.csv",
    }
)
SCHEMA3_CSV = frozenset(CSV_HEADERS)
SCHEMA4_CSV = frozenset(SCHEMA4_CSV_HEADERS)
SCHEMA5_CSV = frozenset(SCHEMA5_CSV_HEADERS)
SCHEMA6_CSV = frozenset(SCHEMA6_CSV_HEADERS)
SCHEMA7_CSV = frozenset(SCHEMA7_CSV_HEADERS)
INVESTMENT_CSV = ("posizioni.csv", "operazioni_investimenti.csv")
ARCHIVE_NAMES_BY_SCHEMA = {
    1: SCHEMA1_CSV | {MANIFEST_NAME},
    2: SCHEMA2_CSV | {MANIFEST_NAME},
    3: SCHEMA3_CSV | {MANIFEST_NAME},
    4: SCHEMA4_CSV | {PROFILE_NAME, MANIFEST_NAME},
    5: SCHEMA5_CSV | {PROFILE_NAME, MANIFEST_NAME},
    6: SCHEMA6_CSV | {PROFILE_NAME, MANIFEST_NAME},
    7: SCHEMA7_CSV | {PROFILE_NAME, MANIFEST_NAME},
}


# --------------------------------------------------------------------------- #
# Formatting helpers
# --------------------------------------------------------------------------- #


def _money(value) -> str:
    return f"{Decimal(value):.2f}".replace(".", ",")


def _quantity(value) -> str:
    return f"{Decimal(value):.8f}".replace(".", ",")


def _optional_amount(value) -> str:
    return "" if value is None else _money(value)


def _optional_quantity(value) -> str:
    return "" if value is None else _quantity(value)


def _round_money(value) -> Decimal:
    return Decimal(value).quantize(MONEY_PLACES, rounding=ROUND_HALF_UP)


def _iso(value) -> str:
    if value is None:
        return ""
    if timezone.is_aware(value):
        value = timezone.localtime(value)
    return value.isoformat()


def _csv_bytes(header, rows) -> bytes:
    buffer = io.StringIO()
    writer = csv.writer(buffer, delimiter=DELIMITER, lineterminator="\r\n")
    writer.writerow(header)
    writer.writerows(rows)
    return BOM + buffer.getvalue().encode("utf-8")


def _app_version() -> str:
    return getattr(settings, "SPENDY_VERSION", "0.0.0")


def _profile_name(profile: Profile) -> str:
    return (
        profile.display_name
        or profile.user.get_full_name()
        or profile.user.username
        or ""
    )


def _fail(message: str):
    raise ValidationError({"file": message})


# --------------------------------------------------------------------------- #
# Export
# --------------------------------------------------------------------------- #


def _position_rows(positions) -> list[list]:
    return [
        [
            position.id,
            sanitize_csv_text(position.name),
            position.category,
            position.get_category_display() if position.category else "",
            sanitize_csv_text(position.identifier),
            _optional_quantity(position.current_price),
            position.price_updated_on.isoformat() if position.price_updated_on else "",
            "1" if position.archived else "0",
            _iso(position.created_at),
            _iso(position.updated_at),
            str(position.uuid),
        ]
        for position in positions
    ]


def _operation_rows(operations) -> list[list]:
    rows = []
    for operation in operations:
        movement_id = operation.transaction_id or ""
        account_id = ""
        account_name = ""
        if operation.transaction is not None:
            for line in operation.transaction.lines.all():
                if (
                    line.role == Line.Role.PRINCIPAL
                    and line.account_id is not None
                ):
                    account_id = line.account_id
                    account_name = line.account.name
                    break
        rows.append(
            [
                operation.id,
                operation.position_id,
                sanitize_csv_text(operation.position.name),
                operation.kind,
                operation.get_kind_display(),
                operation.date.isoformat(),
                _optional_quantity(operation.quantity),
                _optional_quantity(operation.unit_price),
                _optional_amount(operation.gross_amount),
                _money(operation.commission),
                _money(operation.cash_amount),
                movement_id,
                account_id,
                sanitize_csv_text(account_name),
                sanitize_csv_text(operation.description),
                _iso(operation.created_at),
                _iso(operation.updated_at),
                str(operation.uuid),
            ]
        )
    return rows


def _automation_rows(automations) -> list[list]:
    return [
        [
            entry.id,
            str(entry.uuid),
            entry.kind,
            entry.get_kind_display(),
            entry.savings_id or "",
            str(entry.savings.uuid) if entry.savings_id else "",
            sanitize_csv_text(entry.savings.name if entry.savings_id else ""),
            entry.source_account_id,
            str(entry.source_account.uuid) if entry.source_account_id else "",
            sanitize_csv_text(entry.source_account.name),
            _money(entry.amount),
            sanitize_csv_text(entry.description),
            entry.interval_count,
            entry.interval_unit,
            entry.get_interval_unit_display(),
            entry.anchor_day,
            entry.advance_notice_days,
            entry.next_run_on.isoformat(),
            entry.status,
            entry.get_status_display(),
            _iso(entry.created_at),
            _iso(entry.updated_at),
        ]
        for entry in automations
    ]


def _live_uuid(obj) -> str:
    """UUID for the archive, blank when the parent is missing or trashed.

    BUG-054: executions keep snapshot names, so a reference to a trashed
    automation/account/savings/movement is exported as empty instead of
    pointing outside the archive (the validator accepts empty references).
    """
    if obj is None or getattr(obj, "is_deleted", False):
        return ""
    return str(obj.uuid)


def _execution_rows(executions) -> list[list]:
    return [
        [
            entry.id,
            str(entry.uuid),
            _live_uuid(entry.automation) if entry.automation_id else "",
            entry.automation_ref,
            sanitize_csv_text(entry.automation_name),
            entry.kind,
            entry.get_kind_display(),
            sanitize_csv_text(entry.description),
            entry.scheduled_date.isoformat(),
            _money(entry.amount),
            _live_uuid(entry.source_account) if entry.source_account_id else "",
            sanitize_csv_text(entry.source_account_name),
            _live_uuid(entry.savings) if entry.savings_id else "",
            sanitize_csv_text(entry.savings_name),
            entry.status,
            entry.get_status_display(),
            entry.attempts,
            _iso(entry.next_retry_at) if entry.next_retry_at else "",
            entry.failure_code or "",
            sanitize_csv_text(entry.failure_message),
            "1" if entry.corrected else "0",
            _live_uuid(entry.transaction) if entry.transaction_id else "",
            _iso(entry.created_at),
            _iso(entry.updated_at),
        ]
        for entry in executions
    ]


def _profile_payload(profile: Profile) -> dict:
    user = profile.user
    return {
        "nome": user.first_name,
        "cognome": user.last_name,
        "email": user.email or "",
        "username": user.username or "",
        "foto_base64": (
            base64.b64encode(bytes(user.avatar)).decode("ascii")
            if user.avatar
            else ""
        ),
        "foto_content_type": user.avatar_content_type or "",
    }


UUID_MODELS = (
    Account,
    SavingsAccount,
    Category,
    Tag,
    Transaction,
    Automation,
    AutomationExecution,
    InvestmentPosition,
    InvestmentOperation,
)


def _existing_uuids() -> dict[type, set[uuid.UUID]]:
    """UUID già presenti nel database, una query per modello (BE-PERF-02)."""
    existing: dict[type, set[uuid.UUID]] = {}
    for model in UUID_MODELS:
        manager = getattr(model, "all_objects", model._default_manager)
        existing[model] = set(manager.values_list("uuid", flat=True))
    return existing


def _entity_uuid(
    profile: Profile,
    kind: str,
    old_id: int,
    explicit,
    model=None,
    used: dict[type, set[uuid.UUID]] | None = None,
) -> uuid.UUID:
    candidate = explicit or uuid.uuid5(
        UUID_NAMESPACE, f"{profile.uuid}:{kind}:{old_id}"
    )
    if model is not None:
        if used is not None:
            # BE-PERF-02: risolve le collisioni in memoria con gli UUID
            # precaricati, senza una query per ogni entità.
            taken = used.setdefault(model, set())
            attempt = 0
            while candidate in taken:
                attempt += 1
                candidate = uuid.uuid5(
                    UUID_NAMESPACE,
                    f"{profile.uuid}:{kind}:{old_id}:{attempt}",
                )
            taken.add(candidate)
        else:
            # Nello stesso database l'archivio di origine può essere ancora
            # presente: in quel caso non riusiamo un UUID già occupato.
            manager = getattr(model, "all_objects", model._default_manager)
            attempt = 0
            while manager.filter(uuid=candidate).exists():
                attempt += 1
                candidate = uuid.uuid5(
                    UUID_NAMESPACE,
                    f"{profile.uuid}:{kind}:{old_id}:{attempt}",
                )
    return candidate


def _investment_files(positions, operations) -> dict[str, bytes]:
    return {
        "posizioni.csv": _csv_bytes(
            SCHEMA4_CSV_HEADERS["posizioni.csv"], _position_rows(positions)
        ),
        "operazioni_investimenti.csv": _csv_bytes(
            SCHEMA4_CSV_HEADERS["operazioni_investimenti.csv"],
            _operation_rows(operations),
        ),
    }


def _investment_queryset(profile: Profile):
    positions = list(
        InvestmentPosition.objects.filter(profile=profile).order_by("id")
    )
    operations = list(
        InvestmentOperation.objects.filter(profile=profile)
        .select_related("position", "transaction")
        .prefetch_related("transaction__lines__account")
        .order_by("id")
    )
    return positions, operations


def build_investment_files(profile: Profile) -> dict[str, bytes]:
    """Return the two investment CSV files, isolated to a profile."""
    with db_transaction.atomic():
        positions, operations = _investment_queryset(profile)
    return _investment_files(positions, operations)


def build_investment_archive(profile: Profile) -> bytes:
    """Return a ZIP with only the two investment CSV files."""
    files = build_investment_files(profile)
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        for name in INVESTMENT_CSV:
            archive.writestr(name, files[name])
    return buffer.getvalue()


def build_archive(profile: Profile) -> bytes:
    """Return the ZIP bytes for a profile archive."""
    already_atomic = connection.in_atomic_block
    with db_transaction.atomic():
        if connection.vendor == "postgresql" and not already_atomic:
            with connection.cursor() as cursor:
                cursor.execute(
                    "SET TRANSACTION ISOLATION LEVEL REPEATABLE READ"
                )
        accounts = list(
            Account.objects.filter(profile=profile).order_by("id")
        )
        savings = list(
            SavingsAccount.objects.filter(profile=profile)
            .select_related("backing_account", "closing_transaction")
            .order_by("id")
        )
        transactions = list(
            Transaction.objects.filter(profile=profile)
            .select_related("category")
            .order_by("id")
        )
        categories = list(
            Category.objects.filter(profile=profile).order_by("id")
        )
        tags = list(Tag.objects.filter(profile=profile).order_by("id"))
        tag_pairs = list(
            Transaction.tags.through.objects.filter(
                transaction__profile=profile,
                transaction__is_deleted=False,
                tag__is_deleted=False,
            )
            .order_by("transaction_id", "tag_id")
            .values_list("transaction_id", "tag_id")
        )
        lines = list(
            Line.objects.filter(
                transaction__profile=profile, transaction__is_deleted=False
            )
            .select_related("account", "savings")
            .order_by("id")
        )
        # BUG-054: active movements may still reference a trashed savings
        # container (its history is kept). Export those containers too,
        # otherwise righe.csv points at a savings missing from the archive.
        referenced_savings_ids = {
            line.savings_id for line in lines if line.savings_id is not None
        }
        if referenced_savings_ids:
            trashed_referenced = list(
                SavingsAccount.all_objects.filter(
                    profile=profile,
                    is_deleted=True,
                    id__in=referenced_savings_ids,
                ).select_related("backing_account", "closing_transaction")
            )
            if trashed_referenced:
                savings = sorted(
                    [*savings, *trashed_referenced], key=lambda entry: entry.id
                )
        # Legacy savings closings (before BUG-054) have a single account
        # line; remember them to synthesize the savings side in the export.
        legacy_closing_by_transaction = {}
        for trashed in SavingsAccount.all_objects.filter(
            profile=profile, closing_transaction__isnull=False
        ):
            legacy_closing_by_transaction[
                trashed.closing_transaction_id
            ] = trashed
        positions, operations = _investment_queryset(profile)
        automations = list(
            Automation.objects.filter(profile=profile)
            .select_related("savings", "source_account")
            .order_by("id")
        )
        executions = list(
            AutomationExecution.objects.filter(profile=profile)
            .select_related(
                "automation", "source_account", "savings", "transaction"
            )
            .order_by("id")
        )

    account_names = {account.id: account.name for account in accounts}
    savings_names = {entry.id: entry.name for entry in savings}
    exported_transaction_uuids = {operation.uuid for operation in transactions}

    account_rows = [
        [
            account.id,
            sanitize_csv_text(account.name),
            account.type,
            account.get_type_display(),
            _money(account.initial_balance),
            account.currency,
            "1" if account.archived else "0",
            _iso(account.created_at),
            _iso(account.updated_at),
            str(account.uuid),
            account.color or "",
        ]
        for account in accounts
    ]
    savings_rows = []
    for entry in savings:
        closing_uuid = ""
        if (
            entry.is_deleted
            and entry.closing_transaction_id is not None
            and entry.closing_transaction is not None
            and not entry.closing_transaction.is_deleted
            and entry.closing_transaction.uuid in exported_transaction_uuids
        ):
            closing_uuid = str(entry.closing_transaction.uuid)
        savings_rows.append(
            [
                entry.id,
                sanitize_csv_text(entry.name),
                entry.backing_account_id,
                sanitize_csv_text(entry.backing_account.name),
                _iso(entry.created_at),
                _iso(entry.updated_at),
                str(entry.uuid),
                "1" if entry.is_deleted else "0",
                _iso(entry.deleted_at) if entry.is_deleted else "",
                closing_uuid,
            ]
        )
    transaction_rows = [
        [
            operation.id,
            operation.kind,
            operation.get_kind_display(),
            operation.date.isoformat(),
            sanitize_csv_text(operation.description),
            _money(operation.amount),
            _iso(operation.created_at),
            _iso(operation.updated_at),
            operation.category_id or "",
            sanitize_csv_text(
                operation.category.name if operation.category_id else ""
            ),
            str(operation.uuid),
            operation.time.strftime("%H:%M"),
        ]
        for operation in transactions
    ]
    category_rows = [
        [
            entry.id,
            sanitize_csv_text(entry.name),
            "1" if entry.is_preset else "0",
            "1" if entry.is_default else "0",
            str(entry.uuid),
            entry.icon,
        ]
        for entry in categories
    ]
    tag_rows = [
        [entry.id, sanitize_csv_text(entry.name), str(entry.uuid)]
        for entry in tags
    ]
    movtag_rows = [list(pair) for pair in tag_pairs]
    line_rows = [
        [
            line.id,
            line.transaction_id,
            line.account_id or "",
            sanitize_csv_text(account_names.get(line.account_id, "")),
            line.savings_id or "",
            sanitize_csv_text(savings_names.get(line.savings_id, "")),
            line.role,
            line.get_role_display(),
            _money(line.amount),
        ]
        for line in lines
    ]
    # BUG-054: synthesize the missing savings side of one-legged legacy
    # closings so the exported transfer nets to zero like every transfer.
    lines_by_tx: dict[int, list] = defaultdict(list)
    for line in lines:
        lines_by_tx[line.transaction_id].append(line)
    next_line_id = max((line.id for line in lines), default=0) + 1
    for tx_id, trashed in sorted(legacy_closing_by_transaction.items()):
        tx_lines = lines_by_tx.get(tx_id, [])
        if len(tx_lines) != 1:
            continue
        only = tx_lines[0]
        if only.account_id is None or only.savings_id is not None:
            continue
        if trashed.id not in savings_names:
            continue
        role = (
            Line.Role.TRANSFER_OUT
            if only.amount > ZERO
            else Line.Role.TRANSFER_IN
        )
        line_rows.append(
            [
                next_line_id,
                tx_id,
                "",
                "",
                trashed.id,
                sanitize_csv_text(trashed.name),
                role,
                role.label,
                _money(-only.amount),
            ]
        )
        next_line_id += 1

    automation_rows = _automation_rows(automations)
    execution_rows = _execution_rows(executions)
    files = {
        "conti.csv": _csv_bytes(SCHEMA7_CSV_HEADERS["conti.csv"], account_rows),
        "salvadanai.csv": _csv_bytes(
            SCHEMA7_CSV_HEADERS["salvadanai.csv"], savings_rows
        ),
        "movimenti.csv": _csv_bytes(
            SCHEMA7_CSV_HEADERS["movimenti.csv"], transaction_rows
        ),
        "righe.csv": _csv_bytes(LINE_HEADER, line_rows),
        "categorie.csv": _csv_bytes(
            SCHEMA7_CSV_HEADERS["categorie.csv"], category_rows
        ),
        "tag.csv": _csv_bytes(SCHEMA7_CSV_HEADERS["tag.csv"], tag_rows),
        "movimento_tag.csv": _csv_bytes(MOVTAG_HEADER, movtag_rows),
        "automazioni.csv": _csv_bytes(AUTOMATION_HEADER, automation_rows),
        "esecuzioni_automazioni.csv": _csv_bytes(
            EXECUTION_HEADER, execution_rows
        ),
    }
    files.update(_investment_files(positions, operations))
    counts = {
        "conti": len(account_rows),
        "salvadanai": len(savings_rows),
        "movimenti": len(transaction_rows),
        "righe": len(line_rows),
        "categorie": len(category_rows),
        "tag": len(tag_rows),
        "movimento_tag": len(movtag_rows),
        "posizioni": len(positions),
        "operazioni_investimenti": len(operations),
        "automazioni": len(automation_rows),
        "esecuzioni_automazioni": len(execution_rows),
    }
    file_meta = {
        name: {
            "righe": counts[name.removesuffix(".csv")],
            "sha256": hashlib.sha256(files[name]).hexdigest(),
        }
        for name in SCHEMA7_CSV_HEADERS
    }
    profile_bytes = json.dumps(
        _profile_payload(profile), ensure_ascii=False, indent=2
    ).encode("utf-8")
    file_meta[PROFILE_NAME] = {
        "sha256": hashlib.sha256(profile_bytes).hexdigest()
    }
    manifest = {
        "schema": SCHEMA,
        "scopo": SCOPE,
        "generato_il": timezone.now().isoformat(),
        "versione_app": _app_version(),
        "profilo": _profile_name(profile),
        "valuta": "EUR",
        "conto_investimenti_id": profile.investment_account_id,
        "conto_investimenti": (
            profile.investment_account.name
            if profile.investment_account_id
            else ""
        ),
        "salvadanaio_investimenti_id": profile.investment_savings_id,
        "salvadanaio_investimenti": (
            profile.investment_savings.name
            if profile.investment_savings_id
            else ""
        ),
        "formato": {
            "encoding": "utf-8-sig",
            "delimitatore": DELIMITER,
            "fine_riga": "CRLF",
            "decimali": ",",
            "date": "ISO-8601",
        },
        "conteggi": counts,
        "file": file_meta,
        "note": [
            "Backup personale del profilo: non sostituisce il backup globale "
            "del sistema.",
            "Categorie e tag sono inclusi in categorie.csv, tag.csv e "
            "movimento_tag.csv.",
            "Le operazioni di investimento sono incluse solo in questo "
            "archivio e nell'export dedicato, non nel registro Movimenti.",
            "Le date di creazione e aggiornamento sono informative: il "
            "ripristino ricrea i record con date correnti.",
            "Schema 4: UUID stabili, automazioni con storico ed esecuzioni, "
            "profilo (senza tema) e cestino escluso.",
            "Schema 5: ora dei movimenti (HH:MM) e icona delle categorie.",
            "Schema 6: colore decorativo dei conti.",
            "Schema 7: stato eliminato dei salvadanai referenziati da righe "
            "attive, data di eliminazione e transazione di chiusura.",
        ],
    }

    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        for name in SCHEMA7_CSV_HEADERS:
            archive.writestr(name, files[name])
        archive.writestr(PROFILE_NAME, profile_bytes)
        archive.writestr(
            MANIFEST_NAME,
            json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"),
        )
    content = buffer.getvalue()
    # BUG-073: never export an archive the importer would refuse for size.
    if len(content) > MAX_ARCHIVE_BYTES:
        _fail(
            "L'archivio supera il limite di "
            f"{MAX_ARCHIVE_BYTES // (1024 * 1024)} MB e non sarebbe "
            "ripristinabile: riduci i dati prima di esportare."
        )
    return content


# --------------------------------------------------------------------------- #
# Parsing helpers
# --------------------------------------------------------------------------- #


def _parse_int(value: str, where: str) -> int:
    try:
        return int(str(value).strip())
    except (TypeError, ValueError):
        _fail(f"{where}: identificativo non valido.")


def _parse_uuid(value: str, where: str) -> uuid.UUID:
    try:
        return uuid.UUID(str(value).strip())
    except (TypeError, ValueError, AttributeError):
        _fail(f"{where}: UUID non valido.")


def _parse_number(value: str, where: str, places: Decimal) -> Decimal:
    text = str(value).strip().replace(" ", "")
    if not text:
        _fail(f"{where}: importo mancante.")
    if "," in text and "." in text:
        text = text.replace(".", "").replace(",", ".")
    else:
        text = text.replace(",", ".")
    try:
        value = Decimal(text).quantize(places, rounding=ROUND_HALF_UP)
    except InvalidOperation:
        _fail(f"{where}: importo non valido.")
    # BUG-073: reject values that cannot fit the model fields instead of
    # letting the database raise an overflow (500) at restore time.
    limit = (
        Decimal(10) ** 10 if places == MONEY_PLACES else Decimal(10) ** 16
    )
    if abs(value) >= limit:
        _fail(f"{where}: importo troppo grande.")
    return value


def _parse_decimal(value: str, where: str) -> Decimal:
    return _parse_number(value, where, MONEY_PLACES)


def _parse_quantity(value: str, where: str) -> Decimal:
    return _parse_number(value, where, QUANTITY_PLACES)


def _parse_optional_decimal(value: str, where: str) -> Decimal | None:
    return _parse_decimal(value, where) if str(value).strip() else None


def _parse_optional_quantity(value: str, where: str) -> Decimal | None:
    return _parse_quantity(value, where) if str(value).strip() else None


def _parse_optional_date(value: str, where: str) -> date | None:
    return _parse_date(value, where) if str(value).strip() else None


def _parse_date(value: str, where: str) -> date:
    try:
        return date.fromisoformat(str(value).strip())
    except ValueError:
        _fail(f"{where}: data non valida.")


def _parse_movement_time(value: str, where: str) -> time:
    text = str(value).strip()
    if not text:
        return DEFAULT_MOVEMENT_TIME
    try:
        return datetime.strptime(text, "%H:%M").time()
    except ValueError:
        _fail(f"{where}: ora non valida (formato HH:MM).")


def _parse_datetime(value: str, where: str) -> datetime | None:
    text = str(value).strip()
    if not text:
        return None
    try:
        return datetime.fromisoformat(text)
    except ValueError:
        _fail(f"{where}: data e ora non valide.")


def _parse_bool(value: str, where: str) -> bool:
    text = str(value).strip().lower()
    if text in {"1", "true", "si", "sì"}:
        return True
    if text in {"0", "false", "no", ""}:
        return False
    _fail(f"{where}: valore booleano non valido.")


def _csv_rows(contents: dict[str, bytes], name: str, schema: int) -> list[list[str]]:
    if name == "movimenti.csv" and schema < 3:
        header = TRANSACTION_HEADER
    elif schema >= 7:
        header = SCHEMA7_CSV_HEADERS[name]
    elif schema >= 6:
        header = SCHEMA6_CSV_HEADERS[name]
    elif schema >= 5:
        header = SCHEMA5_CSV_HEADERS[name]
    elif schema >= 4:
        header = SCHEMA4_CSV_HEADERS[name]
    else:
        header = CSV_HEADERS[name]
    try:
        text = contents[name].decode("utf-8-sig")
    except UnicodeDecodeError:
        _fail(f"{name}: il file non è in UTF-8.")
    rows = [row for row in csv.reader(io.StringIO(text), delimiter=DELIMITER) if row]
    if not rows:
        _fail(f"{name}: file vuoto.")
    if tuple(rows[0]) != header:
        _fail(f"{name}: intestazione non valida.")
    return rows[1:]


def _read_zip(raw: bytes) -> dict[str, bytes]:
    if not raw:
        _fail("Carica un archivio ZIP.")
    if len(raw) > MAX_ARCHIVE_BYTES:
        _fail(
            "L'archivio supera "
            f"{MAX_ARCHIVE_BYTES // (1024 * 1024)} MB."
        )
    try:
        archive = zipfile.ZipFile(io.BytesIO(raw))
    except (zipfile.BadZipFile, zipfile.LargeZipFile, OSError, EOFError):
        _fail("Il file non è un archivio ZIP valido.")
    try:
        infos = archive.infolist()
        if len(infos) > MAX_ENTRIES:
            _fail("L'archivio contiene troppi file.")
        names = [info.filename for info in infos]
        if (
            set(names) not in ARCHIVE_NAMES_BY_SCHEMA.values()
            or len(names) != len(set(names))
        ):
            _fail(
                "L'archivio deve contenere i CSV di un formato supportato "
                "(1-7), con manifest.json."
            )
        if any(
            info.is_dir() or "/" in info.filename or "\\" in info.filename
            for info in infos
        ):
            _fail("L'archivio contiene percorsi non validi.")
        if any(info.flag_bits & 0x1 for info in infos):
            _fail("Gli archivi protetti da password non sono supportati.")
        allowed_compression = {zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED}
        if any(info.compress_type not in allowed_compression for info in infos):
            _fail("L'archivio usa una compressione non supportata.")
        if sum(info.file_size for info in infos) > MAX_UNCOMPRESSED_BYTES:
            _fail("L'archivio non compresso è troppo grande.")
        contents: dict[str, bytes] = {}
        for name in names:
            try:
                contents[name] = archive.read(name)
            except (
                RuntimeError,
                zipfile.BadZipFile,
                NotImplementedError,
                EOFError,
                OSError,
                zlib.error,
            ):
                _fail(f"Impossibile leggere {name} dall'archivio.")
        return contents
    finally:
        archive.close()


def _read_manifest(contents: dict[str, bytes]) -> dict:
    try:
        manifest = json.loads(contents[MANIFEST_NAME].decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        _fail("Il manifest non è un JSON valido.")
    if not isinstance(manifest, dict):
        _fail("Il manifest non è valido.")
    if manifest.get("schema") not in SUPPORTED_SCHEMAS:
        _fail("Versione dell'archivio non supportata.")
    if manifest.get("scopo") != SCOPE:
        _fail("L'archivio non è un backup di un profilo Spendy.")
    return manifest


def _check_checksums(
    contents: dict[str, bytes],
    manifest: dict,
    rows: dict,
    csv_names,
):
    files = manifest.get("file")
    if not isinstance(files, dict):
        _fail("Il manifest non contiene l'elenco dei file.")
    # BUG-073: profilo.json identity data is restored too, so its checksum
    # (written at export time) must be verified like every CSV.
    names = list(csv_names)
    if PROFILE_NAME in contents:
        names.append(PROFILE_NAME)
    for name in names:
        entry = files.get(name)
        if not isinstance(entry, dict):
            _fail(f"Il manifest non descrive {name}.")
        expected = entry.get("sha256")
        if not isinstance(expected, str):
            _fail(f"Il manifest non contiene il checksum di {name}.")
        actual = hashlib.sha256(contents[name]).hexdigest()
        if not hmac.compare_digest(expected, actual):
            _fail(f"Il file {name} non corrisponde al checksum del manifest.")
        if name in rows and entry.get("righe") != len(rows[name]):
            _fail(f"Il numero di righe di {name} non corrisponde al manifest.")


def _parse_accounts(rows: list[list[str]], schema: int = 3) -> list[dict]:
    result = []
    seen: set[int] = set()
    types = set(Account.Type.values)
    colors = set(Account.Color.values) | {""}
    expected = (
        len(ACCOUNT_HEADER) + (1 if schema >= 4 else 0) + (1 if schema >= 6 else 0)
    )
    for number, row in enumerate(rows, start=2):
        where = f"conti.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        account_id = _parse_int(row[0], where)
        if account_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(account_id)
        name = restore_csv_text(row[1].strip())
        if not name or len(name) > 100:
            _fail(f"{where}: nome del conto non valido.")
        account_type = row[2].strip()
        if account_type not in types:
            _fail(f"{where}: tipo di conto non valido.")
        initial = _parse_decimal(row[4], where)
        if initial < ZERO:
            _fail(f"{where}: saldo iniziale negativo.")
        color = row[-1].strip() if schema >= 6 else ""
        if color not in colors:
            _fail(f"{where}: colore del conto non valido.")
        result.append(
            {
                "id": account_id,
                "name": name,
                "type": account_type,
                "initial_balance": initial,
                "archived": _parse_bool(row[6], where),
                "uuid": (
                    _parse_uuid(row[-2] if schema >= 6 else row[-1], where)
                    if schema >= 4
                    else None
                ),
                "color": color,
            }
        )
    return result


def _parse_savings(rows: list[list[str]], schema: int = 3) -> list[dict]:
    result = []
    seen: set[int] = set()
    base_len = len(SAVINGS_HEADER) + (1 if schema >= 4 else 0)
    expected = base_len + (3 if schema >= 7 else 0)
    for number, row in enumerate(rows, start=2):
        where = f"salvadanai.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        savings_id = _parse_int(row[0], where)
        if savings_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(savings_id)
        name = restore_csv_text(row[1].strip())
        if not name or len(name) > 100:
            _fail(f"{where}: nome del salvadanaio non valido.")
        entry = {
            "id": savings_id,
            "name": name,
            "backing_account_id": _parse_int(row[2], where),
            "uuid": _parse_uuid(row[6], where) if schema >= 4 else None,
            "is_deleted": False,
            "deleted_at": None,
            "closing_transaction_uuid": None,
        }
        if schema >= 7:
            deleted = _parse_bool(row[7], where)
            deleted_at = (
                _parse_datetime(row[8], where) if row[8].strip() else None
            )
            closing_uuid = (
                _parse_uuid(row[9], where) if row[9].strip() else None
            )
            if deleted and deleted_at is None:
                _fail(f"{where}: data di eliminazione mancante.")
            if not deleted and (deleted_at is not None or closing_uuid is not None):
                _fail(
                    f"{where}: stato di eliminazione incoerente con data o "
                    "transazione di chiusura."
                )
            if closing_uuid is not None and not deleted:
                _fail(
                    f"{where}: un salvadanaio attivo non può avere una "
                    "transazione di chiusura."
                )
            entry["is_deleted"] = deleted
            entry["deleted_at"] = deleted_at
            entry["closing_transaction_uuid"] = closing_uuid
        result.append(entry)
    return result


def _parse_transactions(
    rows: list[list[str]], schema: int
) -> list[dict]:
    result = []
    seen: set[int] = set()
    kinds = set(Transaction.Kind.values)
    if schema >= 5:
        expected = len(SCHEMA5_TRANSACTION_HEADER)
    elif schema >= 4:
        expected = len(SCHEMA4_TRANSACTION_HEADER)
    elif schema >= 3:
        expected = len(SCHEMA3_TRANSACTION_HEADER)
    else:
        expected = len(TRANSACTION_HEADER)
    for number, row in enumerate(rows, start=2):
        where = f"movimenti.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        transaction_id = _parse_int(row[0], where)
        if transaction_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(transaction_id)
        kind = row[1].strip()
        if kind not in kinds:
            _fail(f"{where}: tipo di movimento non valido.")
        amount = _parse_decimal(row[5], where)
        if amount <= ZERO:
            _fail(f"{where}: l'importo deve essere maggiore di zero.")
        description = restore_csv_text(row[4])
        if len(description) > 255:
            _fail(f"{where}: descrizione troppo lunga.")
        entry: dict = {
            "id": transaction_id,
            "kind": kind,
            "date": _parse_date(row[3], where),
            "description": description,
            "amount": amount,
            "time": None,
        }
        if schema >= 3:
            raw_category_id = row[8].strip()
            category_id = (
                _parse_int(raw_category_id, where) if raw_category_id else None
            )
            category_name = restore_csv_text(row[9].strip())
            if len(category_name) > 60:
                _fail(f"{where}: nome della categoria troppo lungo.")
            entry["category_id"] = category_id
            entry["category_name"] = category_name
        if schema >= 4:
            entry["uuid"] = _parse_uuid(row[10], where)
        if schema >= 5:
            entry["time"] = _parse_movement_time(row[11], where)
        result.append(entry)
    return result


def _parse_categories(rows: list[list[str]], schema: int = 3) -> list[dict]:
    result = []
    seen: set[int] = set()
    names: set[str] = set()
    if schema >= 5:
        expected = len(SCHEMA5_CATEGORY_HEADER)
    elif schema >= 4:
        expected = len(SCHEMA4_CATEGORY_HEADER)
    else:
        expected = len(CATEGORY_HEADER)
    for number, row in enumerate(rows, start=2):
        where = f"categorie.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        category_id = _parse_int(row[0], where)
        if category_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(category_id)
        name = restore_csv_text(row[1].strip())
        if not name or len(name) > 60:
            _fail(f"{where}: nome della categoria non valido.")
        if name.casefold() in names:
            _fail(f"{where}: nome della categoria duplicato.")
        names.add(name.casefold())
        icon = None
        if schema >= 5:
            icon = row[5].strip() or DEFAULT_CATEGORY_ICON
            if icon not in CATEGORY_ICONS:
                _fail(f"{where}: icona della categoria non valida.")
        result.append(
            {
                "id": category_id,
                "name": name,
                "icon": icon,
                "is_preset": _parse_bool(row[2].strip(), where),
                "is_default": _parse_bool(row[3].strip(), where),
                "uuid": _parse_uuid(row[4], where) if schema >= 4 else None,
            }
        )
    defaults = [entry for entry in result if entry["is_default"]]
    if len(defaults) != 1:
        _fail("categorie.csv: deve esistere una sola categoria iniziale.")
    return result


def _parse_tags(rows: list[list[str]], schema: int = 3) -> list[dict]:
    result = []
    seen: set[int] = set()
    names: set[str] = set()
    expected = len(TAG_HEADER) + (1 if schema >= 4 else 0)
    for number, row in enumerate(rows, start=2):
        where = f"tag.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        tag_id = _parse_int(row[0], where)
        if tag_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(tag_id)
        name = restore_csv_text(row[1].strip())
        if not name or len(name) > 30:
            _fail(f"{where}: nome del tag non valido.")
        if name in names:
            _fail(f"{where}: nome del tag duplicato.")
        names.add(name)
        result.append(
            {
                "id": tag_id,
                "name": name,
                "uuid": _parse_uuid(row[-1], where) if schema >= 4 else None,
            }
        )
    return result


def _parse_movtags(
    rows: list[list[str]],
    transaction_ids: set[int],
    tag_ids: set[int],
) -> list[dict]:
    result = []
    seen: set[tuple[int, int]] = set()
    for number, row in enumerate(rows, start=2):
        where = f"movimento_tag.csv, riga {number}"
        if len(row) != len(MOVTAG_HEADER):
            _fail(f"{where}: numero di colonne non valido.")
        pair = (_parse_int(row[0].strip(), where), _parse_int(row[1].strip(), where))
        if pair in seen:
            _fail(f"{where}: assegnazione duplicata.")
        seen.add(pair)
        if pair[0] not in transaction_ids:
            _fail(f"{where}: movimento inesistente.")
        if pair[1] not in tag_ids:
            _fail(f"{where}: tag inesistente.")
        result.append({"transaction_id": pair[0], "tag_id": pair[1]})
    return result


def _parse_lines(rows: list[list[str]]) -> list[dict]:
    result = []
    seen: set[int] = set()
    roles = set(Line.Role.values)
    for number, row in enumerate(rows, start=2):
        where = f"righe.csv, riga {number}"
        if len(row) != len(LINE_HEADER):
            _fail(f"{where}: numero di colonne non valido.")
        line_id = _parse_int(row[0], where)
        if line_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(line_id)
        account_id = row[2].strip()
        savings_id = row[4].strip()
        if bool(account_id) == bool(savings_id):
            _fail(
                f"{where}: la riga deve indicare un solo conto o salvadanaio."
            )
        role = row[6].strip()
        if role not in roles:
            _fail(f"{where}: ruolo della riga non valido.")
        result.append(
            {
                "id": line_id,
                "transaction_id": _parse_int(row[1], where),
                "account_id": _parse_int(account_id, where) if account_id else None,
                "savings_id": _parse_int(savings_id, where) if savings_id else None,
                "role": role,
                "amount": _parse_decimal(row[8], where),
            }
        )
    return result


def _parse_positions(rows: list[list[str]], schema: int = 3) -> list[dict]:
    result = []
    seen: set[int] = set()
    categories = set(InvestmentPosition.Category.values)
    expected = len(POSITION_HEADER) + (1 if schema >= 4 else 0)
    for number, row in enumerate(rows, start=2):
        where = f"posizioni.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        position_id = _parse_int(row[0], where)
        if position_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(position_id)
        name = restore_csv_text(row[1].strip())
        if not name or len(name) > 120:
            _fail(f"{where}: nome della posizione non valido.")
        category = row[2].strip()
        if category and category not in categories:
            _fail(f"{where}: categoria non valida.")
        identifier = restore_csv_text(row[4].strip())
        if len(identifier) > 32:
            _fail(f"{where}: identificativo troppo lungo.")
        price = _parse_optional_quantity(row[5], where)
        if price is not None and price < ZERO:
            _fail(f"{where}: prezzo corrente negativo.")
        if price is not None and price >= Decimal(10) ** 10:
            _fail(f"{where}: prezzo corrente troppo grande.")
        price_date = _parse_optional_date(row[6], where)
        result.append(
            {
                "id": position_id,
                "name": name,
                "category": category,
                "identifier": identifier,
                "current_price": price,
                "price_updated_on": price_date,
                "archived": _parse_bool(row[7], where),
                "uuid": _parse_uuid(row[-1], where) if schema >= 4 else None,
            }
        )
    return result


def _parse_investment_operations(
    rows: list[list[str]], schema: int = 3
) -> list[dict]:
    result = []
    seen: set[int] = set()
    kinds = set(InvestmentOperation.Kind.values)
    expected = len(INVESTMENT_OPERATION_HEADER) + (1 if schema >= 4 else 0)
    for number, row in enumerate(rows, start=2):
        where = f"operazioni_investimenti.csv, riga {number}"
        if len(row) != expected:
            _fail(f"{where}: numero di colonne non valido.")
        operation_id = _parse_int(row[0], where)
        if operation_id in seen:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(operation_id)
        kind = row[3].strip()
        if kind not in kinds:
            _fail(f"{where}: tipo di operazione non valido.")
        movement_id = row[11].strip()
        account_id = row[12].strip()
        description = restore_csv_text(row[14])
        if len(description) > 255:
            _fail(f"{where}: descrizione troppo lunga.")
        result.append(
            {
                "id": operation_id,
                "position_id": _parse_int(row[1], where),
                "kind": kind,
                "date": _parse_date(row[5], where),
                "quantity": _parse_optional_quantity(row[6], where),
                "unit_price": _parse_optional_quantity(row[7], where),
                "gross_amount": _parse_optional_decimal(row[8], where),
                "commission": _parse_decimal(row[9], where),
                "cash_amount": _parse_decimal(row[10], where),
                "transaction_id": (
                    _parse_int(movement_id, where) if movement_id else None
                ),
                "account_id": _parse_int(account_id, where) if account_id else None,
                "description": description,
                "uuid": _parse_uuid(row[-1], where) if schema >= 4 else None,
            }
        )
    return result


def _parse_automations(rows: list[list[str]]) -> list[dict]:
    result = []
    seen: set[int] = set()
    seen_uuid: set[uuid.UUID] = set()
    kinds = set(Automation.Kind.values)
    units = set(Automation.IntervalUnit.values)
    statuses = set(Automation.Status.values)
    for number, row in enumerate(rows, start=2):
        where = f"automazioni.csv, riga {number}"
        if len(row) != len(AUTOMATION_HEADER):
            _fail(f"{where}: numero di colonne non valido.")
        automation_id = _parse_int(row[0], where)
        automation_uuid = _parse_uuid(row[1], where)
        if automation_id in seen or automation_uuid in seen_uuid:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(automation_id)
        seen_uuid.add(automation_uuid)
        kind = row[2].strip()
        if kind not in kinds:
            _fail(f"{where}: tipo di automazione non valido.")
        unit = row[13].strip()
        if unit not in units:
            _fail(f"{where}: periodicità non valida.")
        status_value = row[18].strip()
        if status_value not in statuses:
            _fail(f"{where}: stato non valido.")
        amount = _parse_decimal(row[10], where)
        if amount <= ZERO:
            _fail(f"{where}: importo non valido.")
        description = restore_csv_text(row[11])
        if len(description) > 255:
            _fail(f"{where}: descrizione troppo lunga.")
        # BUG-073: enforce the model constraints here (400) instead of
        # failing with IntegrityError (500) during bulk_create.
        interval_count = _parse_int(row[12], where)
        if not 1 <= interval_count <= 32767:
            _fail(f"{where}: intervallo non valido.")
        anchor_day = _parse_int(row[15], where)
        if not 1 <= anchor_day <= 31:
            _fail(f"{where}: giorno di ancoraggio non valido.")
        advance_notice_days = _parse_int(row[16], where)
        if not 0 <= advance_notice_days <= 30:
            _fail(f"{where}: giorni di preavviso non validi.")
        result.append(
            {
                "id": automation_id,
                "uuid": automation_uuid,
                "kind": kind,
                "savings_id": _parse_int(row[4], where) if row[4].strip() else None,
                "savings_uuid": (
                    _parse_uuid(row[5], where) if row[5].strip() else None
                ),
                "source_account_id": (
                    _parse_int(row[7], where) if row[7].strip() else None
                ),
                "source_account_uuid": (
                    _parse_uuid(row[8], where) if row[8].strip() else None
                ),
                "amount": amount,
                "description": description,
                "interval_count": interval_count,
                "interval_unit": unit,
                "anchor_day": anchor_day,
                "advance_notice_days": advance_notice_days,
                "next_run_on": _parse_date(row[17], where),
                "status": status_value,
            }
        )
    return result


def _parse_executions(rows: list[list[str]]) -> list[dict]:
    result = []
    seen: set[int] = set()
    seen_uuid: set[uuid.UUID] = set()
    kinds = set(Automation.Kind.values)
    statuses = set(AutomationExecution.Status.values)
    failures = set(AutomationExecution.FailureCode.values)
    for number, row in enumerate(rows, start=2):
        where = f"esecuzioni_automazioni.csv, riga {number}"
        if len(row) != len(EXECUTION_HEADER):
            _fail(f"{where}: numero di colonne non valido.")
        execution_id = _parse_int(row[0], where)
        execution_uuid = _parse_uuid(row[1], where)
        if execution_id in seen or execution_uuid in seen_uuid:
            _fail(f"{where}: identificativo duplicato.")
        seen.add(execution_id)
        seen_uuid.add(execution_uuid)
        kind = row[5].strip()
        if kind not in kinds:
            _fail(f"{where}: tipo di esecuzione non valido.")
        status_value = row[14].strip()
        if status_value not in statuses:
            _fail(f"{where}: stato non valido.")
        failure = row[18].strip()
        if failure and failure not in failures:
            _fail(f"{where}: codice di errore non valido.")
        automation_ref = _parse_int(row[3], where)
        if not 0 <= automation_ref <= 9223372036854775807:
            _fail(f"{where}: riferimento dell'automazione non valido.")
        automation_name = restore_csv_text(row[4])
        if len(automation_name) > 255:
            _fail(f"{where}: nome dell'automazione troppo lungo.")
        description = restore_csv_text(row[7])
        if len(description) > 255:
            _fail(f"{where}: descrizione troppo lunga.")
        source_account_name = restore_csv_text(row[11])
        if len(source_account_name) > 100:
            _fail(f"{where}: nome del conto troppo lungo.")
        savings_name = restore_csv_text(row[13])
        if len(savings_name) > 100:
            _fail(f"{where}: nome del salvadanaio troppo lungo.")
        attempts = _parse_int(row[16], where)
        if not 0 <= attempts <= 32767:
            _fail(f"{where}: numero di tentativi non valido.")
        failure_message = restore_csv_text(row[19])
        if len(failure_message) > 255:
            _fail(f"{where}: messaggio di errore troppo lungo.")
        result.append(
            {
                "id": execution_id,
                "uuid": execution_uuid,
                "automation_uuid": (
                    _parse_uuid(row[2], where) if row[2].strip() else None
                ),
                "automation_ref": automation_ref,
                "automation_name": automation_name,
                "kind": kind,
                "description": description,
                "scheduled_date": _parse_date(row[8], where),
                "amount": _parse_decimal(row[9], where),
                "source_account_uuid": (
                    _parse_uuid(row[10], where) if row[10].strip() else None
                ),
                "source_account_name": source_account_name,
                "savings_uuid": (
                    _parse_uuid(row[12], where) if row[12].strip() else None
                ),
                "savings_name": savings_name,
                "status": status_value,
                "attempts": attempts,
                "next_retry_at": _parse_datetime(row[17], where),
                "failure_code": failure,
                "failure_message": failure_message,
                "corrected": _parse_bool(row[20], where),
                "transaction_uuid": (
                    _parse_uuid(row[21], where) if row[21].strip() else None
                ),
            }
        )
    return result


def _validate_investments(
    accounts: list[dict],
    transactions: list[dict],
    lines: list[dict],
    positions: list[dict],
    operations: list[dict],
):
    position_ids = {entry["id"] for entry in positions}
    account_ids = {entry["id"] for entry in accounts}
    transactions_by_id = {entry["id"]: entry for entry in transactions}
    lines_by_transaction: dict[int, list[dict]] = defaultdict(list)
    for line in lines:
        lines_by_transaction[line["transaction_id"]].append(line)

    transaction_kinds = {
        InvestmentOperation.Kind.BUY: Transaction.Kind.INVESTMENT_BUY,
        InvestmentOperation.Kind.SELL: Transaction.Kind.INVESTMENT_SELL,
        InvestmentOperation.Kind.DIVIDEND: Transaction.Kind.INVESTMENT_DIVIDEND,
    }
    operations_by_position: dict[int, list[dict]] = defaultdict(list)
    for operation in operations:
        where = f"operazioni_investimenti.csv, operazione {operation['id']}"
        if operation["position_id"] not in position_ids:
            _fail(f"{where}: la posizione non esiste nell'archivio.")
        if operation["kind"] == InvestmentOperation.Kind.OPENING:
            if operation["transaction_id"] is not None:
                _fail(f"{where}: l'apertura non deve avere un movimento.")
            if operation["account_id"] is not None:
                _fail(f"{where}: l'apertura non deve avere un conto.")
            if operation["cash_amount"] != ZERO:
                _fail(f"{where}: l'apertura non muove contante.")
            if operation["commission"] != ZERO:
                _fail(f"{where}: l'apertura non prevede commissioni.")
        else:
            if operation["commission"] < ZERO:
                _fail(f"{where}: la commissione non può essere negativa.")
            if operation["transaction_id"] is None:
                _fail(f"{where}: manca il movimento collegato.")
            movement = transactions_by_id.get(operation["transaction_id"])
            if movement is None:
                _fail(f"{where}: il movimento collegato non esiste.")
            if movement["kind"] != transaction_kinds[operation["kind"]]:
                _fail(f"{where}: il tipo del movimento non è coerente.")
            if movement["amount"] != operation["cash_amount"]:
                _fail(f"{where}: l'importo del movimento non è coerente.")
            if operation["account_id"] not in account_ids:
                _fail(f"{where}: il conto non esiste nell'archivio.")
            related = lines_by_transaction.get(operation["transaction_id"], [])
            expected = (
                -operation["cash_amount"]
                if operation["kind"] == InvestmentOperation.Kind.BUY
                else operation["cash_amount"]
            )
            if len(related) == 1:
                line = related[0]
                if line["role"] != Line.Role.PRINCIPAL:
                    _fail(f"{where}: la riga del movimento non è principale.")
                if line["account_id"] != operation["account_id"]:
                    _fail(f"{where}: la riga non punta al conto indicato.")
                if line["amount"] != expected:
                    _fail(f"{where}: la riga del movimento non quadra.")
            elif len(related) == 3:
                # Investimento pagato da salvadanaio: riga principale sul
                # salvadanaio, ponte tecnico sul conto di appoggio e riga
                # principale sul conto (BUG-049).
                principal_account = [
                    line
                    for line in related
                    if line["role"] == Line.Role.PRINCIPAL
                    and line["account_id"] is not None
                ]
                technical_account = [
                    line
                    for line in related
                    if line["role"] == Line.Role.TECHNICAL
                    and line["account_id"] is not None
                ]
                principal_savings = [
                    line
                    for line in related
                    if line["role"] == Line.Role.PRINCIPAL
                    and line["savings_id"] is not None
                ]
                if not (
                    len(principal_account) == 1
                    and len(technical_account) == 1
                    and len(principal_savings) == 1
                ):
                    _fail(
                        f"{where}: il movimento del salvadanaio non è "
                        "composto dalle tre righe attese."
                    )
                if principal_account[0]["account_id"] != operation["account_id"]:
                    _fail(f"{where}: la riga non punta al conto indicato.")
                if (
                    principal_account[0]["amount"] != expected
                    or principal_savings[0]["amount"] != expected
                    or technical_account[0]["amount"] != -expected
                ):
                    _fail(f"{where}: le righe del salvadanaio non quadrano.")
            else:
                _fail(
                    f"{where}: il movimento deve avere una riga (conto) "
                    "oppure tre righe (salvadanaio)."
                )
            if operation["cash_amount"] <= ZERO:
                _fail(f"{where}: l'importo in contante deve essere positivo.")

        if operation["kind"] == InvestmentOperation.Kind.DIVIDEND:
            if operation["commission"] != ZERO:
                _fail(f"{where}: il dividendo non prevede commissioni.")
            if (
                operation["quantity"] is not None
                or operation["unit_price"] is not None
                or operation["gross_amount"] is not None
            ):
                _fail(f"{where}: il dividendo non prevede quantità o prezzo.")
        else:
            if operation["quantity"] is None or operation["quantity"] <= ZERO:
                _fail(f"{where}: la quantità deve essere maggiore di zero.")
            if operation["unit_price"] is None or operation["unit_price"] <= ZERO:
                _fail(f"{where}: il prezzo unitario deve essere maggiore di zero.")
            if (
                operation["gross_amount"] is None
                or operation["gross_amount"] <= ZERO
            ):
                _fail(f"{where}: il controvalore deve essere maggiore di zero.")
            if operation["kind"] in (
                InvestmentOperation.Kind.BUY,
                InvestmentOperation.Kind.SELL,
            ):
                expected_cash = (
                    operation["gross_amount"] + operation["commission"]
                    if operation["kind"] == InvestmentOperation.Kind.BUY
                    else operation["gross_amount"] - operation["commission"]
                )
                if operation["cash_amount"] != expected_cash:
                    _fail(
                        f"{where}: il contante non quadra con il controvalore."
                    )
        operations_by_position[operation["position_id"]].append(operation)

    for position_id, entries in operations_by_position.items():
        openings = [
            entry
            for entry in entries
            if entry["kind"] == InvestmentOperation.Kind.OPENING
        ]
        if len(openings) > 1:
            _fail(
                "operazioni_investimenti.csv: una posizione può avere una sola "
                "apertura."
            )
        ordered = sorted(entries, key=lambda entry: (entry["date"], entry["id"]))
        if openings and ordered[0]["kind"] != InvestmentOperation.Kind.OPENING:
            _fail(
                "operazioni_investimenti.csv: l'apertura deve essere la prima "
                "operazione della posizione."
            )
        held = Decimal("0.00000000")
        for entry in ordered:
            if entry["kind"] == InvestmentOperation.Kind.OPENING:
                held = entry["quantity"]
            elif entry["kind"] == InvestmentOperation.Kind.BUY:
                held = held + entry["quantity"]
            elif entry["kind"] == InvestmentOperation.Kind.SELL:
                if entry["quantity"] > held:
                    _fail(
                        "operazioni_investimenti.csv: vendita superiore alla "
                        f"quantità posseduta (posizione {position_id})."
                    )
                held = held - entry["quantity"]


def _validate(
    manifest: dict,
    schema: int,
    accounts: list[dict],
    savings: list[dict],
    transactions: list[dict],
    lines: list[dict],
    positions: list[dict],
    operations: list[dict],
    categories: list[dict] | None = None,
    tags: list[dict] | None = None,
    movtags: list[dict] | None = None,
    automations: list[dict] | None = None,
    executions: list[dict] | None = None,
):
    account_ids = {entry["id"] for entry in accounts}
    savings_ids = {entry["id"] for entry in savings}
    transaction_ids = {entry["id"] for entry in transactions}
    # BUG-073: explicit UUIDs must be unique within each collection;
    # otherwise bulk_create fails with a 500 on the unique constraint.
    for label, entries in (
        ("conti.csv", accounts),
        ("salvadanai.csv", savings),
        ("movimenti.csv", transactions),
        ("categorie.csv", categories or []),
        ("tag.csv", tags or []),
        ("posizioni.csv", positions),
        ("operazioni_investimenti.csv", operations),
    ):
        seen_uuids: set = set()
        for entry in entries:
            entry_uuid = entry.get("uuid")
            if entry_uuid is None:
                continue
            if entry_uuid in seen_uuids:
                _fail(f"{label}: UUID duplicato ({entry_uuid}).")
            seen_uuids.add(entry_uuid)
    seen_operation_transactions: set[int] = set()
    for entry in operations:
        transaction_id = entry.get("transaction_id")
        if transaction_id is None:
            continue
        if transaction_id in seen_operation_transactions:
            _fail(
                "operazioni_investimenti.csv: il movimento "
                f"{transaction_id} è collegato a più operazioni."
            )
        seen_operation_transactions.add(transaction_id)

    if schema >= 3:
        category_ids = {entry["id"] for entry in (categories or [])}
        for entry in transactions:
            if entry.get("category_id") is not None and entry.get(
                "category_id"
            ) not in category_ids:
                _fail(
                    f"movimenti.csv: il movimento {entry['id']} indica una "
                    "categoria inesistente."
                )

    for entry in savings:
        if entry["backing_account_id"] not in account_ids:
            _fail(
                f"salvadanai.csv: il conto di appoggio del salvadanaio "
                f"«{entry['name']}» non esiste nell'archivio."
            )

    lines_by_transaction: dict[int, list[dict]] = defaultdict(list)
    for line in lines:
        if line["transaction_id"] not in transaction_ids:
            _fail(
                f"righe.csv: il movimento {line['transaction_id']} non esiste "
                "nell'archivio."
            )
        if line["account_id"] is not None and line["account_id"] not in account_ids:
            _fail(
                f"righe.csv: il conto {line['account_id']} non esiste "
                "nell'archivio."
            )
        if line["savings_id"] is not None and line["savings_id"] not in savings_ids:
            _fail(
                f"righe.csv: il salvadanaio {line['savings_id']} non esiste "
                "nell'archivio."
            )
        lines_by_transaction[line["transaction_id"]].append(line)

    # BUG-055 (DC-069): the rebuilt chronological balances of accounts and
    # savings containers must never go negative. Applies to every schema,
    # legacy included: the user decided on 2026-12-10 that there is no
    # override for archives that would restore a negative balance.
    transaction_dates = {entry["id"]: entry["date"] for entry in transactions}
    account_names = {entry["id"]: entry["name"] for entry in accounts}
    savings_names = {entry["id"]: entry["name"] for entry in savings}
    timelines: dict[tuple[str, int], dict] = {}
    for line in lines:
        if line["account_id"] is not None:
            key = ("conto", line["account_id"])
            label = f"conto «{account_names[line['account_id']]}»"
        elif line["savings_id"] is not None:
            key = ("salvadanaio", line["savings_id"])
            label = f"salvadanaio «{savings_names[line['savings_id']]}»"
        else:  # pragma: no cover - guarded by the parser
            continue
        points = timelines.setdefault(key, {"label": label, "points": defaultdict(lambda: ZERO)})[
            "points"
        ]
        points[transaction_dates[line["transaction_id"]]] += line["amount"]
    for key in sorted(timelines, key=lambda item: timelines[item]["label"]):
        entry = timelines[key]
        running = ZERO
        for day in sorted(entry["points"]):
            running += entry["points"][day]
            if running < ZERO:
                _fail(
                    f"righe.csv: l'archivio renderebbe negativo il saldo del "
                    f"{entry['label']} al {day.isoformat()} "
                    f"({running:.2f})."
                )

    for operation in transactions:
        related = lines_by_transaction.get(operation["id"], [])
        if not related:
            _fail(
                f"movimenti.csv: il movimento {operation['id']} non ha righe."
            )
        net = sum((line["amount"] for line in related), ZERO)
        if operation["kind"] == Transaction.Kind.TRANSFER:
            expected = ZERO
        elif operation["kind"] in (
            Transaction.Kind.EXPENSE,
            Transaction.Kind.INVESTMENT_BUY,
        ):
            expected = -operation["amount"]
        else:
            expected = operation["amount"]
        if net != expected:
            _fail(
                f"movimenti.csv: le righe del movimento {operation['id']} "
                "non quadrano con l'importo."
            )
        if operation["kind"] == Transaction.Kind.OPENING:
            for line in related:
                if line["account_id"] is None:
                    _fail(
                        "movimenti.csv: un movimento di apertura può riferirsi "
                        "solo a un conto."
                    )

    if schema == 1:
        investment_kinds = {
            Transaction.Kind.INVESTMENT_BUY,
            Transaction.Kind.INVESTMENT_SELL,
            Transaction.Kind.INVESTMENT_DIVIDEND,
        }
        if any(
            operation["kind"] in investment_kinds for operation in transactions
        ):
            _fail(
                "Un archivio schema 1 non può contenere movimenti di "
                "investimento."
            )
    if schema >= 2:
        _validate_investments(
            accounts, transactions, lines, positions, operations
        )
        investment_account_id = manifest.get("conto_investimenti_id")
        if (
            investment_account_id is not None
            and investment_account_id not in account_ids
        ):
            _fail(
                "Il conto degli investimenti del manifest non esiste "
                "nell'archivio."
            )
        investment_savings_id = manifest.get("salvadanaio_investimenti_id")
        if (
            investment_savings_id is not None
            and investment_savings_id not in savings_ids
        ):
            _fail(
                "Il salvadanaio degli investimenti del manifest non esiste "
                "nell'archivio."
            )

    if schema >= 4:
        account_uuids = {entry["uuid"] for entry in accounts}
        savings_uuids = {entry["uuid"] for entry in savings}
        transaction_uuids = {entry["uuid"] for entry in transactions}
        automation_uuids = {entry["uuid"] for entry in (automations or [])}
        savings_uuid_by_id = {entry["id"]: entry["uuid"] for entry in savings}
        account_uuid_by_id = {entry["id"]: entry["uuid"] for entry in accounts}
        for entry in automations or []:
            if entry["kind"] == Automation.Kind.TRANSFER and entry["savings_id"] is None:
                _fail(
                    f"automazioni.csv: la regola {entry['id']} è un versamento "
                    "senza salvadanaio."
                )
            if entry["kind"] == Automation.Kind.EXPENSE and entry["savings_id"] is not None:
                _fail(
                    f"automazioni.csv: la regola {entry['id']} è una spesa con "
                    "salvadanaio."
                )
            if entry["savings_id"] is not None and entry["savings_id"] not in savings_ids:
                _fail(
                    f"automazioni.csv: la regola {entry['id']} indica un "
                    "salvadanaio inesistente."
                )
            if (
                entry["source_account_id"] is not None
                and entry["source_account_id"] not in account_ids
            ):
                _fail(
                    f"automazioni.csv: la regola {entry['id']} indica un conto "
                    "inesistente."
                )
            # BUG-073: restore links automations by UUID, so ID and UUID
            # must agree; a mismatch would link the wrong container (or a
            # transfer rule to no savings, violating a DB constraint).
            if entry["savings_id"] is not None:
                if entry.get("savings_uuid") is None:
                    _fail(
                        f"automazioni.csv: la regola {entry['id']} è senza "
                        "UUID del salvadanaio."
                    )
                if entry["savings_uuid"] != savings_uuid_by_id.get(
                    entry["savings_id"]
                ):
                    _fail(
                        f"automazioni.csv: la regola {entry['id']} indica "
                        "un salvadanaio incoerente (ID/UUID)."
                    )
            elif entry.get("savings_uuid") is not None:
                _fail(
                    f"automazioni.csv: la regola {entry['id']} indica un "
                    "salvadanaio solo tramite UUID."
                )
            if entry["source_account_id"] is not None:
                if entry.get("source_account_uuid") is None:
                    _fail(
                        f"automazioni.csv: la regola {entry['id']} è senza "
                        "UUID del conto."
                    )
                if entry["source_account_uuid"] != account_uuid_by_id.get(
                    entry["source_account_id"]
                ):
                    _fail(
                        f"automazioni.csv: la regola {entry['id']} indica "
                        "un conto incoerente (ID/UUID)."
                    )
            elif entry.get("source_account_uuid") is not None:
                _fail(
                    f"automazioni.csv: la regola {entry['id']} indica un "
                    "conto solo tramite UUID."
                )
        execution_occurrences: set[tuple] = set()
        linked_execution_occurrences: set[tuple] = set()
        execution_transactions: set[uuid.UUID] = set()
        for entry in executions or []:
            occurrence = (entry["automation_ref"], entry["scheduled_date"])
            if occurrence in execution_occurrences:
                _fail(
                    "esecuzioni_automazioni.csv: l'occorrenza della regola "
                    f"{entry['automation_ref']} del "
                    f"{entry['scheduled_date'].isoformat()} è duplicata."
                )
            execution_occurrences.add(occurrence)
            if entry["automation_uuid"] is not None:
                linked_occurrence = (
                    entry["automation_uuid"],
                    entry["scheduled_date"],
                )
                if linked_occurrence in linked_execution_occurrences:
                    _fail(
                        "esecuzioni_automazioni.csv: la regola "
                        f"{entry['automation_uuid']} ha più esecuzioni nella "
                        f"data {entry['scheduled_date'].isoformat()}."
                    )
                linked_execution_occurrences.add(linked_occurrence)
            if entry["transaction_uuid"] is not None:
                if entry["transaction_uuid"] in execution_transactions:
                    _fail(
                        "esecuzioni_automazioni.csv: il movimento "
                        f"{entry['transaction_uuid']} è collegato a più "
                        "esecuzioni."
                    )
                execution_transactions.add(entry["transaction_uuid"])
            if entry["automation_uuid"] is not None and entry["automation_uuid"] not in automation_uuids:
                _fail(
                    f"esecuzioni_automazioni.csv: l'esecuzione {entry['id']} "
                    "indica una regola inesistente."
                )
            if (
                entry["source_account_uuid"] is not None
                and entry["source_account_uuid"] not in account_uuids
            ):
                _fail(
                    f"esecuzioni_automazioni.csv: l'esecuzione {entry['id']} "
                    "indica un conto inesistente."
                )
            if (
                entry["savings_uuid"] is not None
                and entry["savings_uuid"] not in savings_uuids
            ):
                _fail(
                    f"esecuzioni_automazioni.csv: l'esecuzione {entry['id']} "
                    "indica un salvadanaio inesistente."
                )
            if (
                entry["transaction_uuid"] is not None
                and entry["transaction_uuid"] not in transaction_uuids
            ):
                _fail(
                    f"esecuzioni_automazioni.csv: l'esecuzione {entry['id']} "
                    "indica un movimento inesistente."
                )

    if schema >= 7:
        transactions_by_uuid = {
            entry["uuid"]: entry for entry in transactions if entry.get("uuid")
        }
        closing_uuids: set[uuid.UUID] = set()
        for entry in savings:
            closing_uuid = entry.get("closing_transaction_uuid")
            if closing_uuid is None:
                continue
            if not entry.get("is_deleted"):
                _fail(
                    f"salvadanai.csv: il salvadanaio «{entry['name']}» ha una "
                    "transazione di chiusura ma non è eliminato."
                )
            if closing_uuid in closing_uuids:
                _fail(
                    "salvadanai.csv: la transazione di chiusura "
                    f"{closing_uuid} è collegata a più salvadanai."
                )
            closing_uuids.add(closing_uuid)
            closing_entry = transactions_by_uuid.get(closing_uuid)
            if closing_entry is None:
                _fail(
                    f"salvadanai.csv: il salvadanaio «{entry['name']}» indica "
                    "una transazione di chiusura inesistente."
                )
            if closing_entry["kind"] != Transaction.Kind.TRANSFER:
                _fail(
                    f"salvadanai.csv: la transazione di chiusura del "
                    f"salvadanaio «{entry['name']}» non è un trasferimento."
                )

    counts = manifest.get("conteggi")
    expected_counts = {
        "conti": len(accounts),
        "salvadanai": len(savings),
        "movimenti": len(transactions),
        "righe": len(lines),
    }
    if schema == 2:
        expected_counts["posizioni"] = len(positions)
        expected_counts["operazioni_investimenti"] = len(operations)
    if schema >= 3:
        expected_counts["posizioni"] = len(positions)
        expected_counts["operazioni_investimenti"] = len(operations)
        expected_counts["categorie"] = len(categories or [])
        expected_counts["tag"] = len(tags or [])
        expected_counts["movimento_tag"] = len(movtags or [])
    if schema >= 4:
        expected_counts["automazioni"] = len(automations or [])
        expected_counts["esecuzioni_automazioni"] = len(executions or [])
    if counts != expected_counts:
        _fail("I conteggi del manifest non corrispondono ai file.")


def _has_personal_categories(profile: Profile) -> bool:
    """True when categories differ from the pristine default seed.

    Fresh profiles receive the preset categories automatically, so their
    presence alone does not make a profile non-empty. Any added, renamed,
    customized or trashed category is user data that restore must not drop.
    """
    rows = list(
        Category.all_objects.filter(profile=profile).values_list(
            "name", "icon", "is_preset", "is_default", "is_deleted"
        )
    )
    if not rows:
        return False
    expected = {
        name: (default_category_icon(name), name == DEFAULT_CATEGORY_NAME)
        for name in DEFAULT_CATEGORIES
    }
    if len(rows) != len(expected):
        return True
    seen: set[str] = set()
    for name, icon, is_preset, is_default, is_deleted in rows:
        if is_deleted or not is_preset or name in seen:
            return True
        expected_row = expected.get(name)
        if expected_row is None:
            return True
        if icon != expected_row[0] or bool(is_default) != expected_row[1]:
            return True
        seen.add(name)
    return seen != set(expected)


def _profile_has_data(profile: Profile) -> bool:
    # BUG-075: trashed rows are still data. Counting only active rows let
    # a restore run on a profile whose trash referenced about-to-be
    # deleted categories (PROTECT) or executions.
    return (
        Account.all_objects.filter(profile=profile).exists()
        or SavingsAccount.all_objects.filter(profile=profile).exists()
        or Transaction.all_objects.filter(profile=profile).exists()
        or InvestmentPosition.all_objects.filter(profile=profile).exists()
        or Automation.all_objects.filter(profile=profile).exists()
        or AutomationExecution.objects.filter(profile=profile).exists()
        or _has_personal_categories(profile)
        or Tag.all_objects.filter(profile=profile).exists()
    )


USERNAME_RE = re.compile(r"[A-Za-z0-9._-]+")


def _parse_profile(contents: dict[str, bytes]) -> dict:
    try:
        profile = json.loads(contents[PROFILE_NAME].decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        _fail("profilo.json non è un JSON valido.")
    if not isinstance(profile, dict):
        _fail("profilo.json non è valido.")
    limits = {
        "nome": 80,
        "cognome": 80,
        "email": 254,
        "username": 150,
    }
    for field, limit in limits.items():
        if field not in profile:
            continue
        value = profile[field]
        if not isinstance(value, str):
            _fail(f"profilo.json: il campo «{field}» non è valido.")
        if len(value) > limit:
            _fail(f"profilo.json: il campo «{field}» è troppo lungo.")
    email = (profile.get("email") or "").strip()
    if email:
        try:
            validate_email(email)
        except DjangoValidationError:
            _fail("profilo.json: email non valida.")
        if len(email) > 254:
            _fail("profilo.json: il campo «email» è troppo lungo.")
    username = (profile.get("username") or "").strip()
    if username:
        if len(username) < 3 or not USERNAME_RE.fullmatch(username):
            _fail("profilo.json: nome utente non valido.")
    for field in ("foto_base64", "foto_content_type"):
        if field in profile and not isinstance(profile[field], str):
            _fail(f"profilo.json: il campo «{field}» non è valido.")
    photo = profile.get("foto_base64") or ""
    content_type = (profile.get("foto_content_type") or "").strip().lower()
    if len(content_type) > 40:
        _fail("profilo.json: formato della foto non valido.")
    from accounts.views import AVATAR_TYPES, MAX_AVATAR_BYTES

    if photo:
        max_encoded = ((MAX_AVATAR_BYTES + 2) // 3) * 4
        if len(photo) > max_encoded:
            _fail(
                "profilo.json: la foto supera "
                f"{MAX_AVATAR_BYTES // 1024} KB."
            )
        try:
            decoded = base64.b64decode(photo, validate=True)
        except (ValueError, TypeError):
            _fail("profilo.json: foto non valida.")
        if len(decoded) > MAX_AVATAR_BYTES:
            _fail(
                "profilo.json: la foto supera "
                f"{MAX_AVATAR_BYTES // 1024} KB."
            )
        if content_type not in AVATAR_TYPES:
            _fail("profilo.json: formato della foto non supportato.")
        profile["foto"] = decoded
        profile["foto_content_type"] = content_type
    else:
        if content_type and content_type not in AVATAR_TYPES:
            _fail("profilo.json: formato della foto non supportato.")
        profile["foto"] = None
        profile["foto_content_type"] = ""
    return profile


def _parse_archive(raw: bytes):
    contents = _read_zip(raw)
    manifest = _read_manifest(contents)
    schema = manifest["schema"]
    csv_names = {
        1: SCHEMA1_CSV,
        2: SCHEMA2_CSV,
        3: SCHEMA3_CSV,
        4: SCHEMA4_CSV,
        5: SCHEMA5_CSV,
        6: SCHEMA6_CSV,
        7: SCHEMA7_CSV,
    }[schema]
    expected_names = ARCHIVE_NAMES_BY_SCHEMA[schema]
    if set(contents) != expected_names:
        _fail("I file dell'archivio non corrispondono alla versione indicata.")
    parsed_rows = {
        name: _csv_rows(contents, name, schema) for name in csv_names
    }
    _check_checksums(contents, manifest, parsed_rows, csv_names)
    accounts = _parse_accounts(parsed_rows["conti.csv"], schema)
    savings = _parse_savings(parsed_rows["salvadanai.csv"], schema)
    transactions = _parse_transactions(parsed_rows["movimenti.csv"], schema)
    lines = _parse_lines(parsed_rows["righe.csv"])
    automations: list[dict] = []
    executions: list[dict] = []
    profile_data: dict = {}
    if schema == 2:
        positions = _parse_positions(parsed_rows["posizioni.csv"], schema)
        operations = _parse_investment_operations(
            parsed_rows["operazioni_investimenti.csv"], schema
        )
        categories, tags, movtags = [], [], []
    elif schema == 3:
        positions = _parse_positions(parsed_rows["posizioni.csv"], schema)
        operations = _parse_investment_operations(
            parsed_rows["operazioni_investimenti.csv"], schema
        )
        categories = _parse_categories(parsed_rows["categorie.csv"], schema)
        tags = _parse_tags(parsed_rows["tag.csv"], schema)
        movtags = _parse_movtags(
            parsed_rows["movimento_tag.csv"],
            {entry["id"] for entry in transactions},
            {entry["id"] for entry in tags},
        )
    elif schema >= 4:
        positions = _parse_positions(parsed_rows["posizioni.csv"], schema)
        operations = _parse_investment_operations(
            parsed_rows["operazioni_investimenti.csv"], schema
        )
        categories = _parse_categories(parsed_rows["categorie.csv"], schema)
        tags = _parse_tags(parsed_rows["tag.csv"], schema)
        movtags = _parse_movtags(
            parsed_rows["movimento_tag.csv"],
            {entry["id"] for entry in transactions},
            {entry["id"] for entry in tags},
        )
        automations = _parse_automations(parsed_rows["automazioni.csv"])
        executions = _parse_executions(
            parsed_rows["esecuzioni_automazioni.csv"]
        )
        profile_data = _parse_profile(contents)
    else:
        positions, operations = [], []
        categories, tags, movtags = [], [], []
    _validate(
        manifest,
        schema,
        accounts,
        savings,
        transactions,
        lines,
        positions,
        operations,
        categories,
        tags,
        movtags,
        automations,
        executions,
    )
    return (
        manifest,
        accounts,
        savings,
        transactions,
        lines,
        positions,
        operations,
        categories,
        tags,
        movtags,
        automations,
        executions,
        profile_data,
    )


# --------------------------------------------------------------------------- #
# Analysis
# --------------------------------------------------------------------------- #


def _investment_totals(positions: list[dict], operations: list[dict]) -> dict:
    held = {
        position["id"]: Decimal("0.00000000") for position in positions
    }
    cost = {position["id"]: ZERO for position in positions}
    for entry in sorted(
        operations, key=lambda item: (item["position_id"], item["date"], item["id"])
    ):
        position_id = entry["position_id"]
        if entry["kind"] == InvestmentOperation.Kind.OPENING:
            held[position_id] = entry["quantity"]
            cost[position_id] = _round_money(entry["gross_amount"])
        elif entry["kind"] == InvestmentOperation.Kind.BUY:
            held[position_id] = held[position_id] + entry["quantity"]
            cost[position_id] = _round_money(
                cost[position_id] + entry["gross_amount"] + entry["commission"]
            )
        elif entry["kind"] == InvestmentOperation.Kind.SELL:
            sold = entry["quantity"]
            previous = cost[position_id]
            removed = (
                previous
                if sold == held[position_id]
                else _round_money(previous * sold / held[position_id])
            )
            held[position_id] = held[position_id] - sold
            cost[position_id] = (
                ZERO if held[position_id] == 0 else _round_money(previous - removed)
            )
    total_cost = _round_money(sum(cost.values(), ZERO))
    total_value = ZERO
    for position in positions:
        if position["current_price"] is not None:
            total_value = total_value + _round_money(
                held[position["id"]] * position["current_price"]
            )
    return {
        "cost": total_cost,
        "value": _round_money(total_value),
        "held": held,
        "cost_by_position": cost,
    }


def _summary(
    accounts: list[dict],
    savings: list[dict],
    transactions: list[dict],
    lines: list[dict],
    positions: list[dict],
    operations: list[dict],
    automations: list[dict] | None = None,
    executions: list[dict] | None = None,
) -> dict:
    account_balances: dict[int, Decimal] = defaultdict(lambda: ZERO)
    savings_balances: dict[int, Decimal] = defaultdict(lambda: ZERO)
    for line in lines:
        if line["account_id"] is not None:
            account_balances[line["account_id"]] += line["amount"]
        elif line["savings_id"] is not None:
            savings_balances[line["savings_id"]] += line["amount"]

    accounts_total = sum(account_balances.values(), ZERO)
    savings_total = sum(savings_balances.values(), ZERO)
    investment = _investment_totals(positions, operations)
    dates = [operation["date"] for operation in transactions]
    return {
        "accounts": len(accounts),
        "savings": len(savings),
        "transactions": len(transactions),
        "lines": len(lines),
        "positions": len(positions),
        "investment_operations": len(operations),
        "automations": len(automations or []),
        "automation_executions": len(executions or []),
        "from": min(dates).isoformat() if dates else None,
        "to": max(dates).isoformat() if dates else None,
        "accounts_total": f"{accounts_total:.2f}",
        "savings_total": f"{savings_total:.2f}",
        "investments_cost": f"{investment['cost']:.2f}",
        "investments_value": f"{investment['value']:.2f}",
        "patrimony_total": (
            f"{accounts_total + savings_total + investment['cost']:.2f}"
        ),
        "balances": {
            "accounts": sorted(
                (
                    {
                        "name": entry["name"],
                        "balance": f"{account_balances[entry['id']]:.2f}",
                    }
                    for entry in accounts
                ),
                key=lambda item: item["name"].casefold(),
            ),
            "savings": sorted(
                (
                    {
                        "name": entry["name"],
                        "balance": f"{savings_balances[entry['id']]:.2f}",
                    }
                    for entry in savings
                ),
                key=lambda item: item["name"].casefold(),
            ),
        },
    }


def analyze_archive(raw: bytes, profile: Profile) -> dict:
    (
        manifest,
        accounts,
        savings,
        transactions,
        lines,
        positions,
        operations,
        categories,
        tags,
        movtags,
        automations,
        executions,
        profile_data,
    ) = _parse_archive(raw)
    has_data = _profile_has_data(profile)
    warnings = []
    if manifest.get("versione_app") not in (None, _app_version()):
        warnings.append(
            "L'archivio è stato creato con una versione diversa di Spendy: "
            "controlla l'anteprima prima di ripristinare."
        )
    if manifest.get("valuta") not in (None, "EUR"):
        warnings.append(
            "L'archivio usa una valuta diversa da EUR: i dati non verranno "
            "convertiti."
        )
    archive_email = (profile_data.get("email") or "").strip().lower()
    archive_username = (profile_data.get("username") or "").strip()
    user_model = profile.user.__class__
    if archive_email and user_model.objects.filter(
        email__iexact=archive_email
    ).exclude(pk=profile.user_id).exists():
        warnings.append(
            "L'email del profilo nell'archivio è già usata da un altro account: "
            "verrà mantenuta quella dell'account di destinazione."
        )
    if archive_username and user_model.objects.filter(
        username__iexact=archive_username
    ).exclude(pk=profile.user_id).exists():
        warnings.append(
            "Lo username del profilo nell'archivio è già usato da un altro "
            "account: verrà mantenuto quello dell'account di destinazione."
        )
    return {
        "can_restore": not has_data,
        "blocked_reason": (
            "Il profilo contiene già dati. Il ripristino è consentito solo su "
            "un profilo vuoto."
            if has_data
            else None
        ),
        "manifest": {
            "schema": manifest.get("schema"),
            "generato_il": manifest.get("generato_il"),
            "versione_app": manifest.get("versione_app"),
            "profilo": manifest.get("profilo"),
            "valuta": manifest.get("valuta"),
            "conto_investimenti_id": manifest.get("conto_investimenti_id"),
            "conto_investimenti": manifest.get("conto_investimenti"),
            "salvadanaio_investimenti_id": manifest.get(
                "salvadanaio_investimenti_id"
            ),
            "salvadanaio_investimenti": manifest.get(
                "salvadanaio_investimenti"
            ),
            "conteggi": manifest.get("conteggi"),
        },
        "summary": _summary(
            accounts,
            savings,
            transactions,
            lines,
            positions,
            operations,
            automations,
            executions,
        ),
        "warnings": warnings,
    }


# --------------------------------------------------------------------------- #
# Restore
# --------------------------------------------------------------------------- #


def restore_archive(raw: bytes, profile: Profile) -> dict:
    (
        manifest,
        accounts,
        savings,
        transactions,
        lines,
        positions,
        operations,
        categories,
        tags,
        movtags,
        automations,
        executions,
        profile_data,
    ) = _parse_archive(raw)
    if _profile_has_data(profile):
        _fail(
            "Il profilo contiene già dati. Il ripristino è consentito solo su "
            "un profilo vuoto."
        )

    user = profile.user
    user_model = user.__class__
    archive_email = (profile_data.get("email") or "").strip().lower()
    archive_username = (profile_data.get("username") or "").strip()
    email_conflict = bool(
        archive_email
        and user_model.objects.filter(email__iexact=archive_email)
        .exclude(pk=user.pk)
        .exists()
    )
    username_conflict = bool(
        archive_username
        and user_model.objects.filter(username__iexact=archive_username)
        .exclude(pk=user.pk)
        .exists()
    )
    identity_warnings = []
    if email_conflict:
        identity_warnings.append(
            "L'email del profilo nell'archivio è già usata da un altro "
            "account: è stata mantenuta quella dell'account di destinazione."
        )
    if username_conflict:
        identity_warnings.append(
            "Lo username del profilo nell'archivio è già usato da un altro "
            "account: è stato mantenuto quello dell'account di destinazione."
        )

    with db_transaction.atomic():
        Profile.objects.select_for_update().get(pk=profile.pk)
        if _profile_has_data(profile):
            _fail(
                "Il profilo contiene già dati. Il ripristino è consentito solo "
                "su un profilo vuoto."
            )

        used_uuids = _existing_uuids()

        if manifest.get("schema", 1) >= 4 and profile_data:
            changed = []
            archive_fields = {
                "first_name": "nome",
                "last_name": "cognome",
                "email": "email",
                "username": "username",
            }
            for field_name, archive_name in archive_fields.items():
                if archive_name not in profile_data:
                    continue
                if field_name == "email" and email_conflict:
                    continue
                if field_name == "username" and username_conflict:
                    continue
                value = (profile_data.get(archive_name) or "").strip()
                if field_name == "email":
                    value = value.lower()
                if field_name in {"email", "username"}:
                    if not value:
                        continue
                    setattr(user, field_name, value)
                else:
                    setattr(user, field_name, value)
                changed.append(field_name)
            if profile_data.get("foto") is not None:
                user.avatar = profile_data["foto"]
                user.avatar_content_type = profile_data.get(
                    "foto_content_type", ""
                )
                user.avatar_updated_at = timezone.now()
                changed.extend(
                    ["avatar", "avatar_content_type", "avatar_updated_at"]
                )
            if changed:
                user.save(update_fields=[*changed, "updated_at"])

        account_objects = [
            Account(
                profile=profile,
                uuid=_entity_uuid(
                    profile,
                    "account",
                    entry["id"],
                    entry.get("uuid"),
                    Account,
                    used_uuids,
                ),
                name=entry["name"],
                type=entry["type"],
                color=entry.get("color", ""),
                initial_balance=entry["initial_balance"],
                archived=entry["archived"],
            )
            for entry in accounts
        ]
        Account.objects.bulk_create(account_objects)
        account_map = {
            entry["id"]: account
            for entry, account in zip(accounts, account_objects)
        }
        account_by_uuid = {
            entry["uuid"]: account
            for entry, account in zip(accounts, account_objects)
            if entry.get("uuid")
        }

        savings_objects = [
            SavingsAccount(
                profile=profile,
                uuid=_entity_uuid(
                    profile,
                    "savings",
                    entry["id"],
                    entry.get("uuid"),
                    SavingsAccount,
                    used_uuids,
                ),
                name=entry["name"],
                backing_account=account_map[entry["backing_account_id"]],
                is_deleted=entry.get("is_deleted", False),
                deleted_at=entry.get("deleted_at"),
                deleted_by=None,
            )
            for entry in savings
        ]
        SavingsAccount.objects.bulk_create(savings_objects)
        savings_map = {
            entry["id"]: savings_account
            for entry, savings_account in zip(savings, savings_objects)
        }
        savings_by_uuid = {
            entry["uuid"]: savings_account
            for entry, savings_account in zip(savings, savings_objects)
            if entry.get("uuid")
        }

        if manifest.get("schema", 1) >= 3:
            Category.objects.filter(profile=profile).delete()
            Tag.objects.filter(profile=profile).delete()
            category_objects = [
                Category(
                    profile=profile,
                    uuid=_entity_uuid(
                        profile,
                        "category",
                        entry["id"],
                        entry.get("uuid"),
                        Category,
                        used_uuids,
                    ),
                    name=entry["name"],
                    icon=(
                        entry.get("icon")
                        or default_category_icon(entry["name"])
                    ),
                    is_preset=entry["is_preset"],
                    is_default=entry["is_default"],
                )
                for entry in categories
            ]
            Category.objects.bulk_create(category_objects)
            category_map = {
                entry["id"]: category
                for entry, category in zip(categories, category_objects)
            }
            tag_objects = [
                Tag(
                    profile=profile,
                    uuid=_entity_uuid(
                        profile,
                        "tag",
                        entry["id"],
                        entry.get("uuid"),
                        Tag,
                        used_uuids,
                    ),
                    name=entry["name"],
                )
                for entry in tags
            ]
            Tag.objects.bulk_create(tag_objects)
            tag_map = {
                entry["id"]: tag
                for entry, tag in zip(tags, tag_objects)
            }
        else:
            defaults = ensure_default_categories(profile)
            default_category = defaults[DEFAULT_CATEGORY_NAME]
            category_map = {}
            tag_map = {}

        transaction_objects = [
            Transaction(
                profile=profile,
                uuid=_entity_uuid(
                    profile,
                    "transaction",
                    entry["id"],
                    entry.get("uuid"),
                    Transaction,
                    used_uuids,
                ),
                kind=entry["kind"],
                date=entry["date"],
                time=(
                    entry["time"]
                    if entry.get("time") is not None
                    else DEFAULT_MOVEMENT_TIME
                ),
                description=entry["description"],
                amount=entry["amount"],
                category=(
                    category_map.get(entry["category_id"])
                    if manifest.get("schema", 1) >= 3
                    else default_category
                ),
            )
            for entry in transactions
        ]
        Transaction.objects.bulk_create(transaction_objects)
        transaction_map = {
            entry["id"]: operation
            for entry, operation in zip(transactions, transaction_objects)
        }
        transaction_by_uuid = {
            entry["uuid"]: operation
            for entry, operation in zip(transactions, transaction_objects)
            if entry.get("uuid")
        }
        closing_savings = []
        for entry, savings_object in zip(savings, savings_objects):
            closing_uuid = entry.get("closing_transaction_uuid")
            if closing_uuid is None:
                continue
            closing_transaction = transaction_by_uuid.get(closing_uuid)
            if closing_transaction is None:
                _fail(
                    f"salvadanai.csv: il salvadanaio «{entry['name']}» indica "
                    "una transazione di chiusura inesistente."
                )
            savings_object.closing_transaction = closing_transaction
            closing_savings.append(savings_object)
        if closing_savings:
            SavingsAccount.all_objects.bulk_update(
                closing_savings, ["closing_transaction"]
            )

        automation_objects = [
            Automation(
                profile=profile,
                uuid=_entity_uuid(
                    profile,
                    "automation",
                    entry["id"],
                    entry.get("uuid"),
                    Automation,
                    used_uuids,
                ),
                kind=entry["kind"],
                savings=savings_by_uuid.get(entry.get("savings_uuid")),
                source_account=account_by_uuid.get(entry.get("source_account_uuid")),
                amount=entry["amount"],
                description=entry["description"],
                interval_count=entry["interval_count"],
                interval_unit=entry["interval_unit"],
                anchor_day=entry["anchor_day"],
                advance_notice_days=entry["advance_notice_days"],
                next_run_on=entry["next_run_on"],
                status=entry["status"],
            )
            for entry in automations
        ]
        Automation.objects.bulk_create(automation_objects)
        automation_by_uuid = {
            entry["uuid"]: automation
            for entry, automation in zip(automations, automation_objects)
            if entry.get("uuid")
        }

        AutomationExecution.objects.bulk_create(
            [
                AutomationExecution(
                    profile=profile,
                    uuid=_entity_uuid(
                        profile,
                        "execution",
                        entry["id"],
                        entry.get("uuid"),
                        AutomationExecution,
                        used_uuids,
                    ),
                    automation=automation_by_uuid.get(entry.get("automation_uuid")),
                    automation_ref=(
                        automation_by_uuid[entry["automation_uuid"]].pk
                        if entry.get("automation_uuid") in automation_by_uuid
                        else entry["automation_ref"]
                    ),
                    automation_name=entry["automation_name"],
                    kind=entry["kind"],
                    description=entry["description"],
                    scheduled_date=entry["scheduled_date"],
                    amount=entry["amount"],
                    source_account=account_by_uuid.get(
                        entry.get("source_account_uuid")
                    ),
                    source_account_name=entry["source_account_name"],
                    savings=savings_by_uuid.get(entry.get("savings_uuid")),
                    savings_name=entry["savings_name"],
                    status=entry["status"],
                    attempts=entry["attempts"],
                    next_retry_at=entry["next_retry_at"],
                    failure_code=entry["failure_code"],
                    failure_message=entry["failure_message"],
                    corrected=entry["corrected"],
                    transaction=transaction_by_uuid.get(
                        entry.get("transaction_uuid")
                    ),
                )
                for entry in executions
            ]
        )

        if manifest.get("schema", 1) >= 3 and movtags:
            through = Transaction.tags.through
            through.objects.bulk_create(
                [
                    through(
                        transaction_id=transaction_map[item["transaction_id"]].id,
                        tag_id=tag_map[item["tag_id"]].id,
                    )
                    for item in movtags
                ]
            )

        Line.objects.bulk_create(
            [
                Line(
                    transaction=transaction_map[entry["transaction_id"]],
                    account=(
                        account_map[entry["account_id"]]
                        if entry["account_id"] is not None
                        else None
                    ),
                    savings=(
                        savings_map[entry["savings_id"]]
                        if entry["savings_id"] is not None
                        else None
                    ),
                    amount=entry["amount"],
                    role=entry["role"],
                )
                for entry in lines
            ]
        )

        position_objects = [
            InvestmentPosition(
                profile=profile,
                uuid=_entity_uuid(
                    profile,
                    "position",
                    entry["id"],
                    entry.get("uuid"),
                    InvestmentPosition,
                    used_uuids,
                ),
                name=entry["name"],
                category=entry["category"],
                identifier=entry["identifier"],
                current_price=entry["current_price"],
                price_updated_on=entry["price_updated_on"],
                archived=entry["archived"],
            )
            for entry in positions
        ]
        InvestmentPosition.objects.bulk_create(position_objects)
        position_map = {
            entry["id"]: position
            for entry, position in zip(positions, position_objects)
        }

        InvestmentOperation.objects.bulk_create(
            [
                InvestmentOperation(
                    profile=profile,
                    uuid=_entity_uuid(
                        profile,
                        "operation",
                        entry["id"],
                        entry.get("uuid"),
                        InvestmentOperation,
                        used_uuids,
                    ),
                    position=position_map[entry["position_id"]],
                    kind=entry["kind"],
                    date=entry["date"],
                    quantity=entry["quantity"],
                    unit_price=entry["unit_price"],
                    gross_amount=entry["gross_amount"],
                    commission=entry["commission"],
                    cash_amount=entry["cash_amount"],
                    description=entry["description"],
                    transaction=(
                        transaction_map[entry["transaction_id"]]
                        if entry["transaction_id"] is not None
                        else None
                    ),
                )
                for entry in operations
            ]
        )

        investment_savings_id = manifest.get("salvadanaio_investimenti_id")
        investment_account_id = manifest.get("conto_investimenti_id")
        if investment_savings_id is not None:
            if investment_savings_id not in savings_map:
                _fail(
                    "Il salvadanaio degli investimenti del manifest non esiste "
                    "nell'archivio."
                )
            Profile.objects.filter(pk=profile.pk).update(
                investment_savings=savings_map[investment_savings_id],
                investment_account=None,
            )
        elif investment_account_id is not None:
            if investment_account_id not in account_map:
                _fail(
                    "Il conto degli investimenti del manifest non esiste "
                    "nell'archivio."
                )
            Profile.objects.filter(pk=profile.pk).update(
                investment_account=account_map[investment_account_id]
            )

    # BE-PERF-02: saldi calcolati dalle righe già caricate, senza un
    # aggregato per conto o salvadanaio.
    account_balance_by_id: dict[int, Decimal] = defaultdict(lambda: ZERO)
    savings_balance_by_id: dict[int, Decimal] = defaultdict(lambda: ZERO)
    for entry in lines:
        if entry["account_id"] is not None:
            account_balance_by_id[entry["account_id"]] += entry["amount"]
        elif entry["savings_id"] is not None:
            savings_balance_by_id[entry["savings_id"]] += entry["amount"]
    account_balances = sorted(
        (
            {
                "name": entry["name"],
                "balance": f"{account_balance_by_id[entry['id']]:.2f}",
            }
            for entry in accounts
        ),
        key=lambda item: item["name"].casefold(),
    )
    savings_balances = sorted(
        (
            {
                "name": entry["name"],
                "balance": f"{savings_balance_by_id[entry['id']]:.2f}",
            }
            for entry in savings
        ),
        key=lambda item: item["name"].casefold(),
    )
    accounts_total = sum(
        (account_balance_by_id[entry["id"]] for entry in accounts), ZERO
    )
    savings_total = sum(
        (savings_balance_by_id[entry["id"]] for entry in savings), ZERO
    )
    investment = _investment_totals(positions, operations)
    return {
        "accounts": len(account_objects),
        "savings": len(savings_objects),
        "transactions": len(transaction_objects),
        "lines": len(lines),
        "positions": len(position_objects),
        "investment_operations": len(operations),
        "automations": len(automation_objects),
        "automation_executions": len(executions),
        "warnings": identity_warnings,
        "accounts_total": f"{accounts_total:.2f}",
        "savings_total": f"{savings_total:.2f}",
        "investments_cost": f"{investment['cost']:.2f}",
        "investments_value": f"{investment['value']:.2f}",
        "patrimony_total": (
            f"{accounts_total + savings_total + investment['cost']:.2f}"
        ),
        "balances": {
            "accounts": account_balances,
            "savings": savings_balances,
        },
    }
