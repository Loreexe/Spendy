"""Tests for the lightweight per-profile category model (IDEA-018)."""

from decimal import Decimal

from django.urls import reverse

from accounts.models import User
from .category_model import clear_cache
from .models import Account, Category, Line, Profile, Transaction, ensure_default_categories
from .tests import FinanceTestBase


class CategoryModelTests(FinanceTestBase):
    def setUp(self):
        super().setUp()
        self.account = self.create_account(initial="10000.00").data
        self.account_obj = Account.objects.get(pk=self.account["id"])
        self.profile = Profile.objects.get(user=self.user)
        self.categories = ensure_default_categories(self.profile)
        clear_cache()

    def add_expense(self, description, category_name, amount="10.00"):
        value = Decimal(amount)
        transaction = Transaction.objects.create(
            profile=self.profile,
            kind=Transaction.Kind.EXPENSE,
            date=self.today,
            description=description,
            amount=value,
            category=self.categories[category_name],
        )
        Line.objects.create(
            transaction=transaction,
            account=self.account_obj,
            amount=-value,
            role=Line.Role.PRINCIPAL,
        )
        return transaction

    def seed_history(self):
        for index in range(12):
            self.add_expense(f"Supermercato Esselunga {index}", "Alimentari")
            self.add_expense(f"Benzina Eni {index}", "Trasporti")
            self.add_expense(f"Farmacia comunale {index}", "Salute")

    def suggest(self, description, **params):
        query = f"?description={description}"
        for key, value in params.items():
            query += f"&{key}={value}"
        return self.client.get(reverse("finance-suggest-category") + query)

    def test_model_is_ready_and_predicts_with_enough_history(self):
        self.seed_history()
        response = self.suggest("supermercato")
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["model_ready"])
        self.assertTrue(response.data["auto_select"])
        self.assertEqual(response.data["source"], "ml")
        self.assertEqual(response.data["category"]["name"], "Alimentari")
        self.assertIsNotNone(response.data["confidence"])

    def test_model_does_not_use_altro_as_a_class(self):
        for index in range(40):
            self.add_expense(f"Spesa generica {index}", "Altro")
        response = self.suggest("spesa generica")
        self.assertEqual(response.status_code, 200)
        self.assertFalse(response.data["model_ready"])
        self.assertEqual(response.data["source"], "history")
        self.assertEqual(response.data["category"]["name"], "Altro")

    def test_model_is_isolated_per_profile(self):
        self.seed_history()
        other = User.objects.create_user(
            email="modello@example.com",
            password="Spendy-Fondamenta-2026",
            status=User.Status.ACTIVE,
        )
        self.client.force_authenticate(user=other)
        response = self.suggest("supermercato")
        self.assertEqual(response.status_code, 200)
        self.assertFalse(response.data["model_ready"])
        self.assertEqual(response.data["source"], "default")

    def test_model_never_breaks_the_rule_based_fallback(self):
        # Pochi esempi: la rete non è pronta, ma il suggerimento storico resta.
        self.add_expense("Supermercato Esselunga", "Alimentari")
        response = self.suggest("esselunga")
        self.assertEqual(response.status_code, 200)
        self.assertFalse(response.data["model_ready"])
        self.assertEqual(response.data["source"], "history")
        self.assertEqual(response.data["category"]["name"], "Alimentari")

    def test_cache_is_cleared_per_profile(self):
        self.seed_history()
        first = self.suggest("supermercato")
        self.assertTrue(first.data["model_ready"])
        # Aggiungere una categoria non deve lasciare in cache classi vecchie.
        Category.objects.create(profile=self.profile, name="Viaggi", icon="plane")
        second = self.suggest("supermercato")
        self.assertEqual(second.status_code, 200)
        self.assertTrue(second.data["model_ready"])
