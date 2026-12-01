"""Tests for the dashboard series endpoint (DC-087)."""

from datetime import timedelta

from django.urls import reverse
from django.utils import timezone

from .models import Account, Category, Transaction
from .tests import FinanceTestBase


class DashboardSeriesTests(FinanceTestBase):
    def setUp(self):
        super().setUp()
        self.account = self.create_account(initial="1000.00").data

    def get_series(self, **params):
        query = "&".join(f"{key}={value}" for key, value in params.items())
        url = reverse("finance-dashboard-series")
        return self.client.get(f"{url}?{query}" if query else url)

    def test_buckets_track_running_balance(self):
        food = Category.objects.get(profile__user=self.user, name="Alimentari")
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "200.00",
                "account": self.account["id"],
                "category_id": food.id,
            }
        )
        start = self.today.replace(day=1).isoformat()
        response = self.get_series(start=start, end=self.today.isoformat())
        self.assertEqual(response.status_code, 200)
        buckets = response.data["buckets"]
        self.assertTrue(len(buckets) >= 1)
        self.assertEqual(buckets[-1]["saldo"], "800.00")
        self.assertEqual(buckets[-1]["patrimonio"], "800.00")
        for point in buckets:
            self.assertIn("date", point)
            self.assertIn("saldo", point)
            self.assertIn("patrimonio", point)

    def test_by_category_sums_expenses(self):
        food = Category.objects.get(profile__user=self.user, name="Alimentari")
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "200.00",
                "account": self.account["id"],
                "category_id": food.id,
            }
        )
        self.create_transaction(
            {
                "kind": "income",
                "date": self.today.isoformat(),
                "description": "Stipendio",
                "amount": "50.00",
                "account": self.account["id"],
                "category_id": food.id,
            }
        )
        start = self.today.replace(day=1).isoformat()
        response = self.get_series(start=start, end=self.today.isoformat())
        rows = {
            entry["name"]: entry["total"] for entry in response.data["by_category"]
        }
        icons = {
            entry["name"]: entry["icon"] for entry in response.data["by_category"]
        }
        self.assertEqual(rows.get("Alimentari"), "200.00")
        self.assertEqual(icons.get("Alimentari"), "shopping-cart")
        self.assertNotIn("Altro", rows)

    def backdate_account(self, account_id, days):
        """Porta indietro apertura e creazione del conto per i test di periodo."""
        day = self.today - timedelta(days=days)
        Account.objects.filter(pk=account_id).update(
            created_at=timezone.now() - timedelta(days=days)
        )
        Transaction.objects.filter(
            kind=Transaction.Kind.OPENING, lines__account_id=account_id
        ).update(date=day)

    def test_period_after_last_movement_keeps_the_full_balance(self):
        # PERF-002: il periodo parte dopo l'ultimo movimento; i bucket devono
        # comunque riportare il saldo reale accumulato prima di ``start``.
        account = self.account
        savings = self.create_savings(account["id"]).data
        self.backdate_account(account["id"], 40)
        self.create_transaction(
            {
                "kind": "transfer",
                "date": (self.today - timedelta(days=35)).isoformat(),
                "amount": "200.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        start = (self.today - timedelta(days=10)).isoformat()
        response = self.get_series(start=start, end=self.today.isoformat())
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["buckets"])
        self.assertEqual(
            response.data["buckets"][-1]["date"], self.today.isoformat()
        )
        for point in response.data["buckets"]:
            self.assertEqual(point["saldo"], "800.00")
            self.assertEqual(point["patrimonio"], "1000.00")

    def test_movements_before_start_are_included_in_cumulative_totals(self):
        # PERF-002: apertura e versamento precedono ``start``; nel periodo
        # entra solo la spesa, ma il saldo cumulato parte da quello reale.
        account = self.account
        savings = self.create_savings(account["id"]).data
        self.backdate_account(account["id"], 60)
        self.create_transaction(
            {
                "kind": "transfer",
                "date": (self.today - timedelta(days=50)).isoformat(),
                "amount": "200.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.create_transaction(
            {
                "kind": "expense",
                "date": (self.today - timedelta(days=5)).isoformat(),
                "amount": "50.00",
                "account": account["id"],
            }
        )
        start = (self.today - timedelta(days=20)).isoformat()
        response = self.get_series(start=start, end=self.today.isoformat())
        self.assertEqual(response.status_code, 200)
        buckets = response.data["buckets"]
        self.assertEqual(buckets[0]["saldo"], "800.00")
        self.assertEqual(buckets[0]["patrimonio"], "1000.00")
        self.assertEqual(buckets[-1]["saldo"], "750.00")
        self.assertEqual(buckets[-1]["patrimonio"], "950.00")

    def test_investment_cost_changes_are_applied_to_every_bucket(self):
        # PERF-002: le variazioni di costo precalcolate entrano nel patrimonio
        # anche se l'apertura della posizione precede ``start``.
        account = self.account
        self.backdate_account(account["id"], 30)
        self.client.put(
            reverse("finance-investment-account"),
            {"account": account["id"]},
            format="json",
        )
        position = self.client.post(
            reverse("finance-investments"),
            {
                "name": "ETF",
                "current_price": "110.00",
                "opening": {
                    "date": (self.today - timedelta(days=20)).isoformat(),
                    "quantity": "10",
                    "total_amount": "1000.00",
                },
            },
            format="json",
        ).data
        bought = self.client.post(
            reverse("finance-investment-operations", args=[position["id"]]),
            {
                "kind": "buy",
                "date": (self.today - timedelta(days=5)).isoformat(),
                "quantity": "1",
                "total_amount": "100.00",
            },
            format="json",
        )
        self.assertEqual(bought.status_code, 201, bought.data)

        start = (self.today - timedelta(days=10)).isoformat()
        response = self.get_series(start=start, end=self.today.isoformat())
        buckets = response.data["buckets"]
        self.assertEqual(buckets[0]["saldo"], "1000.00")
        self.assertEqual(buckets[0]["patrimonio"], "2000.00")
        self.assertEqual(buckets[-1]["saldo"], "900.00")
        self.assertEqual(buckets[-1]["patrimonio"], "2000.00")

    def test_long_period_uses_weekly_buckets(self):
        response = self.get_series(start="2026-01-01", end="2026-11-05")
        self.assertEqual(response.status_code, 200)
        self.assertLessEqual(len(response.data["buckets"]), 95)

    def test_reversed_period_is_rejected(self):
        response = self.get_series(start="2026-11-05", end="2026-11-01")
        self.assertEqual(response.status_code, 400)
