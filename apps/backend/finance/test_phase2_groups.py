"""Test di regressione Fase 2 per i gruppi (BE-GRP-01…12)."""

from decimal import Decimal
from unittest.mock import patch

from django.urls import reverse
from django.utils import timezone
from rest_framework.exceptions import ValidationError
from rest_framework.test import APITestCase

from accounts.models import User

from . import groups as group_services
from .models import (
    Account,
    GroupCashRequest,
    GroupExpense,
    GroupMember,
    GroupNotification,
    GroupShare,
)
from .services import lock_container_rows as real_lock_container_rows
from .test_groups import GroupTestBase

D = Decimal


class GroupPhase2Base(GroupTestBase):
    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_a = GroupMember.objects.get(
            group_id=self.group["id"], user=self.user_a
        )
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.member_c = self.make_member(
            self.group["id"], self.user_a, self.user_c, self.account_c["id"]
        )

    def create_expense(
        self,
        shares,
        amount="30.00",
        source="personal",
        actor=None,
        account_id=None,
        description="Cena",
        expect=201,
    ):
        payload = {
            "source": source,
            "amount": amount,
            "date": self.today,
            "description": description,
            "shares": shares,
        }
        if account_id is not None:
            payload["account_id"] = account_id
        self.as_user(actor or self.user_a)
        response = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            payload,
            format="json",
        )
        self.assertEqual(response.status_code, expect, response.data)
        return response.data

    def respond_share(self, user, share_id, status):
        self.as_user(user)
        return self.client.patch(
            reverse(
                "finance-group-share-response",
                args=[self.group["id"], share_id],
            ),
            {"status": status},
            format="json",
        )

    def accepted_share(self, amount="30.00"):
        expense = self.create_expense(
            [
                {
                    "member_id": self.member_b["id"],
                    "mode": "fixed",
                    "value": amount,
                }
            ],
            amount=amount,
        )
        share = expense["shares"][0]
        response = self.respond_share(self.user_b, share["id"], "accepted")
        self.assertEqual(response.status_code, 200, response.data)
        return expense, share


class ShareSpecPhase2Tests(GroupTestBase):
    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_a = GroupMember.objects.get(
            group_id=self.group["id"], user=self.user_a
        )
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.member_c = self.make_member(
            self.group["id"], self.user_a, self.user_c, self.account_c["id"]
        )

    def post_expense(self, amount, shares):
        self.as_user(self.user_a)
        return self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": amount,
                "date": self.today,
                "description": "Misto",
                "shares": shares,
            },
            format="json",
        )

    def test_be_grp_01_mix_equal_fixed_and_percent_preserves_modes(self):
        fixed = {
            "member_id": self.member_b["id"],
            "mode": "fixed",
            "value": "2.00",
        }
        equal = {"member_id": self.member_c["id"], "mode": "equal"}
        for shares in ([fixed, equal], [equal, fixed]):
            response = self.post_expense("10.01", shares)
            self.assertEqual(response.status_code, 201, response.data)
            by_member = {
                share["debtor_member_id"]: share["amount"]
                for share in response.data["shares"]
            }
            self.assertEqual(by_member[self.member_b["id"]], "2.00")
            self.assertEqual(by_member[self.member_c["id"]], "8.01")

        percent = {
            "member_id": self.member_b["id"],
            "mode": "percent",
            "value": "20",
        }
        equal_c = {"member_id": self.member_c["id"], "mode": "equal"}
        for shares in ([percent, equal_c], [equal_c, percent]):
            response = self.post_expense("10.01", shares)
            self.assertEqual(response.status_code, 201, response.data)
            by_member = {
                share["debtor_member_id"]: share["amount"]
                for share in response.data["shares"]
            }
            self.assertEqual(by_member[self.member_b["id"]], "2.00")
            self.assertEqual(by_member[self.member_c["id"]], "8.01")

    def test_be_grp_01_excess_after_equal_is_rejected_without_touching_fixed(self):
        user_d = User.objects.create_user(
            email="gruppo-d@example.com",
            password="Spendy-Gruppi-2026",
            status=User.Status.ACTIVE,
            username="gruppo-d",
        )
        account_d = self.create_personal_account(user_d, "Conto D", "1000.00")
        member_d = self.make_member(
            self.group["id"], self.user_a, user_d, account_d["id"]
        )
        response = self.post_expense(
            "10.00",
            [
                {
                    "member_id": self.member_b["id"],
                    "mode": "fixed",
                    "value": "9.00",
                },
                {
                    "member_id": self.member_c["id"],
                    "mode": "fixed",
                    "value": "9.00",
                },
                {"member_id": member_d["id"], "mode": "equal"},
            ],
        )
        self.assertEqual(response.status_code, 400, response.data)
        self.assertEqual(GroupExpense.objects.filter(group_id=self.group["id"]).count(), 0)


class GroupBehaviourPhase2Tests(GroupPhase2Base):
    def test_be_grp_02_rejected_share_stays_contested_and_admin_decides(self):
        expense, share = self.accepted_share("30.00")
        # Serve una nuova quota in attesa: creiamo una seconda spesa.
        expense2 = self.create_expense(
            [
                {
                    "member_id": self.member_c["id"],
                    "mode": "fixed",
                    "value": "20.00",
                }
            ],
            amount="20.00",
        )
        share_c = expense2["shares"][0]
        rejected = self.respond_share(self.user_c, share_c["id"], "rejected")
        self.assertEqual(rejected.status_code, 200, rejected.data)
        self.assertEqual(rejected.data["status"], GroupShare.Status.CONTESTED)
        self.assertEqual(
            GroupShare.objects.get(pk=share_c["id"]).status,
            GroupShare.Status.CONTESTED,
        )
        notification = (
            GroupNotification.objects.filter(
                user=self.user_a, kind="group_share_response"
            )
            .order_by("-id")
            .first()
        )
        self.assertIsNotNone(notification)
        self.assertIn("contestata", notification.message.lower())
        self.assertIn("admin", notification.message.lower())

        self.as_user(self.user_a)
        resolved = self.client.post(
            reverse(
                "finance-group-share-resolve",
                args=[self.group["id"], share_c["id"]],
            ),
            {"resolution": "accept"},
            format="json",
        )
        self.assertEqual(resolved.status_code, 200, resolved.data)
        self.assertEqual(resolved.data["status"], GroupShare.Status.RESOLVED)
        for user in (self.user_a, self.user_c):
            notifications = GroupNotification.objects.filter(
                user=user, kind="group_share_resolved"
            )
            self.assertTrue(notifications.exists())
            self.assertIn("accettata", notifications.last().message.lower())
        # La quota accettata del membro B resta regolarmente in essere.
        self.assertEqual(
            GroupShare.objects.get(pk=share["id"]).status,
            GroupShare.Status.ACCEPTED,
        )

    def test_be_grp_03_pending_reimbursement_blocks_expense_edit_and_delete(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        expense = self.create_expense([], amount="30.00", actor=self.user_b)
        self.as_user(self.user_b)
        request = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": account["id"],
                "amount": "10.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        )
        self.assertEqual(request.status_code, 201, request.data)
        self.assertEqual(request.data["status"], GroupCashRequest.Status.PENDING)

        blocked_patch = self.client.patch(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], expense["id"]],
            ),
            {"description": "Modificata"},
            format="json",
        )
        self.assertEqual(blocked_patch.status_code, 400, blocked_patch.data)
        self.as_user(self.user_a)
        blocked_delete = self.client.delete(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], expense["id"]],
            )
        )
        self.assertEqual(blocked_delete.status_code, 400, blocked_delete.data)
        self.assertTrue(GroupExpense.objects.filter(pk=expense["id"]).exists())

        self.as_user(self.user_b)
        cancelled = self.client.post(
            reverse(
                "finance-group-cash-request-cancel",
                args=[self.group["id"], request.data["id"]],
            )
        )
        self.assertEqual(cancelled.status_code, 200, cancelled.data)
        self.as_user(self.user_a)
        patched = self.client.patch(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], expense["id"]],
            ),
            {"description": "Ora consentita"},
            format="json",
        )
        self.assertEqual(patched.status_code, 200, patched.data)
        deleted = self.client.delete(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], expense["id"]],
            )
        )
        self.assertEqual(deleted.status_code, 204, deleted.data)

    def test_be_grp_03_reimbursement_ceiling_and_approval_checks(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        expense = self.create_expense([], amount="30.00", actor=self.user_b)
        self.as_user(self.user_b)
        first = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": account["id"],
                "amount": "20.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        )
        self.assertEqual(first.status_code, 201, first.data)
        over = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": account["id"],
                "amount": "15.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        )
        self.assertEqual(over.status_code, 400, over.data)
        fits = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": account["id"],
                "amount": "10.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        )
        self.assertEqual(fits.status_code, 201, fits.data)

        # Approvazione dopo la cancellazione diretta della spesa: 400 pulito.
        GroupExpense.objects.get(pk=expense["id"]).delete()
        self.as_user(self.user_a)
        after_delete = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], first.data["id"]],
            )
        )
        self.assertEqual(after_delete.status_code, 400, after_delete.data)

    def test_be_grp_03_approval_rechecks_source_payer_and_ceiling(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        for mutation in ("amount", "payer", "source"):
            expense = self.create_expense([], amount="30.00", actor=self.user_b)
            self.as_user(self.user_b)
            request = self.client.post(
                reverse("finance-group-cash-requests", args=[self.group["id"]]),
                {
                    "kind": "reimbursement",
                    "account_id": account["id"],
                    "amount": "20.00",
                    "date": self.today,
                    "expense_id": expense["id"],
                },
                format="json",
            )
            self.assertEqual(request.status_code, 201, request.data)
            if mutation == "amount":
                GroupExpense.objects.filter(pk=expense["id"]).update(
                    amount=D("10.00")
                )
            elif mutation == "payer":
                GroupExpense.objects.filter(pk=expense["id"]).update(
                    payer_member_id=self.member_c["id"]
                )
            else:
                GroupExpense.objects.filter(pk=expense["id"]).update(
                    source=GroupExpense.Source.GROUP
                )
            self.as_user(self.user_a)
            approved = self.client.post(
                reverse(
                    "finance-group-cash-request-approve",
                    args=[self.group["id"], request.data["id"]],
                )
            )
            self.assertEqual(approved.status_code, 400, approved.data)
            self.assertEqual(
                GroupCashRequest.objects.get(pk=request.data["id"]).status,
                GroupCashRequest.Status.PENDING,
            )

    def test_be_grp_04_reverse_settlement_cancels_credit_and_unlocks(self):
        _expense, _share = self.accepted_share("30.00")
        self.as_user(self.user_b)
        overpaid = self.client.post(
            reverse("finance-group-settlements", args=[self.group["id"]]),
            {
                "from_member_id": self.member_b["id"],
                "to_member_id": self.member_a.id,
                "amount": "50.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(overpaid.status_code, 201, overpaid.data)
        balances = self.group_balance(self.group["id"], self.user_a)
        credits = {row["member_id"]: row["credit"] for row in balances["members"]}
        self.assertEqual(credits[self.member_b["id"]], "20.00")
        self.assertEqual(credits[self.member_a.id], "-20.00")

        self.as_user(self.user_b)
        leave_blocked = self.client.post(
            reverse("finance-group-leave", args=[self.group["id"]])
        )
        self.assertEqual(leave_blocked.status_code, 400)
        self.as_user(self.user_a)
        delete_blocked = self.client.delete(
            reverse("finance-group-detail", args=[self.group["id"]])
        )
        self.assertEqual(delete_blocked.status_code, 400)

        reverse_settlement = self.client.post(
            reverse("finance-group-settlements", args=[self.group["id"]]),
            {
                "from_member_id": self.member_a.id,
                "to_member_id": self.member_b["id"],
                "amount": "20.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(reverse_settlement.status_code, 201, reverse_settlement.data)
        balances = self.group_balance(self.group["id"], self.user_a)
        credits = {row["member_id"]: row["credit"] for row in balances["members"]}
        self.assertEqual(credits[self.member_b["id"]], "0.00")
        self.assertEqual(credits[self.member_a.id], "0.00")

        self.as_user(self.user_b)
        left = self.client.post(
            reverse("finance-group-leave", args=[self.group["id"]])
        )
        self.assertEqual(left.status_code, 204, left.data)
        self.as_user(self.user_a)
        deleted = self.client.delete(
            reverse("finance-group-detail", args=[self.group["id"]])
        )
        self.assertEqual(deleted.status_code, 204, deleted.data)

    def test_be_grp_05_update_rechecks_lock_and_status_inside_transaction(self):
        expense = self.create_expense(
            [
                {
                    "member_id": self.member_b["id"],
                    "mode": "fixed",
                    "value": "10.00",
                }
            ],
            amount="30.00",
        )
        stale = GroupExpense.objects.get(pk=expense["id"])
        GroupExpense.objects.filter(pk=expense["id"]).update(
            locked_at=timezone.now()
        )
        with self.assertRaises(ValidationError):
            group_services.update_group_expense(
                stale, self.member_a, {"description": "Non deve passare"}
            )

        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(
            self.group["id"], account["id"], self.user_a, "50.00", self.account_a["id"]
        )
        pending = self.create_expense(
            [],
            amount="20.00",
            source="group",
            actor=self.user_b,
            account_id=account["id"],
        )
        self.assertEqual(pending["status"], GroupExpense.Status.PENDING)
        stale_pending = GroupExpense.objects.get(pk=pending["id"])
        GroupExpense.objects.filter(pk=pending["id"]).update(
            status=GroupExpense.Status.REJECTED
        )
        with self.assertRaises(ValidationError):
            group_services.update_group_expense(
                stale_pending, self.member_a, {"description": "Rifiutata"}
            )

    def test_be_grp_06_update_resets_accepted_shares_and_notifies_debtors(self):
        _expense, share = self.accepted_share("30.00")
        self.assertEqual(
            GroupShare.objects.get(pk=share["id"]).status,
            GroupShare.Status.ACCEPTED,
        )
        self.as_user(self.user_a)
        updated = self.client.patch(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], share["expense"]],
            ),
            {"description": "Cena modificata"},
            format="json",
        )
        self.assertEqual(updated.status_code, 200, updated.data)
        refreshed = GroupShare.objects.get(pk=share["id"])
        self.assertEqual(refreshed.status, GroupShare.Status.PENDING)
        self.assertIsNone(refreshed.responded_at)
        notification = (
            GroupNotification.objects.filter(user=self.user_b, kind="group_share")
            .order_by("-id")
            .first()
        )
        self.assertIsNotNone(notification)
        self.assertIn("spesa modificata", notification.message.lower())
        self.assertIn("attesa", notification.message.lower())
        balances = self.group_balance(self.group["id"], self.user_a)
        by_member = {row["member_id"]: row for row in balances["members"]}
        self.assertEqual(by_member[self.member_b["id"]]["net"], "0.00")

    def test_be_grp_06_open_shares_limit_applies_on_update(self):
        with patch("finance.groups.MAX_OPEN_SHARES", 2):
            expense1 = self.create_expense(
                [
                    {
                        "member_id": self.member_b["id"],
                        "mode": "fixed",
                        "value": "10.00",
                    }
                ],
                amount="30.00",
            )
            self.create_expense(
                [
                    {
                        "member_id": self.member_c["id"],
                        "mode": "fixed",
                        "value": "10.00",
                    }
                ],
                amount="30.00",
            )
            self.as_user(self.user_a)
            blocked = self.client.patch(
                reverse(
                    "finance-group-expense-detail",
                    args=[self.group["id"], expense1["id"]],
                ),
                {
                    "shares": [
                        {
                            "member_id": self.member_b["id"],
                            "mode": "fixed",
                            "value": "10.00",
                        },
                        {
                            "member_id": self.member_c["id"],
                            "mode": "fixed",
                            "value": "10.00",
                        },
                    ]
                },
                format="json",
            )
            self.assertEqual(blocked.status_code, 400, blocked.data)
            allowed = self.client.patch(
                reverse(
                    "finance-group-expense-detail",
                    args=[self.group["id"], expense1["id"]],
                ),
                {
                    "shares": [
                        {
                            "member_id": self.member_b["id"],
                            "mode": "fixed",
                            "value": "10.00",
                        }
                    ]
                },
                format="json",
            )
            self.assertEqual(allowed.status_code, 200, allowed.data)

    def test_be_grp_07_invitation_validates_personal_account_id(self):
        # C è già membro del gruppo principale: usiamo un gruppo separato.
        group2 = self.create_group(self.user_a, "Secondo")
        invite = self.invite(group2["id"], self.user_a, self.user_c)
        self.as_user(self.user_c)
        invalid = self.client.post(
            reverse("finance-group-invitation-accept", args=[invite["id"]]),
            {"personal_account_id": "non-numerico"},
            format="json",
        )
        self.assertEqual(invalid.status_code, 400, invalid.data)
        Account.objects.get(pk=self.account_c["id"]).soft_delete()
        deleted = self.client.post(
            reverse("finance-group-invitation-accept", args=[invite["id"]]),
            {"personal_account_id": self.account_c["id"]},
            format="json",
        )
        self.assertEqual(deleted.status_code, 400, deleted.data)

    def test_be_grp_07_member_personal_account_fallback_and_approval(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(
            self.group["id"], account["id"], self.user_a, "100.00", self.account_a["id"]
        )
        self.as_user(self.user_b)
        pending = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "withdrawal",
                "account_id": account["id"],
                "amount": "20.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(pending.status_code, 201, pending.data)
        Account.objects.filter(pk=self.account_b["id"]).update(archived=True)
        self.as_user(self.user_b)
        topup_blocked = self.client.post(
            reverse(
                "finance-group-account-topup",
                args=[self.group["id"], account["id"]],
            ),
            {
                "amount": "10.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(topup_blocked.status_code, 400, topup_blocked.data)
        Account.objects.filter(pk=self.account_b["id"]).update(
            archived=False, is_deleted=True
        )
        self.as_user(self.user_a)
        approve_blocked = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], pending.data["id"]],
            )
        )
        self.assertEqual(approve_blocked.status_code, 400, approve_blocked.data)
        self.assertEqual(
            Account.all_objects.get(pk=account["id"]).balance, D("100.00")
        )

    def test_be_grp_08_group_expense_rejects_non_empty_shares(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(
            self.group["id"], account["id"], self.user_a, "50.00", self.account_a["id"]
        )
        share = [
            {
                "member_id": self.member_b["id"],
                "mode": "fixed",
                "value": "5.00",
            }
        ]
        self.create_expense(
            share,
            amount="20.00",
            source="group",
            actor=self.user_a,
            account_id=account["id"],
            expect=400,
        )
        empty_ok = self.create_expense(
            [],
            amount="20.00",
            source="group",
            actor=self.user_a,
            account_id=account["id"],
        )
        self.assertEqual(empty_ok["shares"], [])
        self.as_user(self.user_a)
        blocked = self.client.patch(
            reverse(
                "finance-group-expense-detail",
                args=[self.group["id"], empty_ok["id"]],
            ),
            {"shares": share},
            format="json",
        )
        self.assertEqual(blocked.status_code, 400, blocked.data)

    def test_be_grp_10_admin_decision_notifies_both_parties(self):
        expense = self.create_expense(
            [
                {
                    "member_id": self.member_b["id"],
                    "mode": "fixed",
                    "value": "20.00",
                }
            ],
            amount="20.00",
        )
        share = expense["shares"][0]
        self.assertEqual(
            self.respond_share(self.user_b, share["id"], "rejected").status_code,
            200,
        )
        self.as_user(self.user_a)
        resolved = self.client.post(
            reverse(
                "finance-group-share-resolve",
                args=[self.group["id"], share["id"]],
            ),
            {"resolution": "reduce", "amount": "15.00"},
            format="json",
        )
        self.assertEqual(resolved.status_code, 200, resolved.data)
        for user in (self.user_b, self.user_a):
            notification = (
                GroupNotification.objects.filter(
                    user=user, kind="group_share_resolved"
                )
                .order_by("-id")
                .first()
            )
            self.assertIsNotNone(notification)
            self.assertIn("ridotta", notification.message.lower())
            self.assertIn("15.00", notification.message)

    def test_be_grp_10_notifications_post_validates_ids_and_empty_list(self):
        # B ha almeno la notifica dell'invito; aggiungiamone una seconda
        # per verificare anche la marcatura selettiva.
        GroupNotification.objects.create(
            user=self.user_b,
            group_id=self.group["id"],
            kind="test",
            message="Seconda notifica",
        )
        self.assertGreaterEqual(
            GroupNotification.objects.filter(user=self.user_b).count(), 2
        )
        GroupNotification.objects.filter(user=self.user_b).update(read_at=None)
        self.as_user(self.user_b)
        for payload in (
            {"ids": "1,2"},
            {"ids": ["1"]},
            {"ids": [1, "x"]},
            {"ids": True},
            {"ids": None},
        ):
            response = self.client.post(
                reverse("finance-group-notifications"), payload, format="json"
            )
            self.assertEqual(response.status_code, 400, (payload, response.data))
        self.assertFalse(
            GroupNotification.objects.filter(user=self.user_b)
            .exclude(read_at=None)
            .exists()
        )
        empty = self.client.post(
            reverse("finance-group-notifications"), {"ids": []}, format="json"
        )
        self.assertEqual(empty.status_code, 200, empty.data)
        self.assertFalse(
            GroupNotification.objects.filter(user=self.user_b)
            .exclude(read_at=None)
            .exists()
        )
        first_id = (
            GroupNotification.objects.filter(user=self.user_b)
            .order_by("id")
            .values_list("id", flat=True)
            .first()
        )
        selected = self.client.post(
            reverse("finance-group-notifications"),
            {"ids": [first_id]},
            format="json",
        )
        self.assertEqual(selected.status_code, 200, selected.data)
        self.assertIsNotNone(
            GroupNotification.objects.get(pk=first_id).read_at
        )
        if GroupNotification.objects.filter(user=self.user_b).count() > 1:
            self.assertTrue(
                GroupNotification.objects.filter(user=self.user_b)
                .exclude(pk=first_id)
                .filter(read_at=None)
                .exists()
            )
        all_read = self.client.post(
            reverse("finance-group-notifications"), {}, format="json"
        )
        self.assertEqual(all_read.status_code, 200, all_read.data)
        self.assertFalse(
            GroupNotification.objects.filter(user=self.user_b, read_at=None)
            .exists()
        )

    def test_be_grp_12_admin_can_reject_pending_group_expense(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(
            self.group["id"], account["id"], self.user_a, "100.00", self.account_a["id"]
        )
        pending = self.create_expense(
            [],
            amount="30.00",
            source="group",
            actor=self.user_b,
            account_id=account["id"],
        )
        expense = GroupExpense.objects.get(pk=pending["id"])
        rejected = group_services.reject_group_expense(
            expense, self.member_a, note="Non ammessa"
        )
        self.assertEqual(rejected.status, GroupExpense.Status.REJECTED)
        self.assertIn("Non ammessa", rejected.description)
        self.assertEqual(
            Account.all_objects.get(pk=account["id"]).balance, D("100.00")
        )
        notification = (
            GroupNotification.objects.filter(
                user=self.user_b, kind="group_expense_rejected"
            )
            .order_by("-id")
            .first()
        )
        self.assertIsNotNone(notification)
        self.assertIn("rifiutata", notification.message.lower())
        self.as_user(self.user_a)
        approve_rejected = self.client.post(
            reverse(
                "finance-group-expense-approve",
                args=[self.group["id"], pending["id"]],
            )
        )
        self.assertEqual(approve_rejected.status_code, 400, approve_rejected.data)
        with self.assertRaises(ValidationError):
            group_services.update_group_expense(
                rejected, self.member_a, {"description": "No"}
            )


class LockOrderPhase2Tests(GroupPhase2Base):
    def test_be_grp_09_topup_locks_all_accounts_in_first_call(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        with patch(
            "finance.groups.lock_container_rows",
            wraps=real_lock_container_rows,
        ) as mocked:
            self.as_user(self.user_a)
            response = self.client.post(
                reverse(
                    "finance-group-account-topup",
                    args=[self.group["id"], account["id"]],
                ),
                {
                    "amount": "10.00",
                    "date": self.today,
                    "personal_account_id": self.account_a["id"],
                },
                format="json",
            )
            self.assertEqual(response.status_code, 201, response.data)
            first_accounts = mocked.call_args_list[0].kwargs.get("accounts")
            ids = {item.pk for item in first_accounts}
            self.assertEqual(ids, {account["id"], self.account_a["id"]})

    def test_be_grp_09_cash_request_locks_group_and_personal_in_first_call(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(
            self.group["id"], account["id"], self.user_a, "100.00", self.account_a["id"]
        )
        with patch(
            "finance.groups.lock_container_rows",
            wraps=real_lock_container_rows,
        ) as mocked:
            self.as_user(self.user_b)
            response = self.client.post(
                reverse("finance-group-cash-requests", args=[self.group["id"]]),
                {
                    "kind": "withdrawal",
                    "account_id": account["id"],
                    "amount": "10.00",
                    "date": self.today,
                },
                format="json",
            )
            self.assertEqual(response.status_code, 201, response.data)
            first_accounts = mocked.call_args_list[0].kwargs.get("accounts")
            ids = {item.pk for item in first_accounts}
            self.assertEqual(ids, {account["id"], self.account_b["id"]})

    def test_be_grp_09_settlement_locks_both_personal_accounts_in_first_call(self):
        _expense, _share = self.accepted_share("10.00")
        with patch(
            "finance.groups.lock_container_rows",
            wraps=real_lock_container_rows,
        ) as mocked:
            self.as_user(self.user_b)
            response = self.client.post(
                reverse("finance-group-settlements", args=[self.group["id"]]),
                {
                    "from_member_id": self.member_b["id"],
                    "to_member_id": self.member_a.id,
                    "amount": "10.00",
                    "date": self.today,
                },
                format="json",
            )
            self.assertEqual(response.status_code, 201, response.data)
            first_accounts = mocked.call_args_list[0].kwargs.get("accounts")
            ids = {item.pk for item in first_accounts}
            self.assertEqual(ids, {self.account_a["id"], self.account_b["id"]})
