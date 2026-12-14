"""CSV import of historical movements (DC-070, DC-071).

The parser and the analyzer are pure enough to be tested without a request:
``parse_csv`` turns the uploaded bytes into raw rows, ``analyze`` validates
them against the profile and ``confirm`` writes the accepted rows atomically.
Nothing is written to disk and nothing is stored before the confirmation.
"""
from __future__ import annotations

import csv
import io
import re
import uuid
from collections import Counter, defaultdict
from datetime import date, datetime, time
from decimal import Decimal
from difflib import SequenceMatcher
from itertools import islice

from django.db import transaction as db_transaction
from django.db.models import Q, Sum
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .csv_safety import restore_csv_text
from .models import (
    ZERO,
    DEFAULT_CATEGORY_NAME,
    Account,
    Category,
    Line,
    Profile,
    SavingsAccount,
    Transaction,
    ensure_default_categories,
)
from .services import (
    assert_accounts_non_negative,
    assert_savings_non_negative,
    format_money,
    lock_container_rows,
    running_minimum,
)

# Il registro esporta l'ora come sesta colonna; l'import accetta anche il
# formato a 5 colonne dei client 0.8.3 (ora assente => 12:00, DC-116).
HEADER = ("data", "descrizione", "categoria", "conto", "importo", "ora")
LEGACY_HEADER = HEADER[:5]
DEFAULT_TIME = time(12, 0)
SEPARATOR = ";"
MAX_ROWS = 5000
MAX_ERRORS = 1000
MAX_BYTES = 5 * 1024 * 1024
TEMPLATE_FILENAME = "spendy-modello-movimenti.csv"
SIMILAR_RATIO = 0.85

DATE_FORMATS = {
    "DD-MM-YYYY": ("%d-%m-%Y", r"^\d{2}-\d{2}-\d{4}$"),
    "DD/MM/YYYY": ("%d/%m/%Y", r"^\d{2}/\d{2}/\d{4}$"),
    "YYYY-MM-DD": ("%Y-%m-%d", r"^\d{4}-\d{2}-\d{2}$"),
    "YYYY/MM/DD": ("%Y/%m/%d", r"^\d{4}/\d{2}/\d{2}$"),
    "DD.MM.YYYY": ("%d.%m.%Y", r"^\d{2}\.\d{2}\.\d{4}$"),
    "MM-DD-YYYY": ("%m-%d-%Y", r"^\d{2}-\d{2}-\d{4}$"),
    "MM/DD/YYYY": ("%m/%d/%Y", r"^\d{2}/\d{2}/\d{4}$"),
}
DEFAULT_DATE_FORMAT = "DD-MM-YYYY"
DELIMITERS = (";", ",", "\t", "|")
DECIMAL_SEPARATORS = (",", ".")


# --------------------------------------------------------------------------- #
# Template
# --------------------------------------------------------------------------- #


def _example_rows():
    today = timezone.localdate()
    # A day above 12 keeps spreadsheets from guessing the date order.
    example = today.replace(day=25).strftime("%d-%m-%Y")
    return [
        [example, "ESEMPIO — spesa di prova", "esempio", "Contanti", "12,50", "12:30"],
        [example, "ESEMPIO — entrata di prova", "esempio", "Contanti", "-100,00", "09:00"],
    ]


def build_template() -> bytes:
    """Downloadable model: UTF-8 with BOM, CRLF and ';' like Excel writes it."""
    buffer = io.StringIO()
    writer = csv.writer(buffer, delimiter=SEPARATOR, lineterminator="\r\n")
    writer.writerow(HEADER)
    writer.writerows(_example_rows())
    return b"\xef\xbb\xbf" + buffer.getvalue().encode("utf-8")


# --------------------------------------------------------------------------- #
# Format detection
# --------------------------------------------------------------------------- #


def detect_delimiter(text: str) -> str:
    lines = list(
        islice(
            (line for line in io.StringIO(text) if line.strip()),
            30,
        )
    )
    if not lines:
        return SEPARATOR
    best = SEPARATOR
    best_score = (-1.0, False)
    valid_headers = {HEADER, LEGACY_HEADER}
    for candidate in DELIMITERS:
        try:
            rows = list(csv.reader(lines, delimiter=candidate))
        except csv.Error:
            continue
        if not rows:
            continue
        filled = sum(
            1 for row in rows if len(row) in {len(LEGACY_HEADER), len(HEADER)}
        )
        header_ok = tuple(cell.strip().casefold() for cell in rows[0]) in valid_headers
        score = (filled / len(rows), header_ok)
        if score > best_score:
            best, best_score = candidate, score
    return best


def detect_date_format(values) -> tuple[str, bool]:
    """Return (format, ambiguous). Ambiguous when DD and MM both fit."""
    dates = [value for value in values if value]
    if not dates:
        return DEFAULT_DATE_FORMAT, False
    candidates = []
    for name, (fmt, pattern) in DATE_FORMATS.items():
        matched = 0
        for value in dates:
            if not re.match(pattern, value):
                continue
            try:
                datetime.strptime(value, fmt)
            except ValueError:
                continue
            matched += 1
        if matched == len(dates):
            candidates.append(name)
    if not candidates:
        return DEFAULT_DATE_FORMAT, False
    preferred = next(
        (
            name
            for name in DATE_FORMATS
            if name in candidates and not name.startswith("MM")
        ),
        candidates[0],
    )
    return preferred, len(candidates) > 1


def detect_decimal_separator(values) -> str:
    comma = dot = 0
    for value in values:
        if re.match(r"^-?\d{1,10},\d{2}$", value):
            comma += 1
        elif re.match(r"^-?\d{1,10}\.\d{2}$", value):
            dot += 1
    if comma == dot:
        return ","
    return "," if comma > dot else "."


# --------------------------------------------------------------------------- #
# Parsing
# --------------------------------------------------------------------------- #


def _file_error(row: int, code: str, message: str) -> dict:
    return {"row": row, "field": "file", "code": code, "message": message}


def parse_csv(raw: bytes, delimiter: str | None = None):
    """Return (raw rows, file errors, delimiter used)."""
    errors: list[dict] = []
    try:
        text = raw.decode("utf-8-sig")
    except UnicodeDecodeError:
        return [], [
            _file_error(
                1,
                "encoding",
                "Il file non è in UTF-8. Salvalo come «CSV UTF-8».",
            )
        ], delimiter or SEPARATOR

    used = delimiter or detect_delimiter(text)
    reader = csv.reader(io.StringIO(text), delimiter=used)
    rows: list[dict] = []
    header = None
    too_many_rows = False
    try:
        for line_number, cells in enumerate(reader, start=1):
            if not cells or all(not cell.strip() for cell in cells):
                continue
            if header is None:
                header = tuple(cell.strip().casefold() for cell in cells)
                if header not in {HEADER, LEGACY_HEADER}:
                    return [], [
                        _file_error(
                            line_number,
                            "header",
                            "Intestazione non valida: usa il modello scaricato "
                            "(data;descrizione;categoria;conto;importo;ora). "
                            "La colonna «ora» è facoltativa.",
                        )
                    ], used
                continue
            if len(cells) not in {len(LEGACY_HEADER), len(HEADER)}:
                errors.append(
                    _file_error(
                        line_number,
                        "columns",
                        f"La riga ha {len(cells)} colonne invece di 5 o 6.",
                    )
                )
                if len(errors) >= MAX_ERRORS:
                    errors.append(
                        _file_error(
                            line_number,
                            "too_many_errors",
                            f"Troppi errori nel file: il massimo è {MAX_ERRORS}.",
                        )
                    )
                    break
                continue
            if len(rows) >= MAX_ROWS:
                too_many_rows = True
                break
            rows.append(
                {
                    "row_number": line_number,
                    "date": cells[0].strip(),
                    "description": cells[1].strip(),
                    "category": cells[2].strip(),
                    "account": cells[3].strip(),
                    "amount": cells[4].strip(),
                    "time": cells[5].strip() if len(cells) > 5 else "",
                    "not_duplicate": False,
                }
            )
    except csv.Error:
        return [], [
            _file_error(
                1,
                "invalid_csv",
                "Il file CSV non è valido o contiene righe non supportate.",
            )
        ], used

    if header is None:
        errors.append(_file_error(1, "empty", "Il file è vuoto o senza intestazione."))
    elif not rows and not errors:
        errors.append(_file_error(1, "empty", "Il file non contiene movimenti."))
    if too_many_rows:
        errors.append(
            _file_error(
                1,
                "too_many_rows",
                f"Troppe righe: il massimo è {MAX_ROWS} per file.",
            )
        )
    return rows, errors, used


def parse_date(value: str, date_format: str = DEFAULT_DATE_FORMAT):
    fmt, pattern = DATE_FORMATS.get(date_format, DATE_FORMATS[DEFAULT_DATE_FORMAT])
    if not re.match(pattern, value):
        return None, "La data non corrisponde al formato scelto."
    try:
        return datetime.strptime(value, fmt).date(), None
    except ValueError:
        return None, "La data non esiste."


def parse_time(value: str, default: time = DEFAULT_TIME):
    """Parse ``HH:MM``/``H:MM``; vuoto o assente vale 12:00 (DC-116)."""
    text = str(value or "").strip()
    if not text:
        return default, None
    match = re.match(r"^(\d{1,2}):(\d{2})$", text)
    if match is None:
        return None, "L'ora deve essere nel formato HH:MM (es. 09:30 o 9:30)."
    hour, minute = int(match.group(1)), int(match.group(2))
    if hour > 23 or minute > 59:
        return None, "L'ora deve essere compresa tra 00:00 e 23:59."
    return time(hour, minute), None


def parse_amount(value: str, decimal_separator: str = ","):
    separator = decimal_separator if decimal_separator in DECIMAL_SEPARATORS else ","
    other = "." if separator == "," else ","
    label = "virgola" if separator == "," else "punto"
    if other in value:
        return None, (
            f"L'importo deve usare la {label} per i decimali, "
            "senza € e senza separatori delle migliaia."
        )
    pattern = rf"^-?\d{{1,10}}(?:{re.escape(separator)}\d{{1,2}})?$"
    if not re.match(pattern, value):
        example = "1234,56" if separator == "," else "1234.56"
        return None, (
            f"L'importo deve essere un numero con la {label} per i decimali "
            f"(es. 1234 o {example}), senza € e senza migliaia."
        )
    amount = Decimal(value.replace(separator, ".")).quantize(Decimal("0.01"))
    if amount == ZERO:
        return None, "L'importo non può essere zero."
    return amount, None


def normalize_name(value: str) -> str:
    return " ".join(value.split()).casefold()


# --------------------------------------------------------------------------- #
# Analysis
# --------------------------------------------------------------------------- #


def _add_error(row: dict, code: str, field: str, message: str) -> None:
    row["errors"].append({"code": code, "field": field, "message": message})


def _add_warning(row: dict, code: str, message: str) -> None:
    row["warnings"].append({"code": code, "message": message})


def _signed(row: dict) -> Decimal:
    if row["kind"] == "expense":
        return -row["amount_value"]
    return abs(row["amount_value"])


def _prepare_row(index: int, source: dict, date_format: str, decimal_separator: str) -> dict:
    # BUG-059: a non-numeric row_number is a row error, not a 500.
    raw_number = source.get("row_number")
    row_number_error = False
    try:
        row_number = int(raw_number) if raw_number not in (None, "") else index + 2
    except (TypeError, ValueError):
        row_number = index + 2
        row_number_error = True
    row = {
        "index": index,
        "row_number": row_number,
        "date": str(source.get("date", "")).strip(),
        # BUG-061: undo the export's anti-formula apostrophe prefix.
        "description": restore_csv_text(str(source.get("description", "")).strip()),
        "category": restore_csv_text(str(source.get("category", "")).strip()),
        "account": restore_csv_text(str(source.get("account", "")).strip()),
        "amount": str(source.get("amount", "")).strip(),
        "time": str(source.get("time", "")).strip(),
        "not_duplicate": bool(source.get("not_duplicate")),
        "errors": [],
        "warnings": [],
        "kind": "expense",
        "valid": True,
        "date_value": None,
        "time_value": None,
        "amount_value": None,
        "account_key": "",
        "target_type": "account",
    }
    if row_number_error:
        _add_error(
            row,
            "invalid_row_number",
            "row_number",
            "Il numero di riga non è valido.",
        )
        row["valid"] = False

    parsed_date, message = parse_date(row["date"], date_format)
    if message:
        _add_error(row, "invalid_date", "date", message)
        row["valid"] = False
    else:
        row["date_value"] = parsed_date

    # Ora facoltativa: se assente vale 12:00, se invalida la riga è in errore.
    parsed_time, message = parse_time(row["time"])
    if message:
        _add_error(row, "invalid_time", "time", message)
        row["valid"] = False
    else:
        row["time_value"] = parsed_time

    parsed_amount, message = parse_amount(row["amount"], decimal_separator)
    if message:
        _add_error(row, "invalid_amount", "amount", message)
        row["valid"] = False
    else:
        row["amount_value"] = parsed_amount

    if not row["account"]:
        _add_error(row, "missing_account", "account", "Indica il conto.")
        row["valid"] = False
    elif len(row["account"]) > 100:
        _add_error(
            row, "account_too_long", "account", "Il nome del conto supera 100 caratteri."
        )
        row["valid"] = False
    else:
        row["account_key"] = normalize_name(row["account"])

    if len(row["description"]) > 255:
        _add_error(
            row,
            "description_too_long",
            "description",
            "La descrizione supera 255 caratteri.",
        )
        row["valid"] = False

    if row["description"].upper().startswith("ESEMPIO"):
        _add_error(
            row,
            "example_row",
            "description",
            "Riga di esempio non rimossa: cancellala dal file.",
        )

    return row


def _similar_account(key: str, existing: dict) -> Account | None:
    best = None
    best_ratio = SIMILAR_RATIO
    for candidate_key, account in existing.items():
        ratio = SequenceMatcher(None, key, candidate_key).ratio()
        if ratio >= best_ratio:
            best, best_ratio = account, ratio
    return best


def _duplicate_key(row: dict) -> tuple:
    """Signed amount: an outgoing and an incoming row are never duplicates."""
    return (
        row["date_value"].isoformat(),
        f"{_signed(row):.2f}",
        normalize_name(row["description"]),
        row["account_key"],
    )


def _database_keys(profile: Profile, start: date, end: date) -> set[tuple]:
    keys: set[tuple] = set()
    # BUG-056: include OPENING (and TRANSFER sides) and trashed movements,
    # otherwise re-importing a file duplicates the opening balance and a
    # movement can be re-imported while its original sits in the trash.
    # A single joined read avoids loading every movement and line as models.
    queryset = (
        Transaction.all_objects.filter(
            profile=profile,
            kind__in=[
                Transaction.Kind.INCOME,
                Transaction.Kind.EXPENSE,
                Transaction.Kind.OPENING,
                Transaction.Kind.TRANSFER,
            ],
            date__gte=start,
            date__lte=end,
        )
        .values_list(
            "id",
            "date",
            "description",
            "lines__amount",
            "lines__role",
            "lines__account__name",
            "lines__savings__name",
        )
        .order_by()
    )
    transactions: dict[int, tuple[date, str]] = {}
    net_by_target: dict[tuple[int, str], Decimal] = defaultdict(lambda: ZERO)
    for (
        transaction_id,
        day,
        description,
        amount,
        role,
        account_name,
        savings_name,
    ) in queryset:
        if amount is None:
            continue
        target_name = account_name or savings_name
        if target_name is None:
            continue
        transactions[transaction_id] = (day, description)
        normalized_target = normalize_name(target_name)
        if role in {
            Line.Role.PRINCIPAL,
            Line.Role.TRANSFER_OUT,
            Line.Role.TRANSFER_IN,
        }:
            keys.add(
                (
                    day.isoformat(),
                    f"{amount:.2f}",
                    normalize_name(description),
                    normalized_target,
                )
            )
        net_by_target[(transaction_id, normalized_target)] += amount
    # The CSV export aggregates each transaction per container (account or
    # savings), including the technical line of a savings expense: compare
    # those net rows too so a partial savings expense is recognised on
    # re-import instead of being duplicated.
    for (transaction_id, normalized_target), total in net_by_target.items():
        if total == ZERO:
            continue
        day, description = transactions[transaction_id]
        keys.add(
            (
                day.isoformat(),
                f"{total:.2f}",
                normalize_name(description),
                normalized_target,
            )
        )
    return keys


def _first_point_below(points: dict[date, Decimal], floor: Decimal):
    """First date where the running balance drops below ``floor``."""
    total = ZERO
    for day in sorted(points):
        total += points[day]
        if total < floor:
            return day, total
    return None, None


def _analyze(
    rows: list[dict],
    profile: Profile,
    file_errors=(),
    *,
    delimiter: str | None = None,
    date_format: str | None = None,
    decimal_separator: str | None = None,
):
    date_values = [str(row.get("date", "")).strip() for row in rows]
    amount_values = [str(row.get("amount", "")).strip() for row in rows]
    detected_format, ambiguous = detect_date_format(date_values)
    applied_date_format = date_format or detected_format
    applied_decimal = decimal_separator or detect_decimal_separator(amount_values)
    if applied_decimal not in DECIMAL_SEPARATORS:
        applied_decimal = ","

    prepared = [
        _prepare_row(index, row, applied_date_format, applied_decimal)
        for index, row in enumerate(rows)
    ]
    accounts = list(Account.objects.filter(profile=profile))
    existing = {normalize_name(account.name): account for account in accounts}
    savings_accounts = list(
        SavingsAccount.all_objects.filter(profile=profile).select_related(
            "backing_account"
        )
    )
    savings_by_name = {
        normalize_name(savings.name): savings for savings in savings_accounts
    }

    names: dict[str, str] = {}
    for row in prepared:
        if row["account_key"]:
            names.setdefault(row["account_key"], row["account"])

    states: dict[str, tuple[str, object | None]] = {}
    for key in names:
        if key in existing:
            states[key] = ("existing", existing[key])
        elif key in savings_by_name:
            states[key] = ("savings", savings_by_name[key])
        else:
            similar = _similar_account(key, existing)
            states[key] = ("similar", similar) if similar else ("new", None)

    for row in prepared:
        state, related = states.get(row["account_key"], ("new", None))
        if state == "savings":
            row["target_type"] = "savings"
            if related.is_deleted:
                _add_error(
                    row,
                    "savings_deleted",
                    "account",
                    f"Il salvadanaio «{related.name}» è nel cestino: "
                    "ripristinalo prima di importare.",
                )
                row["valid"] = False
        elif state == "similar":
            _add_warning(
                row,
                "similar_account",
                f"Il conto «{row['account']}» assomiglia a "
                f"«{related.name}»: verifica il nome.",
            )

    by_account: dict[str, list[dict]] = defaultdict(list)
    for row in prepared:
        if row["valid"]:
            by_account[row["account_key"]].append(row)

    # Opening: a new account starts from zero, so its oldest row must be the
    # only negative one on its date and becomes the account opening. Accounts
    # that already exist keep their own opening and receive plain movements.
    for key, group in by_account.items():
        group.sort(key=lambda row: (row["date_value"], row["index"]))
        for row in group:
            row["kind"] = "expense" if row["amount_value"] > ZERO else "income"
        if states[key][0] == "savings":
            continue
        if key in existing:
            continue
        earliest = group[0]["date_value"]
        first_day = [row for row in group if row["date_value"] == earliest]
        negatives = [row for row in first_day if row["amount_value"] < ZERO]
        if len(negatives) == 1:
            negatives[0]["kind"] = "opening"
        elif not negatives:
            _add_error(
                first_day[0],
                "missing_opening",
                "account",
                "Il conto non ha un saldo iniziale: la prima riga per data "
                "deve essere negativa (entrata).",
            )
        else:
            for row in negatives:
                _add_error(
                    row,
                    "ambiguous_opening",
                    "amount",
                    "Più righe negative nella data più antica: l'apertura "
                    "non è determinabile.",
                )

    # Chronological balance, including the movements already registered.
    # Existing timelines are loaded once as daily aggregates instead of three
    # queries per account and one row per line.
    existing_target_ids = [
        existing[key].id for key in names if key in existing
    ]
    daily_points: dict[int, dict[date, Decimal]] = defaultdict(dict)
    if existing_target_ids:
        aggregated = (
            Line.objects.filter(
                account_id__in=existing_target_ids,
                transaction__is_deleted=False,
            )
            .values_list("account_id", "transaction__date")
            .annotate(total=Sum("amount"))
            .order_by()
        )
        for account_id, day, total in aggregated:
            daily_points[account_id][day] = total or ZERO
    existing_savings_ids = [
        states[key][1].id
        for key in names
        if states[key][0] == "savings" and not states[key][1].is_deleted
    ]
    daily_savings_points: dict[int, dict[date, Decimal]] = defaultdict(dict)
    if existing_savings_ids:
        aggregated = (
            Line.objects.filter(
                savings_id__in=existing_savings_ids,
                transaction__is_deleted=False,
            )
            .values_list("savings_id", "transaction__date")
            .annotate(total=Sum("amount"))
            .order_by()
        )
        for savings_id, day, total in aggregated:
            daily_savings_points[savings_id][day] = total or ZERO

    account_extra: dict[str, dict] = {}
    for key, group in by_account.items():
        if any(
            error["code"] in {"missing_opening", "ambiguous_opening"}
            for row in group
            for error in row["errors"]
        ):
            continue
        state, related = states[key]
        if state == "savings":
            target = related
            current_points: dict[date, Decimal] = dict(
                daily_savings_points.get(target.id, {})
            )
        else:
            target = existing.get(key)
            current_points = (
                dict(daily_points.get(target.id, {}))
                if target is not None
                else {}
            )
        start = min(row["date_value"] for row in group)
        balance_before = ZERO
        first_movement = None
        if target is not None:
            balance_before = sum(
                (amount for day, amount in current_points.items() if day < start),
                ZERO,
            )
            first_movement = min(current_points) if current_points else None
        current_minimum = running_minimum(current_points)
        floor = min(ZERO, current_minimum)

        combined: dict[date, Decimal] = defaultdict(lambda: ZERO)
        for day, amount in current_points.items():
            combined[day] += amount
        for row in group:
            combined[row["date_value"]] += _signed(row)

        if running_minimum(combined) >= floor:
            account_extra[key] = {
                "balance_before": f"{balance_before:.2f}",
                "start_date": start.isoformat(),
                "first_movement": first_movement.isoformat() if first_movement else None,
            }
            continue
        # Compare against the account's historical floor: a legacy negative
        # account may already be below zero before the first new row. The
        # first date below that floor can be an existing date with no new
        # rows when the new expenses are dated earlier; in that case the error
        # goes to the first new expense that contributes to the deficit.
        first_day, running = _first_point_below(combined, floor)
        day_rows = sorted(
            (row for row in group if row["date_value"] == first_day),
            key=lambda row: row["index"],
        )
        balance = running - sum((_signed(row) for row in day_rows), ZERO)
        blamed = False
        for row in day_rows:
            before = balance
            balance += _signed(row)
            if balance >= floor:
                continue
            if _signed(row) > ZERO:
                # An income improves the balance: keep looking for the
                # expense row that actually worsens the deficit.
                continue
            if before >= ZERO:
                message = (
                    f"Saldo insufficiente: disponibili {format_money(before)} "
                    f"al {first_day:%d-%m-%Y}."
                )
            else:
                message = (
                    f"Saldo insufficiente: al {first_day:%d-%m-%Y} il saldo "
                    f"risultante è {format_money(balance)}."
                )
            _add_error(row, "insufficient_balance", "amount", message)
            blamed = True
            break
        if not blamed:
            for row in group:
                if row["date_value"] > first_day:
                    break
                if _signed(row) >= ZERO:
                    continue
                _add_error(
                    row,
                    "insufficient_balance",
                    "amount",
                    (
                        f"Saldo insufficiente: al {first_day:%d-%m-%Y} il "
                        f"saldo risultante è {format_money(running)}."
                    ),
                )
                break
        account_extra[key] = {
            "balance_before": f"{balance_before:.2f}",
            "start_date": start.isoformat(),
            "first_movement": first_movement.isoformat() if first_movement else None,
        }

    # Duplicates inside the file.
    file_keys: dict[tuple, list[dict]] = defaultdict(list)
    for row in prepared:
        if row["valid"]:
            file_keys[_duplicate_key(row)].append(row)
    for group in file_keys.values():
        if len(group) < 2:
            continue
        for row in group:
            if row["not_duplicate"]:
                continue
            _add_error(
                row,
                "duplicate_in_file",
                "amount",
                "Riga identica a un'altra del file (stessa data, importo, "
                "descrizione e conto).",
            )

    # Duplicates already present in Spendy.
    dates = [row["date_value"] for row in prepared if row["valid"]]
    if dates:
        db_keys = _database_keys(profile, min(dates), max(dates))
        for row in prepared:
            if not row["valid"] or row["not_duplicate"]:
                continue
            if _duplicate_key(row) in db_keys:
                _add_error(
                    row,
                    "duplicate_in_database",
                    "amount",
                    "Movimento già presente in Spendy (stessa data, importo, "
                    "descrizione e conto).",
                )

    # Overlap warning: the account already has movements in this period.
    overlap_specs = []
    overlap_filter = Q()
    for key, group in by_account.items():
        account = existing.get(key)
        if account is None:
            continue
        start = min(row["date_value"] for row in group)
        end = max(row["date_value"] for row in group)
        overlap_specs.append((account, start, end))
        overlap_filter |= Q(
            account_id=account.id,
            transaction__date__gte=start,
            transaction__date__lte=end,
        )
    overlaps = []
    if overlap_specs:
        overlap_counts = Counter(
            account_id
            for account_id, _transaction_id in (
                Line.objects.filter(
                    overlap_filter, transaction__is_deleted=False
                )
                .values_list("account_id", "transaction_id")
                .distinct()
                .order_by()
            )
        )
        for account, start, end in overlap_specs:
            count = overlap_counts[account.id]
            if count:
                overlaps.append(
                    {
                        "account": account.name,
                        "movements": count,
                        "from": start.isoformat(),
                        "to": end.isoformat(),
                    }
                )

    rows_per_account = Counter(row["account_key"] for row in prepared)
    account_entries = []
    for key, name in names.items():
        state, related = states[key]
        if state == "savings":
            entry = {
                "name": related.name,
                "normalized": key,
                "state": "existing",
                "similar_to": None,
                "will_create": False,
                "rows": rows_per_account[key],
                "target_type": "savings",
            }
        else:
            entry = {
                "name": related.name if state == "existing" else name,
                "normalized": key,
                "state": state,
                "similar_to": related.name if state == "similar" else None,
                "will_create": state != "existing",
                "rows": rows_per_account[key],
                "target_type": "account",
            }
        entry.update(account_extra.get(key, {}))
        account_entries.append(entry)
    account_entries.sort(key=lambda entry: entry["name"].casefold())

    income_total = sum(
        (
            abs(row["amount_value"])
            for row in prepared
            if row["valid"] and row["kind"] == "income"
        ),
        ZERO,
    )
    expense_total = sum(
        (
            row["amount_value"]
            for row in prepared
            if row["valid"] and row["kind"] == "expense"
        ),
        ZERO,
    )
    openings_total = sum(
        (
            abs(row["amount_value"])
            for row in prepared
            if row["valid"] and row["kind"] == "opening"
        ),
        ZERO,
    )
    available_total = openings_total + income_total
    net_total = available_total - expense_total
    covered_by_openings = (
        expense_total - income_total if expense_total > income_total else ZERO
    )

    balances = []
    for entry in account_entries:
        key = entry["normalized"]
        group = by_account.get(key, [])
        state, related = states[key]
        if state == "savings":
            base = sum(daily_savings_points.get(related.id, {}).values(), ZERO)
        else:
            account = existing.get(key)
            base = (
                sum(daily_points.get(account.id, {}).values(), ZERO)
                if account is not None
                else ZERO
            )
        delta = sum((_signed(row) for row in group), ZERO)
        balances.append(
            {"name": entry["name"], "final_balance": f"{base + delta:.2f}"}
        )

    row_errors = [row for row in prepared if row["errors"]]
    can_confirm = not file_errors and not row_errors

    payload = {
        "header": list(HEADER),
        "format": {
            "delimiter": delimiter or SEPARATOR,
            "date_format": applied_date_format,
            "decimal_separator": applied_decimal,
            "ambiguous": ambiguous,
        },
        "rows": [
            {
                "index": row["index"],
                "row_number": row["row_number"],
                "date": row["date"],
                "description": row["description"],
                "category": row["category"],
                "account": row["account"],
                "amount": row["amount"],
                "time": (
                    row["time_value"].strftime("%H:%M")
                    if row["time_value"] is not None
                    else row["time"]
                ),
                "kind": row["kind"] if row["valid"] else None,
                "errors": row["errors"],
                "warnings": row["warnings"],
                "not_duplicate": row["not_duplicate"],
            }
            for row in prepared
        ],
        "accounts": account_entries,
        "overlaps": overlaps,
        "file_errors": list(file_errors),
        "summary": {
            "rows_total": len(prepared),
            "rows_ok": len(prepared) - len(row_errors),
            "rows_error": len(row_errors),
            "accounts_to_create": sum(
                1 for entry in account_entries if entry["will_create"]
            ),
            "income_total": f"{income_total:.2f}",
            "expense_total": f"{expense_total:.2f}",
            "openings_total": f"{openings_total:.2f}",
            "available_total": f"{available_total:.2f}",
            "covered_by_openings": f"{covered_by_openings:.2f}",
            "net_total": f"{net_total:.2f}",
            "balances": balances,
            "can_confirm": can_confirm,
        },
    }

    plan = [
        {
            "account_key": row["account_key"],
            "target_type": row["target_type"],
            "kind": row["kind"],
            "amount": abs(row["amount_value"]),
            "date": row["date_value"],
            "time": row["time_value"],
            "description": row["description"],
            "category": row["category"],
        }
        for row in prepared
        if row["valid"] and not row["errors"]
    ]
    return payload, plan


def analyze(
    rows: list[dict],
    profile: Profile,
    file_errors=(),
    *,
    delimiter: str | None = None,
    date_format: str | None = None,
    decimal_separator: str | None = None,
) -> dict:
    payload, _ = _analyze(
        rows,
        profile,
        file_errors,
        delimiter=delimiter,
        date_format=date_format,
        decimal_separator=decimal_separator,
    )
    return payload


def _tag_mcp_import(profile: Profile, operations) -> None:
    """Preserve the AI tag that ``Transaction.save`` adds during MCP calls."""
    if not operations:
        return
    from accounts.mcp_context import current_mcp_token

    token = current_mcp_token()
    if token is None or token.user_id != profile.user_id:
        return
    from .mcp_tags import AI_TAG_NAME
    from .models import Tag

    tag, _created = Tag.objects.get_or_create(profile=profile, name=AI_TAG_NAME)
    through = Transaction.tags.through
    through.objects.bulk_create(
        [
            through(transaction_id=operation.pk, tag_id=tag.pk)
            for operation in operations
            if operation.pk is not None
        ],
        ignore_conflicts=True,
    )


def confirm(
    rows: list[dict],
    profile: Profile,
    *,
    date_format: str | None = None,
    decimal_separator: str | None = None,
) -> dict:
    payload, plan = _analyze(
        rows,
        profile,
        date_format=date_format,
        decimal_separator=decimal_separator,
    )
    if not payload["summary"]["can_confirm"]:
        raise ValidationError(
            {
                "detail": (
                    "Ci sono ancora errori: correggili o scarta le righe "
                    "prima di importare."
                )
            }
        )

    accounts = {
        normalize_name(account.name): account
        for account in Account.objects.filter(profile=profile)
    }
    created: list[str] = []
    with db_transaction.atomic():
        for entry in payload["accounts"]:
            if not entry["will_create"]:
                continue
            account = Account.objects.create(
                profile=profile,
                name=entry["name"],
                type=Account.Type.OTHER,
                initial_balance=ZERO,
            )
            accounts[entry["normalized"]] = account
            created.append(account.name)

        savings = {
            normalize_name(savings_account.name): savings_account
            for savings_account in SavingsAccount.objects.filter(
                profile=profile
            ).select_related("backing_account")
        }
        savings_target_keys = sorted(
            {
                item["account_key"]
                for item in plan
                if item.get("target_type") == "savings"
            }
        )
        for key in savings_target_keys:
            if key not in savings:
                raise ValidationError(
                    {
                        "rows": (
                            "Un salvadanaio indicato nelle righe non esiste "
                            "più o è nel cestino."
                        )
                    }
                )
        account_target_keys = sorted(
            {
                item["account_key"]
                for item in plan
                if item.get("target_type", "account") == "account"
            }
        )
        savings_targets = [savings[key] for key in savings_target_keys]
        # BUG-074: lock only the target containers before the balance
        # assertions so a concurrent import/write cannot slip between check
        # and write.
        lock_container_rows(
            accounts=[
                *(accounts[key] for key in account_target_keys),
                *(target.backing_account for target in savings_targets),
            ],
            savings=savings_targets,
        )
        proposed = [
            (
                accounts[item["account_key"]],
                item["amount"] * (-1 if item["kind"] == "expense" else 1),
                item["date"],
            )
            for item in plan
            if item.get("target_type", "account") == "account"
        ]
        assert_accounts_non_negative(proposed)
        savings_deltas: dict[int, Decimal] = defaultdict(lambda: ZERO)
        savings_objects_by_id = {
            target.id: target for target in savings_targets
        }
        for item in plan:
            if item.get("target_type") != "savings":
                continue
            target = savings[item["account_key"]]
            savings_deltas[target.id] += item["amount"] * (
                -1 if item["kind"] == "expense" else 1
            )
        for savings_id, delta in savings_deltas.items():
            assert_savings_non_negative(
                savings_objects_by_id[savings_id], delta=delta
            )

        defaults = ensure_default_categories(profile)
        category_by_name: dict[str, Category] = {}
        for category in Category.objects.filter(profile=profile).order_by("id"):
            category_by_name.setdefault(category.name.casefold(), category)
        default_category = defaults.get(DEFAULT_CATEGORY_NAME)
        if default_category is None:
            default_category = category_by_name.get(
                DEFAULT_CATEGORY_NAME.casefold()
            )

        def resolve_category(text: str) -> Category:
            wanted = (text or "").strip()
            if wanted:
                found = category_by_name.get(wanted.casefold())
                if found is not None:
                    return found
            if default_category is None:
                raise ValidationError(
                    {"category": "Nessuna categoria predefinita disponibile."}
                )
            return default_category

        operations = [
            Transaction(
                profile=profile,
                uuid=uuid.uuid4(),
                kind=item["kind"],
                date=item["date"],
                time=item["time"],
                description=item["description"],
                amount=item["amount"],
                category=resolve_category(item.get("category", "")),
            )
            for item in plan
        ]
        Transaction.objects.bulk_create(operations)
        _tag_mcp_import(profile, operations)

        line_objects: list[Line] = []
        for item, operation in zip(plan, operations):
            if item.get("target_type") == "savings":
                target = savings[item["account_key"]]
                if item["kind"] == Transaction.Kind.EXPENSE:
                    # Spesa dal salvadanaio: stessa struttura a tre righe
                    # creata dal serializer (salvadanaio, copertura tecnica
                    # sul conto di appoggio e riga principale sul conto).
                    line_objects.extend(
                        [
                            Line(
                                transaction=operation,
                                savings=target,
                                amount=-item["amount"],
                                role=Line.Role.PRINCIPAL,
                            ),
                            Line(
                                transaction=operation,
                                account=target.backing_account,
                                amount=item["amount"],
                                role=Line.Role.TECHNICAL,
                            ),
                            Line(
                                transaction=operation,
                                account=target.backing_account,
                                amount=-item["amount"],
                                role=Line.Role.PRINCIPAL,
                            ),
                        ]
                    )
                else:
                    line_objects.append(
                        Line(
                            transaction=operation,
                            savings=target,
                            amount=item["amount"],
                            role=Line.Role.PRINCIPAL,
                        )
                    )
            else:
                line_objects.append(
                    Line(
                        transaction=operation,
                        account=accounts[item["account_key"]],
                        amount=(
                            item["amount"]
                            if item["kind"]
                            in (
                                Transaction.Kind.INCOME,
                                Transaction.Kind.OPENING,
                            )
                            else -item["amount"]
                        ),
                        role=Line.Role.PRINCIPAL,
                    )
                )
        Line.objects.bulk_create(line_objects)

    entry_targets: list[tuple[object, str]] = []
    for entry in payload["accounts"]:
        key = entry["normalized"]
        if entry.get("target_type") == "savings":
            if key in savings:
                entry_targets.append((savings[key], "savings"))
        else:
            entry_targets.append((accounts[key], "account"))
    entry_account_ids = [
        target.pk for target, kind in entry_targets if kind == "account"
    ]
    entry_savings_ids = [
        target.pk for target, kind in entry_targets if kind == "savings"
    ]
    account_totals: dict[int, Decimal] = {}
    if entry_account_ids:
        account_totals = {
            row["account_id"]: row["total"]
            for row in (
                Line.objects.filter(
                    account_id__in=entry_account_ids,
                    transaction__is_deleted=False,
                )
                .values("account_id")
                .annotate(total=Sum("amount"))
                .order_by()
            )
        }
    savings_totals: dict[int, Decimal] = {}
    if entry_savings_ids:
        savings_totals = {
            row["savings_id"]: row["total"]
            for row in (
                Line.objects.filter(
                    savings_id__in=entry_savings_ids,
                    transaction__is_deleted=False,
                )
                .values("savings_id")
                .annotate(total=Sum("amount"))
                .order_by()
            )
        }
    balances = [
        {
            "name": target.name,
            "balance": f"{(account_totals if kind == 'account' else savings_totals).get(target.pk, ZERO):.2f}",
        }
        for target, kind in entry_targets
    ]
    balances.sort(key=lambda item: item["name"].casefold())
    return {
        "created_accounts": created,
        "created_transactions": len(plan),
        "income_total": payload["summary"]["income_total"],
        "expense_total": payload["summary"]["expense_total"],
        "openings_total": payload["summary"]["openings_total"],
        "available_total": payload["summary"]["available_total"],
        "covered_by_openings": payload["summary"]["covered_by_openings"],
        "net_total": payload["summary"]["net_total"],
        "accounts": balances,
    }
