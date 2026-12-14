"""CSV export of the register (DC-072).

The file uses the same columns and sign convention as the import, so it can be
opened in a spreadsheet and re-imported where the model allows it. Transfers
and savings movements are exported as one row per container side, including
the savings side named after the savings container (BUG-061); the CSV import
resolves those names back to the profile's savings accounts.
"""
import csv
import io
from datetime import date

from django.http import HttpResponse
from django.utils import timezone

from rest_framework.exceptions import ValidationError

from .csv_safety import sanitize_csv_text
from .models import ZERO, Transaction
from .views import FinanceView

HEADER = ("data", "descrizione", "categoria", "conto", "importo", "ora")


def _parse_date(value: str | None) -> date | None:
    if not value:
        return None
    try:
        return date.fromisoformat(value)
    except ValueError:
        return None


def _amount(value) -> str:
    return f"{value:.2f}".replace(".", ",")


class ExportTransactionsView(FinanceView):
    def get(self, request):
        profile = self.get_profile(request)
        queryset = (
            Transaction.objects.filter(profile=profile)
            .select_related("category", "investment_operation__position")
            .prefetch_related("lines__account", "lines__savings")
            .order_by("date", "time", "id")
        )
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

        account_id = _int_param("account")
        savings_id = _int_param("savings")
        if account_id is not None:
            queryset = queryset.filter(lines__account_id=account_id)
        if savings_id is not None:
            queryset = queryset.filter(lines__savings_id=savings_id)
        category_id = _int_param("category")
        if category_id is not None:
            queryset = queryset.filter(category_id=category_id)
        tag = (request.query_params.get("tag") or "").strip()
        if tag:
            queryset = queryset.filter(tags__name=tag)
        start = _parse_date(request.query_params.get("start"))
        end = _parse_date(request.query_params.get("end"))
        if start is not None:
            queryset = queryset.filter(date__gte=start)
        if end is not None:
            queryset = queryset.filter(date__lte=end)
        if account_id or savings_id or category_id or tag:
            queryset = queryset.distinct()

        buffer = io.StringIO()
        writer = csv.writer(buffer, delimiter=";", lineterminator="\r\n")
        writer.writerow(HEADER)
        for operation in queryset:
            per_account: dict[int, object] = {}
            names: dict[int, str] = {}
            per_savings: dict[int, object] = {}
            savings_names: dict[int, str] = {}
            for line in operation.lines.all():
                if line.account_id is not None:
                    per_account[line.account_id] = (
                        per_account.get(line.account_id, ZERO) + line.amount
                    )
                    names[line.account_id] = line.account.name
                if line.savings_id is not None:
                    per_savings[line.savings_id] = (
                        per_savings.get(line.savings_id, ZERO) + line.amount
                    )
                    savings_names[line.savings_id] = line.savings.name
            category = (
                operation.category.name
                if operation.category_id
                else operation.get_kind_display()
            )
            description = operation.description or operation.get_kind_display()
            for account_pk, net in per_account.items():
                if net == ZERO:
                    continue
                writer.writerow(
                    [
                        operation.date.strftime("%d-%m-%Y"),
                        sanitize_csv_text(description),
                        sanitize_csv_text(category),
                        sanitize_csv_text(names[account_pk]),
                        _amount(-net),
                        operation.time.strftime("%H:%M"),
                    ]
                )
            # BUG-061: savings movements (e.g. an expense paid entirely
            # from a savings container, whose account lines net to zero)
            # are exported on their own side too, named by the container.
            for savings_pk, net in per_savings.items():
                if net == ZERO:
                    continue
                writer.writerow(
                    [
                        operation.date.strftime("%d-%m-%Y"),
                        sanitize_csv_text(description),
                        sanitize_csv_text(category),
                        sanitize_csv_text(savings_names[savings_pk]),
                        _amount(-net),
                        operation.time.strftime("%H:%M"),
                    ]
                )

        content = b"\xef\xbb\xbf" + buffer.getvalue().encode("utf-8")
        response = HttpResponse(content, content_type="text/csv; charset=utf-8")
        filename = f"spendy-movimenti-{timezone.localdate().isoformat()}.csv"
        response["Content-Disposition"] = f'attachment; filename="{filename}"'
        return response
