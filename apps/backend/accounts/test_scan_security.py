"""Regression tests for the 2026-12-10 backend scan (BUG-063..072)."""

from django.core.cache import cache
from django.test import override_settings
from django.urls import reverse
from rest_framework.test import APITestCase

from .models import DeviceToken, McpToken, User
from .tests import VALID_PASSWORD, complete_setup


class SecurityScanTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.user = User.objects.create_user(
            email="scan@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )

    def test_login_from_cross_site_origin_is_rejected(self):
        response = self.client.post(
            reverse("auth-login"),
            {"identifier": "scan@example.com", "password": VALID_PASSWORD},
            format="json",
            HTTP_ORIGIN="https://evil.example",
        )
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.data["code"], "cross_site_origin")

    def test_token_login_payload_marks_device_current(self):
        response = self.client.post(
            reverse("v1-auth:login"),
            {
                "identifier": "scan@example.com",
                "password": VALID_PASSWORD,
                "device_name": "Telefono",
                "platform": "android",
            },
            format="json",
        )
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["device"]["is_current"])

    def test_pairing_complete_rejects_global_admin(self):
        from .models import DevicePairing

        admin = complete_setup()
        pairing, _code = DevicePairing.create(admin)
        pairing.status = DevicePairing.Status.APPROVED
        pairing.claim_hash = DevicePairing.hash_code("claim-raw")
        pairing.save(update_fields=["status", "claim_hash"])

        completed = self.client.post(
            reverse("v1-auth:pairing-complete", args=[pairing.pk]),
            HTTP_X_PAIRING_CLAIM="claim-raw",
        )
        self.assertEqual(completed.status_code, 403)
        self.assertEqual(completed.data["code"], "admin_uses_web")
        self.assertFalse(admin.device_tokens.exists())

    def test_reject_revokes_tokens_permanently(self):
        _token, raw = DeviceToken.issue(self.user)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        self.assertEqual(self.client.get(reverse("v1-auth:me")).status_code, 200)

        admin = complete_setup()
        self.client.credentials()
        self.client.force_authenticate(user=admin)
        rejected = self.client.post(
            reverse("admin-user-decision", args=[self.user.pk, "reject"])
        )
        self.assertEqual(rejected.status_code, 200)

        self.client.force_authenticate(user=None)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        self.assertEqual(self.client.get(reverse("v1-auth:me")).status_code, 401)

        self.client.credentials()
        self.client.force_authenticate(user=admin)
        approved = self.client.post(
            reverse("admin-user-decision", args=[self.user.pk, "approve"])
        )
        self.assertEqual(approved.status_code, 200)
        self.client.force_authenticate(user=None)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        # The token stays revoked even after re-approval (BUG-071).
        self.assertEqual(self.client.get(reverse("v1-auth:me")).status_code, 401)

    def test_password_endpoint_is_throttled(self):
        self.client.force_authenticate(user=self.user)
        statuses = []
        for _ in range(16):
            response = self.client.post(
                reverse("v1-auth:password"),
                {
                    "current_password": "Sbajata-2026-xyz",
                    "new_password": "Spendy-Nuova-Password-2026",
                    "new_password_confirm": "Spendy-Nuova-Password-2026",
                },
                format="json",
            )
            statuses.append(response.status_code)
        self.assertEqual(statuses[-1], 429)
        self.assertNotIn(429, statuses[:-1])

    @override_settings(MCP_RATE_LIMIT_PER_MINUTE=5, MCP_WRITE_RATE_LIMIT_PER_MINUTE=5)
    def test_mcp_denied_requests_count_toward_rate_limit(self):
        _token, raw = McpToken.issue(self.user, "scan")
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        statuses = [
            self.client.get("/api/v1/finance/accounts/").status_code
            for _ in range(6)
        ]
        self.assertEqual(statuses[:5], [403] * 5)
        self.assertEqual(statuses[-1], 429)
