"""Test backend dei gruppi (DC-013, DC-022…029)."""

from decimal import Decimal

from django.urls import reverse
from django.utils import timezone

from accounts.models import User
from rest_framework.test import APITestCase

from .models import (
    Account,
    Group,
    GroupCashRequest,
    GroupExpense,
    GroupInvitation,
    GroupMember,
    GroupSettlement,
    GroupShare,
    Transaction,
)

D = Decimal


class GroupTestBase(APITestCase):
    def setUp(self):
        self.user_a = User.objects.create_user(
            email="gruppo-a@example.com",
            password="Spendy-Gruppi-2026",
            status=User.Status.ACTIVE,
        )
        self.user_b = User.objects.create_user(
            email="gruppo-b@example.com",
            password="Spendy-Gruppi-2026",
            status=User.Status.ACTIVE,
        )
        self.user_c = User.objects.create_user(
            email="gruppo-c@example.com",
            password="Spendy-Gruppi-2026",
            status=User.Status.ACTIVE,
        )
        self.account_a = self.create_personal_account(
            self.user_a, "Conto A", "1000.00"
        )
        self.account_b = self.create_personal_account(
            self.user_b, "Conto B", "1000.00"
        )
        self.account_c = self.create_personal_account(
            self.user_c, "Conto C", "1000.00"
        )
        self.today = timezone.localdate().isoformat()

    def as_user(self, user):
        self.client.force_authenticate(user=user)

    def create_personal_account(self, user, name, initial):
        self.as_user(user)
        response = self.client.post(
            reverse("finance-accounts"),
            {"name": name, "type": "checking", "initial_balance": initial},
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def create_group(self, user, name="Famiglia"):
        self.as_user(user)
        response = self.client.post(
            reverse("finance-groups"), {"name": name}, format="json"
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def invite(self, group_id, actor, invitee):
        self.as_user(actor)
        response = self.client.post(
            reverse("finance-group-members", args=[group_id]),
            {"user_id": invitee.id},
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def accept(self, user, invitation_id, account_id=None):
        self.as_user(user)
        payload = {}
        if account_id is not None:
            payload["personal_account_id"] = account_id
        response = self.client.post(
            reverse("finance-group-invitation-accept", args=[invitation_id]),
            payload,
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def make_member(self, group_id, actor, user, account_id):
        invitation = self.invite(group_id, actor, user)
        return self.accept(user, invitation["id"], account_id)

    def create_group_account(self, group_id, actor, name="Cassa"):
        self.as_user(actor)
        response = self.client.post(
            reverse("finance-group-accounts", args=[group_id]),
            {"name": name, "type": "cash"},
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def topup(self, group_id, account_id, actor, amount, personal_account_id):
        self.as_user(actor)
        response = self.client.post(
            reverse("finance-group-account-topup", args=[group_id, account_id]),
            {
                "amount": amount,
                "date": self.today,
                "personal_account_id": personal_account_id,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def group_balance(self, group_id, actor):
        self.as_user(actor)
        response = self.client.get(
            reverse("finance-group-balances", args=[group_id])
        )
        self.assertEqual(response.status_code, 200, response.data)
        return response.data

    def personal_balance(self, account_id):
        return Account.objects.get(pk=account_id).balance


class GroupCreationTests(GroupTestBase):
    def test_create_group_makes_creator_permanent_admin(self):
        group = self.create_group(self.user_a)
        self.assertEqual(group["role"], GroupMember.Role.PERMANENT_ADMIN)
        self.assertTrue(group["default_account"] is None)
        member = GroupMember.objects.get(group_id=group["id"], user=self.user_a)
        self.assertEqual(member.role, GroupMember.Role.PERMANENT_ADMIN)
        self.assertEqual(member.personal_account_id, self.account_a["id"])
        self.as_user(self.user_a)
        listing = self.client.get(reverse("finance-groups")).data
        self.assertEqual([item["id"] for item in listing["groups"]], [group["id"]])

    def test_group_account_is_not_a_personal_account(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.as_user(self.user_a)
        personal = self.client.get(reverse("finance-accounts")).data["accounts"]
        self.assertNotIn(account["id"], [item["id"] for item in personal])
        detail = self.client.get(reverse("finance-group-detail", args=[group["id"]])).data
        self.assertEqual(detail["default_account"]["id"], account["id"])
        self.assertEqual(detail["accounts"][0]["id"], account["id"])

    def test_non_member_cannot_access_group(self):
        group = self.create_group(self.user_a)
        self.as_user(self.user_b)
        response = self.client.get(reverse("finance-group-detail", args=[group["id"]]))
        self.assertEqual(response.status_code, 403)


class GroupInvitationTests(GroupTestBase):
    def test_invite_and_accept_creates_member(self):
        group = self.create_group(self.user_a)
        invitation = self.invite(group["id"], self.user_a, self.user_b)
        self.as_user(self.user_b)
        inbox = self.client.get(reverse("finance-group-invitations")).data
        self.assertEqual(len(inbox["invitations"]), 1)
        member = self.accept(self.user_b, invitation["id"], self.account_b["id"])
        self.assertEqual(member["role"], GroupMember.Role.USER)
        self.assertEqual(member["personal_account"], self.account_b["id"])
        self.assertTrue(
            GroupMember.objects.filter(
                group_id=group["id"], user=self.user_b, left_at__isnull=True
            ).exists()
        )

    def test_only_admin_can_invite(self):
        group = self.create_group(self.user_a)
        self.make_member(group["id"], self.user_a, self.user_b, self.account_b["id"])
        self.as_user(self.user_b)
        response = self.client.post(
            reverse("finance-group-members", args=[group["id"]]),
            {"user_id": self.user_c.id},
            format="json",
        )
        self.assertEqual(response.status_code, 403)

    def test_decline_invitation(self):
        group = self.create_group(self.user_a)
        invitation = self.invite(group["id"], self.user_a, self.user_b)
        self.as_user(self.user_b)
        response = self.client.post(
            reverse("finance-group-invitation-decline", args=[invitation["id"]])
        )
        self.assertEqual(response.status_code, 200)
        self.assertFalse(
            GroupMember.objects.filter(
                group_id=group["id"], user=self.user_b
            ).exists()
        )


class GroupAccountTests(GroupTestBase):
    def test_topup_moves_money_and_keeps_group_out_of_personal_register(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.topup(group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        self.assertEqual(self.personal_balance(self.account_a["id"]), D("900.00"))
        self.assertEqual(Account.all_objects.get(pk=account["id"]).balance, D("100.00"))
        self.as_user(self.user_a)
        personal = self.client.get(reverse("finance-transactions")).data
        kinds = [item["kind"] for item in personal["transactions"]]
        self.assertIn(Transaction.Kind.EXPENSE, kinds)
        self.assertNotIn(Transaction.Kind.GROUP_TOPUP, kinds)
        movements = self.client.get(
            reverse("finance-group-movements", args=[group["id"]])
        ).data["movements"]
        self.assertEqual(movements[0]["kind"], Transaction.Kind.GROUP_TOPUP)

    def test_admin_transfer_between_group_accounts(self):
        group = self.create_group(self.user_a)
        first = self.create_group_account(group["id"], self.user_a, "Cassa")
        second = self.create_group_account(group["id"], self.user_a, "Banca")
        self.topup(group["id"], first["id"], self.user_a, "100.00", self.account_a["id"])
        self.as_user(self.user_a)
        response = self.client.post(
            reverse("finance-group-transfer", args=[group["id"]]),
            {
                "from_account_id": first["id"],
                "to_account_id": second["id"],
                "amount": "40.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(Account.all_objects.get(pk=first["id"]).balance, D("60.00"))
        self.assertEqual(Account.all_objects.get(pk=second["id"]).balance, D("40.00"))
        self.as_user(self.user_b)
        denied = self.client.post(
            reverse("finance-group-transfer", args=[group["id"]]),
            {
                "from_account_id": first["id"],
                "to_account_id": second["id"],
                "amount": "1.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(denied.status_code, 403)

    def test_group_account_with_movements_can_only_be_archived(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.topup(group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        self.as_user(self.user_a)
        deleted = self.client.delete(
            reverse("finance-group-account-detail", args=[group["id"], account["id"]])
        )
        self.assertEqual(deleted.status_code, 400)
        archived = self.client.patch(
            reverse("finance-group-account-detail", args=[group["id"], account["id"]]),
            {"archived": True},
            format="json",
        )
        self.assertEqual(archived.status_code, 400)
        replacement = self.create_group_account(group["id"], self.user_a, "Banca")
        archived = self.client.patch(
            reverse("finance-group-account-detail", args=[group["id"], account["id"]]),
            {"archived": True},
            format="json",
        )
        self.assertEqual(archived.status_code, 200)
        self.assertEqual(
            Group.objects.get(pk=group["id"]).default_account_id, replacement["id"]
        )

    def test_group_transfer_with_insufficient_funds_is_rejected(self):
        group = self.create_group(self.user_a)
        first = self.create_group_account(group["id"], self.user_a, "Cassa")
        second = self.create_group_account(group["id"], self.user_a, "Banca")
        self.topup(group["id"], first["id"], self.user_a, "50.00", self.account_a["id"])
        self.as_user(self.user_a)
        response = self.client.post(
            reverse("finance-group-transfer", args=[group["id"]]),
            {
                "from_account_id": first["id"],
                "to_account_id": second["id"],
                "amount": "100.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(Account.all_objects.get(pk=first["id"]).balance, D("50.00"))
        self.assertEqual(Account.all_objects.get(pk=second["id"]).balance, D("0.00"))

    def test_group_deletion_requires_zero_balances_and_permanent_admin(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.topup(group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        self.as_user(self.user_a)
        blocked = self.client.delete(
            reverse("finance-group-detail", args=[group["id"]])
        )
        self.assertEqual(blocked.status_code, 400)
        withdrawal = self.client.post(
            reverse("finance-group-cash-requests", args=[group["id"]]),
            {
                "kind": "withdrawal",
                "account_id": account["id"],
                "amount": "100.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(withdrawal.status_code, 201, withdrawal.data)
        deleted = self.client.delete(
            reverse("finance-group-detail", args=[group["id"]])
        )
        self.assertEqual(deleted.status_code, 204)
        self.assertFalse(Group.objects.filter(pk=group["id"]).exists())


class GroupExpenseTests(GroupTestBase):
    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.member_c = self.make_member(
            self.group["id"], self.user_a, self.user_c, self.account_c["id"]
        )
        self.member_a = GroupMember.objects.get(
            group_id=self.group["id"], user=self.user_a
        )

    def create_expense(self, shares, amount="90.00", source="personal", actor=None):
        self.as_user(actor or self.user_a)
        response = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": source,
                "amount": amount,
                "date": self.today,
                "description": "Cena",
                "shares": shares,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        return response.data

    def test_personal_expense_with_equal_shares_and_contest(self):
        expense = self.create_expense(
            [
                {"member_id": self.member_b["id"], "mode": "equal"},
                {"member_id": self.member_c["id"], "mode": "equal"},
            ]
        )
        self.assertEqual(len(expense["shares"]), 2)
        self.assertEqual(expense["shares"][0]["amount"], "45.00")
        self.assertEqual(self.personal_balance(self.account_a["id"]), D("910.00"))
        share_b = next(
            share for share in expense["shares"] if share["debtor_member_id"] == self.member_b["id"]
        )
        share_c = next(
            share for share in expense["shares"] if share["debtor_member_id"] == self.member_c["id"]
        )
        self.as_user(self.user_b)
        accepted = self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share_b["id"]]),
            {"status": "accepted"},
            format="json",
        )
        self.assertEqual(accepted.status_code, 200)
        self.as_user(self.user_c)
        contested = self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share_c["id"]]),
            {"status": "contested"},
            format="json",
        )
        self.assertEqual(contested.status_code, 200)
        balances = self.group_balance(self.group["id"], self.user_a)
        by_member = {row["member_id"]: row for row in balances["members"]}
        self.assertEqual(by_member[self.member_b["id"]]["net"], "-45.00")
        self.assertEqual(by_member[self.member_c["id"]]["net"], "0.00")
        self.assertEqual(by_member[self.member_a.id]["net"], "45.00")
        self.as_user(self.user_a)
        resolved = self.client.post(
            reverse("finance-group-share-resolve", args=[self.group["id"], share_c["id"]]),
            {"resolution": "reduce", "amount": "40.00"},
            format="json",
        )
        self.assertEqual(resolved.status_code, 200, resolved.data)
        self.assertEqual(resolved.data["amount"], "40.00")
        balances = self.group_balance(self.group["id"], self.user_a)
        by_member = {row["member_id"]: row for row in balances["members"]}
        self.assertEqual(by_member[self.member_c["id"]]["net"], "-40.00")
        self.assertEqual(by_member[self.member_a.id]["net"], "85.00")

    def test_update_before_settlement_resets_shares_and_delete_reverses(self):
        expense = self.create_expense(
            [{"member_id": self.member_b["id"], "mode": "fixed", "value": "30.00"}]
        )
        share = expense["shares"][0]
        self.as_user(self.user_b)
        self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share["id"]]),
            {"status": "accepted"},
            format="json",
        )
        self.as_user(self.user_a)
        updated = self.client.patch(
            reverse("finance-group-expense-detail", args=[self.group["id"], expense["id"]]),
            {
                "amount": "60.00",
                "shares": [
                    {"member_id": self.member_b["id"], "mode": "fixed", "value": "20.00"}
                ],
            },
            format="json",
        )
        self.assertEqual(updated.status_code, 200, updated.data)
        new_share = updated.data["shares"][0]
        self.assertEqual(new_share["amount"], "20.00")
        self.assertEqual(new_share["status"], GroupShare.Status.PENDING)
        deleted = self.client.delete(
            reverse("finance-group-expense-detail", args=[self.group["id"], expense["id"]])
        )
        self.assertEqual(deleted.status_code, 204)
        self.assertEqual(self.personal_balance(self.account_a["id"]), D("1000.00"))

    def test_group_account_expense_needs_admin_for_normal_member(self):
        account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(self.group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        self.as_user(self.user_b)
        response = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "group",
                "amount": "30.00",
                "date": self.today,
                "description": "Cassa",
                "account_id": account["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["status"], GroupExpense.Status.PENDING)
        self.assertEqual(Account.all_objects.get(pk=account["id"]).balance, D("100.00"))
        self.as_user(self.user_a)
        approved = self.client.post(
            reverse(
                "finance-group-expense-approve",
                args=[self.group["id"], response.data["id"]],
            )
        )
        self.assertEqual(approved.status_code, 200, approved.data)
        self.assertEqual(approved.data["status"], GroupExpense.Status.APPROVED)
        self.assertEqual(Account.all_objects.get(pk=account["id"]).balance, D("70.00"))

    def test_settlement_allocates_fifo_and_locks_expense(self):
        expense = self.create_expense(
            [{"member_id": self.member_b["id"], "mode": "fixed", "value": "30.00"}]
        )
        share = expense["shares"][0]
        self.as_user(self.user_b)
        self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share["id"]]),
            {"status": "accepted"},
            format="json",
        )
        response = self.client.post(
            reverse("finance-group-settlements", args=[self.group["id"]]),
            {
                "from_member_id": self.member_b["id"],
                "to_member_id": self.member_a.id,
                "amount": "30.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        share_obj = GroupShare.objects.get(pk=share["id"])
        self.assertEqual(share_obj.settled_amount, D("30.00"))
        self.assertIsNotNone(GroupExpense.objects.get(pk=expense["id"]).locked_at)
        self.assertEqual(self.personal_balance(self.account_b["id"]), D("970.00"))
        self.assertEqual(self.personal_balance(self.account_a["id"]), D("940.00"))
        self.as_user(self.user_a)
        locked = self.client.patch(
            reverse("finance-group-expense-detail", args=[self.group["id"], expense["id"]]),
            {"amount": "100.00"},
            format="json",
        )
        self.assertEqual(locked.status_code, 400)

    def test_overpayment_creates_credit(self):
        expense = self.create_expense(
            [{"member_id": self.member_b["id"], "mode": "fixed", "value": "30.00"}]
        )
        share = expense["shares"][0]
        self.as_user(self.user_b)
        self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share["id"]]),
            {"status": "accepted"},
            format="json",
        )
        response = self.client.post(
            reverse("finance-group-settlements", args=[self.group["id"]]),
            {
                "from_member_id": self.member_b["id"],
                "to_member_id": self.member_a.id,
                "amount": "50.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(GroupSettlement.objects.get().credit_amount, D("20.00"))
        balances = self.group_balance(self.group["id"], self.user_a)
        by_member = {row["member_id"]: row for row in balances["members"]}
        self.assertEqual(by_member[self.member_b["id"]]["credit"], "20.00")


class GroupCashRequestTests(GroupTestBase):
    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.member_a = GroupMember.objects.get(
            group_id=self.group["id"], user=self.user_a
        )
        self.account = self.create_group_account(self.group["id"], self.user_a)
        self.topup(self.group["id"], self.account["id"], self.user_a, "100.00", self.account_a["id"])
        self.b_account = self.create_group_account(self.group["id"], self.user_a, "Liquidità")
        self.topup(self.group["id"], self.b_account["id"], self.user_a, "20.00", self.account_a["id"])

    def test_withdrawal_requires_admin_and_checks_funds(self):
        self.as_user(self.user_b)
        response = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "withdrawal",
                "account_id": self.account["id"],
                "amount": "20.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["status"], GroupCashRequest.Status.PENDING)
        self.as_user(self.user_a)
        approved = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], response.data["id"]],
            )
        )
        self.assertEqual(approved.status_code, 200, approved.data)
        self.assertEqual(approved.data["status"], GroupCashRequest.Status.PAID)
        self.assertEqual(Account.all_objects.get(pk=self.account["id"]).balance, D("80.00"))
        self.assertEqual(self.personal_balance(self.account_b["id"]), D("1020.00"))

    def test_withdrawal_with_insufficient_funds_is_rejected(self):
        self.as_user(self.user_b)
        created = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "withdrawal",
                "account_id": self.b_account["id"],
                "amount": "100.00",
                "date": self.today,
            },
            format="json",
        ).data
        self.as_user(self.user_a)
        approved = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], created["id"]],
            )
        )
        self.assertEqual(approved.status_code, 400)
        self.assertEqual(Account.all_objects.get(pk=self.b_account["id"]).balance, D("20.00"))

    def test_admin_withdrawal_is_immediate(self):
        self.as_user(self.user_a)
        response = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "withdrawal",
                "account_id": self.account["id"],
                "amount": "10.00",
                "date": self.today,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data["status"], GroupCashRequest.Status.PAID)
        self.assertEqual(Account.all_objects.get(pk=self.account["id"]).balance, D("90.00"))

    def test_reimbursement_pays_partially_and_then_remainder(self):
        self.as_user(self.user_b)
        expense = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": "30.00",
                "date": self.today,
                "description": "Anticipo",
                "shares": [],
            },
            format="json",
        ).data
        self.as_user(self.user_b)
        request = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": self.b_account["id"],
                "amount": "30.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        ).data
        self.as_user(self.user_a)
        # solo 20 disponibili: il rimborso paga 20 e resta 10 in attesa
        paid = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], request["id"]],
            )
        )
        self.assertEqual(paid.status_code, 200, paid.data)
        self.assertEqual(paid.data["status"], GroupCashRequest.Status.PENDING)
        self.assertEqual(paid.data["paid_amount"], "20.00")
        self.assertEqual(Account.all_objects.get(pk=self.b_account["id"]).balance, D("0.00"))
        self.assertEqual(self.personal_balance(self.account_b["id"]), D("990.00"))
        # ricarica e nuova approvazione per il residuo
        self.topup(self.group["id"], self.b_account["id"], self.user_a, "10.00", self.account_a["id"])
        self.as_user(self.user_a)
        paid_again = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], request["id"]],
            )
        )
        self.assertEqual(paid_again.status_code, 200, paid_again.data)
        self.assertEqual(paid_again.data["status"], GroupCashRequest.Status.PAID)
        self.assertEqual(paid_again.data["paid_amount"], "30.00")
        self.assertEqual(self.personal_balance(self.account_b["id"]), D("1000.00"))


    def test_reimbursement_respects_fifo(self):
        self.as_user(self.user_b)
        first_expense = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": "10.00",
                "date": self.today,
                "description": "Primo anticipo",
                "shares": [],
            },
            format="json",
        ).data
        second_expense = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": "10.00",
                "date": self.today,
                "description": "Secondo anticipo",
                "shares": [],
            },
            format="json",
        ).data
        first = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": self.b_account["id"],
                "amount": "10.00",
                "date": self.today,
                "expense_id": first_expense["id"],
            },
            format="json",
        ).data
        second = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": self.b_account["id"],
                "amount": "10.00",
                "date": self.today,
                "expense_id": second_expense["id"],
            },
            format="json",
        ).data
        self.as_user(self.user_a)
        blocked = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], second["id"]],
            )
        )
        self.assertEqual(blocked.status_code, 400)
        approved = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], first["id"]],
            )
        )
        self.assertEqual(approved.status_code, 200, approved.data)


class GroupMembershipTests(GroupTestBase):
    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.member_c = self.make_member(
            self.group["id"], self.user_a, self.user_c, self.account_c["id"]
        )

    def test_permanent_admin_can_transfer_role_and_then_leave(self):
        self.as_user(self.user_a)
        response = self.client.post(
            reverse("finance-group-transfer-admin", args=[self.group["id"]]),
            {"member_id": self.member_b["id"]},
            format="json",
        )
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual(
            GroupMember.objects.get(pk=self.member_b["id"]).role,
            GroupMember.Role.PERMANENT_ADMIN,
        )
        self.assertEqual(
            GroupMember.objects.get(group_id=self.group["id"], user=self.user_a).role,
            GroupMember.Role.ADMIN,
        )
        left = self.client.post(
            reverse("finance-group-leave", args=[self.group["id"]])
        )
        self.assertEqual(left.status_code, 204)

    def test_member_with_open_share_cannot_leave(self):
        self.as_user(self.user_a)
        expense = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": "30.00",
                "date": self.today,
                "description": "Cena",
                "shares": [
                    {"member_id": self.member_b["id"], "mode": "fixed", "value": "30.00"}
                ],
            },
            format="json",
        ).data
        share = expense["shares"][0]
        self.as_user(self.user_b)
        self.client.patch(
            reverse("finance-group-share-response", args=[self.group["id"], share["id"]]),
            {"status": "accepted"},
            format="json",
        )
        left = self.client.post(
            reverse("finance-group-leave", args=[self.group["id"]])
        )
        self.assertEqual(left.status_code, 400)

    def test_user_can_be_removed_and_permanent_admin_cannot(self):
        self.as_user(self.user_a)
        removed = self.client.delete(
            reverse("finance-group-member-detail", args=[self.group["id"], self.member_c["id"]])
        )
        self.assertEqual(removed.status_code, 204)
        self.assertIsNotNone(GroupMember.objects.get(pk=self.member_c["id"]).left_at)
        permanent = GroupMember.objects.get(
            group_id=self.group["id"], user=self.user_a
        )
        denied = self.client.delete(
            reverse("finance-group-member-detail", args=[self.group["id"], permanent.id])
        )
        self.assertEqual(denied.status_code, 400)

    def test_notifications_are_created_in_app(self):
        self.as_user(self.user_b)
        inbox = self.client.get(reverse("finance-group-notifications")).data
        self.assertGreaterEqual(len(inbox["notifications"]), 1)
        self.client.post(reverse("finance-group-notifications"), {}, format="json")
        inbox = self.client.get(reverse("finance-group-notifications")).data
        self.assertTrue(all(item["is_read"] for item in inbox["notifications"]))


class GroupIsolationTests(GroupTestBase):
    def test_group_transactions_are_not_in_personal_register_or_dashboard(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.topup(group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        self.as_user(self.user_a)
        register = self.client.get(reverse("finance-transactions")).data
        kinds = [item["kind"] for item in register["transactions"]]
        self.assertNotIn(Transaction.Kind.GROUP_TOPUP, kinds)
        dashboard = self.client.get(reverse("finance-dashboard")).data
        self.assertEqual(dashboard["total_savings"], "0.00")
        # il conto di gruppo non entra nei conti personali né nel saldo totale
        personal_accounts = self.client.get(reverse("finance-accounts")).data["accounts"]
        self.assertNotIn(account["id"], [item["id"] for item in personal_accounts])
        self.assertEqual(dashboard["total_balance"], "900.00")

    def test_group_linked_personal_transaction_cannot_be_edited_or_deleted(self):
        group = self.create_group(self.user_a)
        account = self.create_group_account(group["id"], self.user_a)
        self.topup(group["id"], account["id"], self.user_a, "100.00", self.account_a["id"])
        movement = (
            Transaction.objects.filter(
                profile__user=self.user_a, kind=Transaction.Kind.EXPENSE
            )
            .order_by("-id")
            .first()
        )
        self.assertIsNotNone(movement)
        self.as_user(self.user_a)
        patched = self.client.patch(
            reverse("finance-transaction-detail", args=[movement.id]),
            {"kind": "expense", "date": self.today, "amount": "1.00"},
            format="json",
        )
        self.assertEqual(patched.status_code, 400)
        deleted = self.client.delete(
            reverse("finance-transaction-detail", args=[movement.id])
        )
        self.assertEqual(deleted.status_code, 400)
        self.assertTrue(Transaction.objects.filter(pk=movement.id).exists())
