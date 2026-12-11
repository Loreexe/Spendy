"""Regression tests for the 2026-12-10 backend scan (BUG-053/055/056)."""

import csv
import hashlib
import io
import json
import uuid
import zipfile
from decimal import Decimal

from django.urls import reverse

from .archive import build_archive, restore_archive
from .imports import analyze, confirm
from .models import Account, Profile, SavingsAccount
from .test_groups import GroupTestBase
from .tests import FinanceTestBase

D = Decimal


class SavingsBalanceRegressions(FinanceTestBase):
    def _fund(self, amount="100.00", spent="80.00"):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        deposit = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": amount,
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        ).data
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa dal fondo",
                "amount": spent,
                "savings": savings["id"],
            }
        )
        return account, savings, deposit

    def test_delete_deposit_cannot_make_savings_negative(self):
        _account, savings, deposit = self._fund()
        response = self.client.delete(
            reverse("finance-transaction-detail", args=[deposit["id"]])
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            SavingsAccount.objects.get(pk=savings["id"]).balance, D("20.00")
        )

    def test_edit_deposit_away_cannot_make_savings_negative(self):
        account, savings, deposit = self._fund()
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[deposit["id"]]),
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Ora è una spesa",
                "amount": "10.00",
                "account": account["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            SavingsAccount.objects.get(pk=savings["id"]).balance, D("20.00")
        )

    def test_retarget_deposit_cannot_make_old_savings_negative(self):
        account, savings, deposit = self._fund()
        other = self.create_savings(account["id"], name="Secondo").data
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[deposit["id"]]),
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento spostato",
                "amount": "100.00",
                "from_account": account["id"],
                "to_savings": other["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertEqual(
            SavingsAccount.objects.get(pk=savings["id"]).balance, D("20.00")
        )
        self.assertEqual(
            SavingsAccount.objects.get(pk=other["id"]).balance, D("0.00")
        )


class ImportRegressions(FinanceTestBase):
    ROWS = [
        {
            "row_number": 2,
            "date": "01-01-2026",
            "description": "Saldo iniziale",
            "category": "",
            "account": "Banca",
            "amount": "-100,00",
            "time": "12:00",
        },
        {
            "row_number": 3,
            "date": "02-01-2026",
            "description": "Spesa",
            "category": "",
            "account": "Banca",
            "amount": "10,00",
            "time": "12:00",
        },
    ]

    def _profile(self):
        self.client.get(reverse("finance-profile"))
        return Profile.objects.get(user=self.user)

    def test_reimport_does_not_duplicate_opening(self):
        profile = self._profile()
        confirm(self.ROWS, profile, date_format="DD-MM-YYYY", decimal_separator=",")
        account = Account.objects.get(profile=profile, name="Banca")
        self.assertEqual(account.balance, D("90.00"))
        second = analyze(
            self.ROWS, profile, date_format="DD-MM-YYYY", decimal_separator=","
        )
        self.assertFalse(second["summary"]["can_confirm"])
        opening_row, _spent = second["rows"]
        self.assertTrue(
            any(e["code"] == "duplicate_in_database" for e in opening_row["errors"])
        )


class ArchiveRegressions(FinanceTestBase):
    def _tampered_archive_with_negative_balance(self):
        self.create_account(initial="100.00")
        profile = Profile.objects.get(user=self.user)
        with zipfile.ZipFile(io.BytesIO(build_archive(profile))) as archive:
            contents = {name: archive.read(name) for name in archive.namelist()}
        manifest = json.loads(contents["manifest.json"].decode("utf-8"))

        def read_csv(name):
            return list(
                csv.reader(
                    io.StringIO(contents[name].decode("utf-8-sig")), delimiter=";"
                )
            )

        def write_csv(rows):
            buffer = io.StringIO()
            csv.writer(buffer, delimiter=";", lineterminator="\r\n").writerows(rows)
            return b"\xef\xbb\xbf" + buffer.getvalue().encode("utf-8")

        movimenti = read_csv("movimenti.csv")
        righe = read_csv("righe.csv")
        movements_header = movimenti[0]
        righe_header = righe[0]
        self.assertIn("uuid", movements_header)
        movimenti.append(
            [
                "2",
                "expense",
                "Spesa",
                self.today.isoformat(),
                "Spesa grande",
                "150,00",
                "2026-12-10T00:00:00+00:00",
                "2026-12-10T00:00:00+00:00",
                "",
                "",
                str(uuid.uuid4()),
                "12:00",
            ]
        )
        righe.append(
            ["2", "2", "1", "Contanti", "", "", "principal", "Principale", "-150,00"]
        )
        self.assertEqual(len(movimenti[0]), len(movimenti[-1]))
        self.assertEqual(len(righe_header), len(righe[-1]))
        contents["movimenti.csv"] = write_csv(movimenti)
        contents["righe.csv"] = write_csv(righe)
        manifest["conteggi"]["movimenti"] = len(movimenti) - 1
        manifest["conteggi"]["righe"] = len(righe) - 1
        manifest["file"]["movimenti.csv"] = {
            "righe": len(movimenti) - 1,
            "sha256": hashlib.sha256(contents["movimenti.csv"]).hexdigest(),
        }
        manifest["file"]["righe.csv"] = {
            "righe": len(righe) - 1,
            "sha256": hashlib.sha256(contents["righe.csv"]).hexdigest(),
        }
        contents["manifest.json"] = json.dumps(manifest, ensure_ascii=False).encode(
            "utf-8"
        )
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, data in contents.items():
                archive.writestr(name, data)
        return buffer.getvalue()

    def test_restore_archive_with_negative_balance_is_rejected(self):
        from django.core.files.uploadedfile import SimpleUploadedFile

        from accounts.models import User

        tampered = self._tampered_archive_with_negative_balance()
        other = User.objects.create_user(
            email="dest@example.com",
            password="Spendy-Scan-2026",
            status=User.Status.ACTIVE,
        )
        self.client.force_authenticate(user=other)
        self.client.get(reverse("finance-profile"))
        dest_profile = Profile.objects.get(user=other)
        upload = SimpleUploadedFile(
            "a.zip", tampered, content_type="application/zip"
        )
        response = self.client.post(
            reverse("finance-import-archive-analyze"),
            {"file": upload},
            format="multipart",
        )
        self.assertEqual(response.status_code, 400)
        self.assertIn("negativo", str(response.data))
        # Direct restore must also refuse and leave nothing behind.
        upload = SimpleUploadedFile(
            "a.zip", tampered, content_type="application/zip"
        )
        with self.assertRaises(Exception):
            restore_archive(tampered, dest_profile)
        self.assertFalse(Account.objects.filter(profile=dest_profile).exists())


class TrashRegressions(FinanceTestBase):
    def _trash_post(self, action, item_type, item_id):
        return self.client.post(
            reverse(f"finance-trash-{action}"),
            {"type": item_type, "id": item_id},
            format="json",
        )

    def test_purge_account_with_trashed_savings_is_400(self):
        account = self.create_account(initial="0.00").data
        savings = self.create_savings(account["id"]).data
        self.client.delete(reverse("finance-savings-detail", args=[savings["id"]]))
        self.client.delete(reverse("finance-account-detail", args=[account["id"]]))
        response = self._trash_post("purge", "account", account["id"])
        self.assertEqual(response.status_code, 400)
        self.assertTrue(Account.all_objects.filter(pk=account["id"]).exists())

    def test_purge_category_used_by_trashed_movement_is_400(self):
        from .models import Category

        account = self.create_account(initial="1000.00").data
        food = Category.objects.get(profile__user=self.user, name="Alimentari")
        movement = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "10.00",
                "account": account["id"],
                "category_id": food.id,
            }
        ).data
        self.client.delete(
            reverse("finance-transaction-detail", args=[movement["id"]])
        )
        self.client.delete(reverse("finance-category-detail", args=[food.id]))
        response = self._trash_post("purge", "category", food.id)
        self.assertEqual(response.status_code, 400)
        self.assertTrue(Category.all_objects.filter(pk=food.id).exists())

    def test_restore_savings_with_trashed_account_is_400(self):
        account = self.create_account(initial="0.00").data
        savings = self.create_savings(account["id"]).data
        self.client.delete(reverse("finance-savings-detail", args=[savings["id"]]))
        self.client.delete(reverse("finance-account-detail", args=[account["id"]]))
        response = self._trash_post("restore", "savings", savings["id"])
        self.assertEqual(response.status_code, 400)

    def test_restore_savings_restores_its_automations(self):
        account = self.create_account(initial="1000.00").data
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
        self.client.delete(reverse("finance-savings-detail", args=[savings["id"]]))
        from .models import Automation

        self.assertTrue(
            Automation.all_objects.get(pk=automation["id"]).is_deleted
        )
        response = self._trash_post("restore", "savings", savings["id"])
        self.assertEqual(response.status_code, 200)
        self.assertFalse(
            Automation.all_objects.get(pk=automation["id"]).is_deleted
        )


class ArchiveExportRegressions(FinanceTestBase):
    def _analyze_export(self):
        from django.core.files.uploadedfile import SimpleUploadedFile

        export = self.client.get(reverse("finance-export-archive"))
        self.assertEqual(export.status_code, 200)
        upload = SimpleUploadedFile(
            "a.zip", export.content, content_type="application/zip"
        )
        return self.client.post(
            reverse("finance-import-archive-analyze"),
            {"file": upload},
            format="multipart",
        )

    def test_export_after_tagged_movement_deleted(self):
        account = self.create_account(initial="100.00").data
        movement = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa taggata",
                "amount": "10.00",
                "account": account["id"],
                "tags": ["casa"],
            }
        ).data
        self.client.delete(
            reverse("finance-transaction-detail", args=[movement["id"]])
        )
        self.assertEqual(self._analyze_export().status_code, 200)

    def test_export_after_tag_deleted(self):
        from .models import Tag

        account = self.create_account(initial="100.00").data
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa taggata",
                "amount": "10.00",
                "account": account["id"],
                "tags": ["casa"],
            }
        )
        tag = Tag.objects.get(profile__user=self.user, name="casa")
        self.client.delete(reverse("finance-tag-detail", args=[tag.id]))
        self.assertEqual(self._analyze_export().status_code, 200)

    def test_export_after_automation_deleted(self):
        account = self.create_account(initial="1000.00").data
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
        self.client.post(reverse("finance-automation-run", args=[automation["id"]]))
        self.client.delete(
            reverse("finance-automation-detail", args=[automation["id"]])
        )
        self.assertEqual(self._analyze_export().status_code, 200)

    def test_export_after_savings_deleted_with_residual(self):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Vacanze").data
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
        self.client.delete(reverse("finance-savings-detail", args=[savings["id"]]))
        self.assertEqual(self._analyze_export().status_code, 200)


class AccountColorArchiveRegressions(FinanceTestBase):
    def test_account_color_survives_archive_round_trip(self):
        from accounts.models import User as AuthUser

        created = self.client.post(
            reverse("finance-accounts"),
            {
                "name": "Banca",
                "type": "checking",
                "color": "plum",
                "initial_balance": "10.00",
            },
            format="json",
        )
        self.assertEqual(created.status_code, 201, created.data)
        export = self.client.get(reverse("finance-export-archive"))
        with zipfile.ZipFile(io.BytesIO(export.content)) as archive:
            conti = archive.read("conti.csv").decode("utf-8-sig")
        self.assertIn("colore", conti.splitlines()[0])
        self.assertIn("plum", conti)

        other = AuthUser.objects.create_user(
            email="color@example.com",
            password="Spendy-Scan-2026",
            status=AuthUser.Status.ACTIVE,
        )
        dest = Profile.objects.create(user=other)
        restore_archive(export.content, dest)
        restored = Account.objects.get(profile=dest, name="Banca")
        self.assertEqual(restored.color, "plum")


class MiscRegressions(FinanceTestBase):
    def test_expense_from_savings_with_archived_backing_is_400(self):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Salute").data
        self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "200.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {"archived": True},
            format="json",
        )
        response = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa da salvadanaio",
                "amount": "50.00",
                "savings": savings["id"],
            }
        )
        self.assertEqual(response.status_code, 400)

    def test_patch_without_description_preserves_it(self):
        account = self.create_account(initial="1000.00").data
        movement = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Cena insieme",
                "amount": "25.00",
                "account": account["id"],
            }
        ).data
        response = self.client.patch(
            reverse("finance-transaction-detail", args=[movement["id"]]),
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "amount": "30.00",
                "account": account["id"],
            },
            format="json",
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["description"], "Cena insieme")

    def test_register_export_includes_savings_expense(self):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "200.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa dal fondo",
                "amount": "50.00",
                "savings": savings["id"],
            }
        )
        export = self.client.get(reverse("finance-export"))
        text = export.content.decode("utf-8-sig")
        self.assertIn("Fondo", text)
        self.assertIn("50,00", text)


class BadInputRegressions(FinanceTestBase):
    def test_transactions_bad_account_param_is_400(self):
        self.create_account(initial="0.00")
        response = self.client.get(
            reverse("finance-transactions") + "?account=abc"
        )
        self.assertEqual(response.status_code, 400)

    def test_transactions_bad_start_param_is_400(self):
        self.create_account(initial="0.00")
        response = self.client.get(
            reverse("finance-transactions") + "?start=not-a-date"
        )
        self.assertEqual(response.status_code, 400)

    def test_export_bad_account_param_is_400(self):
        self.create_account(initial="0.00")
        response = self.client.get(reverse("finance-export") + "?account=abc")
        self.assertEqual(response.status_code, 400)

    def test_import_bad_row_number_is_row_error(self):
        self.create_account(initial="100.00")
        response = self.client.post(
            reverse("finance-import-analyze"),
            {
                "rows": [
                    {
                        "row_number": "abc",
                        "date": self.today.strftime("%d-%m-%Y"),
                        "description": "Spesa",
                        "category": "",
                        "account": "Contanti",
                        "amount": "10,00",
                        "time": "12:00",
                    }
                ]
            },
            format="json",
        )
        self.assertEqual(response.status_code, 200)
        self.assertFalse(response.data["summary"]["can_confirm"])
        codes = [e["code"] for e in response.data["rows"][0]["errors"]]
        self.assertIn("invalid_row_number", codes)


class ArchiveRobustnessRegressions(FinanceTestBase):
    def _tamper(self, filename, mutate):
        profile = Profile.objects.get(user=self.user)
        with zipfile.ZipFile(io.BytesIO(build_archive(profile))) as archive:
            contents = {name: archive.read(name) for name in archive.namelist()}
        manifest = json.loads(contents["manifest.json"].decode("utf-8"))
        rows = list(
            csv.reader(
                io.StringIO(contents[filename].decode("utf-8-sig")), delimiter=";"
            )
        )
        mutate(rows)
        buffer = io.StringIO()
        csv.writer(buffer, delimiter=";", lineterminator="\r\n").writerows(rows)
        contents[filename] = b"\xef\xbb\xbf" + buffer.getvalue().encode("utf-8")
        manifest["file"][filename] = {
            "righe": len(rows) - 1,
            "sha256": hashlib.sha256(contents[filename]).hexdigest(),
        }
        contents["manifest.json"] = json.dumps(
            manifest, ensure_ascii=False
        ).encode("utf-8")
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, data in contents.items():
                archive.writestr(name, data)
        return out.getvalue()

    def _analyze_raw(self, raw):
        from django.core.files.uploadedfile import SimpleUploadedFile

        upload = SimpleUploadedFile(
            "a.zip", raw, content_type="application/zip"
        )
        return self.client.post(
            reverse("finance-import-archive-analyze"),
            {"file": upload},
            format="multipart",
        )

    def test_archive_automation_interval_zero_rejected(self):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Fondo").data
        self.client.post(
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
        )

        def mutate(rows):
            column = rows[0].index("ogni")
            rows[1][column] = "0"

        self.assertEqual(self._analyze_raw(self._tamper("automazioni.csv", mutate)).status_code, 400)

    def test_archive_duplicate_uuid_rejected(self):
        self.create_account(name="Uno", initial="10.00")
        self.create_account(name="Due", initial="20.00", type_="checking")

        def mutate(rows):
            uuid_column = rows[0].index("uuid")
            rows[2][uuid_column] = rows[1][uuid_column]

        self.assertEqual(self._analyze_raw(self._tamper("conti.csv", mutate)).status_code, 400)

    def test_archive_profile_checksum_tampering_rejected(self):
        self.create_account(initial="10.00")
        profile = Profile.objects.get(user=self.user)
        with zipfile.ZipFile(io.BytesIO(build_archive(profile))) as archive:
            contents = {name: archive.read(name) for name in archive.namelist()}
        data = json.loads(contents["profilo.json"].decode("utf-8"))
        data["email"] = "tampered@example.com"
        contents["profilo.json"] = json.dumps(data, ensure_ascii=False).encode(
            "utf-8"
        )
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, payload in contents.items():
                archive.writestr(name, payload)
        self.assertEqual(self._analyze_raw(out.getvalue()).status_code, 400)


class GroupSuspectRegressions(GroupTestBase):
    """BUG-075 suspects, confirmed by reproduction on 2026-12-10."""

    def setUp(self):
        super().setUp()
        self.group = self.create_group(self.user_a)
        self.member_b = self.make_member(
            self.group["id"], self.user_a, self.user_b, self.account_b["id"]
        )
        self.b_account = self.create_group_account(
            self.group["id"], self.user_a, "Liquidità"
        )
        self.topup(
            self.group["id"], self.b_account["id"], self.user_a, "20.00",
            self.account_a["id"],
        )

    def test_reimbursement_ceiling_counts_partially_paid_then_rejected(self):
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
        paid = self.client.post(
            reverse(
                "finance-group-cash-request-approve",
                args=[self.group["id"], request["id"]],
            )
        )
        self.assertEqual(paid.data["paid_amount"], "20.00")
        rejected = self.client.post(
            reverse(
                "finance-group-cash-request-reject",
                args=[self.group["id"], request["id"]],
            ),
            {"note": "chiudo"},
            format="json",
        )
        self.assertEqual(rejected.status_code, 200)
        self.topup(
            self.group["id"], self.b_account["id"], self.user_a, "100.00",
            self.account_a["id"],
        )
        self.as_user(self.user_b)
        second = self.client.post(
            reverse("finance-group-cash-requests", args=[self.group["id"]]),
            {
                "kind": "reimbursement",
                "account_id": self.b_account["id"],
                "amount": "30.00",
                "date": self.today,
                "expense_id": expense["id"],
            },
            format="json",
        )
        # 20 already paid + 30 new would exceed the 30 expense.
        self.assertEqual(second.status_code, 400)

    def test_member_with_pending_share_cannot_leave(self):
        self.as_user(self.user_a)
        expense = self.client.post(
            reverse("finance-group-expenses", args=[self.group["id"]]),
            {
                "source": "personal",
                "amount": "30.00",
                "date": self.today,
                "description": "Cena",
                "shares": [
                    {
                        "member_id": self.member_b["id"],
                        "mode": "fixed",
                        "value": "30.00",
                    }
                ],
            },
            format="json",
        ).data
        self.assertEqual(expense["shares"][0]["status"], "pending")
        self.as_user(self.user_b)
        left = self.client.post(
            reverse("finance-group-leave", args=[self.group["id"]])
        )
        self.assertEqual(left.status_code, 400)


class VersionConflictRegressions(FinanceTestBase):
    """BUG-074 / DC-035: optimistic concurrency on account/transaction PATCH."""

    def test_account_patch_with_stale_version_conflicts(self):
        account = self.create_account(initial="100.00").data
        stale = account["updated_at"]
        renamed = self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {"name": "Nuovo nome"},
            format="json",
        )
        self.assertEqual(renamed.status_code, 200)
        conflict = self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {"name": "Altro nome", "expected_updated_at": stale},
            format="json",
        )
        self.assertEqual(conflict.status_code, 409)
        self.assertEqual(conflict.data["code"], "version_conflict")
        self.assertEqual(
            Account.objects.get(pk=account["id"]).name, "Nuovo nome"
        )
        current = self.client.patch(
            reverse("finance-account-detail", args=[account["id"]]),
            {
                "name": "Altro nome",
                "expected_updated_at": renamed.data["updated_at"],
            },
            format="json",
        )
        self.assertEqual(current.status_code, 200)

    def test_transaction_patch_with_wrong_version_conflicts(self):
        account = self.create_account(initial="1000.00").data
        movement = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "10.00",
                "account": account["id"],
            }
        ).data
        conflict = self.client.patch(
            reverse("finance-transaction-detail", args=[movement["id"]]),
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "12.00",
                "account": account["id"],
                "expected_updated_at": "2000-01-01T00:00:00Z",
            },
            format="json",
        )
        self.assertEqual(conflict.status_code, 409)
        self.assertEqual(conflict.data["code"], "version_conflict")
        ok = self.client.patch(
            reverse("finance-transaction-detail", args=[movement["id"]]),
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa",
                "amount": "12.00",
                "account": account["id"],
                "expected_updated_at": movement["updated_at"],
            },
            format="json",
        )
        self.assertEqual(ok.status_code, 200, ok.data)


class ArchiveHasDataRegressions(FinanceTestBase):
    def test_profile_with_only_trashed_data_is_not_empty(self):
        from .archive import _profile_has_data
        from .models import Profile as FinanceProfile

        account = self.create_account(initial="0.00").data
        profile = FinanceProfile.objects.get(user=self.user)
        self.client.delete(
            reverse("finance-account-detail", args=[account["id"]])
        )
        self.assertTrue(_profile_has_data(profile))
