"""Regression tests for Fase 1 security/auth/validation fixes."""
from __future__ import annotations

import importlib.util
import json
import os
import time
from pathlib import Path
from unittest.mock import patch

from django.conf import settings as django_settings
from django.core.cache import cache
from django.core.exceptions import ImproperlyConfigured
from django.test import SimpleTestCase
from django.urls import reverse
from rest_framework.test import APIClient, APITestCase

from .models import (
    AuditEvent,
    DevicePairing,
    DeviceToken,
    GlobalSettings,
    McpToken,
    User,
)
from .serializers import (
    LoginSerializer,
    McpPermissionsSerializer,
    McpTokenCreateSerializer,
    McpTokenRevokeSerializer,
    PasswordChangeSerializer,
    RegisterSerializer,
    SetupSerializer,
    TwoFactorDisableSerializer,
    TwoFactorRecoveryCodesSerializer,
)
from .tests import NEW_PASSWORD, VALID_PASSWORD, complete_setup


def expire_client_session(client: APIClient) -> None:
    session = client.session
    session["last_activity"] = time.time() - 7300
    session.save()


class SessionTimeoutBypassTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()
        self.user = User.objects.create_user(
            email="timeout@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )

    def _logged_in_client(self) -> APIClient:
        client = APIClient()
        response = client.post(
            reverse("auth-login"),
            {"identifier": self.user.email, "password": VALID_PASSWORD},
        )
        self.assertEqual(response.status_code, 200)
        expire_client_session(client)
        return client

    def test_expired_session_with_arbitrary_header_is_rejected(self):
        client = self._logged_in_client()
        response = client.get(
            reverse("v1-auth:me"), HTTP_AUTHORIZATION="x"
        )
        self.assertEqual(response.status_code, 401)
        self.assertEqual(json.loads(response.content)["code"], "session_expired")

    def test_expired_session_with_invalid_bearer_is_rejected(self):
        client = self._logged_in_client()
        response = client.get(
            reverse("v1-auth:me"),
            HTTP_AUTHORIZATION="Bearer token-inventato",
        )
        self.assertEqual(response.status_code, 401)
        self.assertEqual(json.loads(response.content)["code"], "session_expired")

    def test_expired_session_with_valid_device_token_works(self):
        client = self._logged_in_client()
        _token, raw = DeviceToken.issue(self.user)
        response = client.get(
            reverse("v1-auth:me"), HTTP_AUTHORIZATION=f"Bearer {raw}"
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["user"]["email"], self.user.email)

    def test_expired_session_with_valid_mcp_token_works(self):
        client = self._logged_in_client()
        _token, raw = McpToken.issue(self.user, "mcp-timeout")
        response = client.get(
            "/api/v1/mcp/context/", HTTP_AUTHORIZATION=f"Bearer {raw}"
        )
        self.assertEqual(response.status_code, 200)

    def test_expired_session_does_not_block_public_auth_endpoints(self):
        # /me/ remains protected and returns session_expired.
        me = self._logged_in_client().get(reverse("v1-auth:me"))
        self.assertEqual(me.status_code, 401)
        self.assertEqual(json.loads(me.content)["code"], "session_expired")

        # Login is not blocked by a stale expired cookie.
        login_client = self._logged_in_client()
        response = login_client.post(
            reverse("auth-login"),
            {"identifier": self.user.email, "password": VALID_PASSWORD},
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["user"]["email"], self.user.email)

        for path in (
            reverse("auth-csrf"),
            reverse("auth-setup-status"),
            "/api/health/",
        ):
            client = self._logged_in_client()
            response = client.get(path)
            self.assertEqual(response.status_code, 200, path)

        verify_client = self._logged_in_client()
        verify = verify_client.post(
            reverse("auth-2fa-verify"),
            {"challenge": "non-valido", "code": "123456"},
        )
        self.assertEqual(verify.status_code, 400)
        self.assertEqual(verify.data["code"], "invalid_challenge")

        setup_client = self._logged_in_client()
        setup = setup_client.post(
            reverse("auth-setup"),
            {"password": VALID_PASSWORD, "password_confirm": VALID_PASSWORD},
        )
        self.assertEqual(setup.status_code, 409)

        register_client = self._logged_in_client()
        register = register_client.post(
            reverse("auth-register"),
            {
                "email": "nuovo-pubblico@example.com",
                "password": VALID_PASSWORD,
                "password_confirm": VALID_PASSWORD,
            },
        )
        self.assertEqual(register.status_code, 201)

    def test_anonymous_me_keeps_null_contract(self):
        response = APIClient().get(reverse("v1-auth:me"))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data, {"user": None})


class CrossSiteOriginTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()

    def test_two_factor_verify_rejects_cross_site_origin(self):
        response = self.client.post(
            reverse("auth-2fa-verify"),
            {"challenge": "x", "code": "123456"},
            HTTP_ORIGIN="https://evil.example",
        )
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.data["code"], "cross_site_origin")

    def test_register_rejects_cross_site_origin(self):
        response = self.client.post(
            reverse("auth-register"),
            {
                "email": "cross@example.com",
                "password": VALID_PASSWORD,
                "password_confirm": VALID_PASSWORD,
            },
            HTTP_ORIGIN="https://evil.example",
        )
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.data["code"], "cross_site_origin")
        self.assertFalse(User.objects.filter(email="cross@example.com").exists())

    def test_pairing_claim_rejects_cross_site_origin(self):
        response = self.client.post(
            reverse("v1-auth:pairing-claim"),
            {"code": "x"},
            format="json",
            HTTP_ORIGIN="https://evil.example",
        )
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.data["code"], "cross_site_origin")


class PasswordChangeHardeningTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()
        self.user = User.objects.create_user(
            email="password@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )

    def _login_token(self) -> str:
        client = APIClient()
        response = client.post(
            reverse("v1-auth:login"),
            {"identifier": self.user.email, "password": VALID_PASSWORD},
        )
        self.assertEqual(response.status_code, 200)
        return response.data["token"]

    def test_password_change_revokes_device_and_mcp_tokens(self):
        first = self._login_token()
        _second_token, second_raw = DeviceToken.issue(self.user, "Secondo")
        mcp_token, _mcp_raw = McpToken.issue(self.user, "Client MCP")
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {first}")
        response = self.client.post(
            reverse("v1-auth:password"),
            {
                "current_password": VALID_PASSWORD,
                "new_password": NEW_PASSWORD,
                "new_password_confirm": NEW_PASSWORD,
                "revoke_other_devices": True,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data["revoked_devices"], 1)
        self.assertEqual(response.data["revoked_mcp_tokens"], 1)
        second = DeviceToken.objects.get(key_hash=DeviceToken.hash_key(second_raw))
        self.assertIsNotNone(second.revoked_at)
        mcp_token.refresh_from_db()
        self.assertIsNotNone(mcp_token.revoked_at)
        event = AuditEvent.objects.filter(
            action=AuditEvent.Action.PASSWORD_CHANGED
        ).latest("created_at")
        self.assertEqual(event.metadata.get("revoked_devices"), 1)
        self.assertEqual(event.metadata.get("revoked_mcp_tokens"), 1)

        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {first}")
        self.assertEqual(self.client.get(reverse("v1-auth:me")).status_code, 200)

    def test_revoke_other_devices_rejects_list_and_dict_without_mutation(self):
        _token, raw = DeviceToken.issue(self.user, "Preservato")
        self.client.force_authenticate(user=self.user)
        for value in ([], {}, ["true"], {"value": True}):
            response = self.client.post(
                reverse("v1-auth:password"),
                {
                    "current_password": VALID_PASSWORD,
                    "new_password": NEW_PASSWORD,
                    "new_password_confirm": NEW_PASSWORD,
                    "revoke_other_devices": value,
                },
                format="json",
            )
            self.assertEqual(response.status_code, 400)
            self.assertIn("revoke_other_devices", response.data)
            self.user.refresh_from_db()
            self.assertTrue(self.user.check_password(VALID_PASSWORD))
            token = DeviceToken.objects.get(
                key_hash=DeviceToken.hash_key(raw)
            )
            self.assertIsNone(token.revoked_at)

    def test_revoke_other_devices_accepts_string_and_numeric_flags(self):
        self.client.force_authenticate(user=self.user)
        current_password = VALID_PASSWORD
        for flag in ("true", "1"):
            _token, raw = DeviceToken.issue(self.user)
            response = self.client.post(
                reverse("v1-auth:password"),
                {
                    "current_password": current_password,
                    "new_password": NEW_PASSWORD,
                    "new_password_confirm": NEW_PASSWORD,
                    "revoke_other_devices": flag,
                },
                format="json",
            )
            self.assertEqual(response.status_code, 200, response.data)
            self.assertEqual(response.data["revoked_devices"], 1)
            token = DeviceToken.objects.get(
                key_hash=DeviceToken.hash_key(raw)
            )
            self.assertIsNotNone(token.revoked_at)
            current_password = NEW_PASSWORD

    def test_oversized_password_is_rejected_before_mutation(self):
        self.client.force_authenticate(user=self.user)
        response = self.client.post(
            reverse("v1-auth:password"),
            {
                "current_password": VALID_PASSWORD,
                "new_password": "A" * 129 + "1!",
                "new_password_confirm": "A" * 129 + "1!",
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertIn("new_password", response.data)
        self.user.refresh_from_db()
        self.assertTrue(self.user.check_password(VALID_PASSWORD))


class SerializerLimitsTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()
        self.user = User.objects.create_user(
            email="limits@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )

    def test_serializer_fields_have_reasonable_max_lengths(self):
        self.assertEqual(LoginSerializer().fields["identifier"].max_length, 254)
        password_fields = {
            RegisterSerializer: ("password", "password_confirm"),
            LoginSerializer: ("password",),
            SetupSerializer: ("password", "password_confirm"),
            PasswordChangeSerializer: (
                "current_password",
                "new_password",
                "new_password_confirm",
            ),
            TwoFactorDisableSerializer: ("password",),
            TwoFactorRecoveryCodesSerializer: ("password",),
            McpTokenCreateSerializer: ("password",),
            McpPermissionsSerializer: ("password",),
            McpTokenRevokeSerializer: ("password",),
        }
        for serializer_class, fields in password_fields.items():
            serializer = serializer_class()
            for field in fields:
                self.assertEqual(
                    serializer.fields[field].max_length, 128, (serializer_class, field)
                )

    def test_oversized_login_identifier_and_password_are_400(self):
        long_identifier = self.client.post(
            reverse("auth-login"),
            {"identifier": "a" * 300, "password": VALID_PASSWORD},
            format="json",
        )
        self.assertEqual(long_identifier.status_code, 400)
        self.assertIn("identifier", long_identifier.data)

        long_password = self.client.post(
            reverse("auth-login"),
            {"identifier": self.user.email, "password": "A" * 200},
            format="json",
        )
        self.assertEqual(long_password.status_code, 400)
        self.assertIn("password", long_password.data)

    def test_oversized_register_password_is_400(self):
        response = self.client.post(
            reverse("auth-register"),
            {
                "email": "lunga@example.com",
                "password": "A" * 200,
                "password_confirm": "A" * 200,
            },
            format="json",
        )
        self.assertEqual(response.status_code, 400)
        self.assertIn("password", response.data)


class SetupAtomicityTests(APITestCase):
    def test_setup_rechecks_after_lock_and_returns_409(self):
        def mark_completed(*_args, **_kwargs):
            GlobalSettings.objects.filter(pk=1).update(setup_completed=True)

        with patch("accounts.views.validate_password", side_effect=mark_completed):
            response = self.client.post(
                reverse("auth-setup"),
                {
                    "password": VALID_PASSWORD,
                    "password_confirm": VALID_PASSWORD,
                },
            )
        self.assertEqual(response.status_code, 409)
        self.assertEqual(response.data["code"], "already_completed")
        admin = User.objects.get(is_global_admin=True)
        self.assertFalse(admin.has_usable_password())


class PairingAndAccountDecisionTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()
        self.user = User.objects.create_user(
            email="pairing@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )

    def _approved_pairing(self, user, claim="claim-raw"):
        pairing, _code = DevicePairing.create(user)
        pairing.status = DevicePairing.Status.APPROVED
        pairing.claim_hash = DevicePairing.hash_code(claim)
        pairing.save(update_fields=["status", "claim_hash"])
        return pairing

    def test_pairing_complete_refuses_non_active_user(self):
        pairing = self._approved_pairing(self.user)
        self.user.status = User.Status.PENDING
        self.user.save(update_fields=["status"])
        response = self.client.post(
            reverse("v1-auth:pairing-complete", args=[pairing.pk]),
            HTTP_X_PAIRING_CLAIM="claim-raw",
        )
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.data["code"], "pending")
        self.assertFalse(self.user.device_tokens.exists())
        pairing.refresh_from_db()
        self.assertEqual(pairing.status, DevicePairing.Status.APPROVED)

    def test_reject_invalidates_non_final_pairings(self):
        pending = DevicePairing.create(self.user)[0]
        claimed = DevicePairing.create(self.user)[0]
        claimed.status = DevicePairing.Status.CLAIMED
        claimed.save(update_fields=["status"])
        approved = self._approved_pairing(self.user)
        consumed = self._approved_pairing(self.user)
        consumed.status = DevicePairing.Status.CONSUMED
        consumed.save(update_fields=["status"])
        expired = self._approved_pairing(self.user)
        expired.status = DevicePairing.Status.EXPIRED
        expired.save(update_fields=["status"])

        self.client.force_authenticate(user=self.admin)
        response = self.client.post(
            reverse("admin-user-decision", args=[self.user.pk, "reject"])
        )
        self.assertEqual(response.status_code, 200)
        for pairing in (pending, claimed, approved):
            pairing.refresh_from_db()
            self.assertEqual(pairing.status, DevicePairing.Status.REJECTED)
        consumed.refresh_from_db()
        self.assertEqual(consumed.status, DevicePairing.Status.CONSUMED)
        expired.refresh_from_db()
        self.assertEqual(expired.status, DevicePairing.Status.EXPIRED)


class RedisConfigurationTests(SimpleTestCase):
    def _load_settings(self, env, find_spec_result):
        path = Path(django_settings.BASE_DIR) / "config" / "settings.py"
        spec = importlib.util.spec_from_file_location(
            "config._settings_under_test", path
        )
        module = importlib.util.module_from_spec(spec)
        with patch.dict(os.environ, env, clear=True):
            with patch(
                "importlib.util.find_spec", return_value=find_spec_result
            ):
                spec.loader.exec_module(module)
        return module

    def test_redis_url_without_package_fails_loudly(self):
        env = {
            "DJANGO_SECRET_KEY": "test-secret",
            "DJANGO_DEBUG": "0",
            "REDIS_URL": "redis://cache:6379/0",
        }
        with self.assertRaises(ImproperlyConfigured):
            self._load_settings(env, find_spec_result=None)

    def test_redis_url_with_package_uses_redis_cache(self):
        env = {
            "DJANGO_SECRET_KEY": "test-secret",
            "DJANGO_DEBUG": "0",
            "REDIS_URL": "redis://cache:6379/0",
        }
        module = self._load_settings(env, find_spec_result=object())
        self.assertIn(
            "RedisCache", module.CACHES["default"]["BACKEND"]
        )

    def test_no_redis_url_keeps_locmem_cache(self):
        env = {
            "DJANGO_SECRET_KEY": "test-secret",
            "DJANGO_DEBUG": "0",
        }
        module = self._load_settings(env, find_spec_result=None)
        self.assertIn(
            "LocMemCache", module.CACHES["default"]["BACKEND"]
        )
