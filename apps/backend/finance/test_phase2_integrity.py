"""Regression tests for Fase 2 finance core integrity fixes."""

from datetime import timedelta
from decimal import Decimal
from unittest import mock

from django.urls import reverse
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from . import views as finance_views
from .models import (
    Account,
    Automation,
    Category,
    IdempotencyRecord,
    InvestmentOperation,
    InvestmentPosition,
    Profile,
    SavingsAccount,
    Transaction,
    ensure_default_categories,
    match_category,
)
from .serializers import TransactionWriteSerializer, VersionConflict
from .tests import FinanceTestBase

D = Decimal


class TransactionPatchValidationTests(FinanceTestBase):
    def test_income_moved_to_another_account_cannot_make_old_account_negative(self):
        old_account = self.create_account(name="Vecchio", initial="0.00").data
        new_account = self.create_account(name="Nuovo", initial="0.00").data
        income = self.create_transaction(
            {
                "kind": "income",
                "date": self.today.isoformat(),
                "description": "Entrata",
                "amount": "100.00",
                "account": old_account["id"],
            }
        ).data
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "100.00",
                "account": old_account["id"],
            }
        )
        self.assertEqual(
            Account.objects.get(pk=old_account["id"]).balance, D("0.00")
        )
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[income["id"]]),
            {
                "kind": "income",
                "date": self.today.isoformat(),
                "description": "Entrata",
                "amount": "100.00",
                "account": new_account["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.data["code"][0], "insufficient_account_balance")
        self.assertEqual(
            Account.objects.get(pk=old_account["id"]).balance, D("0.00")
        )
        self.assertEqual(
            Account.objects.get(pk=new_account["id"]).balance, D("0.00")
        )
        self.assertEqual(
            Transaction.objects.get(pk=income["id"]).lines.get().account_id,
            old_account["id"],
        )

    def test_transfer_destination_change_cannot_make_old_destination_negative(self):
        source = self.create_account(name="Sorgente", initial="100.00").data
        old_destination = self.create_account(
            name="Vecchia destinazione", initial="0.00"
        ).data
        new_destination = self.create_account(
            name="Nuova destinazione", initial="0.00"
        ).data
        transfer = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Giroconto",
                "amount": "100.00",
                "from_account": source["id"],
                "to_account": old_destination["id"],
            }
        ).data
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa destinazione",
                "amount": "100.00",
                "account": old_destination["id"],
            }
        )
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[transfer["id"]]),
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Giroconto",
                "amount": "100.00",
                "from_account": source["id"],
                "to_account": new_destination["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            Account.objects.get(pk=old_destination["id"]).balance, D("0.00")
        )
        self.assertEqual(
            Account.objects.get(pk=new_destination["id"]).balance, D("0.00")
        )
        self.assertIn(
            old_destination["id"],
            set(
                Transaction.objects.get(pk=transfer["id"])
                .lines.filter(account__isnull=False)
                .values_list("account_id", flat=True)
            ),
        )

    def test_transfer_moved_away_from_savings_cannot_make_old_savings_negative(self):
        account = self.create_account(name="Conto", initial="200.00").data
        old_savings = self.create_savings(
            account["id"], name="Vecchio salvadanaio"
        ).data
        new_savings = self.create_savings(
            account["id"], name="Nuovo salvadanaio"
        ).data
        transfer = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "100.00",
                "from_account": account["id"],
                "to_savings": old_savings["id"],
            }
        ).data
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa dal salvadanaio",
                "amount": "100.00",
                "savings": old_savings["id"],
            }
        )
        self.assertEqual(
            SavingsAccount.objects.get(pk=old_savings["id"]).balance, D("0.00")
        )
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[transfer["id"]]),
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "100.00",
                "from_account": account["id"],
                "to_savings": new_savings["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            SavingsAccount.objects.get(pk=old_savings["id"]).balance, D("0.00")
        )
        self.assertEqual(
            SavingsAccount.objects.get(pk=new_savings["id"]).balance, D("0.00")
        )


class SavingsDeleteLockTests(FinanceTestBase):
    def test_delete_locks_backing_account_and_savings_before_computing_balance(self):
        account = self.create_account(name="Conto", initial="200.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "50.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        with mock.patch.object(
            finance_views,
            "lock_container_rows",
            wraps=finance_views.lock_container_rows,
        ) as lock:
            response = self.client.delete(
                reverse("finance-savings-detail", args=[savings["id"]])
            )
        self.assertEqual(response.status_code, 204)
        self.assertEqual(lock.call_count, 1)
        kwargs = lock.call_args.kwargs
        self.assertEqual(
            [item.pk for item in kwargs["accounts"]], [account["id"]]
        )
        self.assertEqual(
            [item.pk for item in kwargs["savings"]], [savings["id"]]
        )
        self.assertEqual(
            Account.objects.get(pk=account["id"]).balance, D("200.00")
        )


class TrashRestoreIntegrityTests(FinanceTestBase):
    def trash_post(self, action, item_type, item_id):
        return self.client.post(
            reverse(f"finance-trash-{action}"),
            {"type": item_type, "id": item_id},
            format="json",
        )

    def test_restore_movement_that_would_make_account_negative_is_atomic(self):
        account = self.create_account(name="Conto", initial="100.00").data
        first = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Prima",
                "amount": "100.00",
                "account": account["id"],
            }
        ).data
        self.client.delete(
            reverse("finance-transaction-detail", args=[first["id"]])
        )
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Seconda",
                "amount": "100.00",
                "account": account["id"],
            }
        )
        response = self.trash_post("restore", "movement", first["id"])
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            Account.objects.get(pk=account["id"]).balance, D("0.00")
        )
        self.assertTrue(
            Transaction.all_objects.get(pk=first["id"]).is_deleted
        )

    def test_restore_savings_with_negative_closing_reverse_rolls_back(self):
        account = self.create_account(name="Conto", initial="100.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "100.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.client.delete(
            reverse("finance-savings-detail", args=[savings["id"]])
        )
        closing = SavingsAccount.all_objects.get(
            pk=savings["id"]
        ).closing_transaction_id
        spent = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spendo tutto",
                "amount": "100.00",
                "account": account["id"],
            }
        )
        self.assertEqual(spent.status_code, 201, spent.data)
        response = self.trash_post("restore", "savings", savings["id"])
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            Account.objects.get(pk=account["id"]).balance, D("0.00")
        )
        self.assertTrue(
            SavingsAccount.all_objects.get(pk=savings["id"]).is_deleted
        )
        self.assertFalse(
            Transaction.all_objects.get(pk=closing).is_deleted
        )

    def investment_base(self):
        account = self.create_account(
            name="Conto investimenti", initial="1000.00", type_="checking"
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
                    "quantity": "10",
                    "total_cost": "1000.00",
                },
            },
            format="json",
        ).data
        opening = InvestmentOperation.objects.get(
            position_id=position["id"], kind="opening"
        )
        return account, position, opening

    def add_operation(self, position_id, payload):
        return self.client.post(
            reverse("finance-investment-operations", args=[position_id]),
            payload,
            format="json",
        )

    def test_restore_operation_with_oversell_fails_and_leaves_db_unchanged(self):
        account, position, opening = self.investment_base()
        sell1 = self.add_operation(
            position["id"],
            {
                "kind": "sell",
                "date": self.today.isoformat(),
                "quantity": "4",
                "unit_price": "100.00",
            },
        ).data
        self.assertEqual(
            self.client.delete(
                reverse(
                    "finance-investment-operation-detail", args=[sell1["id"]]
                )
            ).status_code,
            204,
        )
        self.assertEqual(
            self.add_operation(
                position["id"],
                {
                    "kind": "sell",
                    "date": self.today.isoformat(),
                    "quantity": "5",
                    "unit_price": "100.00",
                },
            ).status_code,
            201,
        )
        self.assertEqual(
            self.add_operation(
                position["id"],
                {
                    "kind": "sell",
                    "date": self.today.isoformat(),
                    "quantity": "5",
                    "unit_price": "100.00",
                },
            ).status_code,
            201,
        )
        balance_before = Account.objects.get(pk=account["id"]).balance
        response = self.trash_post("restore", "operation", sell1["id"])
        self.assertEqual(response.status_code, 400)
        self.assertTrue(
            InvestmentOperation.all_objects.get(pk=sell1["id"]).is_deleted
        )
        self.assertTrue(
            Transaction.all_objects.get(pk=sell1["transaction"]).is_deleted
        )
        self.assertEqual(
            InvestmentOperation.objects.filter(
                position_id=position["id"]
            ).count(),
            3,
        )
        self.assertEqual(
            Account.objects.get(pk=account["id"]).balance, balance_before
        )
        self.assertTrue(
            InvestmentPosition.objects.get(pk=position["id"]).archived
        )

    def test_opening_can_be_recreated_after_delete_and_duplicate_restore_is_400(self):
        _account, position, old_opening = self.investment_base()
        deleted = self.client.delete(
            reverse(
                "finance-investment-operation-detail",
                args=[old_opening.id],
            )
        )
        self.assertEqual(deleted.status_code, 204)
        self.assertTrue(
            InvestmentOperation.all_objects.get(pk=old_opening.id).is_deleted
        )
        recreated = self.add_operation(
            position["id"],
            {
                "kind": "opening",
                "date": self.today.isoformat(),
                "quantity": "5",
                "total_amount": "500.00",
            },
        )
        self.assertEqual(recreated.status_code, 201, recreated.data)
        self.assertNotEqual(recreated.data["id"], old_opening.id)
        response = self.trash_post("restore", "operation", old_opening.id)
        self.assertEqual(response.status_code, 400)
        self.assertTrue(
            InvestmentOperation.all_objects.get(pk=old_opening.id).is_deleted
        )
        self.assertEqual(
            InvestmentOperation.objects.filter(
                position_id=position["id"]
            ).count(),
            1,
        )
        detail = self.client.get(
            reverse("finance-investment-detail", args=[position["id"]])
        )
        self.assertEqual(detail.status_code, 200)
        self.assertEqual(detail.data["position"]["quantity"], "5.00000000")

    def test_operation_restore_rolls_back_movement_when_ledger_refresh_fails(self):
        _account, position, _opening = self.investment_base()
        buy = self.add_operation(
            position["id"],
            {
                "kind": "buy",
                "date": self.today.isoformat(),
                "quantity": "2",
                "unit_price": "100.00",
            },
        ).data
        self.client.delete(
            reverse("finance-investment-operation-detail", args=[buy["id"]])
        )
        with mock.patch(
            "finance.views.refresh_position_state",
            side_effect=ValidationError({"detail": "errore di ricalcolo"}),
        ):
            response = self.trash_post("restore", "operation", buy["id"])
        self.assertEqual(response.status_code, 400)
        self.assertTrue(
            InvestmentOperation.all_objects.get(pk=buy["id"]).is_deleted
        )
        self.assertTrue(
            Transaction.all_objects.get(pk=buy["transaction"]).is_deleted
        )
        self.assertEqual(
            InvestmentOperation.objects.filter(
                position_id=position["id"]
            ).count(),
            1,
        )

    def test_purge_position_with_active_operation_keeps_trashed_operations(self):
        _account, position, _opening = self.investment_base()
        buy = self.add_operation(
            position["id"],
            {
                "kind": "buy",
                "date": self.today.isoformat(),
                "quantity": "2",
                "unit_price": "100.00",
            },
        ).data
        self.client.delete(
            reverse("finance-investment-operation-detail", args=[buy["id"]])
        )
        InvestmentPosition.all_objects.get(pk=position["id"]).soft_delete(
            self.user
        )
        response = self.trash_post("purge", "position", position["id"])
        self.assertEqual(response.status_code, 400)
        self.assertTrue(
            InvestmentPosition.all_objects.filter(pk=position["id"]).exists()
        )
        self.assertTrue(
            InvestmentOperation.all_objects.filter(pk=buy["id"]).exists()
        )
        self.assertTrue(
            Transaction.all_objects.filter(pk=buy["transaction"]).exists()
        )

    def test_empty_trash_purges_automation_before_savings_and_account(self):
        account = self.create_account(name="Appoggio", initial="0.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        automation = self.client.post(
            reverse("finance-automations"),
            {
                "savings": savings["id"],
                "source_account": account["id"],
                "amount": "10.00",
                "interval_count": 1,
                "interval_unit": "month",
                "next_run_on": self.today.isoformat(),
            },
            format="json",
        ).data
        self.client.delete(
            reverse("finance-savings-detail", args=[savings["id"]])
        )
        self.assertEqual(
            self.client.delete(
                reverse("finance-account-detail", args=[account["id"]])
            ).status_code,
            204,
        )
        response = self.client.post(reverse("finance-trash-empty"))
        self.assertEqual(response.status_code, 200)
        self.assertGreaterEqual(response.data["purged"], 3)
        self.assertFalse(
            Automation.all_objects.filter(pk=automation["id"]).exists()
        )
        self.assertFalse(
            SavingsAccount.all_objects.filter(pk=savings["id"]).exists()
        )
        self.assertFalse(
            Account.all_objects.filter(pk=account["id"]).exists()
        )


class DefaultCategoryRecoveryTests(FinanceTestBase):
    def test_soft_deleted_altro_is_restored_and_match_category_works(self):
        self.client.get(reverse("finance-profile"))
        profile = Profile.objects.get(user=self.user)
        original = Category.all_objects.get(
            profile=profile, name="Altro", is_deleted=False
        )
        original.soft_delete(self.user)
        self.assertFalse(
            Category.objects.filter(profile=profile, name="Altro").exists()
        )
        recovered = ensure_default_categories(profile)
        self.assertIn("Altro", recovered)
        restored = recovered["Altro"]
        self.assertEqual(restored.pk, original.pk)
        self.assertFalse(restored.is_deleted)
        self.assertTrue(restored.is_default)
        match = match_category(profile, "")
        self.assertEqual(match.pk, original.pk)
        self.assertFalse(match.is_deleted)


class IdempotencyConcurrencyTests(FinanceTestBase):
    def setUp(self):
        super().setUp()
        self.account = self.create_account(
            name="Conto", initial="100.00"
        ).data
        self.url = reverse("finance-transactions")

    def payload(self, description="Spesa"):
        return {
            "kind": "expense",
            "date": self.today.isoformat(),
            "description": description,
            "amount": "10.00",
            "account": self.account["id"],
        }

    def test_pending_reservation_blocks_second_execution(self):
        # SQLite nei test limita il parallelismo reale: simuliamo la
        # prenotazione già presente (richiesta concorrente in corso).
        with mock.patch.object(
            finance_views.FinanceView,
            "_idempotency_hash",
            return_value="fixed-request-hash",
        ):
            IdempotencyRecord.objects.create(
                user=self.user,
                key="pending-key",
                method="POST",
                path=self.url,
                request_hash="fixed-request-hash",
                status_code=0,
                response_body={},
            )
            before = Transaction.objects.filter(profile__user=self.user).count()
            response = self.client.post(
                self.url,
                self.payload(),
                format="json",
                HTTP_IDEMPOTENCY_KEY="pending-key",
            )
        self.assertEqual(response.status_code, 409)
        self.assertEqual(response.data["code"], "idempotency_in_progress")
        self.assertEqual(
            Transaction.objects.filter(profile__user=self.user).count(), before
        )

    def test_stale_pending_reservation_is_reclaimed(self):
        with mock.patch.object(
            finance_views.FinanceView,
            "_idempotency_hash",
            return_value="fixed-request-hash",
        ):
            record = IdempotencyRecord.objects.create(
                user=self.user,
                key="stale-key",
                method="POST",
                path=self.url,
                request_hash="fixed-request-hash",
                status_code=0,
                response_body={},
            )
            IdempotencyRecord.objects.filter(pk=record.pk).update(
                created_at=timezone.now() - timedelta(minutes=20)
            )
            response = self.client.post(
                self.url,
                self.payload(),
                format="json",
                HTTP_IDEMPOTENCY_KEY="stale-key",
            )
        self.assertEqual(response.status_code, 201)
        record = IdempotencyRecord.objects.get(
            user=self.user, key="stale-key"
        )
        self.assertEqual(record.status_code, 201)

    def test_failed_request_releases_reservation_and_success_is_replayed(self):
        failed = self.client.post(
            self.url,
            {"kind": "expense"},
            format="json",
            HTTP_IDEMPOTENCY_KEY="retry-key",
        )
        self.assertEqual(failed.status_code, 400)
        self.assertFalse(
            IdempotencyRecord.objects.filter(
                user=self.user, key="retry-key"
            ).exists()
        )
        response = self.client.post(
            self.url,
            self.payload(),
            format="json",
            HTTP_IDEMPOTENCY_KEY="retry-key",
        )
        self.assertEqual(response.status_code, 201)
        record = IdempotencyRecord.objects.get(
            user=self.user, key="retry-key"
        )
        self.assertEqual(record.status_code, 201)
        count = Transaction.objects.filter(profile__user=self.user).count()
        replay = self.client.post(
            self.url,
            self.payload(),
            format="json",
            HTTP_IDEMPOTENCY_KEY="retry-key",
        )
        self.assertEqual(replay.status_code, 201)
        self.assertEqual(replay.headers.get("Idempotent-Replayed"), "true")
        self.assertEqual(replay.data["id"], response.data["id"])
        self.assertEqual(
            Transaction.objects.filter(profile__user=self.user).count(), count
        )


class VersionConflictAtomicityTests(FinanceTestBase):
    def test_transaction_serializer_update_rejects_stale_expected_version(self):
        account = self.create_account(name="Conto", initial="100.00").data
        created = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "10.00",
                "account": account["id"],
            }
        ).data
        movement = Transaction.objects.get(pk=created["id"])
        profile = Profile.objects.get(user=self.user)
        serializer = TransactionWriteSerializer(
            movement,
            data={
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Modificata",
                "amount": "12.00",
                "account": account["id"],
                "expected_updated_at": "2000-01-01T00:00:00Z",
            },
            context={
                "profile": profile,
                "exclude_transaction": movement,
            },
        )
        self.assertTrue(serializer.is_valid(), serializer.errors)
        with self.assertRaises(VersionConflict):
            serializer.save()
        movement.refresh_from_db()
        self.assertEqual(movement.amount, D("10.00"))
        self.assertEqual(movement.description, "Spesa")
