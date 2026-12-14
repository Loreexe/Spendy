#!/usr/bin/env python3
"""Test dei controlli operativi (alert, backup, disco, certificato)."""
from __future__ import annotations

import json
import os
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path
from unittest.mock import patch

import alert
import healthcheck
from alert import send_alert
from healthcheck import (
    check_backup,
    check_certificate,
    check_disk,
    parse_iso,
    run_checks,
)

NOW = datetime(2026, 11, 13, 12, 0, tzinfo=timezone.utc)


class BackupChecksTests(unittest.TestCase):
    def _status(self, payload: dict) -> Path:
        directory = tempfile.mkdtemp()
        path = Path(directory) / "status.json"
        path.write_text(json.dumps(payload), encoding="utf-8")
        return path

    def test_recent_success_has_no_problems(self):
        path = self._status(
            {
                "status": "ok",
                "last_success": (NOW - timedelta(minutes=5)).isoformat(),
            }
        )
        self.assertEqual(check_backup(path, 30, now=NOW), [])

    def test_stale_success_is_reported(self):
        path = self._status(
            {
                "status": "ok",
                "last_success": (NOW - timedelta(minutes=90)).isoformat(),
            }
        )
        problems = check_backup(path, 30, now=NOW)
        self.assertTrue(problems)
        self.assertIn("troppo vecchio", problems[0])

    def test_failed_backup_is_reported(self):
        path = self._status(
            {
                "status": "failed",
                "last_success": NOW.isoformat(),
                "last_error": "B2 non raggiungibile",
            }
        )
        problems = check_backup(path, 30, now=NOW)
        self.assertTrue(any("fallito" in problem for problem in problems))

    def test_missing_status_is_reported(self):
        problems = check_backup("/percorso/inesistente/status.json", 30, now=NOW)
        self.assertTrue(problems)

    def test_parse_iso_handles_naive_and_invalid(self):
        self.assertEqual(
            parse_iso("2026-11-13T12:00:00").tzinfo, timezone.utc
        )
        self.assertIsNone(parse_iso("non-una-data"))


class DiskAndCertificateTests(unittest.TestCase):
    def test_disk_threshold(self):
        usage = type("Usage", (), {"used": 90, "total": 100, "free": 10})()
        with patch("healthcheck.shutil.disk_usage", return_value=usage):
            self.assertTrue(check_disk("/", 85))
            self.assertEqual(check_disk("/", 95), [])

    def test_certificate_expiring_soon(self):
        soon = NOW.timestamp() + 10 * 86400
        with patch("healthcheck._certificate_timestamp", return_value=soon):
            problems = check_certificate("spendy.example.com", 14, now=NOW)
        self.assertTrue(problems)
        self.assertIn("scadenza", problems[0])

    def test_certificate_valid_is_ok(self):
        later = NOW.timestamp() + 60 * 86400
        with patch("healthcheck._certificate_timestamp", return_value=later):
            self.assertEqual(
                check_certificate("spendy.example.com", 14, now=NOW), []
            )

    def test_certificate_unreachable_is_reported(self):
        with patch(
            "healthcheck._certificate_timestamp", side_effect=OSError("down")
        ):
            problems = check_certificate("spendy.example.com", 14, now=NOW)
        self.assertTrue(problems)


class RunChecksTests(unittest.TestCase):
    def test_run_checks_aggregates_sources(self):
        directory = tempfile.mkdtemp()
        path = Path(directory) / "status.json"
        path.write_text(
            json.dumps(
                {
                    "status": "ok",
                    "last_success": (NOW - timedelta(minutes=5)).isoformat(),
                }
            ),
            encoding="utf-8",
        )
        usage = type("Usage", (), {"used": 95, "total": 100, "free": 5})()
        with patch("healthcheck.shutil.disk_usage", return_value=usage):
            problems = run_checks(
                {
                    "SPENDY_BACKUP_STATUS_FILE": str(path),
                    "SPENDY_BACKUP_MAX_AGE_MINUTES": "30",
                    "SPENDY_DISK_MAX_PERCENT": "85",
                    "SPENDY_DOMAIN": "",
                }
            )
        self.assertTrue(any("disco" in problem for problem in problems))

    def test_malformed_numeric_env_is_reported_without_crash(self):
        directory = tempfile.mkdtemp()
        path = Path(directory) / "status.json"
        path.write_text(
            json.dumps(
                {
                    "status": "ok",
                    "last_success": datetime.now(timezone.utc).isoformat(),
                }
            ),
            encoding="utf-8",
        )
        usage = type("Usage", (), {"used": 10, "total": 100, "free": 90})()
        with patch("healthcheck.shutil.disk_usage", return_value=usage):
            problems = run_checks(
                {
                    "SPENDY_BACKUP_STATUS_FILE": str(path),
                    "SPENDY_BACKUP_MAX_AGE_MINUTES": "abc",
                    "SPENDY_DISK_MAX_PERCENT": "85%",
                    "SPENDY_CERT_MIN_DAYS": "-1",
                    "SPENDY_DOMAIN": "",
                }
            )
        joined = "\n".join(problems)
        self.assertIn("SPENDY_BACKUP_MAX_AGE_MINUTES", joined)
        self.assertIn("SPENDY_DISK_MAX_PERCENT", joined)
        self.assertIn("SPENDY_CERT_MIN_DAYS", joined)


class MainExitCodeTests(unittest.TestCase):
    def test_healthcheck_exit_code_without_problems(self):
        with patch("healthcheck.run_checks", return_value=[]), patch(
            "healthcheck.send_alert"
        ) as send:
            self.assertEqual(healthcheck.main(), 0)
        send.assert_not_called()

    def test_healthcheck_exit_code_with_problems_logs_only(self):
        with patch("healthcheck.run_checks", return_value=["guasto"]), patch(
            "healthcheck.send_alert", return_value=False
        ), patch.dict(os.environ, {"SPENDY_ALERT_WEBHOOK": ""}, clear=True):
            self.assertEqual(healthcheck.main(), 1)

    def test_healthcheck_exit_code_when_alert_delivered(self):
        with patch("healthcheck.run_checks", return_value=["guasto"]), patch(
            "healthcheck.send_alert", return_value=True
        ), patch.dict(
            os.environ,
            {"SPENDY_ALERT_WEBHOOK": "https://ntfy.example.invalid/topic"},
            clear=True,
        ):
            self.assertEqual(healthcheck.main(), 1)

    def test_healthcheck_exit_code_when_alert_fails(self):
        with patch("healthcheck.run_checks", return_value=["guasto"]), patch(
            "healthcheck.send_alert", return_value=False
        ), patch.dict(
            os.environ,
            {"SPENDY_ALERT_WEBHOOK": "https://ntfy.example.invalid/topic"},
            clear=True,
        ):
            self.assertEqual(healthcheck.main(), 2)


class AlertTests(unittest.TestCase):
    def test_without_webhook_alert_is_logged_only(self):
        with patch.dict(os.environ, {}, clear=True):
            self.assertFalse(send_alert("titolo", "messaggio"))

    def test_invalid_webhook_is_reported_not_raised(self):
        with patch.dict(
            os.environ,
            {"SPENDY_ALERT_WEBHOOK": "not-a-url"},
            clear=True,
        ), patch("alert.urlopen", side_effect=ValueError("unknown url type")):
            self.assertFalse(send_alert("titolo", "messaggio"))

    def test_failure_message_contains_unit(self):
        from alert import failure_message

        self.assertIn("spendy-backup.service", failure_message("spendy-backup.service"))

    def test_alert_main_fails_when_webhook_delivery_fails(self):
        with patch.dict(
            os.environ,
            {"SPENDY_ALERT_WEBHOOK": "https://ntfy.example.invalid/topic"},
            clear=True,
        ), patch("alert.send_alert", return_value=False):
            self.assertEqual(
                alert.main(["alert.py", "failure", "spendy-backup.service"]), 1
            )
            self.assertEqual(alert.main(["alert.py", "test"]), 1)

    def test_alert_main_succeeds_without_webhook_or_when_delivered(self):
        with patch.dict(os.environ, {"SPENDY_ALERT_WEBHOOK": ""}, clear=True), patch(
            "alert.send_alert", return_value=False
        ):
            self.assertEqual(
                alert.main(["alert.py", "failure", "spendy-backup.service"]), 0
            )
        with patch.dict(
            os.environ,
            {"SPENDY_ALERT_WEBHOOK": "https://ntfy.example.invalid/topic"},
            clear=True,
        ), patch("alert.send_alert", return_value=True):
            self.assertEqual(
                alert.main(["alert.py", "failure", "spendy-backup.service"]), 0
            )


if __name__ == "__main__":
    unittest.main(verbosity=2)
