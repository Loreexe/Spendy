import hashlib
from collections import defaultdict
from datetime import date, timedelta, timezone as dt_timezone
from decimal import Decimal, InvalidOperation

from django.db import IntegrityError, transaction
from django.db.models import Count, Prefetch, Q, Sum
from django.db.models.deletion import ProtectedError
from django.utils import timezone
from django.utils.dateparse import parse_datetime
from rest_framework import status
from rest_framework.exceptions import PermissionDenied, ValidationError
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from .category_model import CONFIDENCE_THRESHOLD, predict_category
from .automations import (
    cancel_open_executions,
    mark_pending_notifications_read,
    process_automation,
    resolve_pending,
    run_for_profile,
)
from .investments import (
    INVESTMENT_TRANSACTION_KINDS,
    delete_operation,
    portfolio_summary,
    recalculate_position,
    refresh_position_state,
    set_investment_source,
)
from .groups import is_group_linked
from .models import (
    ZERO,
    CATEGORY_ICONS,
    DEFAULT_CATEGORY_ICON,
    DEFAULT_CATEGORY_NAME,
    Account,
    AutomationExecution,
    Category,
    IdempotencyRecord,
    InvestmentOperation,
    InvestmentPosition,
    Line,
    Notification,
    Profile,
    SavingsAccount,
    Automation,
    Tag,
    Transaction,
    account_can_be_purged,
    ensure_default_categories,
    match_category,
    resolve_tags,
    savings_can_be_purged,
)
from .services import (
    annotate_last_used,
    assert_accounts_non_negative,
    balance_totals,
    last_expense_account,
    lock_container_rows,
    order_accounts,
    order_savings,
    assert_savings_non_negative,
    savings_balance,
)
from .serializers import (
    AccountCreateSerializer,
    AccountSerializer,
    AccountUpdateSerializer,
    AutomationExecutionSerializer,
    AutomationSerializer,
    AutomationWriteSerializer,
    CategorySerializer,
    DashboardSerializer,
    InvestmentAccountSerializer,
    InvestmentOperationCreateSerializer,
    InvestmentOperationSerializer,
    InvestmentOperationUpdateSerializer,
    InvestmentPositionCreateSerializer,
    InvestmentPositionSerializer,
    InvestmentPositionSummarySerializer,
    InvestmentPositionUpdateSerializer,
    InvestmentSummarySerializer,
    NotificationSerializer,
    ProfileSerializer,
    SavingsAccountCreateSerializer,
    SavingsAccountSerializer,
    SavingsAccountUpdateSerializer,
    TagSerializer,
    TransactionSerializer,
    TransactionWriteSerializer,
    VersionConflict,
)


def _version_conflict_response(current_updated_at):
    return Response(
        {
            "detail": (
                "Il record è stato modificato da un'altra sessione: "
                "ricarica i dati e riprova."
            ),
            "code": "version_conflict",
            "current_updated_at": current_updated_at.isoformat(),
        },
        status=status.HTTP_409_CONFLICT,
    )


def _version_conflict(request, instance):
    """DC-035 optimistic concurrency check for PATCH endpoints.

    Clients send ``expected_updated_at`` (the updated_at they read). When
    present and different from the current value, the update is refused
    with 409 instead of silently overwriting a newer change. Absent
    means old clients keep working. Callers that need atomicity run this
    on a freshly re-read row under the container lock.
    """
    raw = request.data.get("expected_updated_at")
    if raw in (None, ""):
        return None
    parsed = parse_datetime(str(raw))
    if parsed is None:
        raise ValidationError(
            {"expected_updated_at": "Valore non valido."}
        )
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=dt_timezone.utc)
    if parsed != instance.updated_at:
        return _version_conflict_response(instance.updated_at)
    return None


class IdempotentReplay(Exception):
    """Risposta già registrata per una chiave di idempotenza."""

    def __init__(self, response):
        self.response = response
        super().__init__("idempotent replay")


class FinanceView(APIView):
    permission_classes = [IsAuthenticated]

    def _idempotency_key(self, request) -> str:
        content_type = (request.content_type or "").split(";")[0].strip()
        if request.method == "POST" and content_type != "application/json":
            return ""
        return (request.headers.get("Idempotency-Key") or "").strip()[:128]

    def _idempotency_hash(self, request) -> str:
        content_type = (request.content_type or "").split(";")[0].strip()
        raw_body = request.body if content_type == "application/json" else b""
        return hashlib.sha256(
            request.method.encode() + request.path.encode() + raw_body
        ).hexdigest()

    def initial(self, request, *args, **kwargs):
        super().initial(request, *args, **kwargs)
        key = self._idempotency_key(request)
        if request.method != "POST" or not key:
            return
        request_hash = self._idempotency_hash(request)
        self._idempotency_request_hash = request_hash
        record = IdempotencyRecord.objects.filter(user=request.user, key=key).first()
        if record is None:
            # Prenotazione atomica della chiave: il vincolo unique
            # (user, key) fa sì che una sola richiesta concorrente esegua
            # l'operazione; le altre vedono la prenotazione in corso o il
            # replay della risposta memorizzata.
            try:
                with transaction.atomic():
                    IdempotencyRecord.objects.create(
                        user=request.user,
                        key=key,
                        method=request.method,
                        path=request.path,
                        request_hash=request_hash,
                        status_code=0,
                        response_body={},
                    )
                self._idempotency_claimed = True
                self._idempotency_user_id = request.user.pk
                return
            except IntegrityError:
                record = IdempotencyRecord.objects.filter(
                    user=request.user, key=key
                ).first()
                if record is None:
                    raise
        if record.status_code == 0:
            # Una prenotazione rimasta in corso (es. crash del worker) non
            # deve bloccare per sempre la chiave: dopo il timeout può essere
            # rilevata solo con un delete condizionale atomico.
            stale_before = timezone.now() - timedelta(minutes=15)
            if record.created_at < stale_before:
                deleted, _ = IdempotencyRecord.objects.filter(
                    pk=record.pk,
                    status_code=0,
                    created_at__lt=stale_before,
                ).delete()
                if deleted:
                    try:
                        with transaction.atomic():
                            IdempotencyRecord.objects.create(
                                user=request.user,
                                key=key,
                                method=request.method,
                                path=request.path,
                                request_hash=request_hash,
                                status_code=0,
                                response_body={},
                            )
                        self._idempotency_claimed = True
                        self._idempotency_user_id = request.user.pk
                        return
                    except IntegrityError:
                        record = IdempotencyRecord.objects.filter(
                            user=request.user, key=key
                        ).first()
                        if record is None:
                            raise
        self._idempotency_replayed = True
        if record.request_hash != request_hash:
            raise IdempotentReplay(
                Response(
                    {
                        "detail": "Chiave di idempotenza già usata con un'altra richiesta.",
                        "code": "idempotency_key_reused",
                    },
                    status=status.HTTP_409_CONFLICT,
                )
            )
        if record.status_code == 0:
            raise IdempotentReplay(
                Response(
                    {
                        "detail": (
                            "Richiesta con questa chiave di idempotenza già "
                            "in corso: riprova tra poco."
                        ),
                        "code": "idempotency_in_progress",
                    },
                    status=status.HTTP_409_CONFLICT,
                    headers={"Retry-After": "1"},
                )
            )
        raise IdempotentReplay(
            Response(
                record.response_body,
                status=record.status_code,
                headers={"Idempotent-Replayed": "true"},
            )
        )

    def _release_idempotency_reservation(self, key):
        if not getattr(self, "_idempotency_claimed", False):
            return
        user_id = getattr(self, "_idempotency_user_id", None)
        if key and user_id is not None:
            IdempotencyRecord.objects.filter(
                user_id=user_id, key=key, status_code=0
            ).delete()
        self._idempotency_claimed = False

    def dispatch(self, request, *args, **kwargs):
        key = self._idempotency_key(request)
        self._idempotency_request_hash = None
        self._idempotency_replayed = False
        self._idempotency_claimed = False
        self._idempotency_user_id = None
        try:
            response = super().dispatch(request, *args, **kwargs)
        except Exception:
            self._release_idempotency_reservation(key)
            raise
        if (
            request.method == "POST"
            and key
            and self._idempotency_claimed
            and getattr(self, "_idempotency_user_id", None) is not None
        ):
            if (
                200 <= response.status_code < 300
                and hasattr(response, "data")
            ):
                with transaction.atomic():
                    IdempotencyRecord.objects.filter(
                        user_id=self._idempotency_user_id,
                        key=key,
                        status_code=0,
                    ).update(
                        status_code=response.status_code,
                        response_body=response.data
                        if response.data is not None
                        else {},
                        request_hash=self._idempotency_request_hash
                        or self._idempotency_hash(request),
                        method=request.method,
                        path=request.path,
                    )
                self._idempotency_claimed = False
            else:
                self._release_idempotency_reservation(key)
        return response

    def handle_exception(self, exc):
        if isinstance(exc, IdempotentReplay):
            return exc.response
        return super().handle_exception(exc)

    def get_profile(self, request) -> Profile:
        if request.user.is_global_admin:
            raise PermissionDenied(
                "L'amministratore globale non ha un profilo finanziario."
            )
        profile, created = Profile.objects.get_or_create(
            user=request.user,
            defaults={
                "display_name": request.user.email
                or request.user.username
                or ""
            },
        )
        if created:
            ensure_default_categories(profile)
        return profile


def _automation_context(transactions) -> dict[int, str | None]:
    """Nomi delle automazioni dei movimenti, risolti con una sola query.

    Include le automazioni soft-deleted (``all_objects``) perché il nome deve
    restare visibile nello storico anche dopo l'eliminazione della regola.
    """
    ids = {
        item.automation_id
        for item in transactions
        if item.automation_id is not None
    }
    if not ids:
        return {}
    names: dict[int, str | None] = {}
    rows = Automation.all_objects.filter(pk__in=ids).select_related("savings")
    for automation in rows:
        if automation.kind == Automation.Kind.EXPENSE:
            names[automation.pk] = automation.description or "Spesa ricorrente"
        elif automation.savings_id is None:
            names[automation.pk] = None
        else:
            names[automation.pk] = automation.savings.name
    return names


class ProfileView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        return Response(ProfileSerializer(profile).data)

    def patch(self, request):
        profile = self.get_profile(request)
        serializer = ProfileSerializer(profile, data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        serializer.save()
        return Response(serializer.data)


class DashboardView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        today = timezone.localdate()
        start = self._parse_date(request.query_params.get("start"), today.replace(day=1))
        end = self._parse_date(request.query_params.get("end"), today)
        if start > end:
            raise ValidationError({"detail": "La data iniziale supera quella finale."})
        # Un periodo che parte prima dei primi dati non aggiunge informazione ma
        # produce etichette e grafici fuorvianti (es. "Tutto" dal 2000): si parte
        # dalla prima attività reale del profilo.
        start = self._clamp_start(profile, start, end)

        accounts = list(
            order_accounts(
                annotate_last_used(
                    Account.objects.filter(profile=profile), "account"
                )
            )
        )
        savings = list(
            order_savings(
                annotate_last_used(
                    SavingsAccount.objects.filter(profile=profile).select_related(
                        "backing_account"
                    ),
                    "savings",
                )
            )
        )
        account_balances, savings_balances = balance_totals(profile)
        # Il ledger di ogni posizione si calcola una volta e serve sia al
        # riepilogo del portafoglio sia agli investimenti del periodo.
        positions = list(profile.investment_positions.all())
        ledgers = {
            position.pk: recalculate_position(position) for position in positions
        }
        investments = portfolio_summary(profile, ledgers)

        total_balance = sum(
            (account_balances.get(account.id, ZERO) for account in accounts), ZERO
        )
        total_savings = sum(
            (
                savings_balances.get(savings_account.id, ZERO)
                for savings_account in savings
            ),
            ZERO,
        )
        # Entrate/Uscite = **movimenti dei conti**, non dei salvadanai o degli
        # investimenti: ogni riga di conto nel periodo conta col suo segno.
        # Quindi entrano anche aperture di conto e trasferimenti (compresi
        # quelli tra conti, che generano sia un'uscita sia un'entrata), i
        # versamenti/prelievi dai salvadanai e le operazioni sugli investimenti,
        # comprese le righe tecniche di ponte. Il Saldo del periodo è per
        # definizione Entrate − Uscite e coincide con la variazione dei saldi
        # dei conti nel periodo.
        account_lines = Line.objects.filter(
            account__profile=profile,
            transaction__date__gte=start,
            transaction__date__lte=end,
            transaction__is_deleted=False,
        )
        income_total = (
            account_lines.filter(amount__gt=ZERO).aggregate(total=Sum("amount"))[
                "total"
            ]
            or ZERO
        )
        expense_total = -(
            account_lines.filter(amount__lt=ZERO).aggregate(total=Sum("amount"))[
                "total"
            ]
            or ZERO
        )
        period_balance = income_total - expense_total
        recent = list(
            Transaction.objects.filter(profile=profile)
            .select_related("category", "investment_operation__position")
            .prefetch_related("lines__account", "lines__savings")
            .order_by("-date", "-time", "-id")[:10]
        )
        automation_names = _automation_context(recent)
        period_realized, period_dividends = self._period_investments(
            profile, start, end, ledgers
        )

        # Valore del periodo per conto (variazione) e totale attuale, che
        # include i salvadanai con quel conto di appoggio.
        account_period = {
            row["account_id"]: row["total"]
            for row in account_lines.values("account_id").annotate(
                total=Sum("amount")
            )
        }
        linked_savings = defaultdict(lambda: ZERO)
        for savings_account in savings:
            linked_savings[savings_account.backing_account_id] += (
                savings_balances.get(savings_account.id, ZERO)
            )
        accounts_payload = AccountSerializer(
            accounts,
            many=True,
            context={
                "account_balances": account_balances,
                "savings_balances": savings_balances,
            },
        ).data
        for item, account in zip(accounts_payload, accounts):
            item["period_balance"] = f"{account_period.get(account.id, ZERO):.2f}"
            total_with_savings = (
                account_balances.get(account.id, ZERO) + linked_savings[account.id]
            )
            item["total_with_savings"] = f"{total_with_savings:.2f}"

        return Response(
            {
                "total_balance": f"{total_balance:.2f}",
                "total_savings": f"{total_savings:.2f}",
                "total_patrimony": (
                    f"{total_balance + total_savings + investments['total_cost']:.2f}"
                ),
                "total_investments_cost": f"{investments['total_cost']:.2f}",
                "total_investments_value": f"{investments['total_value']:.2f}",
                "total_investments_unrealized": (
                    f"{investments['total_unrealized']:.2f}"
                ),
                "positions_without_price": investments["positions_without_price"],
                "period_investments_realized": f"{period_realized:.2f}",
                "period_dividends": f"{period_dividends:.2f}",
                "period_balance": f"{period_balance:.2f}",
                "income_total": f"{income_total:.2f}",
                "expense_total": f"{expense_total:.2f}",
                "period": {"start": start.isoformat(), "end": end.isoformat()},
                "accounts": accounts_payload,
                "savings": SavingsAccountSerializer(
                    savings,
                    many=True,
                    context={
                        "account_balances": account_balances,
                        "savings_balances": savings_balances,
                    },
                ).data,
                "recent_transactions": TransactionSerializer(
                    recent,
                    many=True,
                    context={"automation_names": automation_names},
                ).data,
            }
        )

    @staticmethod
    def _first_activity(profile: Profile):
        """Prima data con dati reali del profilo (movimenti, conti, salvadanai,
        investimenti), oppure None se il profilo è vuoto."""
        candidates = []
        movement = (
            Transaction.objects.filter(profile=profile, is_deleted=False)
            .order_by("date")
            .values_list("date", flat=True)
            .first()
        )
        if movement:
            candidates.append(movement)
        account = (
            Account.objects.filter(profile=profile)
            .order_by("created_at")
            .values_list("created_at", flat=True)
            .first()
        )
        if account:
            candidates.append(timezone.localtime(account).date())
        savings = (
            SavingsAccount.objects.filter(profile=profile)
            .order_by("created_at")
            .values_list("created_at", flat=True)
            .first()
        )
        if savings:
            candidates.append(timezone.localtime(savings).date())
        operation = (
            InvestmentOperation.objects.filter(profile=profile, is_deleted=False)
            .order_by("date")
            .values_list("date", flat=True)
            .first()
        )
        if operation:
            candidates.append(operation)
        return min(candidates) if candidates else None

    @staticmethod
    def _clamp_start(profile: Profile, start: date, end: date) -> date:
        first = DashboardView._first_activity(profile)
        # Se non esiste attività prima della fine del periodo richiesto, il
        # periodo è legittimamente vuoto: non lo si sposta.
        if first and start < first <= end:
            return first
        return start

    @staticmethod
    def _period_investments(
        profile: Profile,
        start: date,
        end: date,
        ledgers: dict[int, dict] | None = None,
    ):
        realized = ZERO
        if ledgers is None:
            ledgers = {
                position.pk: recalculate_position(position)
                for position in profile.investment_positions.all()
            }
        for ledger in ledgers.values():
            for row in ledger["operations"]:
                operation = row["operation"]
                if (
                    operation.kind == InvestmentOperation.Kind.SELL
                    and start <= operation.date <= end
                ):
                    realized += row["realized_gain"]
        dividends = (
            InvestmentOperation.objects.filter(
                profile=profile,
                kind=InvestmentOperation.Kind.DIVIDEND,
                date__gte=start,
                date__lte=end,
            ).aggregate(total=Sum("cash_amount"))["total"]
            or ZERO
        )
        return realized, dividends

    @staticmethod
    def _parse_date(value, default: date) -> date:
        if not value:
            return default
        try:
            return date.fromisoformat(value)
        except ValueError as exc:
            raise ValidationError({"detail": f"Data non valida: {value}."}) from exc


class DashboardSeriesView(FinanceView):
    """Time buckets and per-category expenses for the dashboard charts."""

    def get(self, request):
        from datetime import timedelta

        profile = self.get_profile(request)
        today = timezone.localdate()
        start = DashboardView._parse_date(
            request.query_params.get("start"), today.replace(day=1)
        )
        end = DashboardView._parse_date(
            request.query_params.get("end"), today
        )
        if start > end:
            raise ValidationError(
                {"detail": "La data iniziale supera quella finale."}
            )
        start = DashboardView._clamp_start(profile, start, end)

        # Bucket uniformi su tutto l'intervallo, con l'ultimo esattamente alla
        # data finale e al massimo 95 punti: un range lungo (es. "Tutto") non
        # deve troncare i primi 95 bucket lasciando fuori i dati recenti.
        span = (end - start).days
        max_points = 95
        step = 1 if span <= 62 else max(1, -(-span // (max_points - 1)))
        buckets: list[date] = []
        cursor = start
        while cursor <= end:
            buckets.append(cursor)
            cursor += timedelta(days=step)
        if buckets and buckets[-1] != end:
            buckets.append(end)
        buckets = buckets[:max_points]

        # Totali giornalieri dei conti e dei salvadanai fino alla fine del
        # periodo: due query, poi le somme cumulative si calcolano in Python.
        account_daily = {
            row["transaction__date"]: row["total"]
            for row in Line.objects.filter(
                account__profile=profile,
                transaction__is_deleted=False,
                transaction__date__lte=end,
            )
            .values("transaction__date")
            .annotate(total=Sum("amount"))
        }
        savings_daily = {
            row["transaction__date"]: row["total"]
            for row in Line.objects.filter(
                savings__profile=profile,
                transaction__is_deleted=False,
                transaction__date__lte=end,
            )
            .values("transaction__date")
            .annotate(total=Sum("amount"))
        }
        account_days = sorted(account_daily.items())
        savings_days = sorted(savings_daily.items())

        # Si parte dai movimenti precedenti a ``start``: il saldo nei bucket
        # deve essere quello reale, non solo la somma del periodo richiesto.
        saldo = ZERO
        account_pointer = 0
        while (
            account_pointer < len(account_days)
            and account_days[account_pointer][0] < start
        ):
            saldo += account_days[account_pointer][1]
            account_pointer += 1
        savings = ZERO
        savings_pointer = 0
        while (
            savings_pointer < len(savings_days)
            and savings_days[savings_pointer][0] < start
        ):
            savings += savings_days[savings_pointer][1]
            savings_pointer += 1

        # Variazioni del costo investito precalcolate una volta e ordinate per
        # data: un unico puntatore le applica al bucket corrente.
        cost_changes = []
        for position in profile.investment_positions.all():
            previous = ZERO
            for row in recalculate_position(position)["operations"]:
                cost_after = row["cost_after"]
                if cost_after != previous:
                    cost_changes.append(
                        (row["operation"].date, cost_after - previous)
                    )
                previous = cost_after
        cost_changes.sort(key=lambda item: item[0])
        invested = ZERO
        cost_pointer = 0

        points = []
        for bucket in buckets:
            while (
                account_pointer < len(account_days)
                and account_days[account_pointer][0] <= bucket
            ):
                saldo += account_days[account_pointer][1]
                account_pointer += 1
            while (
                savings_pointer < len(savings_days)
                and savings_days[savings_pointer][0] <= bucket
            ):
                savings += savings_days[savings_pointer][1]
                savings_pointer += 1
            while (
                cost_pointer < len(cost_changes)
                and cost_changes[cost_pointer][0] <= bucket
            ):
                invested += cost_changes[cost_pointer][1]
                cost_pointer += 1
            points.append(
                {
                    "date": bucket.isoformat(),
                    "saldo": f"{saldo:.2f}",
                    "patrimonio": f"{saldo + savings + invested:.2f}",
                }
            )

        by_category = (
            Transaction.objects.filter(
                profile=profile,
                kind=Transaction.Kind.EXPENSE,
                date__gte=start,
                date__lte=end,
            )
            .exclude(category__isnull=True)
            .values("category__id", "category__name", "category__icon")
            .annotate(total=Sum("amount"))
            .order_by("-total")
        )
        return Response(
            {
                "buckets": points,
                "by_category": [
                    {
                        "id": entry["category__id"],
                        "name": entry["category__name"],
                        "icon": entry["category__icon"],
                        "total": f"{entry['total']:.2f}",
                    }
                    for entry in by_category
                ],
            }
        )


class AccountListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        accounts = order_accounts(
            annotate_last_used(
                Account.objects.filter(profile=profile), "account"
            )
        )
        account_balances, savings_balances = balance_totals(profile)
        return Response(
            {
                "accounts": AccountSerializer(
                    accounts,
                    many=True,
                    context={
                        "account_balances": account_balances,
                        "savings_balances": savings_balances,
                    },
                ).data
            }
        )

    def post(self, request):
        profile = self.get_profile(request)
        serializer = AccountCreateSerializer(
            data=request.data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        account = serializer.save()
        return Response(
            AccountSerializer(account).data, status=status.HTTP_201_CREATED
        )


class AccountDetailView(FinanceView):
    def get_object(self, request, pk: int) -> Account:
        profile = self.get_profile(request)
        try:
            return Account.objects.get(pk=pk, profile=profile)
        except Account.DoesNotExist as exc:
            raise ValidationError({"detail": "Conto non trovato."}) from exc

    def get(self, request, pk: int):
        return Response(AccountSerializer(self.get_object(request, pk)).data)

    def patch(self, request, pk: int):
        account = self.get_object(request, pk)
        # DC-035: lock the account row, then re-read the version and write
        # inside the same transaction so two concurrent PATCHes cannot both
        # pass with the same expected_updated_at.
        with transaction.atomic():
            lock_container_rows(accounts=[account])
            try:
                account = Account.objects.get(pk=pk, profile=account.profile)
            except Account.DoesNotExist as exc:
                raise ValidationError({"detail": "Conto non trovato."}) from exc
            conflict = _version_conflict(request, account)
            if conflict is not None:
                return conflict
            serializer = AccountUpdateSerializer(
                account, data=request.data, partial=True
            )
            serializer.is_valid(raise_exception=True)
            if serializer.validated_data.get(
                "archived"
            ) and account.investment_profiles.exists():
                return Response(
                    {
                        "detail": (
                            "Il conto è il conto degli investimenti: cambia conto "
                            "prima di archiviarlo."
                        )
                    },
                    status=status.HTTP_400_BAD_REQUEST,
                )
            serializer.save()
            payload = AccountSerializer(account).data
        return Response(payload)

    def delete(self, request, pk: int):
        account = self.get_object(request, pk)
        if account.investment_profiles.exists():
            return Response(
                {
                    "detail": (
                        "Il conto è il conto degli investimenti: cambia conto "
                        "prima di eliminarlo."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        if account.savings_accounts.exists():
            return Response(
                {"detail": "Il conto è usato come appoggio di un salvadanaio."},
                status=status.HTTP_400_BAD_REQUEST,
            )
        if account.automations.exists():
            return Response(
                {"detail": "Il conto è usato da un'automazione periodica."},
                status=status.HTTP_400_BAD_REQUEST,
            )
        if account.lines.exists():
            return Response(
                {"detail": "Il conto ha movimenti: puoi solo archiviarlo."},
                status=status.HTTP_400_BAD_REQUEST,
            )
        account.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class SavingsAccountListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        savings = order_savings(
            annotate_last_used(
                SavingsAccount.objects.filter(profile=profile).select_related(
                    "backing_account"
                ),
                "savings",
            )
        )
        account_balances, savings_balances = balance_totals(profile)
        return Response(
            {
                "savings": SavingsAccountSerializer(
                    savings,
                    many=True,
                    context={
                        "account_balances": account_balances,
                        "savings_balances": savings_balances,
                    },
                ).data
            }
        )

    def post(self, request):
        profile = self.get_profile(request)
        serializer = SavingsAccountCreateSerializer(
            data=request.data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        savings = serializer.save()
        return Response(
            SavingsAccountSerializer(savings).data, status=status.HTTP_201_CREATED
        )


class SavingsAccountDetailView(FinanceView):
    def get_object(self, request, pk: int) -> SavingsAccount:
        profile = self.get_profile(request)
        try:
            return SavingsAccount.objects.select_related("backing_account").get(
                pk=pk, profile=profile
            )
        except SavingsAccount.DoesNotExist as exc:
            raise ValidationError({"detail": "Salvadanaio non trovato."}) from exc

    def get(self, request, pk: int):
        return Response(SavingsAccountSerializer(self.get_object(request, pk)).data)

    def patch(self, request, pk: int):
        savings = self.get_object(request, pk)
        serializer = SavingsAccountUpdateSerializer(
            savings, data=request.data, partial=True
        )
        serializer.is_valid(raise_exception=True)
        serializer.save()
        return Response(SavingsAccountSerializer(savings).data)

    def delete(self, request, pk: int):
        savings = self.get_object(request, pk)
        with transaction.atomic():
            # BUG-074: lock both containers, then compute the residual and
            # re-validate under the locks.
            lock_container_rows(
                accounts=[savings.backing_account], savings=[savings]
            )
            try:
                savings = SavingsAccount.objects.select_related(
                    "backing_account"
                ).get(pk=savings.pk, profile=savings.profile)
            except SavingsAccount.DoesNotExist as exc:
                raise ValidationError(
                    {"detail": "Salvadanaio non trovato."}
                ) from exc
            if savings.investment_profiles.exists():
                return Response(
                    {
                        "detail": (
                            "Il salvadanaio è la fonte degli investimenti: cambia "
                            "fonte prima di eliminarlo."
                        )
                    },
                    status=status.HTTP_400_BAD_REQUEST,
                )
            balance = savings.balance
            for automation in savings.automations.all():
                cancel_open_executions(
                    automation, AutomationExecution.FailureCode.RULE_DELETED
                )
                mark_pending_notifications_read(automation)
                automation.soft_delete(request.user)
            if balance != ZERO:
                # BUG-053: the closing movement moves the residual onto the
                # backing account; never let it drive that account negative.
                assert_accounts_non_negative(
                    [(savings.backing_account, balance, timezone.localdate())]
                )
                transfer = Transaction.objects.create(
                    profile=savings.profile,
                    kind=Transaction.Kind.TRANSFER,
                    date=timezone.localdate(),
                    description=f"Saldo residuo salvadanaio {savings.name}",
                    amount=abs(balance),
                    category=match_category(savings.profile, ""),
                )
                Line.objects.create(
                    transaction=transfer,
                    account=savings.backing_account,
                    amount=balance,
                    role=Line.Role.TRANSFER_IN
                    if balance > ZERO
                    else Line.Role.TRANSFER_OUT,
                )
                # BUG-054: two-legged closing (the savings side zeroes the
                # container), so the transfer nets to zero in the archive
                # like every other transfer. Restoring the savings removes
                # this movement and brings the residual balance back.
                Line.objects.create(
                    transaction=transfer,
                    savings=savings,
                    amount=-balance,
                    role=Line.Role.TRANSFER_OUT
                    if balance > ZERO
                    else Line.Role.TRANSFER_IN,
                )
                savings.closing_transaction = transfer
                savings.save(update_fields=("closing_transaction", "updated_at"))
            savings.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class TransactionListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        queryset = (
            Transaction.objects.filter(profile=profile)
            .select_related("category", "investment_operation__position")
            .prefetch_related("tags", "lines__account", "lines__savings")
            .order_by("-date", "-time", "-id")
        )
        # BUG-059: validate numeric/date params instead of letting Django
        # raise an unhandled ValueError (500) on non-numeric ids.
        def _int_param(name):
            raw = request.query_params.get(name)
            if raw is None or raw == "":
                return None
            try:
                return int(raw)
            except (TypeError, ValueError):
                raise ValidationError(
                    {name: f"Il parametro {name} deve essere un numero."}
                )

        def _date_param(name):
            raw = request.query_params.get(name)
            if not raw:
                return None
            try:
                return date.fromisoformat(raw)
            except ValueError:
                raise ValidationError({name: f"Data non valida: {raw}."})

        account_id = _int_param("account")
        savings_id = _int_param("savings")
        if account_id is not None:
            queryset = queryset.filter(lines__account_id=account_id)
        if savings_id is not None:
            queryset = queryset.filter(lines__savings_id=savings_id)
        start = _date_param("start")
        end = _date_param("end")
        if start:
            queryset = queryset.filter(date__gte=start)
        if end:
            queryset = queryset.filter(date__lte=end)
        category_id = _int_param("category")
        if category_id is not None:
            queryset = queryset.filter(category_id=category_id)
        tag = (request.query_params.get("tag") or "").strip()
        if tag:
            queryset = queryset.filter(tags__name=tag)
        if account_id or savings_id or tag:
            queryset = queryset.distinct()
        try:
            limit = min(max(int(request.query_params.get("limit", 100)), 1), 500)
        except (TypeError, ValueError):
            limit = 100
        try:
            offset = max(int(request.query_params.get("offset", 0)), 0)
        except (TypeError, ValueError):
            offset = 0
        total = queryset.count()
        page = list(queryset[offset : offset + limit])
        return Response(
            {
                "transactions": TransactionSerializer(
                    page,
                    many=True,
                    context={"automation_names": _automation_context(page)},
                ).data,
                "count": total,
            }
        )

    def post(self, request):
        profile = self.get_profile(request)
        serializer = TransactionWriteSerializer(
            data=request.data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        operation = serializer.save()
        operation = (
            Transaction.objects.select_related("category")
            .prefetch_related("tags", "lines__account", "lines__savings")
            .get(pk=operation.pk)
        )
        return Response(
            TransactionSerializer(operation).data, status=status.HTTP_201_CREATED
        )


class TransactionDetailView(FinanceView):
    def get_object(self, request, pk: int) -> Transaction:
        profile = self.get_profile(request)
        try:
            return (
                Transaction.objects.select_related(
                    "category", "investment_operation__position"
                )
                .prefetch_related("tags", "lines__account", "lines__savings")
                .get(pk=pk, profile=profile)
            )
        except Transaction.DoesNotExist as exc:
            raise ValidationError({"detail": "Movimento non trovato."}) from exc

    def get(self, request, pk: int):
        return Response(TransactionSerializer(self.get_object(request, pk)).data)

    def patch(self, request, pk: int):
        operation = self.get_object(request, pk)
        if is_group_linked(operation):
            return Response(
                {
                    "detail": (
                        "Il movimento è collegato a un gruppo: gestiscilo dalla "
                        "pagina Gruppi."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        if operation.kind in INVESTMENT_TRANSACTION_KINDS:
            return Response(
                {
                    "detail": (
                        "Le operazioni di investimento si modificano dalla "
                        "pagina Investimenti."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        if operation.kind == Transaction.Kind.OPENING:
            return Response(
                {"detail": "Il movimento di apertura non è modificabile."},
                status=status.HTTP_400_BAD_REQUEST,
            )
        conflict = _version_conflict(request, operation)
        if conflict is not None:
            return conflict
        serializer = TransactionWriteSerializer(
            operation,
            data=request.data,
            context={"profile": operation.profile, "exclude_transaction": operation},
        )
        serializer.is_valid(raise_exception=True)
        try:
            with transaction.atomic():
                operation = serializer.save()
        except VersionConflict as exc:
            return _version_conflict_response(exc.current_updated_at)
        operation = (
            Transaction.objects.select_related("category")
            .prefetch_related("tags", "lines__account", "lines__savings")
            .get(pk=operation.pk)
        )
        AutomationExecution.objects.filter(transaction=operation).update(
            corrected=True, updated_at=timezone.now()
        )
        return Response(TransactionSerializer(operation).data)

    def delete(self, request, pk: int):
        operation = self.get_object(request, pk)
        if is_group_linked(operation):
            return Response(
                {
                    "detail": (
                        "Il movimento è collegato a un gruppo: gestiscilo dalla "
                        "pagina Gruppi."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        if operation.kind in INVESTMENT_TRANSACTION_KINDS:
            return Response(
                {
                    "detail": (
                        "Le operazioni di investimento si eliminano dalla "
                        "pagina Investimenti."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        if operation.kind == Transaction.Kind.OPENING:
            return Response(
                {"detail": "Il movimento di apertura non è eliminabile."},
                status=status.HTTP_400_BAD_REQUEST,
            )
        with transaction.atomic():
            # BUG-074: lock the containers, then re-check balances under
            # the locks before deleting.
            operation_lines = list(
                operation.lines.select_related("account", "savings").all()
            )
            lock_container_rows(
                accounts=[
                    line.account
                    for line in operation_lines
                    if line.account_id is not None
                ],
                savings=[
                    line.savings
                    for line in operation_lines
                    if line.savings_id is not None
                ],
            )
            affected_accounts = [
                line.account
                for line in operation_lines
                if line.account_id is not None
            ]
            assert_accounts_non_negative(
                accounts=affected_accounts, exclude_transaction=operation
            )
            # BUG-053: removing this movement must not make a savings
            # container negative either (e.g. deleting a deposit already
            # spent from it).
            for savings in {
                line.savings
                for line in operation_lines
                if line.savings_id is not None
            }:
                assert_savings_non_negative(
                    savings,
                    exclude_transaction=operation,
                    message=(
                        "L'eliminazione renderebbe negativo il saldo del "
                        f"salvadanaio «{savings.name}»."
                    ),
                )
            execution = AutomationExecution.objects.filter(
                transaction=operation
            ).first()
            if execution is not None:
                execution.transaction = None
                execution.status = AutomationExecution.Status.CANCELLED
                execution.failure_code = AutomationExecution.FailureCode.CANCELLED
                execution.failure_message = "Movimento annullato manualmente."
                execution.next_retry_at = None
                execution.save(
                    update_fields=(
                        "transaction",
                        "status",
                        "failure_code",
                        "failure_message",
                        "next_retry_at",
                        "updated_at",
                    )
                )
            operation.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


def _clean_category_icon(value) -> str:
    """Icona validata sulla whitelist server (DC-117)."""
    icon = str(value if value is not None else "").strip()
    if not icon:
        return DEFAULT_CATEGORY_ICON
    if icon not in CATEGORY_ICONS:
        raise ValidationError(
            {
                "icon": (
                    "Icona non valida: scegli una delle icone supportate."
                )
            }
        )
    return icon


class CategoryListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        ensure_default_categories(profile)
        categories = Category.objects.filter(profile=profile).order_by(
            "-is_default", "name"
        )
        return Response(CategorySerializer(categories, many=True).data)

    def post(self, request):
        profile = self.get_profile(request)
        name = str(request.data.get("name", "")).strip()
        if not name or len(name) > 60:
            raise ValidationError(
                {"name": "Indica un nome da 1 a 60 caratteri."}
            )
        icon = _clean_category_icon(
            request.data.get("icon", DEFAULT_CATEGORY_ICON)
        )
        if Category.objects.filter(
            profile=profile, name__iexact=name
        ).exists():
            raise ValidationError({"name": "Esiste già questa categoria."})
        ensure_default_categories(profile)
        category = Category.objects.create(
            profile=profile, name=name, icon=icon
        )
        return Response(
            CategorySerializer(category).data, status=status.HTTP_201_CREATED
        )


class CategoryDetailView(FinanceView):
    def _get_object(self, request, pk: int) -> Category:
        profile = self.get_profile(request)
        try:
            return Category.objects.get(pk=pk, profile=profile)
        except Category.DoesNotExist as exc:
            raise ValidationError({"detail": "Categoria non trovata."}) from exc

    def get(self, request, pk: int):
        category = self._get_object(request, pk)
        return Response(CategorySerializer(category).data)

    def patch(self, request, pk: int):
        category = self._get_object(request, pk)
        has_name = "name" in request.data
        has_icon = "icon" in request.data
        if not has_name and not has_icon:
            raise ValidationError(
                {"detail": "Indica almeno il nome o l'icona della categoria."}
            )

        name = category.name
        if has_name:
            name = str(request.data.get("name", "")).strip()
            if not name or len(name) > 60:
                raise ValidationError(
                    {"name": "Indica un nome da 1 a 60 caratteri."}
                )
            if category.is_default and name != category.name:
                raise ValidationError(
                    {"detail": 'La categoria "Altro" non si può rinominare.'}
                )
            if (
                name != category.name
                and Category.objects.filter(
                    profile=category.profile, name__iexact=name
                )
                .exclude(pk=category.pk)
                .exists()
            ):
                raise ValidationError({"name": "Esiste già questa categoria."})

        icon = category.icon
        if has_icon:
            icon = _clean_category_icon(request.data.get("icon"))

        category.name = name
        category.icon = icon
        category.save(update_fields=("name", "icon", "updated_at"))
        return Response(CategorySerializer(category).data)

    def delete(self, request, pk: int):
        category = self._get_object(request, pk)
        if category.is_default:
            raise ValidationError(
                {"detail": 'La categoria "Altro" non si può eliminare.'}
            )
        default = match_category(category.profile, "")
        with transaction.atomic():
            Transaction.objects.filter(category=category).update(
                category=default
            )
            category.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class TagListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        tags = Tag.objects.filter(profile=profile).order_by("name")
        return Response(TagSerializer(tags, many=True).data)

    def post(self, request):
        profile = self.get_profile(request)
        name = str(request.data.get("name", "")).strip()
        if not name or len(name) > 30:
            raise ValidationError(
                {"name": "Indica un nome da 1 a 30 caratteri."}
            )
        tag = resolve_tags(profile, [name])[0]
        return Response(
            TagSerializer(tag).data,
            status=status.HTTP_201_CREATED,
        )


class TagDetailView(FinanceView):
    def _get_object(self, request, pk: int) -> Tag:
        profile = self.get_profile(request)
        try:
            return Tag.objects.get(pk=pk, profile=profile)
        except Tag.DoesNotExist as exc:
            raise ValidationError({"detail": "Tag non trovato."}) from exc

    def get(self, request, pk: int):
        tag = self._get_object(request, pk)
        return Response(TagSerializer(tag).data)

    def patch(self, request, pk: int):
        tag = self._get_object(request, pk)
        name = str(request.data.get("name", "")).strip()
        if not name or len(name) > 30:
            raise ValidationError(
                {"name": "Indica un nome da 1 a 30 caratteri."}
            )
        if (
            Tag.objects.filter(profile=tag.profile, name__iexact=name)
            .exclude(pk=tag.pk)
            .exists()
        ):
            raise ValidationError({"name": "Esiste già questo tag."})
        tag.name = name
        tag.save(update_fields=("name",))
        return Response(TagSerializer(tag).data)

    def delete(self, request, pk: int):
        tag = self._get_object(request, pk)
        tag.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


TRASH_TYPES = (
    "movement",
    "account",
    "savings",
    "automation",
    "position",
    "operation",
    "category",
    "tag",
)


def _trash_label(entry) -> str:
    name = getattr(entry, "name", "") or ""
    if name:
        return name
    description = getattr(entry, "description", "") or ""
    if description:
        return description
    return str(entry)


def _trash_entry(item_type: str, entry) -> dict:
    author = getattr(entry, "deleted_by", None)
    return {
        "type": item_type,
        "id": entry.id,
        "label": _trash_label(entry),
        "deleted_at": entry.deleted_at.isoformat() if entry.deleted_at else None,
        "deleted_by": (
            author.email or author.username if author is not None else None
        ),
    }


def _trash_queryset(profile: Profile, item_type: str):
    mapping = {
        "movement": Transaction.all_objects.filter(
            profile=profile,
            group_reference__isnull=True,
        ).exclude(kind__in=INVESTMENT_TRANSACTION_KINDS),
        "account": Account.all_objects.filter(profile=profile),
        "savings": SavingsAccount.all_objects.filter(profile=profile),
        "automation": Automation.all_objects.filter(profile=profile),
        "position": InvestmentPosition.all_objects.filter(profile=profile),
        "operation": InvestmentOperation.all_objects.filter(profile=profile),
        "category": Category.all_objects.filter(profile=profile),
        "tag": Tag.all_objects.filter(profile=profile),
    }
    return mapping[item_type].filter(is_deleted=True).select_related(
        "deleted_by"
    )


class TrashView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        item_type = request.query_params.get("type", "")
        types = [item_type] if item_type in TRASH_TYPES else list(TRASH_TYPES)
        items: list[dict] = []
        for kind in types:
            for entry in _trash_queryset(profile, kind).order_by("-deleted_at"):
                items.append(_trash_entry(kind, entry))
        items.sort(key=lambda item: item["deleted_at"] or "", reverse=True)
        return Response({"items": items, "count": len(items)})


def _assert_transaction_restore_allowed(movement: Transaction) -> None:
    """Ripristinare un movimento non deve creare saldi negativi (DC-069)."""
    lines = list(
        movement.lines.select_related("account", "savings").all()
    )
    for line in lines:
        container = line.account or line.savings
        if container is not None and container.is_deleted:
            raise ValidationError(
                {
                    "detail": (
                        "Il conto o salvadanaio del movimento è nel cestino: "
                        "ripristinalo prima."
                    )
                }
            )
    proposed = [
        (line.account, line.amount, movement.date)
        for line in lines
        if line.account_id is not None
    ]
    if proposed:
        assert_accounts_non_negative(proposed)
    savings_net: dict[int, Decimal] = defaultdict(lambda: ZERO)
    savings_objects: dict[int, SavingsAccount] = {}
    for line in lines:
        if line.savings_id is not None:
            savings_net[line.savings_id] += line.amount
            savings_objects[line.savings_id] = line.savings
    for savings_id, net in savings_net.items():
        savings = savings_objects[savings_id]
        available = savings_balance(savings)
        if available + net < ZERO:
            raise ValidationError(
                {
                    "detail": (
                        f"Il saldo del salvadanaio «{savings.name}» "
                        "diventerebbe negativo."
                    )
                }
            )


def _reverse_savings_closing(savings: SavingsAccount) -> None:
    """Annulla il trasferimento di chiusura creato all'eliminazione.

    Senza questo passaggio il saldo residuo resterebbe sia sul conto sia nel
    salvadanaio ripristinato (BUG-044).
    """
    movement = savings.closing_transaction
    if movement is None and savings.deleted_at is not None:
        # Salvadanaio eliminato prima dell'introduzione del riferimento
        # esplicito: riconosci il trasferimento di chiusura dalla descrizione
        # e dalla data di eliminazione.
        day = timezone.localtime(savings.deleted_at).date()
        movement = (
            Transaction.all_objects.filter(
                profile=savings.profile,
                kind=Transaction.Kind.TRANSFER,
                date__range=(day - timedelta(days=1), day + timedelta(days=1)),
                description=f"Saldo residuo salvadanaio {savings.name}",
                lines__account=savings.backing_account,
            )
            .exclude(
                pk__in=SavingsAccount.all_objects.exclude(
                    closing_transaction__isnull=True
                ).values_list("closing_transaction_id", flat=True)
            )
            .order_by("-id")
            .first()
        )
    if movement is None:
        return
    if not movement.is_deleted:
        proposed = [
            (line.account, -line.amount, movement.date)
            for line in movement.lines.select_related("account").all()
            if line.account_id is not None
        ]
        if proposed:
            assert_accounts_non_negative(proposed)
    movement.delete()
    savings.closing_transaction = None
    savings.save(update_fields=("closing_transaction",))


def _lock_movement_containers(movement: Transaction) -> None:
    lines = list(
        movement.lines.select_related("account", "savings").all()
    )
    lock_container_rows(
        accounts=[
            line.account for line in lines if line.account_id is not None
        ],
        savings=[
            line.savings for line in lines if line.savings_id is not None
        ],
    )


class TrashRestoreView(FinanceView):
    def post(self, request):
        profile = self.get_profile(request)
        item_type = request.data.get("type", "")
        try:
            item_id = int(request.data.get("id"))
        except (TypeError, ValueError):
            raise ValidationError({"detail": "Elemento non valido."})
        if item_type not in TRASH_TYPES:
            raise ValidationError({"detail": "Tipo non valido."})
        with transaction.atomic():
            try:
                entry = _trash_queryset(profile, item_type).get(pk=item_id)
            except Exception as exc:
                raise ValidationError(
                    {"detail": "Elemento non trovato nel cestino."}
                ) from exc
            if item_type in ("category", "tag"):
                entry = self._restore_named(profile, item_type, entry)
            elif item_type == "automation":
                entry = self._restore_automation(entry)
            elif item_type == "movement":
                entry = self._restore_movement(profile, entry)
            elif item_type == "operation":
                entry = self._restore_operation(profile, entry)
            elif item_type == "savings":
                entry = self._restore_savings(request, entry)
            else:
                entry = self._restore_account(entry)
            payload = _trash_entry(item_type, entry)
        return Response(payload)

    def _restore_named(self, profile, item_type, entry):
        model = Category if item_type == "category" else Tag
        if item_type == "category":
            active = Category.objects.filter(
                profile=profile, name__iexact=entry.name
            )
        else:
            active = Tag.objects.filter(profile=profile, name=entry.name)
        message = {
            "detail": (
                f'Esiste già "{entry.name}": rinomina o elimina '
                "l'elemento attivo prima di ripristinare."
            )
        }
        if list(active.select_for_update()):
            raise ValidationError(message)
        entry = model.all_objects.select_for_update().get(pk=entry.pk)
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        try:
            with transaction.atomic():
                entry.restore()
        except IntegrityError as exc:
            raise ValidationError(message) from exc
        return entry

    def _restore_account(self, entry):
        lock_container_rows(accounts=[entry])
        entry = Account.all_objects.select_for_update().get(pk=entry.pk)
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        entry.restore()
        return entry

    def _restore_automation(self, entry):
        savings_id = entry.savings_id
        account_id = entry.source_account_id
        try:
            savings = (
                SavingsAccount.all_objects.get(pk=savings_id)
                if savings_id is not None
                else None
            )
            account = (
                Account.all_objects.get(pk=account_id)
                if account_id is not None
                else None
            )
        except (SavingsAccount.DoesNotExist, Account.DoesNotExist) as exc:
            raise ValidationError(
                {"detail": "Il conto o salvadanaio collegato non esiste più."}
            ) from exc
        lock_container_rows(
            accounts=[account] if account is not None else [],
            savings=[savings] if savings is not None else [],
        )
        if savings is not None:
            savings.refresh_from_db()
        if account is not None:
            account.refresh_from_db()
        if any(
            container is not None and container.is_deleted
            for container in (savings, account)
        ):
            raise ValidationError(
                {
                    "detail": (
                        "Il conto o salvadanaio collegato è nel cestino: "
                        "ripristinalo prima."
                    )
                }
            )
        entry = Automation.all_objects.select_for_update().get(pk=entry.pk)
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        entry.restore()
        return entry

    def _restore_movement(self, profile, entry):
        if entry.kind in INVESTMENT_TRANSACTION_KINDS:
            raise ValidationError(
                {
                    "detail": (
                        "Le operazioni di investimento si gestiscono dalla "
                        "pagina Investimenti."
                    )
                }
            )
        _lock_movement_containers(entry)
        entry = Transaction.all_objects.select_for_update().get(
            pk=entry.pk, profile=profile
        )
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        _assert_transaction_restore_allowed(entry)
        entry.restore()
        return entry

    def _restore_operation(self, profile, entry):
        try:
            position = InvestmentPosition.all_objects.select_for_update().get(
                pk=entry.position_id, profile=profile
            )
        except InvestmentPosition.DoesNotExist as exc:
            raise ValidationError(
                {"detail": "La posizione non esiste più."}
            ) from exc
        if position.is_deleted:
            raise ValidationError(
                {
                    "detail": (
                        "La posizione è nel cestino: ripristinala prima."
                    )
                }
            )
        movement = None
        if entry.transaction_id is not None:
            try:
                movement = Transaction.all_objects.get(
                    pk=entry.transaction_id, profile=profile
                )
            except Transaction.DoesNotExist as exc:
                raise ValidationError(
                    {"detail": "Il movimento collegato non esiste più."}
                ) from exc
            _lock_movement_containers(movement)
            movement = Transaction.all_objects.select_for_update().get(
                pk=movement.pk
            )
        entry = InvestmentOperation.all_objects.select_for_update().get(
            pk=entry.pk
        )
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        try:
            with transaction.atomic():
                if movement is not None and movement.is_deleted:
                    _assert_transaction_restore_allowed(movement)
                    movement.restore()
                entry.restore()
                refresh_position_state(position)
        except IntegrityError as exc:
            raise ValidationError(
                {
                    "detail": (
                        "Impossibile ripristinare l'operazione: la posizione "
                        "ha già un'altra apertura attiva."
                    )
                }
            ) from exc
        return entry

    def _restore_savings(self, request, entry):
        try:
            backing = Account.all_objects.get(pk=entry.backing_account_id)
        except Account.DoesNotExist as exc:
            raise ValidationError(
                {"detail": "Il conto di appoggio del salvadanaio non esiste più."}
            ) from exc
        lock_container_rows(accounts=[backing], savings=[entry])
        entry = SavingsAccount.all_objects.get(pk=entry.pk)
        if not entry.is_deleted:
            raise ValidationError({"detail": "Elemento non trovato nel cestino."})
        backing = Account.all_objects.get(pk=entry.backing_account_id)
        entry.backing_account = backing
        # BUG-058: never restore a savings onto a trashed backing
        # account; it would stay linked to an invisible container.
        if backing.is_deleted:
            raise ValidationError(
                {
                    "detail": (
                        "Il conto di appoggio del salvadanaio è nel "
                        "cestino: ripristinalo prima."
                    )
                }
            )
        deleted_at = entry.deleted_at
        _reverse_savings_closing(entry)
        entry.restore()
        # Automations trashed together with the savings at deletion
        # time come back with it (same user, same moment).
        if deleted_at is not None:
            window_start = deleted_at - timedelta(seconds=5)
            window_end = deleted_at + timedelta(seconds=5)
            for automation in (
                Automation.all_objects.filter(
                    savings=entry,
                    is_deleted=True,
                    deleted_by=request.user,
                    deleted_at__gte=window_start,
                    deleted_at__lte=window_end,
                )
                .select_for_update()
                .order_by("pk")
            ):
                automation.restore()
        return entry


def _purge_investment_operation(operation: InvestmentOperation) -> None:
    movement = operation.transaction
    operation.delete()
    if movement is not None and movement.is_deleted:
        if not InvestmentOperation.all_objects.filter(
            transaction=movement
        ).exists():
            movement.delete()


def _purge_investment_position(position: InvestmentPosition) -> None:
    with transaction.atomic():
        locked = InvestmentPosition.all_objects.select_for_update().get(
            pk=position.pk
        )
        # Precheck under the position lock: never hard-delete trashed
        # operations/movements if the position still has active operations.
        if locked.operations.exists():
            raise ProtectedError(
                "La posizione ha operazioni attive.",
                list(locked.operations.all()),
            )
        operations = list(
            InvestmentOperation.all_objects.filter(
                position=locked, is_deleted=True
            )
        )
        movements = [
            operation.transaction
            for operation in operations
            if operation.transaction_id is not None
        ]
        for operation in operations:
            operation.delete()
        for movement in movements:
            if movement.is_deleted and not InvestmentOperation.all_objects.filter(
                transaction=movement
            ).exists():
                movement.delete()
        locked.delete()


TRASH_PURGE_ORDER = (
    "operation",
    "position",
    "movement",
    "automation",
    "savings",
    "account",
    "category",
    "tag",
)


class TrashPurgeView(FinanceView):
    def post(self, request):
        profile = self.get_profile(request)
        item_type = request.data.get("type", "")
        try:
            item_id = int(request.data.get("id"))
        except (TypeError, ValueError):
            raise ValidationError({"detail": "Elemento non valido."})
        if item_type not in TRASH_TYPES:
            raise ValidationError({"detail": "Tipo non valido."})
        try:
            entry = _trash_queryset(profile, item_type).get(pk=item_id)
        except Exception as exc:
            raise ValidationError(
                {"detail": "Elemento non trovato nel cestino."}
            ) from exc
        if item_type == "account" and not account_can_be_purged(entry):
            raise ValidationError(
                {
                    "detail": (
                        "Il conto ha movimenti o automazioni: "
                        "non si può eliminare."
                    )
                }
            )
        if item_type == "savings" and not savings_can_be_purged(entry):
            raise ValidationError(
                {
                    "detail": (
                        "Il salvadanaio ha movimenti o automazioni: "
                        "non si può eliminare."
                    )
                }
            )
        if item_type == "operation":
            _purge_investment_operation(entry)
        elif item_type == "position":
            try:
                _purge_investment_position(entry)
            except ProtectedError as exc:
                raise ValidationError(
                    {
                        "detail": (
                            "La posizione ha operazioni attive: "
                            "non si può eliminare."
                        )
                    }
                ) from exc
        else:
            try:
                entry.delete()
            except ProtectedError as exc:
                # BUG-057: still referenced (e.g. category used by a trashed
                # movement): a clear 400 instead of an unhandled 500.
                raise ValidationError(
                    {
                        "detail": (
                            "L'elemento è ancora collegato ad altri dati: "
                            "non si può eliminare definitivamente."
                        )
                    }
                ) from exc
        return Response(status=status.HTTP_204_NO_CONTENT)


class TrashEmptyView(FinanceView):
    def post(self, request):
        profile = self.get_profile(request)
        removed = 0
        for kind in TRASH_PURGE_ORDER:
            for entry in _trash_queryset(profile, kind):
                if kind == "account" and not account_can_be_purged(entry):
                    continue
                if kind == "savings" and not savings_can_be_purged(entry):
                    continue
                if kind == "operation":
                    _purge_investment_operation(entry)
                elif kind == "position":
                    try:
                        _purge_investment_position(entry)
                    except ProtectedError:
                        continue
                else:
                    try:
                        entry.delete()
                    except ProtectedError:
                        continue
                removed += 1
        # Movimenti di investimento rimasti orfani (es. operazione già
        # eliminata in precedenza): non compaiono nel cestino come movimenti,
        # quindi vanno ripuliti qui (BUG-048).
        for movement in Transaction.all_objects.filter(
            profile=profile,
            is_deleted=True,
            kind__in=INVESTMENT_TRANSACTION_KINDS,
        ):
            if not InvestmentOperation.all_objects.filter(
                transaction=movement
            ).exists():
                movement.delete()
                removed += 1
        return Response({"purged": removed})


class MovementDefaultsView(FinanceView):
    """Default del form movimenti (IDEA-017).

    Il conto è quello dell'ultima spesa pagata da conto, non l'ultimo conto
    toccato in assoluto: una spesa dal salvadanaio non deve spostare il
    default. Tutto è calcolato dai movimenti esistenti, senza preferenze da
    mantenere o migrare.
    """

    def get(self, request):
        profile = self.get_profile(request)
        account = last_expense_account(profile)
        if account is not None:
            account = (
                annotate_last_used(
                    Account.objects.filter(pk=account.pk), "account"
                )
                .select_related()
                .first()
            )
        account_balances, savings_balances = balance_totals(profile)
        payload = (
            AccountSerializer(
                account,
                context={
                    "account_balances": account_balances,
                    "savings_balances": savings_balances,
                },
            ).data
            if account is not None
            else None
        )
        return Response({"expense_account": payload})


class SuggestCategoryView(FinanceView):
    """Suggerimento categoria: rete leggera, poi regola storica (IDEA-018).

    La rete si attiva solo con abbastanza esempi e sopra la soglia di
    confidenza; altrimenti il comportamento resta quello di DC-086
    (descrizione → conto → “Altro”). La scelta manuale dell'utente, se
    presente, non viene mai inviata a questo endpoint.
    """

    def get(self, request):
        profile = self.get_profile(request)
        description = (request.query_params.get("description") or "").strip()
        try:
            account_id = int(request.query_params.get("account") or 0) or None
        except (TypeError, ValueError):
            account_id = None
        try:
            amount = Decimal(request.query_params.get("amount") or "")
        except (InvalidOperation, TypeError, ValueError):
            amount = None
        kind = request.query_params.get("kind") or Transaction.Kind.EXPENSE
        base = Transaction.objects.filter(profile=profile).exclude(
            kind__in=[
                Transaction.Kind.TRANSFER,
                *INVESTMENT_TRANSACTION_KINDS,
            ]
        )
        category = None
        source = "default"
        confidence = None
        model_ready = False
        auto_select = False

        if len(description) >= 3:
            prediction = predict_category(
                profile,
                description,
                account_id=account_id,
                amount=amount,
                kind=kind,
            )
            if prediction is not None:
                model_ready = True
                confidence = round(prediction.confidence, 4)
                if prediction.confidence >= CONFIDENCE_THRESHOLD:
                    category = prediction.category
                    source = "ml"
                    auto_select = True

        if category is None:
            match = (
                base.filter(description__icontains=description)
                .exclude(category__isnull=True)
                .values("category")
                .annotate(count=Count("id"))
                .order_by("-count")
                .first()
            )
            if match is not None:
                category = Category.objects.filter(pk=match["category"]).first()
                source = "history"
        if category is None and account_id:
            match = (
                base.filter(lines__account_id=account_id)
                .exclude(category__isnull=True)
                .values("category")
                .annotate(count=Count("id"))
                .order_by("-count")
                .first()
            )
            if match is not None:
                category = Category.objects.filter(pk=match["category"]).first()
                source = "account"
        if category is None:
            category = match_category(profile, "")
        return Response(
            {
                "category": CategorySerializer(category).data,
                "source": source,
                "confidence": confidence,
                "model_ready": model_ready,
                "auto_select": auto_select,
            }
        )


def _get_position(profile: Profile, pk: int) -> InvestmentPosition:
    try:
        return InvestmentPosition.objects.get(pk=pk, profile=profile)
    except InvestmentPosition.DoesNotExist as exc:
        raise ValidationError({"detail": "Posizione non trovata."}) from exc


class _LedgerOperationList:
    """Lista già ordinata compatibile con ``operations.order_by``."""

    def __init__(self, operations):
        self._operations = operations

    def order_by(self, *fields):
        return self._operations


class _LedgerPosition:
    """Posizione con operazioni precaricate per ``recalculate_position``.

    Evita una query per posizione senza duplicare la logica del ledger né
    modificare il servizio degli investimenti.
    """

    def __init__(self, position: InvestmentPosition, operations):
        self._position = position
        self.operations = _LedgerOperationList(operations)

    def __getattr__(self, name):
        return getattr(self._position, name)


def _position_ledgers(positions) -> dict[int, dict]:
    """Calcola i ledger delle posizioni con una sola query sulle operazioni."""
    positions = list(positions)
    if not positions:
        return {}
    grouped: dict[int, list] = defaultdict(list)
    operations = (
        InvestmentOperation.objects.filter(
            position_id__in=[position.pk for position in positions]
        )
        .order_by("position_id", "date", "id")
    )
    for operation in operations:
        grouped[operation.position_id].append(operation)
    return {
        position.pk: recalculate_position(
            _LedgerPosition(position, grouped.get(position.pk, []))
        )
        for position in positions
    }


def _position_ledger(position: InvestmentPosition):
    ledger = recalculate_position(position)
    rows = {row["operation"].pk: row for row in ledger["operations"]}
    return ledger, rows


def _operation_payload(operation: InvestmentOperation):
    _, rows = _position_ledger(operation.position)
    return InvestmentOperationSerializer(
        operation, context={"ledger_rows": rows}
    ).data


def _account_payload(account: Account | None):
    return AccountSerializer(account).data if account is not None else None


def _savings_payload(savings: SavingsAccount | None):
    return (
        SavingsAccountSerializer(savings).data if savings is not None else None
    )


class InvestmentListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        positions = list(profile.investment_positions.all())
        ledgers = {
            position.pk: recalculate_position(position) for position in positions
        }
        return Response(
            {
                "investment_account": _account_payload(profile.investment_account),
                "investment_savings": _savings_payload(profile.investment_savings),
                "summary": InvestmentSummarySerializer(
                    portfolio_summary(profile, ledgers)
                ).data,
                "positions": InvestmentPositionSerializer(
                    positions,
                    many=True,
                    context={"_ledger_cache": ledgers},
                ).data,
            }
        )

    def post(self, request):
        profile = self.get_profile(request)
        serializer = InvestmentPositionCreateSerializer(
            data=request.data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        position = serializer.save()
        return Response(
            InvestmentPositionSerializer(position).data,
            status=status.HTTP_201_CREATED,
        )


class InvestmentDetailView(FinanceView):
    def get_object(self, request, pk: int) -> InvestmentPosition:
        profile = self.get_profile(request)
        return _get_position(profile, pk)

    def get(self, request, pk: int):
        position = self.get_object(request, pk)
        operations = list(
            position.operations.select_related("transaction")
            .prefetch_related(
                Prefetch(
                    "transaction__lines",
                    queryset=Line.objects.filter(
                        role=Line.Role.PRINCIPAL,
                        account__isnull=False,
                    ).select_related("account"),
                )
            )
            .order_by("date", "id")
        )
        ledger = recalculate_position(_LedgerPosition(position, operations))
        rows = {row["operation"].pk: row for row in ledger["operations"]}
        return Response(
            {
                "position": InvestmentPositionSerializer(
                    position, context={"_ledger_cache": {position.pk: ledger}}
                ).data,
                "summary": InvestmentPositionSummarySerializer(ledger).data,
                "operations": InvestmentOperationSerializer(
                    operations, many=True, context={"ledger_rows": rows}
                ).data,
            }
        )

    def patch(self, request, pk: int):
        position = self.get_object(request, pk)
        serializer = InvestmentPositionUpdateSerializer(
            position, data=request.data, partial=True
        )
        serializer.is_valid(raise_exception=True)
        position = serializer.save()
        return Response(InvestmentPositionSerializer(position).data)

    def delete(self, request, pk: int):
        position = self.get_object(request, pk)
        if position.operations.exists():
            return Response(
                {
                    "detail": (
                        "La posizione ha operazioni: elimina prima le operazioni."
                    )
                },
                status=status.HTTP_400_BAD_REQUEST,
            )
        position.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class InvestmentAccountView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        return Response(
            {
                "investment_account": _account_payload(profile.investment_account),
                "investment_savings": _savings_payload(profile.investment_savings),
            }
        )

    def put(self, request):
        profile = self.get_profile(request)
        data = request.data
        if "investment_account" in data and "account" not in data:
            data = {**data, "account": data["investment_account"]}
        serializer = InvestmentAccountSerializer(
            data=data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        savings = serializer.validated_data.get("savings")
        account = serializer.validated_data.get("account")
        if savings is not None:
            profile = set_investment_source(profile, savings=savings)
        else:
            profile = set_investment_source(profile, account=account)
        return Response(
            {
                "investment_account": _account_payload(profile.investment_account),
                "investment_savings": _savings_payload(profile.investment_savings),
            }
        )


class InvestmentOperationCreateView(FinanceView):
    def post(self, request, pk: int):
        profile = self.get_profile(request)
        position = _get_position(profile, pk)
        serializer = InvestmentOperationCreateSerializer(
            data=request.data, context={"position": position}
        )
        serializer.is_valid(raise_exception=True)
        operation = serializer.save()
        return Response(
            _operation_payload(operation), status=status.HTTP_201_CREATED
        )


class InvestmentOperationDetailView(FinanceView):
    def get_object(self, request, pk: int) -> InvestmentOperation:
        profile = self.get_profile(request)
        try:
            return InvestmentOperation.objects.select_related(
                "transaction", "position"
            ).get(pk=pk, profile=profile)
        except InvestmentOperation.DoesNotExist as exc:
            raise ValidationError(
                {"detail": "Operazione non trovata."}
            ) from exc

    def patch(self, request, pk: int):
        operation = self.get_object(request, pk)
        serializer = InvestmentOperationUpdateSerializer(
            operation, data=request.data, partial=True
        )
        serializer.is_valid(raise_exception=True)
        operation = serializer.save()
        return Response(_operation_payload(operation))

    def delete(self, request, pk: int):
        operation = self.get_object(request, pk)
        delete_operation(operation, request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class AutomationListCreateView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        automations = (
            Automation.objects.filter(profile=profile)
            .select_related("savings", "source_account")
            .annotate(
                pending_executions=Count(
                    "executions",
                    filter=Q(
                        executions__status=AutomationExecution.Status.PENDING
                    ),
                )
            )
        )
        return Response(
            {
                "automations": AutomationSerializer(
                    automations, many=True
                ).data
            }
        )

    def post(self, request):
        profile = self.get_profile(request)
        serializer = AutomationWriteSerializer(
            data=request.data, context={"profile": profile}
        )
        serializer.is_valid(raise_exception=True)
        automation = serializer.save()
        automation = Automation.objects.select_related(
            "savings", "source_account"
        ).get(pk=automation.pk)
        return Response(
            AutomationSerializer(automation).data,
            status=status.HTTP_201_CREATED,
        )


class AutomationDetailView(FinanceView):
    def get_object(self, request, pk: int) -> Automation:
        profile = self.get_profile(request)
        try:
            return Automation.objects.select_related(
                "savings", "source_account"
            ).get(pk=pk, profile=profile)
        except Automation.DoesNotExist as exc:
            raise ValidationError({"detail": "Automazione non trovata."}) from exc

    def get(self, request, pk: int):
        return Response(
            AutomationSerializer(self.get_object(request, pk)).data
        )

    def patch(self, request, pk: int):
        automation = self.get_object(request, pk)
        serializer = AutomationWriteSerializer(
            automation,
            data=request.data,
            partial=True,
            context={"profile": automation.profile},
        )
        serializer.is_valid(raise_exception=True)
        serializer.save()
        automation.refresh_from_db()
        return Response(AutomationSerializer(automation).data)

    def delete(self, request, pk: int):
        automation = self.get_object(request, pk)
        with transaction.atomic():
            cancel_open_executions(
                automation, AutomationExecution.FailureCode.RULE_DELETED
            )
            mark_pending_notifications_read(automation)
            automation.soft_delete(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class AutomationRunView(FinanceView):
    def post(self, request, pk: int):
        profile = self.get_profile(request)
        try:
            automation = Automation.objects.get(pk=pk, profile=profile)
        except Automation.DoesNotExist as exc:
            raise ValidationError({"detail": "Automazione non trovata."}) from exc
        outcome = process_automation(automation)
        automation.refresh_from_db()
        return Response(
            {
                "outcome": outcome,
                "automation": AutomationSerializer(automation).data,
            }
        )


class AutomationRunAllView(FinanceView):
    def post(self, request):
        profile = self.get_profile(request)
        outcome = run_for_profile(profile)
        return Response({"outcome": outcome})


class AutomationResolveView(FinanceView):
    def post(self, request, pk: int):
        profile = self.get_profile(request)
        try:
            automation = Automation.objects.get(pk=pk, profile=profile)
        except Automation.DoesNotExist as exc:
            raise ValidationError({"detail": "Automazione non trovata."}) from exc
        if automation.status != Automation.Status.ACTIVE:
            raise ValidationError(
                {
                    "detail": (
                        "Riattiva l'automazione prima di recuperare le "
                        "occorrenze perse."
                    )
                }
            )
        recover = request.data.get("recover")
        if not isinstance(recover, list):
            raise ValidationError(
                {"recover": "Indica la lista delle occorrenze da recuperare."}
            )
        try:
            recover_ids = {int(value) for value in recover}
        except (TypeError, ValueError) as exc:
            raise ValidationError(
                {"recover": "Gli identificatori devono essere numeri."}
            ) from exc

        pending_ids = set(
            automation.executions.filter(
                status=AutomationExecution.Status.PENDING
            ).values_list("id", flat=True)
        )
        unknown = recover_ids - pending_ids
        if unknown:
            raise ValidationError(
                {
                    "recover": (
                        "Alcune occorrenze non sono in attesa: "
                        + ", ".join(str(value) for value in sorted(unknown))
                    )
                }
            )
        outcome = resolve_pending(automation, recover_ids)
        automation.refresh_from_db()
        return Response(
            {
                "outcome": outcome,
                "automation": AutomationSerializer(automation).data,
            }
        )


class AutomationExecutionListView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        queryset = AutomationExecution.objects.filter(profile=profile)
        automation_id = request.query_params.get("automation")
        status_filter = request.query_params.get("status")
        if automation_id:
            try:
                automation_id = int(automation_id)
            except (TypeError, ValueError):
                raise ValidationError(
                    {"automation": "Il parametro automation deve essere un numero."}
                )
            queryset = queryset.filter(automation_ref=automation_id)
        if status_filter:
            queryset = queryset.filter(status=status_filter)
        try:
            limit = min(max(int(request.query_params.get("limit", 100)), 1), 500)
        except (TypeError, ValueError):
            limit = 100
        ordering = (request.query_params.get("ordering") or "").strip().lower()
        if ordering == "desc":
            queryset = queryset.order_by("-scheduled_date", "-id")
        elif ordering == "asc":
            queryset = queryset.order_by("scheduled_date", "id")
        total = queryset.count()
        return Response(
            {
                "executions": AutomationExecutionSerializer(
                    queryset[:limit], many=True
                ).data,
                "count": total,
            }
        )


class NotificationListView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        queryset = Notification.objects.filter(profile=profile)
        if request.query_params.get("unread") in {"1", "true", "yes"}:
            queryset = queryset.filter(read_at__isnull=True)
        unread_count = Notification.objects.filter(
            profile=profile, read_at__isnull=True
        ).count()
        try:
            limit = min(max(int(request.query_params.get("limit", 50)), 1), 200)
        except (TypeError, ValueError):
            limit = 50
        return Response(
            {
                "notifications": NotificationSerializer(
                    queryset[:limit], many=True
                ).data,
                "unread_count": unread_count,
            }
        )


class NotificationReadView(FinanceView):
    def post(self, request):
        profile = self.get_profile(request)
        queryset = Notification.objects.filter(
            profile=profile, read_at__isnull=True
        )
        ids = request.data.get("ids")
        if ids is not None:
            if not isinstance(ids, list):
                raise ValidationError({"ids": "Indica una lista di notifiche."})
            try:
                ids = [int(value) for value in ids]
            except (TypeError, ValueError) as exc:
                raise ValidationError(
                    {"ids": "Gli identificatori devono essere numeri."}
                ) from exc
            queryset = queryset.filter(pk__in=ids)
        queryset.update(read_at=timezone.now())
        unread_count = Notification.objects.filter(
            profile=profile, read_at__isnull=True
        ).count()
        return Response({"unread_count": unread_count})


class SearchView(FinanceView):
    """Ricerca globale per il client nativo (DC-103).

    Cerca in movimenti, conti, salvadanai, investimenti, categorie e tag del
    profilo; ogni gruppo è limitato per non caricare l'intera base.
    """

    def get(self, request):
        profile = self.get_profile(request)
        query = (request.query_params.get("q") or "").strip()
        if len(query) < 2:
            return Response(
                {
                    "query": query,
                    "transactions": [],
                    "accounts": [],
                    "savings": [],
                    "investments": [],
                    "categories": [],
                    "tags": [],
                }
            )
        try:
            limit = min(
                max(int(request.query_params.get("limit", 10) or 10), 1), 50
            )
        except (TypeError, ValueError):
            limit = 10

        transactions = (
            Transaction.objects.filter(profile=profile)
            .filter(
                Q(description__icontains=query)
                | Q(category__name__icontains=query)
                | Q(tags__name__icontains=query)
            )
            .select_related("category", "investment_operation__position")
            .prefetch_related("tags", "lines__account", "lines__savings")
            .distinct()
            .order_by("-date", "-time", "-id")[:limit]
        )
        transaction_rows = list(transactions)
        account_rows = list(
            Account.objects.filter(
                profile=profile, name__icontains=query
            ).order_by("name")[:limit]
        )
        savings_rows = list(
            SavingsAccount.objects.filter(profile=profile, name__icontains=query)
            .select_related("backing_account")
            .order_by("name")[:limit]
        )
        investment_rows = list(
            InvestmentPosition.objects.filter(profile=profile)
            .filter(
                Q(name__icontains=query)
                | Q(identifier__icontains=query)
                | Q(category__icontains=query)
            )
            .order_by("name")[:limit]
        )
        account_ids = [account.pk for account in account_rows]
        savings_ids = [savings.pk for savings in savings_rows]
        account_balances = (
            {
                row["account_id"]: row["total"]
                for row in Line.objects.filter(
                    account_id__in=account_ids,
                    transaction__is_deleted=False,
                )
                .values("account_id")
                .annotate(total=Sum("amount"))
            }
            if account_ids
            else {}
        )
        savings_balances = (
            {
                row["savings_id"]: row["total"]
                for row in Line.objects.filter(
                    savings_id__in=savings_ids,
                    transaction__is_deleted=False,
                )
                .values("savings_id")
                .annotate(total=Sum("amount"))
            }
            if savings_ids
            else {}
        )
        ledgers = _position_ledgers(investment_rows)
        categories = Category.objects.filter(
            profile=profile, name__icontains=query
        ).order_by("-is_default", "name")[:limit]
        tags = Tag.objects.filter(profile=profile, name__icontains=query).order_by(
            "name"
        )[:limit]

        return Response(
            {
                "query": query,
                "transactions": TransactionSerializer(
                    transaction_rows,
                    many=True,
                    context={
                        "automation_names": _automation_context(transaction_rows)
                    },
                ).data,
                "accounts": AccountSerializer(
                    account_rows,
                    many=True,
                    context={"account_balances": account_balances},
                ).data,
                "savings": SavingsAccountSerializer(
                    savings_rows,
                    many=True,
                    context={"savings_balances": savings_balances},
                ).data,
                "investments": InvestmentPositionSerializer(
                    investment_rows,
                    many=True,
                    context={"_ledger_cache": ledgers},
                ).data,
                "categories": CategorySerializer(categories, many=True).data,
                "tags": TagSerializer(tags, many=True).data,
            }
        )


# Serializer hints for the OpenAPI schema (DC-103). The views are plain
# APIViews because they mix multiple serializers; these attributes document the
# main response type without changing runtime behaviour.
ProfileView.serializer_class = ProfileSerializer
DashboardView.serializer_class = DashboardSerializer
AccountListCreateView.serializer_class = AccountSerializer
AccountDetailView.serializer_class = AccountUpdateSerializer
SavingsAccountListCreateView.serializer_class = SavingsAccountSerializer
SavingsAccountDetailView.serializer_class = SavingsAccountUpdateSerializer
TransactionListCreateView.serializer_class = TransactionSerializer
TransactionDetailView.serializer_class = TransactionSerializer
CategoryListCreateView.serializer_class = CategorySerializer
CategoryDetailView.serializer_class = CategorySerializer
TagListCreateView.serializer_class = TagSerializer
TagDetailView.serializer_class = TagSerializer
AutomationListCreateView.serializer_class = AutomationSerializer
AutomationDetailView.serializer_class = AutomationSerializer
AutomationExecutionListView.serializer_class = AutomationExecutionSerializer
NotificationListView.serializer_class = NotificationSerializer
InvestmentListCreateView.serializer_class = InvestmentPositionSerializer
InvestmentDetailView.serializer_class = InvestmentPositionSerializer
InvestmentOperationCreateView.serializer_class = InvestmentOperationSerializer
InvestmentOperationDetailView.serializer_class = InvestmentOperationSerializer
