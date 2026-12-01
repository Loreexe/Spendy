"""Test di conteggio query per gli endpoint finance (PERF-001…005).

Le soglie fissano il numero massimo di query, non i tempi. Valori misurati
prima/dopo l'intervento sugli stessi dati di prova:

========================  =====  ====  ======
Endpoint                  prima  dopo  soglia
========================  =====  ====  ======
dashboard                 111    51    55
dashboard series           71    11    35
lista movimenti (10 aut.)  27     8    13
lista automazioni (10)     12     2     6
========================  =====  ====  ======

Le soglie valgono almeno il 50% di riduzione rispetto al numero iniziale.
"""

from datetime import timedelta
from decimal import Decimal
from unittest import mock

from django.db import connection
from django.test.utils import CaptureQueriesContext
from django.urls import reverse
from django.utils import timezone

from . import investments
from .models import (
    Account,
    Automation,
    AutomationExecution,
    Line,
    Profile,
    SavingsAccount,
    Transaction,
)
from .tests import FinanceTestBase


class QueryCountTests(FinanceTestBase):
    """Conta le query degli endpoint su un profilo con dati rappresentativi."""

    def setUp(self):
        super().setUp()
        self.account_rows = [
            self.create_account(name=f"Conto {index}", initial="1000.00").data
            for index in range(10)
        ]
        self.savings_rows = [
            self.create_savings(
                self.account_rows[index]["id"], name=f"Salvadanaio {index}"
            ).data
            for index in range(10)
        ]
        for index, savings in enumerate(self.savings_rows):
            self.create_transaction(
                {
                    "kind": "transfer",
                    "date": self.today.isoformat(),
                    "amount": "100.00",
                    "from_account": self.account_rows[index]["id"],
                    "to_savings": savings["id"],
                }
            )
        self.create_position("ETF Mondo")
        self.create_position("Azione")

    def create_position(self, name):
        response = self.client.post(
            reverse("finance-investments"),
            {
                "name": name,
                "current_price": "110.00",
                "opening": {
                    "date": self.today.isoformat(),
                    "quantity": "10",
                    "total_amount": "1000.00",
                },
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def count_queries(self, callback):
        callback()  # warm-up: profilo, categorie e cache preliminari
        with CaptureQueriesContext(connection) as captured:
            response = callback()
        return response, len(captured)

    def test_dashboard_balance_queries_are_batched(self):
        # PERF-001: saldi di 10 conti e 10 salvadanai con due sole query.
        response, queries = self.count_queries(
            lambda: self.client.get(reverse("finance-dashboard"))
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["total_balance"], "9000.00")
        self.assertEqual(response.data["total_savings"], "1000.00")
        self.assertEqual(
            [item["balance"] for item in response.data["accounts"]],
            ["900.00"] * 10,
        )
        self.assertEqual(
            [item["balance"] for item in response.data["savings"]],
            ["100.00"] * 10,
        )
        self.assertLessEqual(queries, 55)

    def test_series_uses_one_pass_over_daily_totals(self):
        # PERF-002: 31 bucket senza un aggregato per bucket.
        start_day = self.today - timedelta(days=30)
        Account.objects.update(created_at=timezone.now() - timedelta(days=30))
        Transaction.objects.filter(kind=Transaction.Kind.OPENING).update(
            date=start_day
        )
        response, queries = self.count_queries(
            lambda: self.client.get(
                reverse("finance-dashboard-series"),
                {"start": start_day.isoformat(), "end": self.today.isoformat()},
            )
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(len(response.data["buckets"]), 31)
        self.assertEqual(response.data["buckets"][-1]["saldo"], "9000.00")
        self.assertLessEqual(queries, 35)

    def make_automations(self, count, *, create_executions=False):
        account = Account.objects.get(pk=self.account_rows[0]["id"])
        savings = SavingsAccount.objects.get(pk=self.savings_rows[0]["id"])
        profile = Profile.objects.get(user=self.user)
        automations = [
            Automation.objects.create(
                profile=profile,
                kind=Automation.Kind.TRANSFER,
                savings=savings,
                source_account=account,
                amount=Decimal("10.00"),
                next_run_on=self.today,
            )
            for _ in range(count)
        ]
        if create_executions:
            for automation in automations:
                AutomationExecution.objects.create(
                    automation=automation,
                    automation_ref=automation.pk,
                    automation_name=f"Versamento {automation.pk}",
                    kind=Automation.Kind.TRANSFER,
                    profile=profile,
                    scheduled_date=self.today,
                    amount=Decimal("10.00"),
                    source_account=account,
                    savings=savings,
                )
        return automations

    def test_transaction_list_resolves_automation_names_once(self):
        # PERF-003: prima 2 query per movimento (automazione + salvadanaio).
        account = Account.objects.get(pk=self.account_rows[0]["id"])
        savings = SavingsAccount.objects.get(pk=self.savings_rows[0]["id"])
        profile = Profile.objects.get(user=self.user)
        automation = self.make_automations(1)[0]
        for _ in range(10):
            movement = Transaction.objects.create(
                profile=profile,
                automation=automation,
                kind=Transaction.Kind.TRANSFER,
                date=self.today,
                amount=Decimal("10.00"),
            )
            Line.objects.create(
                transaction=movement,
                account=account,
                amount=Decimal("-10.00"),
                role=Line.Role.TRANSFER_OUT,
            )
            Line.objects.create(
                transaction=movement,
                savings=savings,
                amount=Decimal("10.00"),
                role=Line.Role.TRANSFER_IN,
            )
        response, queries = self.count_queries(
            lambda: self.client.get(reverse("finance-transactions"))
        )
        self.assertEqual(response.status_code, 200)
        automated = [
            item
            for item in response.data["transactions"]
            if item["automation_name"] is not None
        ]
        self.assertEqual(len(automated), 10)
        self.assertEqual(
            {item["automation_name"] for item in automated},
            {savings.name},
        )
        self.assertLessEqual(queries, 13)

    def test_automation_list_pending_count_is_annotated(self):
        # PERF-004: prima una query per automazione, ora una sola annotazione.
        automations = self.make_automations(10, create_executions=True)
        response, queries = self.count_queries(
            lambda: self.client.get(reverse("finance-automations"))
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(len(response.data["automations"]), len(automations))
        self.assertEqual(
            [item["pending_count"] for item in response.data["automations"]],
            [1] * 10,
        )
        self.assertLessEqual(queries, 6)


class LedgerCacheTests(FinanceTestBase):
    """PERF-005: il ledger di ogni posizione si calcola una volta sola."""

    def create_position(self, name):
        response = self.client.post(
            reverse("finance-investments"),
            {
                "name": name,
                "current_price": "110.00",
                "opening": {
                    "date": self.today.isoformat(),
                    "quantity": "10",
                    "total_amount": "1000.00",
                },
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def test_dashboard_recalculates_each_position_once(self):
        for name in ("ETF Mondo", "Azione", "Obbligazione"):
            self.create_position(name)
        with mock.patch(
            "finance.views.recalculate_position",
            wraps=investments.recalculate_position,
        ) as recalculate:
            response = self.client.get(reverse("finance-dashboard"))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(recalculate.call_count, 3)

    def test_investment_list_recalculates_each_position_once(self):
        for name in ("ETF Mondo", "Azione", "Obbligazione"):
            self.create_position(name)
        with mock.patch(
            "finance.views.recalculate_position",
            wraps=investments.recalculate_position,
        ) as recalculate:
            response = self.client.get(reverse("finance-investments"))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(len(response.data["positions"]), 3)
        self.assertEqual(recalculate.call_count, 3)
