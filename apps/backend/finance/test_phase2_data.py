"""Phase 2 regressions: archive validations and import performance."""
from datetime import timedelta
from types import SimpleNamespace
from unittest.mock import patch

from django.db import connection
from django.test.utils import CaptureQueriesContext
from django.urls import reverse

from .models import Profile, Transaction
from .services import lock_container_rows
from .tests import FinanceTestBase


class ImportPerformanceTests(FinanceTestBase):
    def setUp(self):
        super().setUp()
        self.accounts = [
            self.create_account(name=f"Conto {index}", initial="1000.00").data
            for index in range(4)
        ]

    def _rows(self, accounts, count):
        base = self.today + timedelta(days=1)
        rows = []
        for index in range(count):
            day = (base + timedelta(days=index // 10)).isoformat()
            rows.append(
                {
                    "date": day,
                    "description": f"Spesa {index}",
                    "category": "spesa",
                    "account": accounts[index % len(accounts)],
                    "amount": "5.00",
                    "time": "12:00",
                }
            )
        return rows

    def _count(self, callback):
        with CaptureQueriesContext(connection) as captured:
            response = callback()
        return response, len(captured)

    def test_analyze_query_count_does_not_grow_with_rows(self):
        accounts = [item["name"] for item in self.accounts] + ["Nuovo conto"]
        rows = self._rows(accounts, 60)
        # Il nuovo conto parte con la sua riga di apertura negativa.
        rows[4]["amount"] = "-100.00"
        rows[4]["description"] = "Saldo iniziale"
        response, queries = self._count(
            lambda: self.client.post(
                reverse("finance-import-analyze"),
                {"rows": rows},
                format="json",
            )
        )
        self.assertEqual(response.status_code, 200, response.data)
        self.assertTrue(response.data["summary"]["can_confirm"])
        self.assertEqual(response.data["summary"]["rows_ok"], 60)
        self.assertLessEqual(queries, 10)

    def test_confirm_bulk_create_and_query_count(self):
        accounts = [item["name"] for item in self.accounts]
        rows = self._rows(accounts, 30)
        response, queries = self._count(
            lambda: self.client.post(
                reverse("finance-import-confirm"),
                {"rows": rows},
                format="json",
            )
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["created_transactions"], 30)
        self.assertLessEqual(queries, 25)

        transactions = Transaction.objects.filter(
            profile=Profile.objects.get(user=self.user), description__startswith="Spesa "
        )
        self.assertEqual(transactions.count(), 30)
        self.assertEqual(
            len({transaction.uuid for transaction in transactions}), 30
        )
        for transaction in transactions:
            self.assertIsNotNone(transaction.created_at)
            self.assertIsNotNone(transaction.updated_at)
            self.assertEqual(transaction.time.isoformat(), "12:00:00")
            self.assertEqual(transaction.lines.count(), 1)

    def test_confirm_maps_categories_without_per_row_matching(self):
        category = self.client.post(
            reverse("finance-categories"),
            {"name": "Viaggi", "icon": "plane"},
            format="json",
        ).data
        account = self.accounts[0]
        day = (self.today + timedelta(days=2)).isoformat()
        rows = [
            {
                "date": day,
                "description": "Treno",
                "category": "viaggi",
                "account": account["name"],
                "amount": "40.00",
                "time": "08:00",
            },
            {
                "date": day,
                "description": "Varie",
                "category": "inesistente",
                "account": account["name"],
                "amount": "10.00",
                "time": "09:00",
            },
        ]
        response = self.client.post(
            reverse("finance-import-confirm"),
            {"rows": rows},
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        profile = Profile.objects.get(user=self.user)
        treno = Transaction.objects.get(profile=profile, description="Treno")
        varie = Transaction.objects.get(profile=profile, description="Varie")
        self.assertEqual(treno.category_id, category["id"])
        self.assertEqual(varie.category.name, "Altro")
        self.assertIsNotNone(treno.uuid)
        self.assertNotEqual(treno.uuid, varie.uuid)

    def test_confirm_locks_only_target_accounts(self):
        other = self.accounts[1]
        rows = self._rows([self.accounts[0]["name"]], 2)
        with patch(
            "finance.imports.lock_container_rows",
            wraps=lock_container_rows,
        ) as lock:
            response = self.client.post(
                reverse("finance-import-confirm"),
                {"rows": rows},
                format="json",
            )
        self.assertEqual(response.status_code, 201, response.data)
        locked = lock.call_args.kwargs["accounts"]
        self.assertEqual([account.name for account in locked], [self.accounts[0]["name"]])
        self.assertNotIn(other["name"], [account.name for account in locked])

    def test_confirm_preserves_ai_tag_during_mcp_requests(self):
        rows = self._rows([self.accounts[0]["name"]], 2)
        token = SimpleNamespace(user_id=self.user.id)
        with patch("accounts.mcp_context.current_mcp_token", return_value=token):
            result = self.client.post(
                reverse("finance-import-confirm"),
                {"rows": rows},
                format="json",
            )
        self.assertEqual(result.status_code, 201, result.data)
        imported = Transaction.objects.filter(
            profile=Profile.objects.get(user=self.user),
            description__startswith="Spesa ",
        )
        self.assertEqual(imported.count(), 2)
        for transaction in imported:
            self.assertIn("AI", list(transaction.tags.values_list("name", flat=True)))
