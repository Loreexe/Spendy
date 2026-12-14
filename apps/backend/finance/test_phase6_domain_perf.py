"""Test di regressione e prestazioni della Fase 6 (dominio backend).

Copre BE-INV-06/07/08, BE-AUT-03, BE-CAT-01, BE-PERF-02 e BE-GRP-11.
"""

import threading
from datetime import timedelta
from decimal import Decimal
from types import SimpleNamespace
from unittest import mock

from django.db import connection
from django.test import SimpleTestCase, override_settings
from django.test.utils import CaptureQueriesContext
from django.urls import reverse

from accounts.models import User
from . import category_model
from .archive import restore_archive
from .automations import resolve_pending
from .category_model import clear_cache
from .models import (
    Account,
    Automation,
    AutomationExecution,
    Notification,
    Profile,
)
from .investments import (
    delete_operation,
    portfolio_summary,
    recalculate_position,
    refresh_position_state,
    set_investment_account,
    update_operation,
)
from .test_archive import ArchiveTestBase
from .test_automations import AutomationTestBase
from .test_groups import GroupTestBase
from .test_investments import InvestmentTestBase

D = Decimal


class InvestmentPhase6Tests(InvestmentTestBase):
    def test_sync_archived_does_not_recalculate_ledger_twice(self):
        account = self.make_account(initial="1000.00")
        set_investment_account(self.profile, account)
        position = self.make_position()

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            self.opening(position, quantity="10", total="1000.00")
        self.assertEqual(recalculate.call_count, 1)

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            buy = self.buy(position, quantity="3")
        self.assertEqual(recalculate.call_count, 1)

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            update_operation(buy, quantity="4")
        self.assertEqual(recalculate.call_count, 1)

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            sell = self.sell(position, quantity="14", unit_price="100.00")
        self.assertEqual(recalculate.call_count, 1)
        position.refresh_from_db()
        self.assertTrue(position.archived)

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            delete_operation(sell)
        self.assertEqual(recalculate.call_count, 1)
        position.refresh_from_db()
        self.assertFalse(position.archived)

        with mock.patch(
            "finance.investments.recalculate_position",
            wraps=recalculate_position,
        ) as recalculate:
            refresh_position_state(position)
        self.assertEqual(recalculate.call_count, 1)

    def test_closed_or_archived_without_price_is_not_counted(self):
        account = self.make_account(initial="2000.00")
        set_investment_account(self.profile, account)
        closed = self.make_position("Chiusa")
        self.opening(closed, quantity="10", total="1000.00")
        self.sell(closed, quantity="10", unit_price="100.00")
        closed.refresh_from_db()
        self.assertTrue(closed.archived)

        ledger = recalculate_position(closed)
        self.assertEqual(ledger["quantity"], D("0"))
        self.assertEqual(ledger["current_value"], D("0.00"))
        self.assertEqual(ledger["unrealized_gain"], D("0.00"))
        self.assertEqual(
            portfolio_summary(self.profile)["positions_without_price"], 0
        )

        archived_empty = self.make_position("Archiviata vuota")
        archived_empty.archived = True
        archived_empty.save(update_fields=("archived",))
        self.assertEqual(
            portfolio_summary(self.profile)["positions_without_price"], 0
        )

        open_without_price = self.make_position("Aperta senza prezzo")
        self.opening(open_without_price, quantity="2", total="200.00")
        self.assertEqual(
            portfolio_summary(self.profile)["positions_without_price"], 1
        )

    def test_portfolio_summary_uses_loaded_ledgers_without_queries(self):
        account = self.make_account(initial="1000.00")
        set_investment_account(self.profile, account)
        first = self.make_position("ETF", current_price=D("110.00"))
        second = self.make_position("Azione")
        self.opening(first, quantity="10", total="1000.00")
        self.opening(second, quantity="5", total="500.00")
        positions = list(self.profile.investment_positions.all())
        ledgers = {
            position.pk: recalculate_position(position)
            for position in positions
        }
        with self.assertNumQueries(0):
            summary = portfolio_summary(self.profile, ledgers)
        self.assertEqual(summary["total_cost"], D("1500.00"))
        self.assertEqual(summary["total_value"], D("1100.00"))
        self.assertEqual(summary["positions_without_price"], 1)
        with self.assertNumQueries(0):
            same = portfolio_summary(
                self.profile, ledgers, positions=positions
            )
        self.assertEqual(same, summary)


class AutomationPhase6Tests(AutomationTestBase):
    @override_settings(
        AUTOMATION_MAX_CATCHUP_OCCURRENCES=5,
        AUTOMATION_NOTIFICATION_DATE_LIMIT=2,
    )
    def test_very_old_rule_materializes_bounded_batches(self):
        start = self.today - timedelta(days=1000)
        rule = self.create_automation(
            interval_unit="day",
            next_run_on=start.isoformat(),
        ).data

        response = self.run_automation(rule["id"])
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["outcome"]["pending_choice"], 5)
        executions = list(
            AutomationExecution.objects.filter(
                automation_ref=rule["id"]
            ).order_by("scheduled_date")
        )
        self.assertEqual(
            [entry.scheduled_date for entry in executions],
            [start + timedelta(days=index) for index in range(5)],
        )
        saved = Automation.objects.get(pk=rule["id"])
        self.assertEqual(saved.next_run_on, start + timedelta(days=5))

        notification = Notification.objects.get(
            profile=self.profile,
            automation_id=rule["id"],
            kind=Notification.Kind.AUTOMATION_PENDING,
        )
        self.assertIn("5 occorrenze perse", notification.message)
        self.assertIn("altre 3", notification.message)
        self.assertLessEqual(len(notification.message), 255)

        # Finché la scelta è in attesa non si accumulano altre occorrenze.
        again = self.run_automation(rule["id"])
        self.assertEqual(again.status_code, 200)
        self.assertEqual(again.data["outcome"]["created"], 0)
        self.assertEqual(
            AutomationExecution.objects.filter(
                automation_ref=rule["id"]
            ).count(),
            5,
        )
        self.assertEqual(
            Automation.objects.get(pk=rule["id"]).next_run_on,
            start + timedelta(days=5),
        )

        # Dopo la scelta (nessuna recuperata) il lotto successivo riparte
        # dal primo giorno non ancora materializzato, senza saltare date.
        outcome = resolve_pending(saved, set())
        self.assertEqual(outcome["skipped"], 5)
        next_run = self.run_automation(rule["id"])
        self.assertEqual(next_run.status_code, 200)
        self.assertEqual(next_run.data["outcome"]["pending_choice"], 5)
        dates = list(
            AutomationExecution.objects.filter(
                automation_ref=rule["id"]
            )
            .order_by("scheduled_date")
            .values_list("scheduled_date", flat=True)
        )
        self.assertEqual(
            dates,
            [start + timedelta(days=index) for index in range(10)],
        )
        self.assertEqual(
            Automation.objects.get(pk=rule["id"]).next_run_on,
            start + timedelta(days=10),
        )


class CategoryModelPhase6Tests(SimpleTestCase):
    def setUp(self):
        clear_cache()

    def tearDown(self):
        clear_cache()

    def test_two_profiles_train_in_parallel_and_cache_separately(self):
        first = SimpleNamespace(pk=101)
        second = SimpleNamespace(pk=202)
        barrier = threading.Barrier(2, timeout=3)
        calls = []
        results = {}
        errors = []

        def fake_fingerprint(profile):
            return (profile.pk,)

        def fake_train(profile):
            calls.append(profile.pk)
            barrier.wait()
            return f"model-{profile.pk}"

        def run(profile):
            try:
                results[profile.pk] = category_model._model_for(profile)
            except Exception as exc:  # pragma: no cover - failure path
                errors.append(exc)

        with mock.patch.object(
            category_model, "_fingerprint", side_effect=fake_fingerprint
        ), mock.patch.object(
            category_model, "_train", side_effect=fake_train
        ):
            threads = [
                threading.Thread(target=run, args=(first,)),
                threading.Thread(target=run, args=(second,)),
            ]
            for thread in threads:
                thread.start()
            for thread in threads:
                thread.join(timeout=5)
            self.assertFalse(any(thread.is_alive() for thread in threads))
            self.assertEqual(errors, [])
            self.assertEqual(results, {101: "model-101", 202: "model-202"})
            self.assertEqual(
                category_model._model_for(first), "model-101"
            )
            self.assertEqual(
                category_model._model_for(second), "model-202"
            )
            self.assertEqual(sorted(calls), [101, 202])


class ArchivePhase6Tests(ArchiveTestBase):
    def test_restore_with_many_entities_has_bounded_query_count(self):
        for index in range(20):
            response = self.create_account(
                name=f"Conto {index:02d}", initial="100.00"
            )
            self.assertEqual(response.status_code, 201, response.data)
        content = self.export_archive().content

        target = self.other_user("ripristino-perf@example.com")
        target_profile = Profile.objects.create(user=target)
        with CaptureQueriesContext(connection) as captured:
            result = restore_archive(content, target_profile)
        self.assertEqual(result["accounts"], 20)
        self.assertEqual(result["transactions"], 20)
        self.assertEqual(result["accounts_total"], "2000.00")
        self.assertEqual(len(result["balances"]["accounts"]), 20)
        self.assertEqual(
            {row["balance"] for row in result["balances"]["accounts"]},
            {"100.00"},
        )
        # Con 20 conti e 20 movimenti il vecchio restore faceva almeno
        # 40 query di collisione UUID più un aggregato per conto; ora il
        # numero di query è costante rispetto al numero di entità.
        self.assertLessEqual(len(captured), 45)

        restored_accounts = Account.objects.filter(profile=target_profile)
        self.assertEqual(restored_accounts.count(), 20)
        self.assertTrue(
            all(account.balance == D("100.00") for account in restored_accounts)
        )
        self.assertEqual(
            Account.objects.filter(profile=self.user.finance_profile).count(),
            20,
        )


class GroupPhase6Tests(GroupTestBase):
    def measure(self, callback):
        callback()
        with CaptureQueriesContext(connection) as captured:
            response = callback()
        self.assertEqual(response.status_code, 200, response.data)
        return response, len(captured)

    def test_group_list_does_not_query_member_count_per_group(self):
        groups = []
        for index in range(4):
            groups.append(
                self.create_group(self.user_a, name=f"Gruppo {index}")
            )
        for group in groups[:2]:
            self.make_member(
                group["id"], self.user_a, self.user_b, self.account_b["id"]
            )
        self.as_user(self.user_a)
        response, queries = self.measure(
            lambda: self.client.get(reverse("finance-groups"))
        )
        counts = {
            item["id"]: item["member_count"] for item in response.data["groups"]
        }
        self.assertEqual(counts[groups[0]["id"]], 2)
        self.assertEqual(counts[groups[1]["id"]], 2)
        self.assertEqual(counts[groups[2]["id"]], 1)
        self.assertEqual(counts[groups[3]["id"]], 1)
        self.assertLessEqual(queries, 6)

    def test_group_detail_and_balances_reuse_account_balances(self):
        group = self.create_group(self.user_a)
        accounts = [
            self.create_group_account(
                group["id"], self.user_a, name=f"Cassa {index}"
            )
            for index in range(5)
        ]
        self.topup(
            group["id"],
            accounts[0]["id"],
            self.user_a,
            "50.00",
            self.account_a["id"],
        )
        self.topup(
            group["id"],
            accounts[1]["id"],
            self.user_a,
            "25.00",
            self.account_a["id"],
        )
        balances = self.group_balance(group["id"], self.user_a)
        self.assertEqual(balances["total"], "75.00")
        self.assertEqual(
            {account["name"]: account["balance"] for account in balances["accounts"]},
            {
                "Cassa 0": "50.00",
                "Cassa 1": "25.00",
                "Cassa 2": "0.00",
                "Cassa 3": "0.00",
                "Cassa 4": "0.00",
            },
        )
        self.as_user(self.user_a)
        response, queries = self.measure(
            lambda: self.client.get(
                reverse("finance-group-detail", args=[group["id"]])
            )
        )
        self.assertEqual(response.data["balances"]["total"], "75.00")
        self.assertEqual(
            {account["name"]: account["balance"] for account in response.data["accounts"]},
            {account["name"]: account["balance"] for account in balances["accounts"]},
        )
        self.assertEqual(
            {account["name"]: account["balance"] for account in response.data["balances"]["accounts"]},
            {account["name"]: account["balance"] for account in balances["accounts"]},
        )
        self.assertLessEqual(queries, 12)

        response, queries = self.measure(
            lambda: self.client.get(
                reverse("finance-group-balances", args=[group["id"]])
            )
        )
        self.assertEqual(response.data["total"], "75.00")
        self.assertLessEqual(queries, 8)

        response, queries = self.measure(
            lambda: self.client.get(
                reverse("finance-group-accounts", args=[group["id"]])
            )
        )
        self.assertEqual(len(response.data["accounts"]), 5)
        self.assertLessEqual(queries, 5)
