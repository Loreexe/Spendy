"""Tests for the selectable account color (DC-128 revision 3)."""

from django.urls import reverse

from .models import Account
from .tests import FinanceTestBase


class AccountColorTests(FinanceTestBase):
    def create(self, name="Conto", type_="cash", color=None):
        payload = {"name": name, "type": type_, "initial_balance": "0.00"}
        if color is not None:
            payload["color"] = color
        return self.client.post(reverse("finance-accounts"), payload, format="json")

    def test_cash_defaults_to_clay_and_card_to_green(self):
        cash = self.create(type_="cash")
        card = self.create(name="Carta", type_="card")
        self.assertEqual(cash.status_code, 201, cash.data)
        self.assertEqual(card.status_code, 201, card.data)
        self.assertEqual(cash.data["color"], "clay")
        self.assertEqual(card.data["color"], "green")

    def test_created_color_is_stored_and_exposed(self):
        response = self.create(name="Carta blu", type_="card", color="blue")
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["color"], "blue")
        accounts = self.client.get(reverse("finance-accounts")).data["accounts"]
        stored = next(item for item in accounts if item["id"] == response.data["id"])
        self.assertEqual(stored["color"], "blue")

    def test_cash_accepts_forest(self):
        response = self.create(name="Portafoglio", type_="cash", color="forest")
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["color"], "forest")

    def test_color_must_match_type(self):
        response = self.create(name="Carta verde", type_="card", color="clay")
        self.assertEqual(response.status_code, 400, response.data)
        self.assertIn("color", response.data)

    def test_update_changes_color(self):
        account = self.create(name="Carta", type_="card").data
        response = self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {"color": "plum"},
            format="json",
        )
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual(response.data["color"], "plum")
        self.assertEqual(
            Account.objects.get(pk=account["id"]).color,
            "plum",
        )

    def test_type_change_resets_incompatible_color(self):
        account = self.create(name="Contanti", type_="cash").data
        response = self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {"type": "card"},
            format="json",
        )
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual(response.data["color"], "green")
