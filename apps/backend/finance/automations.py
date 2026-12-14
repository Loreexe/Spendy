"""Savings automation engine (DC-014, DC-018, DC-019, DC-020, DC-021).

The engine materialises one execution row per scheduled occurrence before any
effect is applied, so the unique key ``(automation_ref, scheduled_date)`` is the
single source of truth against duplicates. A single missed occurrence is
recovered automatically with its original date; when several occurrences are
missed the user chooses which ones to recover (DC-021).
"""

from __future__ import annotations

import logging
from calendar import monthrange
from datetime import date, datetime, timedelta

from django.conf import settings
from django.db import transaction
from django.db.models import F, Sum
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from .models import (
    ZERO,
    Account,
    Automation,
    AutomationExecution,
    Line,
    Notification,
    Profile,
    Transaction,
)
from .services import (
    assert_accounts_non_negative,
    current_local_time,
    format_money,
    lock_container_rows,
)

logger = logging.getLogger(__name__)

# BE-AUT-03: non materializzare all'infinito dopo un'assenza lunga. Le
# occorrenze vengono create a lotti (compatibili con la scelta DC-021) e
# l'avanzamento di ``next_run_on`` riparte dal primo giorno non ancora
# materializzato.
DEFAULT_MAX_CATCHUP_OCCURRENCES = 100
DEFAULT_NOTIFICATION_DATE_LIMIT = 5


class MissingAutomationData(Exception):
    """The rule points at an account or savings container that is not usable."""


def next_occurrence(
    day: date, interval_unit: str, interval_count: int, anchor_day: int
) -> date:
    if interval_unit == Automation.IntervalUnit.DAY:
        return day + timedelta(days=interval_count)
    if interval_unit == Automation.IntervalUnit.WEEK:
        return day + timedelta(weeks=interval_count)
    months = (
        12 * interval_count
        if interval_unit == Automation.IntervalUnit.YEAR
        else interval_count
    )
    year = day.year + (day.month - 1 + months) // 12
    month = (day.month - 1 + months) % 12 + 1
    last_day = monthrange(year, month)[1]
    return date(year, month, min(anchor_day, last_day))


def occurrences_up_to(
    automation: Automation, start: date, end: date
) -> list[date]:
    """Scheduled dates up to ``end``, including overdue occurrences (BE-AUT-01).

    Una regola attiva con ``next_run_on < start`` ha occorrenze già scadute e
    non ancora materializzate: vanno conteggiate anche nella proiezione degli
    avvisi di saldo, altrimenti il saldo previsto risulta troppo alto.
    """
    cursor = automation.next_run_on
    dates: list[date] = []
    while cursor <= end:
        dates.append(cursor)
        cursor = next_occurrence(
            cursor,
            automation.interval_unit,
            automation.interval_count,
            automation.anchor_day,
        )
    return dates


def projected_account_balance(
    account: Account, target_date: date, today: date
) -> "Decimal":
    total = (
        Line.objects.filter(
            account=account,
            transaction__date__lte=target_date,
            transaction__is_deleted=False,
        ).aggregate(total=Sum("amount"))["total"]
        or ZERO
    )
    rules = Automation.objects.filter(
        source_account=account, status=Automation.Status.ACTIVE
    )
    for rule in rules:
        for _ in occurrences_up_to(rule, today, target_date):
            total -= rule.amount
    return total


def check_low_balance_alert(
    automation: Automation, today: date, now: datetime
) -> bool:
    """Create one low-balance warning per rule, occurrence and day."""
    if automation.advance_notice_days <= 0:
        return False
    if automation.status != Automation.Status.ACTIVE:
        return False
    target = automation.next_run_on
    days_until = (target - today).days
    if days_until <= 0 or days_until > automation.advance_notice_days:
        return False
    if automation.executions.filter(
        status=AutomationExecution.Status.PENDING
    ).exists():
        return False
    source = automation.source_account
    if source is None or source.archived:
        return False

    projected = projected_account_balance(source, target, today)
    if projected >= ZERO:
        return False

    when = "Domani" if days_until == 1 else f"Tra {days_until} giorni"
    verb = (
        "addebitata"
        if automation.kind == Automation.Kind.EXPENSE
        else "eseguito"
    )
    message = (
        f"{when} «{automation_label(automation)}» da "
        f"{format_money(automation.amount)} € potrebbe non essere {verb}: "
        f"saldo previsto {format_money(projected)} €."
    )
    _, created = Notification.objects.get_or_create(
        profile=automation.profile,
        automation=automation,
        kind=Notification.Kind.AUTOMATION_LOW_BALANCE,
        occurrence_date=target,
        alert_date=today,
        defaults={"message": message[:255]},
    )
    return created


def automation_label(automation: Automation) -> str:
    if automation.kind == Automation.Kind.EXPENSE:
        return automation.description or "Spesa ricorrente"
    savings = automation.savings.name if automation.savings_id else "salvadanaio"
    return f"Versamento automatico su {savings}"


def execution_label(execution: AutomationExecution) -> str:
    if execution.kind == Automation.Kind.EXPENSE:
        return execution.description or "Spesa ricorrente"
    return execution.savings_name or "Salvadanaio"


def materialize_occurrences(
    automation: Automation, today: date | None = None
) -> list[AutomationExecution]:
    """Create a bounded batch of pending executions up to ``today``.

    Il numero di occorrenze in attesa è limitato da
    ``AUTOMATION_MAX_CATCHUP_OCCURRENCES`` (default 100). Con una regola molto
    vecchia ``next_run_on`` avanza solo fino al primo giorno non ancora
    materializzato: i lotti successivi vengono creati dopo che l'utente ha
    gestito le occorrenze in attesa (DC-021), senza perdere date né caricare
    migliaia di righe in un colpo solo.
    """
    today = today or timezone.localdate()
    created: list[AutomationExecution] = []
    scheduled = automation.next_run_on
    source_name = (
        automation.source_account.name if automation.source_account_id else ""
    )
    savings_name = automation.savings.name if automation.savings_id else ""
    label = automation_label(automation)
    limit = max(
        1,
        int(
            getattr(
                settings,
                "AUTOMATION_MAX_CATCHUP_OCCURRENCES",
                DEFAULT_MAX_CATCHUP_OCCURRENCES,
            )
        ),
    )
    pending_existing = automation.executions.filter(
        status=AutomationExecution.Status.PENDING
    ).count()
    available = max(0, limit - pending_existing)
    processed = 0

    while (
        scheduled <= today
        and processed < limit
        and len(created) < available
    ):
        execution, was_created = AutomationExecution.objects.get_or_create(
            automation_ref=automation.pk,
            scheduled_date=scheduled,
            defaults={
                "automation": automation,
                "automation_name": label,
                "kind": automation.kind,
                "description": automation.description,
                "profile": automation.profile,
                "amount": automation.amount,
                "source_account": automation.source_account,
                "source_account_name": source_name,
                "savings": automation.savings,
                "savings_name": savings_name,
                "status": AutomationExecution.Status.PENDING,
            },
        )
        processed += 1
        if was_created:
            created.append(execution)
        scheduled = next_occurrence(
            scheduled,
            automation.interval_unit,
            automation.interval_count,
            automation.anchor_day,
        )

    if automation.next_run_on != scheduled:
        automation.next_run_on = scheduled
        automation.save(update_fields=("next_run_on", "updated_at"))
    return created


def notify(
    profile: Profile,
    kind: str,
    message: str,
    *,
    automation: Automation | None = None,
    execution: AutomationExecution | None = None,
) -> Notification:
    return Notification.objects.create(
        profile=profile,
        automation=automation,
        execution=execution,
        kind=kind,
        message=message[:255],
    )


def mark_pending_notifications_read(
    automation: Automation, now: datetime | None = None
) -> int:
    """Segna come lette le notifiche «scelta da fare» dell'automazione."""
    return Notification.objects.filter(
        profile=automation.profile,
        automation=automation,
        kind=Notification.Kind.AUTOMATION_PENDING,
        read_at__isnull=True,
    ).update(read_at=now or timezone.now())


def notify_pending_choice(
    automation: Automation, pending: list[AutomationExecution]
) -> None:
    already = Notification.objects.filter(
        profile=automation.profile,
        automation=automation,
        kind=Notification.Kind.AUTOMATION_PENDING,
        read_at__isnull=True,
    ).exists()
    if already:
        return
    date_limit = max(
        1,
        int(
            getattr(
                settings,
                "AUTOMATION_NOTIFICATION_DATE_LIMIT",
                DEFAULT_NOTIFICATION_DATE_LIMIT,
            )
        ),
    )
    shown = pending[:date_limit]
    dates = ", ".join(
        item.scheduled_date.strftime("%d-%m-%Y") for item in shown
    )
    hidden = len(pending) - len(shown)
    if hidden > 0:
        dates += f" e altre {hidden}"
    notify(
        automation.profile,
        Notification.Kind.AUTOMATION_PENDING,
        (
            f"{len(pending)} occorrenze perse per «{automation_label(automation)}» "
            f"({dates}): scegli quali recuperare."
        ),
        automation=automation,
    )


def _skip(
    execution: AutomationExecution,
    code: str,
    message: str,
    *,
    notify_user: bool = True,
) -> AutomationExecution:
    execution.status = AutomationExecution.Status.SKIPPED
    execution.failure_code = code
    execution.failure_message = message[:255]
    execution.next_retry_at = None
    execution.save(
        update_fields=(
            "status",
            "attempts",
            "failure_code",
            "failure_message",
            "next_retry_at",
            "updated_at",
        )
    )
    if notify_user:
        notify(
            execution.profile,
            Notification.Kind.AUTOMATION_SKIPPED,
            message,
            automation=execution.automation,
            execution=execution,
        )
    return execution


def _fail_technically(
    execution: AutomationExecution, error: Exception, now: datetime
) -> AutomationExecution:
    execution.attempts += 1
    max_attempts = getattr(settings, "AUTOMATION_MAX_ATTEMPTS", 3)
    delays = getattr(settings, "AUTOMATION_RETRY_DELAYS", [60, 300, 900])
    message = str(error)[:255] or "Errore tecnico."
    execution.failure_code = AutomationExecution.FailureCode.TECHNICAL_ERROR
    execution.failure_message = message

    if execution.attempts >= max_attempts:
        execution.status = AutomationExecution.Status.FAILED
        execution.next_retry_at = None
        automation = execution.automation
        if automation is not None:
            automation.status = Automation.Status.SUSPENDED
            automation.save(update_fields=("status", "updated_at"))
            notify(
                execution.profile,
                Notification.Kind.AUTOMATION_SUSPENDED,
                (
                    f"Automazione su «{execution_label(execution)}» sospesa dopo "
                    f"{execution.attempts} tentativi: {message}"
                ),
                automation=automation,
                execution=execution,
            )
    else:
        delay_index = min(execution.attempts - 1, len(delays) - 1)
        delay = delays[delay_index] if delays else 60
        execution.status = AutomationExecution.Status.FAILED
        execution.next_retry_at = now + timedelta(seconds=delay)

    execution.save(
        update_fields=(
            "status",
            "attempts",
            "failure_code",
            "failure_message",
            "next_retry_at",
            "updated_at",
        )
    )
    return execution


def _apply_effect(
    automation: Automation,
    execution: AutomationExecution,
    now: datetime | None = None,
) -> Transaction:
    source: Account | None = execution.source_account
    if source is None:
        raise MissingAutomationData("Il conto di partenza non esiste più.")
    if source.archived:
        raise MissingAutomationData("Il conto di partenza è archiviato.")
    # BUG-074: serialize against concurrent writers on the source account.
    lock_container_rows(accounts=[source])

    amount = execution.amount
    # Automazioni: ora reale di esecuzione/registrazione (DC-116).
    movement_time = current_local_time(now)

    if execution.kind == Automation.Kind.EXPENSE:
        assert_accounts_non_negative([(source, -amount, execution.scheduled_date)])
        operation = Transaction.objects.create(
            profile=execution.profile,
            automation=automation,
            kind=Transaction.Kind.EXPENSE,
            date=execution.scheduled_date,
            time=movement_time,
            description=execution.description or "Spesa ricorrente",
            amount=amount,
        )
        Line.objects.create(
            transaction=operation,
            account=source,
            amount=-amount,
            role=Line.Role.PRINCIPAL,
        )
        return operation

    savings = execution.savings
    if savings is None:
        raise MissingAutomationData("Il salvadanaio di destinazione non esiste più.")
    assert_accounts_non_negative([(source, -amount, execution.scheduled_date)])

    operation = Transaction.objects.create(
        profile=execution.profile,
        automation=automation,
        kind=Transaction.Kind.TRANSFER,
        date=execution.scheduled_date,
        time=movement_time,
        description=f"Versamento automatico · {savings.name}",
        amount=amount,
    )
    Line.objects.create(
        transaction=operation,
        account=source,
        amount=-amount,
        role=Line.Role.TRANSFER_OUT,
    )
    Line.objects.create(
        transaction=operation,
        savings=savings,
        amount=amount,
        role=Line.Role.TRANSFER_IN,
    )
    return operation


def _validation_message(error: ValidationError) -> tuple[str, str]:
    detail = error.detail
    if isinstance(detail, dict):
        code = detail.get("code")
        if isinstance(code, (list, tuple)):
            code = code[0] if code else ""
        message = detail.get("amount") or detail.get("detail") or detail
        if isinstance(message, (list, tuple)):
            message = message[0] if message else ""
        return str(code or ""), str(message)
    if isinstance(detail, (list, tuple)):
        return "", str(detail[0]) if detail else ""
    return "", str(detail)


def execute_occurrence(
    execution: AutomationExecution, now: datetime | None = None
) -> AutomationExecution:
    """Apply one occurrence exactly once and persist its outcome."""
    now = now or timezone.now()
    execution_id = execution.pk
    try:
        with transaction.atomic():
            automation = (
                Automation.objects.select_for_update()
                .filter(pk=execution.automation_ref)
                .first()
            )
            execution = AutomationExecution.objects.select_for_update().get(
                pk=execution_id
            )
            if execution.status not in {
                AutomationExecution.Status.PENDING,
                AutomationExecution.Status.FAILED,
            }:
                return execution
            if automation is None:
                return _skip(
                    execution,
                    AutomationExecution.FailureCode.RULE_DELETED,
                    "La regola dell'automazione non esiste più.",
                )
            if automation.status != Automation.Status.ACTIVE:
                return execution
            if (
                execution.status == AutomationExecution.Status.FAILED
                and execution.next_retry_at is not None
                and execution.next_retry_at > now
            ):
                return execution

            execution.status = AutomationExecution.Status.RUNNING
            execution.save(update_fields=("status", "updated_at"))
            operation = _apply_effect(automation, execution, now=now)
            execution.attempts += 1
            execution.status = AutomationExecution.Status.SUCCEEDED
            execution.transaction = operation
            execution.failure_code = ""
            execution.failure_message = ""
            execution.next_retry_at = None
            execution.save(
                update_fields=(
                    "status",
                    "attempts",
                    "transaction",
                    "failure_code",
                    "failure_message",
                    "next_retry_at",
                    "updated_at",
                )
            )
            return execution
    except MissingAutomationData as error:
        with transaction.atomic():
            execution = AutomationExecution.objects.select_for_update().get(
                pk=execution_id
            )
            execution.attempts += 1
            return _skip(
                execution,
                AutomationExecution.FailureCode.MISSING_DATA,
                str(error),
            )
    except ValidationError as error:
        code, message = _validation_message(error)
        with transaction.atomic():
            execution = AutomationExecution.objects.select_for_update().get(
                pk=execution_id
            )
            execution.attempts += 1
            if code == "insufficient_account_balance":
                return _skip(
                    execution,
                    AutomationExecution.FailureCode.INSUFFICIENT_BALANCE,
                    message or "Saldo insufficiente sul conto di partenza.",
                )
            return _fail_technically(execution, error, now)
    except Exception as error:  # noqa: BLE001 - technical failures are recorded
        with transaction.atomic():
            execution = AutomationExecution.objects.select_for_update().get(
                pk=execution_id
            )
            return _fail_technically(execution, error, now)


def process_automation(
    automation: Automation,
    *,
    today: date | None = None,
    now: datetime | None = None,
) -> dict[str, int]:
    """Materialise due occurrences and apply what the policy allows."""
    today = today or timezone.localdate()
    now = now or timezone.now()
    result = {
        "created": 0,
        "executed": 0,
        "pending_choice": 0,
        "retried": 0,
        "alerts": 0,
    }

    automation_id = automation.pk
    with transaction.atomic():
        automation = (
            Automation.objects.select_for_update()
            .filter(pk=automation_id)
            .first()
        )
        if automation is None or automation.status != Automation.Status.ACTIVE:
            return result
        if check_low_balance_alert(automation, today, now):
            result["alerts"] = 1
        created = materialize_occurrences(automation, today)
    result["created"] = len(created)

    retries = list(
        automation.executions.filter(
            status=AutomationExecution.Status.FAILED,
            next_retry_at__lte=now,
        ).order_by("scheduled_date", "id")
    )
    for execution in retries:
        automation.refresh_from_db()
        if automation.status != Automation.Status.ACTIVE:
            break
        executed = execute_occurrence(execution, now=now)
        if executed.status == AutomationExecution.Status.SUCCEEDED:
            result["retried"] += 1

    automation.refresh_from_db()
    if automation.status != Automation.Status.ACTIVE:
        return result

    pending = list(
        automation.executions.filter(
            status=AutomationExecution.Status.PENDING
        ).order_by("scheduled_date", "id")
    )
    if len(pending) > 1:
        notify_pending_choice(automation, pending)
        result["pending_choice"] = len(pending)
        return result

    if len(pending) == 1:
        execution = execute_occurrence(pending[0], now=now)
        if execution.status == AutomationExecution.Status.SUCCEEDED:
            result["executed"] += 1
    return result


def _run_automations(
    automations,
    today: date | None = None,
    now: datetime | None = None,
) -> dict[str, int]:
    """Esegue le regole date e somma gli esiti in un unico totale."""
    totals = {
        "rules": 0,
        "created": 0,
        "executed": 0,
        "pending_choice": 0,
        "retried": 0,
        "alerts": 0,
    }
    for automation in automations:
        totals["rules"] += 1
        try:
            outcome = process_automation(automation, today=today, now=now)
        except Exception:  # noqa: BLE001 - one broken rule must not stop the rest
            logger.exception("Automazione %s non elaborata", automation.pk)
            continue
        for key in ("created", "executed", "pending_choice", "retried", "alerts"):
            totals[key] += outcome[key]
    return totals


def run_for_profile(
    profile: Profile,
    *,
    today: date | None = None,
    now: datetime | None = None,
) -> dict[str, int]:
    automations = Automation.objects.filter(
        profile=profile, status=Automation.Status.ACTIVE
    ).select_related("savings", "source_account")
    return _run_automations(automations, today, now)


def run_all(
    *, today: date | None = None, now: datetime | None = None
) -> dict[str, int]:
    automations = Automation.objects.filter(
        status=Automation.Status.ACTIVE
    ).select_related("savings", "source_account")
    return _run_automations(automations, today, now)


def resolve_pending(
    automation: Automation,
    recover_ids: set[int],
    *,
    now: datetime | None = None,
) -> dict[str, int]:
    """Recover the selected occurrences and skip all the other pending ones.

    Calling this method is the explicit choice required by DC-021. The
    unselected occurrences are marked as skipped and are not executed later.
    L'automazione e le esecuzioni in attesa sono bloccate con
    ``select_for_update`` dentro un'unica transazione: lo stato viene
    ricontrollato sotto lock e le notifiche «scelta da fare» restano non lette
    se qualche occorrenza è ancora in attesa (BE-AUT-02).
    """
    now = now or timezone.now()
    outcome = {"recovered": 0, "skipped": 0}
    automation_id = automation.pk
    with transaction.atomic():
        locked_automation = (
            Automation.objects.select_for_update()
            .filter(pk=automation_id)
            .first()
        )
        if (
            locked_automation is None
            or locked_automation.status != Automation.Status.ACTIVE
        ):
            return outcome
        pending = list(
            AutomationExecution.objects.select_for_update()
            .filter(
                automation_ref=automation_id,
                status=AutomationExecution.Status.PENDING,
            )
            .order_by("scheduled_date", "id")
        )
        for execution in pending:
            # Lo stato può cambiare durante l'elaborazione (es. pausa da
            # un'altra richiesta): fermarsi lasciando le occorrenze pendenti.
            if not Automation.objects.filter(
                pk=automation_id, status=Automation.Status.ACTIVE
            ).exists():
                break
            if execution.pk in recover_ids:
                result = execute_occurrence(execution, now=now)
                if result.status == AutomationExecution.Status.SUCCEEDED:
                    outcome["recovered"] += 1
                elif result.status == AutomationExecution.Status.PENDING:
                    # Rimasta in attesa (automazione non attiva): non è stata
                    # saltata e la notifica non va segnata come letta.
                    continue
                else:
                    outcome["skipped"] += 1
            else:
                message = (
                    f"Occorrenza del {execution.scheduled_date:%d-%m-%Y} "
                    "non selezionata per il recupero."
                )[:255]
                updated = AutomationExecution.objects.filter(
                    pk=execution.pk,
                    status=AutomationExecution.Status.PENDING,
                ).update(
                    status=AutomationExecution.Status.SKIPPED,
                    attempts=F("attempts") + 1,
                    failure_code=AutomationExecution.FailureCode.NOT_SELECTED,
                    failure_message=message,
                    next_retry_at=None,
                    updated_at=timezone.now(),
                )
                if updated:
                    outcome["skipped"] += 1

        still_pending = AutomationExecution.objects.filter(
            automation_ref=automation_id,
            status=AutomationExecution.Status.PENDING,
        ).exists()
        if not still_pending:
            mark_pending_notifications_read(locked_automation, now=now)
    return outcome


def cancel_open_executions(
    automation: Automation, code: str
) -> int:
    return automation.executions.filter(
        status__in=(
            AutomationExecution.Status.PENDING,
            AutomationExecution.Status.FAILED,
        )
    ).update(
        status=AutomationExecution.Status.CANCELLED,
        failure_code=code,
        next_retry_at=None,
        updated_at=timezone.now(),
    )
