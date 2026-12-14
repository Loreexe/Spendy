from collections import defaultdict
from datetime import date, time
from decimal import Decimal

from django.db.models import Exists, F, OuterRef, Subquery, Sum
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .models import (
    ZERO,
    Account,
    Line,
    Profile,
    SavingsAccount,
    Transaction,
)


def current_local_time(now=None) -> time:
    """Ora corrente Europe/Rome, senza secondi, per i movimenti (DC-116).

    Restituisce un ``datetime.time`` naive (Django ``TimeField`` non conserva
    il fuso orario): è l'ora di parete della timezone configurata.
    """
    moment = now or timezone.now()
    return timezone.localtime(moment).time().replace(second=0, microsecond=0)


def format_money(value: Decimal) -> str:
    return f"{value:.2f}".replace(".", ",")


def balance_totals(
    profile: Profile,
) -> tuple[dict[int, Decimal], dict[int, Decimal]]:
    """Saldi di conti e salvadanai del profilo con due sole query aggregate.

    Restituisce ``(saldi_conti, saldi_salvadanai)``, mappe ``id -> Decimal``
    limitate ai contenitori che hanno almeno un movimento attivo; i chiamanti
    usano ``ZERO`` come valore predefinito per gli altri.
    """
    account_totals = {
        row["account_id"]: row["total"]
        for row in Line.objects.filter(
            account__profile=profile,
            transaction__is_deleted=False,
        )
        .values("account_id")
        .annotate(total=Sum("amount"))
    }
    savings_totals = {
        row["savings_id"]: row["total"]
        for row in Line.objects.filter(
            savings__profile=profile,
            transaction__is_deleted=False,
        )
        .values("savings_id")
        .annotate(total=Sum("amount"))
    }
    return account_totals, savings_totals


def lock_container_rows(accounts=(), savings=()):
    """Lock account/savings rows for balance checks (BUG-074).

    Must be called inside ``transaction.atomic()``. Rows are locked in pk
    order to avoid deadlocks between concurrent writers. The subsequent
    non-negativity checks then read a stable timeline.
    """
    account_ids = sorted({account.pk for account in accounts if account is not None})
    savings_ids = sorted({item.pk for item in savings if item is not None})
    if account_ids:
        list(
            Account.all_objects.select_for_update()
            .filter(pk__in=account_ids)
            .order_by("pk")
        )
    if savings_ids:
        list(
            SavingsAccount.all_objects.select_for_update()
            .filter(pk__in=savings_ids)
            .order_by("pk")
        )


def savings_balance(savings: SavingsAccount, exclude_transaction=None) -> Decimal:
    queryset = savings.lines.filter(transaction__is_deleted=False)
    if exclude_transaction is not None:
        queryset = queryset.exclude(transaction=exclude_transaction)
    return queryset.aggregate(total=Sum("amount"))["total"] or ZERO


def assert_savings_non_negative(
    savings: SavingsAccount,
    *,
    exclude_transaction=None,
    delta: Decimal = ZERO,
    message: str | None = None,
) -> Decimal:
    """Reject if a savings balance would drop below zero (BUG-053, DC-069).

    ``delta`` is the net change of the proposed lines for this savings
    container, computed against the balance that excludes
    ``exclude_transaction`` (the movement being edited or deleted).
    Returns the available balance excluding the proposed change.
    """
    available = savings_balance(savings, exclude_transaction=exclude_transaction)
    if available + delta < ZERO:
        raise ValidationError(
            {
                "savings": message
                or (
                    f"L'operazione renderebbe negativo il saldo del "
                    f"salvadanaio «{savings.name}»."
                ),
                "code": "insufficient_savings",
                "available": f"{available:.2f}",
            }
        )
    return available


def annotate_last_used(queryset, target: str):
    """Annota ``last_used_at`` con l'ultimo movimento non tecnico.

    ``target`` vale ``account`` o ``savings``. Le righe tecniche dei
    salvadanai non contano come utilizzo del conto di appoggio: l'utente non
    ha scelto quel conto, è solo la copertura della spesa.
    """
    latest = (
        Line.objects.filter(
            **{target: OuterRef("pk")},
            transaction__is_deleted=False,
        )
        .exclude(role=Line.Role.TECHNICAL)
        .order_by("-transaction__created_at", "-transaction_id")
        .values("transaction__created_at")[:1]
    )
    return queryset.annotate(last_used_at=Subquery(latest))


def order_accounts(queryset):
    """Conti attivi prima, poi ultimo utilizzo, nome e id."""
    return queryset.order_by(
        "archived",
        F("last_used_at").desc(nulls_last=True),
        "name",
        "id",
    )


def order_savings(queryset):
    """Salvadanai per ultimo utilizzo, poi nome e id."""
    return queryset.order_by(
        F("last_used_at").desc(nulls_last=True),
        "name",
        "id",
    )


def last_expense_account(profile: Profile, limit: int = 50):
    """Conto dell'ultima spesa pagata da conto (IDEA-017).

    Conta l'ordine di registrazione (``created_at``), non la data assegnata:
    un movimento retrodatato non deve cambiare il default di un conto che
    l'utente non ha appena usato. Le spese pagate da salvadanaio restano
    fuori: la riga sul conto di appoggio è una copertura tecnica, non una
    scelta del conto. Si ignorano anche i conti archiviati o nel cestino; se
    l'ultima spesa non è più valida si risale alle precedenti.
    """
    savings_lines = Line.objects.filter(
        transaction=OuterRef("pk"), savings__isnull=False
    )
    expenses = (
        Transaction.objects.filter(
            profile=profile,
            kind=Transaction.Kind.EXPENSE,
            is_deleted=False,
        )
        .annotate(has_savings=Exists(savings_lines))
        .filter(has_savings=False)
        .order_by("-created_at", "-id")
        .values("pk")[:limit]
    )
    line = (
        Line.objects.filter(
            transaction_id__in=expenses,
            account__isnull=False,
            account__archived=False,
            account__is_deleted=False,
        )
        .select_related("account")
        .order_by("-transaction__created_at", "-transaction_id", "id")
        .first()
    )
    return line.account if line is not None else None


def running_minimum(points: dict[date, Decimal]) -> Decimal:
    """Lowest running balance over a timeline, never above zero.

    The timeline starts from zero: an account with no movements has a
    minimum of zero, which is exactly the ``min(0, actual)`` bound used to
    allow operations on accounts that were already negative before DC-069.
    """
    total = ZERO
    minimum = ZERO
    for day in sorted(points):
        total += points[day]
        if total < minimum:
            minimum = total
    return minimum


def first_negative_point(points: dict[date, Decimal]):
    """First date where the running balance drops below zero."""
    total = ZERO
    for day in sorted(points):
        total += points[day]
        if total < ZERO:
            return day, total
    return None, None


def assert_accounts_non_negative(
    proposed_lines=(),
    *,
    exclude_transaction=None,
    accounts=None,
):
    """Reject operations that would make an account balance negative (DC-069).

    The check is chronological: every point of the account timeline must stay
    at zero or above, not just the final balance. Accounts that were already
    negative before this rule may still be corrected as long as the operation
    does not make their minimum worse.
    """
    proposed: dict[int, dict[date, Decimal]] = defaultdict(
        lambda: defaultdict(lambda: ZERO)
    )
    targets: dict[int, Account] = {}

    for account, amount, day in proposed_lines:
        proposed[account.id][day] += amount
        targets[account.id] = account
    for account in accounts or ():
        targets[account.id] = account

    excluded: dict[int, dict[date, Decimal]] = defaultdict(
        lambda: defaultdict(lambda: ZERO)
    )
    if exclude_transaction is not None:
        for line in exclude_transaction.lines.all():
            if line.account_id is not None:
                excluded[line.account_id][exclude_transaction.date] += line.amount

    for account_id, account in targets.items():
        rows = Line.objects.filter(
            account=account, transaction__is_deleted=False
        ).values_list("transaction__date", "amount", "transaction_id")
        current: dict[date, Decimal] = defaultdict(lambda: ZERO)
        after: dict[date, Decimal] = defaultdict(lambda: ZERO)
        for day, amount, transaction_id in rows:
            current[day] += amount
            if exclude_transaction is None or transaction_id != exclude_transaction.id:
                after[day] += amount
        for day, amount in proposed.get(account_id, {}).items():
            after[day] += amount

        current_minimum = running_minimum(current)
        after_minimum = running_minimum(after)
        if after_minimum >= min(ZERO, current_minimum):
            continue

        day, running = first_negative_point(after)
        if day is None:
            day, running = (max(after) if after else None), after_minimum
        available = (
            running
            - proposed.get(account_id, {}).get(day, ZERO)
            + excluded.get(account_id, {}).get(day, ZERO)
        )
        if day is not None and available >= ZERO:
            message = (
                f"Saldo insufficiente sul conto {account.name}: disponibili "
                f"{format_money(available)} al {day:%d-%m-%Y}."
            )
        elif day is not None:
            message = (
                f"Saldo insufficiente sul conto {account.name}: al "
                f"{day:%d-%m-%Y} il saldo risultante è "
                f"{format_money(available)}."
            )
        else:
            message = (
                f"Saldo insufficiente sul conto {account.name}: il saldo "
                f"risultante è {format_money(available)}."
            )
        raise ValidationError(
            {
                "amount": message,
                "code": "insufficient_account_balance",
                "available": f"{available:.2f}",
                "date": day.isoformat() if day else None,
            }
        )
