"""Regressioni e conteggi query della Fase 6 (prestazioni core)."""

from unittest import mock

from django.urls import reverse

from .models import InvestmentOperation, Tag
from .serializers import InvestmentOperationSerializer
from .tests import FinanceTestBase


class OperationSerializerQueryTests(FinanceTestBase):
    """BE-CORE-10: la riga principale non viene interrogata due volte."""

    def test_principal_line_is_queried_once_without_prefetch(self):
        account = self.create_account(
            name="Conto", initial="1000.00", type_="checking"
        ).data
        self.client.put(
            reverse("finance-investment-account"),
            {"account": account["id"]},
            format="json",
        )
        position = self.client.post(
            reverse("finance-investments"),
            {
                "name": "ETF Mondo",
                "opening": {
                    "date": self.today.isoformat(),
                    "quantity": "1",
                    "total_cost": "100.00",
                },
            },
            format="json",
        ).data
        buy = self.client.post(
            reverse("finance-investment-operations", args=[position["id"]]),
            {
                "kind": "buy",
                "date": self.today.isoformat(),
                "quantity": "1",
                "unit_price": "10.00",
            },
            format="json",
        ).data
        operation = InvestmentOperation.objects.select_related(
            "transaction", "position"
        ).get(pk=buy["id"])
        original = InvestmentOperationSerializer._principal_line
        with mock.patch.object(
            InvestmentOperationSerializer,
            "_principal_line",
            autospec=True,
            side_effect=original,
        ) as principal_line:
            with self.assertNumQueries(2):
                data = InvestmentOperationSerializer(operation).data
        self.assertEqual(principal_line.call_count, 1)
        self.assertEqual(data["account"], account["id"])
        self.assertEqual(data["account_name"], "Conto")


class TagCreateRestoreTests(FinanceTestBase):
    """Creare un tag con nome di uno nel cestino lo ripristina."""

    def test_tag_create_restores_trashed_tag_without_duplicates(self):
        created = self.client.post(
            reverse("finance-tags"), {"name": "casa"}, format="json"
        )
        self.assertEqual(created.status_code, 201)
        tag_id = created.data["id"]
        deleted = self.client.delete(
            reverse("finance-tag-detail", args=[tag_id])
        )
        self.assertEqual(deleted.status_code, 204)

        restored = self.client.post(
            reverse("finance-tags"), {"name": "casa"}, format="json"
        )
        self.assertEqual(restored.status_code, 201)
        self.assertEqual(restored.data["id"], tag_id)
        rows = Tag.all_objects.filter(
            profile__user=self.user, name="casa"
        )
        self.assertEqual(rows.count(), 1)
        tag = rows.get()
        self.assertFalse(tag.is_deleted)
        self.assertIsNone(tag.deleted_at)
        self.assertIsNone(tag.deleted_by_id)
        listed = self.client.get(reverse("finance-tags"))
        self.assertEqual([item["name"] for item in listed.data], ["casa"])
        trash = self.client.get(reverse("finance-trash"), {"type": "tag"})
        self.assertEqual(trash.data["count"], 0)
