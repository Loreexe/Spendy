"""Tests for last-used ordering and the default expense account (IDEA-017/019)."""

from datetime import timedelta

from django.urls import reverse
from django.utils import timezone

from accounts.models import User
from .models import Transaction
from .tests import FinanceTestBase


class LastUsedTests(FinanceTestBase):
    def setUp(self):
        super().setUp()
        self.account_a = self.create_account(name="Alfa", initial="1000.00").data
        self.account_b = self.create_account(name="Beta", initial="1000.00").data
        self.savings_b = self.create_savings(
            self.account_b["id"], name="Salvadanaio Beta"
        ).data
        self.savings_unused = self.create_savings(
            self.account_a["id"], name="Salvadanaio Mai Usato"
        ).data
        # Le aperture non devono decidere l'ordine: le spostiamo indietro.
        Transaction.objects.filter(kind=Transaction.Kind.OPENING).update(
            created_at=timezone.now() - timedelta(days=30)
        )

    def set_created_at(self, transaction_id, days_ago):
        Transaction.objects.filter(pk=transaction_id).update(
            created_at=timezone.now() - timedelta(days=days_ago)
        )

    def create_expense(self, account_id, description="Spesa", amount="10.00"):
        response = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": description,
                "amount": amount,
                "account": account_id,
            }
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def test_accounts_are_ordered_by_last_used(self):
        expense_a = self.create_expense(self.account_a["id"], "Vecchia")
        self.set_created_at(expense_a["id"], 5)
        expense_b = self.create_expense(self.account_b["id"], "Recente")
        self.set_created_at(expense_b["id"], 1)

        response = self.client.get(reverse("finance-accounts"))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(
            [item["name"] for item in response.data["accounts"]],
            ["Beta", "Alfa"],
        )
        self.assertIsNotNone(response.data["accounts"][0]["last_used_at"])
        self.assertIsNotNone(response.data["accounts"][1]["last_used_at"])

    def test_never_used_items_come_after_used_ones(self):
        unused = self.create_account(name="Mai Usato", initial="0.00").data
        expense_a = self.create_expense(self.account_a["id"])
        self.set_created_at(expense_a["id"], 2)
        transfer = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "50.00",
                "from_account": self.account_b["id"],
                "to_savings": self.savings_b["id"],
            }
        )
        self.set_created_at(transfer.data["id"], 1)

        accounts = self.client.get(reverse("finance-accounts")).data["accounts"]
        self.assertEqual(
            [item["name"] for item in accounts],
            ["Beta", "Alfa", "Mai Usato"],
        )
        self.assertIsNotNone(accounts[0]["last_used_at"])
        self.assertIsNotNone(accounts[1]["last_used_at"])
        self.assertIsNone(accounts[2]["last_used_at"])
        self.assertEqual(accounts[2]["id"], unused["id"])

        savings = self.client.get(reverse("finance-savings")).data["savings"]
        self.assertEqual(
            [item["name"] for item in savings],
            ["Salvadanaio Beta", "Salvadanaio Mai Usato"],
        )
        self.assertIsNotNone(savings[0]["last_used_at"])
        self.assertIsNone(savings[1]["last_used_at"])

    def test_archived_accounts_are_last(self):
        expense_a = self.create_expense(self.account_a["id"])
        self.set_created_at(expense_a["id"], 1)
        self.client.patch(
            reverse("finance-account-detail", args=[self.account_a["id"]]),
            {"archived": True},
            format="json",
        )
        accounts = self.client.get(reverse("finance-accounts")).data["accounts"]
        self.assertEqual([item["name"] for item in accounts], ["Beta", "Alfa"])
        self.assertFalse(accounts[0]["archived"])
        self.assertTrue(accounts[1]["archived"])

    def test_movement_defaults_returns_last_expense_account(self):
        self.create_expense(self.account_a["id"], "Mercato")
        self.create_expense(self.account_b["id"], "Farmacia")

        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertEqual(response.status_code, 200)
        self.assertIsNotNone(response.data["expense_account"])
        self.assertEqual(response.data["expense_account"]["id"], self.account_b["id"])

    def test_movement_defaults_is_null_without_expenses(self):
        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertEqual(response.status_code, 200)
        self.assertIsNone(response.data["expense_account"])

    def test_movement_defaults_ignores_savings_expenses(self):
        self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "100.00",
                "from_account": self.account_b["id"],
                "to_savings": self.savings_b["id"],
            }
        )
        self.create_expense(self.account_a["id"], "Spesa da conto")
        savings_expense = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa da salvadanaio",
                "amount": "30.00",
                "savings": self.savings_b["id"],
            }
        )
        self.assertEqual(savings_expense.status_code, 201, savings_expense.data)

        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertEqual(response.data["expense_account"]["id"], self.account_a["id"])

    def test_movement_defaults_skips_archived_account(self):
        self.create_expense(self.account_a["id"], "Prima")
        self.create_expense(self.account_b["id"], "Ultima")
        self.client.patch(
            reverse("finance-account-detail", args=[self.account_b["id"]]),
            {"archived": True},
            format="json",
        )
        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertEqual(response.data["expense_account"]["id"], self.account_a["id"])

    def test_movement_defaults_skips_deleted_expense(self):
        self.create_expense(self.account_a["id"], "Prima")
        last = self.create_expense(self.account_b["id"], "Ultima")
        self.client.delete(
            reverse("finance-transaction-detail", args=[last["id"]])
        )
        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertEqual(response.data["expense_account"]["id"], self.account_a["id"])

    def test_movement_defaults_does_not_leak_across_profiles(self):
        other = User.objects.create_user(
            email="altro@example.com",
            password="Spendy-Fondamenta-2026",
            status=User.Status.ACTIVE,
        )
        self.client.force_authenticate(user=other)
        other_account = self.create_account(name="Altro conto", initial="100.00").data
        self.create_expense(other_account["id"], "Spesa altrui")

        self.client.force_authenticate(user=self.user)
        response = self.client.get(reverse("finance-movement-defaults"))
        self.assertIsNone(response.data["expense_account"])
