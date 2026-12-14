"""Fase 5: archivio schema 7 (salvadanaio eliminato) e import CSV salvadanaio."""
import csv
import hashlib
import io
import json
import zipfile
from decimal import Decimal

from django.core.files.uploadedfile import SimpleUploadedFile
from django.urls import reverse

from accounts.models import User
from .models import Account, Line, Profile, SavingsAccount, Transaction
from .test_archive import ArchiveTestBase
from .tests import FinanceTestBase


def _csv_bytes(rows):
    buffer = io.StringIO()
    writer = csv.writer(buffer, delimiter=";", lineterminator="\r\n")
    writer.writerows(rows)
    return b"\xef\xbb\xbf" + buffer.getvalue().encode("utf-8")


class ArchiveDeletedSavingsTests(ArchiveTestBase):
    def make_deleted_savings_data(self):
        account = self.create_account(initial="1000.00").data
        savings = self.create_savings(account["id"], name="Salute").data
        deposit = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": "200.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.assertEqual(deposit.status_code, 201)
        response = self.client.delete(
            reverse("finance-savings-detail", args=[savings["id"]])
        )
        self.assertEqual(response.status_code, 204)
        deleted = SavingsAccount.all_objects.get(pk=savings["id"])
        self.assertTrue(deleted.is_deleted)
        self.assertIsNotNone(deleted.closing_transaction_id)
        return account, deleted

    def downgrade_to_schema6(self, content):
        contents = self.unpack(content)
        rows = self.csv_rows(contents, "salvadanai.csv")
        stripped = [row[:-3] for row in rows]
        contents["salvadanai.csv"] = _csv_bytes(stripped)
        manifest = json.loads(contents["manifest.json"].decode("utf-8"))
        manifest["schema"] = 6
        manifest["file"]["salvadanai.csv"]["righe"] = len(stripped) - 1
        manifest["file"]["salvadanai.csv"]["sha256"] = hashlib.sha256(
            contents["salvadanai.csv"]
        ).hexdigest()
        contents["manifest.json"] = json.dumps(manifest).encode("utf-8")
        return self.repack(contents)

    def test_deleted_savings_round_trip_preserves_trash_state_and_balances(self):
        account, deleted = self.make_deleted_savings_data()
        closing_uuid = str(deleted.closing_transaction.uuid)
        content = self.export_archive().content
        contents = self.unpack(content)
        manifest = json.loads(contents["manifest.json"].decode("utf-8"))
        self.assertEqual(manifest["schema"], 7)
        self.assertIn("Schema 7", " ".join(manifest["note"]))

        savings_rows = self.csv_rows(contents, "salvadanai.csv")
        header = {name: index for index, name in enumerate(savings_rows[0])}
        self.assertIn("eliminato", header)
        self.assertIn("eliminato_il", header)
        self.assertIn("transazione_chiusura_uuid", header)
        self.assertEqual(len(savings_rows), 2)
        row = savings_rows[1]
        self.assertEqual(row[header["nome"]], "Salute")
        self.assertEqual(row[header["eliminato"]], "1")
        self.assertTrue(row[header["eliminato_il"]])
        self.assertEqual(row[header["transazione_chiusura_uuid"]], closing_uuid)

        target = self.other_user("cestino@example.com")
        self.client.force_authenticate(user=target)
        analysis = self.analyze(content)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertTrue(analysis.data["can_restore"])
        self.assertEqual(analysis.data["summary"]["savings"], 1)
        self.assertEqual(analysis.data["summary"]["accounts_total"], "1000.00")
        self.assertEqual(analysis.data["summary"]["savings_total"], "0.00")

        restored = self.confirm(content)
        self.assertEqual(restored.status_code, 201, restored.data)
        profile = Profile.objects.get(user=target)
        restored_savings = SavingsAccount.all_objects.get(
            profile=profile, name="Salute"
        )
        self.assertTrue(restored_savings.is_deleted)
        self.assertIsNotNone(restored_savings.deleted_at)
        self.assertIsNone(restored_savings.deleted_by)
        self.assertIsNotNone(restored_savings.closing_transaction)
        self.assertEqual(
            restored_savings.closing_transaction.kind,
            Transaction.Kind.TRANSFER,
        )
        self.assertEqual(
            restored_savings.closing_transaction.description,
            "Saldo residuo salvadanaio Salute",
        )
        self.assertEqual(
            restored_savings.closing_transaction.lines.get(
                savings=restored_savings
            ).amount,
            Decimal("-200.00"),
        )
        self.assertFalse(
            SavingsAccount.objects.filter(profile=profile, name="Salute").exists()
        )
        restored_account = Account.objects.get(profile=profile, name="Contanti")
        self.assertEqual(restored_account.balance, Decimal("1000.00"))
        self.assertEqual(restored_savings.balance, Decimal("0.00"))
        self.assertEqual(restored_savings.backing_account, restored_account)

    def test_schema6_archive_defaults_savings_to_active(self):
        account = self.create_account(initial="100.00").data
        savings = self.create_savings(account["id"], name="Vacanze").data
        transfer = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Risparmio",
                "amount": "20.00",
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.assertEqual(transfer.status_code, 201)
        legacy = self.downgrade_to_schema6(self.export_archive().content)
        target = self.other_user("schema6@example.com")
        self.client.force_authenticate(user=target)
        analysis = self.analyze(legacy)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertEqual(analysis.data["manifest"]["schema"], 6)
        restored = self.confirm(legacy)
        self.assertEqual(restored.status_code, 201, restored.data)
        profile = Profile.objects.get(user=target)
        restored_savings = SavingsAccount.objects.get(
            profile=profile, name="Vacanze"
        )
        self.assertFalse(restored_savings.is_deleted)
        self.assertIsNone(restored_savings.deleted_at)
        self.assertIsNone(restored_savings.closing_transaction)
        self.assertEqual(restored_savings.balance, Decimal("20.00"))

    def test_schema7_rejects_invalid_closing_transaction_reference(self):
        self.make_deleted_savings_data()
        content = self.export_archive().content
        contents = self.unpack(content)
        rows = self.csv_rows(contents, "salvadanai.csv")
        header = {name: index for index, name in enumerate(rows[0])}
        closing_column = header["transazione_chiusura_uuid"]
        rows[1][closing_column] = rows[1][header["uuid"]]
        contents["salvadanai.csv"] = _csv_bytes(rows)
        manifest = json.loads(contents["manifest.json"].decode("utf-8"))
        manifest["file"]["salvadanai.csv"]["righe"] = len(rows) - 1
        manifest["file"]["salvadanai.csv"]["sha256"] = hashlib.sha256(
            contents["salvadanai.csv"]
        ).hexdigest()
        contents["manifest.json"] = json.dumps(manifest).encode("utf-8")
        response = self.analyze(self.repack(contents))
        self.assertEqual(response.status_code, 400)
        self.assertIn("transazione di chiusura", str(response.data))


class ImportSavingsExportTests(FinanceTestBase):
    def export_csv(self):
        response = self.client.get(reverse("finance-export"))
        self.assertEqual(response.status_code, 200)
        return response.content

    def upload_export(self, content):
        upload = SimpleUploadedFile(
            "movimenti.csv", content, content_type="text/csv"
        )
        return self.client.post(
            reverse("finance-import-analyze"),
            {"file": upload},
            format="multipart",
        )

    def parsed_rows(self, content):
        text = content.decode("utf-8-sig")
        return list(csv.DictReader(io.StringIO(text), delimiter=";"))

    def make_target_profile(self, email="destinazione@example.com"):
        target = User.objects.create_user(
            email=email,
            password="Spendy-Fase5-2026",
            status=User.Status.ACTIVE,
        )
        self.client.force_authenticate(user=target)
        account = self.create_account(name="Contanti", initial="0.00").data
        savings = self.create_savings(account["id"], name="Salute").data
        return target, account, savings

    def make_source_with_savings_expense(self, amount="80.00", savings_amount="200.00"):
        account = self.create_account(name="Contanti", initial="1000.00").data
        savings = self.create_savings(account["id"], name="Salute").data
        deposit = self.create_transaction(
            {
                "kind": "transfer",
                "date": self.today.isoformat(),
                "description": "Versamento",
                "amount": savings_amount,
                "from_account": account["id"],
                "to_savings": savings["id"],
            }
        )
        self.assertEqual(deposit.status_code, 201)
        expense = self.create_transaction(
            {
                "kind": "expense",
                "date": self.today.isoformat(),
                "description": "Spesa da salvadanaio",
                "amount": amount,
                "savings": savings["id"],
                "confirm_coverage": True,
            }
        )
        self.assertEqual(expense.status_code, 201)
        return account, savings

    def test_full_savings_expense_export_import_has_no_ghost_account_and_dedups(self):
        self.make_source_with_savings_expense(amount="50.00")
        content = self.export_csv()
        exported = self.parsed_rows(content)
        savings_rows = [
            row for row in exported if row["conto"] == "Salute"
        ]
        self.assertTrue(
            any(
                row["descrizione"] == "Spesa da salvadanaio"
                and row["importo"] == "50,00"
                for row in savings_rows
            )
        )

        # Reimport nello stesso profilo: tutte le righe sono già presenti.
        analysis = self.upload_export(content)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertFalse(analysis.data["summary"]["can_confirm"])
        codes = [
            error["code"]
            for row in analysis.data["rows"]
            for error in row["errors"]
        ]
        self.assertEqual(codes.count("duplicate_in_database"), len(exported))

        target, account, savings = self.make_target_profile()
        analysis = self.upload_export(content)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertTrue(analysis.data["summary"]["can_confirm"], analysis.data)
        self.assertEqual(analysis.data["summary"]["accounts_to_create"], 0)
        confirm = self.client.post(
            reverse("finance-import-confirm"),
            {"rows": analysis.data["rows"]},
            format="json",
        )
        self.assertEqual(confirm.status_code, 201, confirm.data)
        self.assertEqual(confirm.data["created_accounts"], [])
        profile = Profile.objects.get(user=target)
        self.assertEqual(Account.objects.filter(profile=profile).count(), 1)
        self.assertFalse(
            Account.objects.filter(profile=profile, name="Salute").exists()
        )
        account = Account.objects.get(profile=profile, name="Contanti")
        savings = SavingsAccount.objects.get(profile=profile, name="Salute")
        self.assertEqual(account.balance, Decimal("800.00"))
        self.assertEqual(savings.balance, Decimal("150.00"))
        expense = Transaction.objects.get(
            profile=profile, description="Spesa da salvadanaio"
        )
        self.assertEqual(expense.kind, Transaction.Kind.EXPENSE)
        self.assertEqual(expense.amount, Decimal("50.00"))
        lines = list(expense.lines.order_by("id"))
        self.assertEqual(len(lines), 3)
        savings_line = next(line for line in lines if line.savings_id)
        self.assertEqual(savings_line.savings, savings)
        self.assertEqual(savings_line.amount, Decimal("-50.00"))
        self.assertEqual(
            sum(line.amount for line in lines if line.account_id), Decimal("0.00")
        )
        self.assertEqual(
            Line.objects.filter(
                transaction__profile=profile, transaction__description="Spesa da salvadanaio"
            ).count(),
            3,
        )
        self.assertEqual(
            confirm.data["accounts"],
            [
                {"name": "Contanti", "balance": "800.00"},
                {"name": "Salute", "balance": "150.00"},
            ],
        )

    def test_partial_savings_expense_export_import_preserves_balances(self):
        account, savings = self.make_source_with_savings_expense(
            amount="80.00", savings_amount="30.00"
        )
        content = self.export_csv()
        exported = self.parsed_rows(content)
        mixed_rows = [
            row
            for row in exported
            if row["descrizione"] == "Spesa da salvadanaio"
        ]
        self.assertEqual(
            sorted((row["conto"], row["importo"]) for row in mixed_rows),
            [("Contanti", "50,00"), ("Salute", "30,00")],
        )

        # Anche nello stesso profilo la deduplica riconosce le due righe.
        analysis = self.upload_export(content)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertFalse(analysis.data["summary"]["can_confirm"])
        mixed_analysis = [
            row
            for row in analysis.data["rows"]
            if row["description"] == "Spesa da salvadanaio"
        ]
        self.assertTrue(all(row["errors"] for row in mixed_analysis))
        self.assertTrue(
            all(
                any(error["code"] == "duplicate_in_database" for error in row["errors"])
                for row in mixed_analysis
            )
        )

        target, _account, _savings = self.make_target_profile("parziale@example.com")
        analysis = self.upload_export(content)
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertTrue(analysis.data["summary"]["can_confirm"], analysis.data)
        confirm = self.client.post(
            reverse("finance-import-confirm"),
            {"rows": analysis.data["rows"]},
            format="json",
        )
        self.assertEqual(confirm.status_code, 201, confirm.data)
        self.assertEqual(confirm.data["created_accounts"], [])
        profile = Profile.objects.get(user=target)
        self.assertEqual(Account.objects.filter(profile=profile).count(), 1)
        self.assertFalse(
            Account.objects.filter(profile=profile, name="Salute").exists()
        )
        account = Account.objects.get(profile=profile, name="Contanti")
        savings = SavingsAccount.objects.get(profile=profile, name="Salute")
        self.assertEqual(account.balance, Decimal("920.00"))
        self.assertEqual(savings.balance, Decimal("0.00"))
        mixed = Transaction.objects.filter(
            profile=profile, description="Spesa da salvadanaio"
        ).order_by("amount")
        self.assertEqual(
            sorted(transaction.amount for transaction in mixed),
            [Decimal("30.00"), Decimal("50.00")],
        )
        savings_transaction = mixed.first()
        self.assertEqual(savings_transaction.lines.count(), 3)

    def test_deleted_savings_name_is_not_turned_into_ghost_account(self):
        account = self.create_account(name="Contanti", initial="100.00").data
        savings = self.create_savings(account["id"], name="Chiuso").data
        response = self.client.delete(
            reverse("finance-savings-detail", args=[savings["id"]])
        )
        self.assertEqual(response.status_code, 204)
        today = self.today.strftime("%d-%m-%Y")
        upload = SimpleUploadedFile(
            "movimenti.csv",
            (
                "data;descrizione;categoria;conto;importo;ora\r\n"
                f"{today};Spesa;Altro;Chiuso;5,00;12:00\r\n"
            ).encode("utf-8-sig"),
            content_type="text/csv",
        )
        analysis = self.client.post(
            reverse("finance-import-analyze"),
            {"file": upload},
            format="multipart",
        )
        self.assertEqual(analysis.status_code, 200, analysis.data)
        self.assertFalse(analysis.data["summary"]["can_confirm"])
        codes = [
            error["code"]
            for row in analysis.data["rows"]
            for error in row["errors"]
        ]
        self.assertIn("savings_deleted", codes)
        self.assertEqual(analysis.data["summary"]["accounts_to_create"], 0)
