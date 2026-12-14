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

I test della Fase 6 verificano inoltre che ricerca globale, dettaglio
investimenti, ultimo conto di spesa e cestino non crescano con il numero di
elementi (conteggio query stabile e ledger calcolati una sola volta).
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


class SearchQueryCountTests(FinanceTestBase):
    """BE-CORE-09/BE-INV-07: la ricerca globale non fa N+1 su saldi e ledger."""

    def setUp(self):
        super().setUp()
        self.accounts = []
        for index in range(10):
            account = self.create_account(
                name=f"Alpha Conto {index}", initial="1000.00"
            ).data
            self.accounts.append(account)
            savings = self.create_savings(
                account["id"], name=f"Alpha Salvadanaio {index}"
            ).data
            self.create_transaction(
                {
                    "kind": "transfer",
                    "date": self.today.isoformat(),
                    "amount": "100.00",
                    "from_account": account["id"],
                    "to_savings": savings["id"],
                }
            )
            self.create_position(f"Alpha Posizione {index}")
        beta_account = self.create_account(
            name="Beta Conto", initial="500.00"
        ).data
        self.create_savings(beta_account["id"], name="Beta Salvadanaio")
        self.create_position("Beta Posizione")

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
        callback()
        with CaptureQueriesContext(connection) as captured:
            response = callback()
        return response, len(captured)

    def test_search_batches_balances_backing_accounts_and_ledgers(self):
        small, small_queries = self.count_queries(
            lambda: self.client.get(reverse("finance-search"), {"q": "beta"})
        )
        self.assertEqual(small.status_code, 200)
        self.assertEqual(small.data["accounts"][0]["balance"], "500.00")
        self.assertEqual(small.data["savings"][0]["backing_account_name"], "Beta Conto")

        with mock.patch(
            "finance.views.recalculate_position",
            wraps=investments.recalculate_position,
        ) as recalculate:
            response, queries = self.count_queries(
                lambda: self.client.get(
                    reverse("finance-search"), {"q": "alpha"}
                )
            )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(len(response.data["accounts"]), 10)
        self.assertEqual(
            [item["balance"] for item in response.data["accounts"]],
            ["900.00"] * 10,
        )
        self.assertEqual(len(response.data["savings"]), 10)
        self.assertEqual(
            [item["balance"] for item in response.data["savings"]],
            ["100.00"] * 10,
        )
        self.assertEqual(
            {item["backing_account_name"] for item in response.data["savings"]},
            {f"Alpha Conto {index}" for index in range(10)},
        )
        self.assertEqual(len(response.data["investments"]), 10)
        self.assertEqual(
            {item["quantity"] for item in response.data["investments"]},
            {"10.00000000"},
        )
        self.assertEqual(
            {item["cost"] for item in response.data["investments"]},
            {"1000.00"},
        )
        self.assertEqual(recalculate.call_count, 20)  # warm-up + richiesta
        self.assertLessEqual(queries, small_queries + 1)
        self.assertLessEqual(queries, 20)


class InvestmentDetailQueryCountTests(FinanceTestBase):
    """BE-CORE-10/BE-INV-05: il dettaglio non cresce con le operazioni."""

    def setUp(self):
        super().setUp()
        self.account_row = self.create_account(
            name="Conto Investimenti", initial="100000.00", type_="checking"
        ).data
        response = self.client.put(
            reverse("finance-investment-account"),
            {"account": self.account_row["id"]},
            format="json",
        )
        self.assertEqual(response.status_code, 200)
        position = self.client.post(
            reverse("finance-investments"),
            {
                "name": "ETF Mondo",
                "current_price": "110.00",
                "opening": {
                    "date": self.today.isoformat(),
                    "quantity": "10",
                    "total_cost": "1000.00",
                },
            },
            format="json",
        )
        self.assertEqual(position.status_code, 201, position.data)
        self.position_id = position.data["id"]
        self.add_buy()

    def add_buy(self):
        response = self.client.post(
            reverse("finance-investment-operations", args=[self.position_id]),
            {
                "kind": "buy",
                "date": self.today.isoformat(),
                "quantity": "1",
                "unit_price": "10.00",
                "commission": "0.00",
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def count_detail_queries(self):
        callback = lambda: self.client.get(
            reverse("finance-investment-detail", args=[self.position_id])
        )
        callback()
        with CaptureQueriesContext(connection) as captured:
            response = callback()
        return response, len(captured)

    def test_detail_queries_do_not_grow_with_operations(self):
        small, small_queries = self.count_detail_queries()
        self.assertEqual(small.status_code, 200)
        self.assertEqual(len(small.data["operations"]), 2)
        self.assertEqual(small.data["operations"][1]["account"], self.account_row["id"])
        self.assertEqual(
            small.data["operations"][1]["account_name"], "Conto Investimenti"
        )

        for _ in range(8):
            self.add_buy()
        large, large_queries = self.count_detail_queries()
        self.assertEqual(large.status_code, 200)
        self.assertEqual(len(large.data["operations"]), 10)
        for operation in large.data["operations"][1:]:
            self.assertEqual(operation["account"], self.account_row["id"])
            self.assertEqual(operation["account_name"], "Conto Investimenti")
        self.assertLessEqual(large_queries, small_queries + 1)
        self.assertLessEqual(large_queries, 12)


class LastExpenseAccountQueryTests(FinanceTestBase):
    """BE-CORE-11: ultimo conto di spesa con una sola query."""

    def test_last_expense_account_uses_single_query(self):
        from .services import last_expense_account

        self.client.get(reverse("finance-profile"))
        profile = Profile.objects.get(user=self.user)
        active = Account.objects.create(
            profile=profile, name="Attivo", type=Account.Type.CHECKING
        )
        archived = Account.objects.create(
            profile=profile,
            name="Archiviato",
            type=Account.Type.CHECKING,
            archived=True,
        )
        valid = Transaction.objects.create(
            profile=profile,
            kind=Transaction.Kind.EXPENSE,
            date=self.today,
            amount=Decimal("10.00"),
        )
        Line.objects.create(
            transaction=valid,
            account=active,
            amount=Decimal("-10.00"),
            role=Line.Role.PRINCIPAL,
        )
        for _ in range(30):
            skipped = Transaction.objects.create(
                profile=profile,
                kind=Transaction.Kind.EXPENSE,
                date=self.today,
                amount=Decimal("5.00"),
            )
            Line.objects.create(
                transaction=skipped,
                account=archived,
                amount=Decimal("-5.00"),
                role=Line.Role.PRINCIPAL,
            )
        savings = SavingsAccount.objects.create(
            profile=profile, name="Salvadanaio", backing_account=active
        )
        from_savings = Transaction.objects.create(
            profile=profile,
            kind=Transaction.Kind.EXPENSE,
            date=self.today,
            amount=Decimal("7.00"),
        )
        Line.objects.create(
            transaction=from_savings,
            savings=savings,
            amount=Decimal("-7.00"),
            role=Line.Role.PRINCIPAL,
        )

        with self.assertNumQueries(1):
            account = last_expense_account(profile)
        self.assertEqual(account.pk, active.pk)
        self.assertEqual(last_expense_account(profile, limit=0), None)


class TrashQueryCountTests(FinanceTestBase):
    """BE-CORE-12: il cestino precarica l'autore dell'eliminazione."""

    def test_trash_queries_do_not_grow_with_items(self):
        self.client.get(reverse("finance-profile"))
        profile = Profile.objects.get(user=self.user)

        def trash_queries():
            callback = lambda: self.client.get(reverse("finance-trash"))
            callback()
            with CaptureQueriesContext(connection) as captured:
                response = callback()
            return response, len(captured)

        first = Account.objects.create(profile=profile, name="Eliminato 0")
        first.soft_delete(self.user)
        response, small_queries = trash_queries()
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["count"], 1)
        self.assertEqual(response.data["items"][0]["deleted_by"], self.user.email)

        for index in range(1, 11):
            account = Account.objects.create(
                profile=profile, name=f"Eliminato {index}"
            )
            account.soft_delete(self.user)
        response, large_queries = trash_queries()
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["count"], 11)
        self.assertEqual(
            {item["deleted_by"] for item in response.data["items"]},
            {self.user.email},
        )
        self.assertLessEqual(large_queries, small_queries + 1)
        self.assertLessEqual(large_queries, 12)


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
