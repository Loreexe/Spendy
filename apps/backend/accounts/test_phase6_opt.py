"""Test delle ottimizzazioni Fase 6 (BE-OPT-01/02/03)."""
from __future__ import annotations

import ipaddress
from types import SimpleNamespace
from unittest.mock import patch

from django.core.cache import cache
from django.core.files.uploadedfile import SimpleUploadedFile
from django.db import connection
from django.test import SimpleTestCase, override_settings
from django.test.utils import CaptureQueriesContext
from django.urls import reverse
from rest_framework.test import APIClient, APITestCase

from core import net

from .mcp import (
    OPERATIONS,
    clear_operations_with_paths_cache,
    operations_with_paths,
)
from .models import DeviceToken, McpToken, User
from .tests import VALID_PASSWORD, complete_setup

PNG = (
    b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR"
    b"\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00"
    b"\x1f\x15\xc4\x89\x00\x00\x00\nIDATx\x9cc\x00\x01"
    b"\x00\x00\x05\x00\x01\r\n-\xb4\x00\x00\x00\x00IEND\xaeB`\x82"
)

AVATAR_COLUMN = '"accounts_user"."avatar"'


def _select_queries(captured) -> list[str]:
    return [
        query["sql"]
        for query in captured.captured_queries
        if query["sql"].lstrip().upper().startswith("SELECT")
    ]


class AvatarOptimizationTests(APITestCase):
    def setUp(self):
        cache.clear()
        self.admin = complete_setup()
        self.user = User.objects.create_user(
            email="avatar@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )
        self.user.avatar = PNG
        self.user.avatar_content_type = "image/png"
        self.user.save(update_fields=["avatar", "avatar_content_type"])
        self.user.refresh_from_db()

    def test_avatar_flag_is_backfilled_and_synced_on_save(self):
        self.assertTrue(self.user.has_avatar)
        plain = User.objects.create_user(
            email="plain@example.com",
            password=VALID_PASSWORD,
            status=User.Status.ACTIVE,
        )
        self.assertFalse(plain.has_avatar)

        # Anche un save con soli update_fields=["avatar"] aggiorna il flag
        # (stesso percorso usato dal ripristino archivio).
        plain.avatar = PNG
        plain.save(update_fields=["avatar"])
        plain.refresh_from_db()
        self.assertTrue(plain.has_avatar)
        plain.avatar = None
        plain.save(update_fields=["avatar"])
        plain.refresh_from_db()
        self.assertFalse(plain.has_avatar)

    def test_upload_delete_and_avatar_endpoint_keep_flag_in_sync(self):
        client = APIClient()
        client.force_authenticate(user=self.user)
        upload = SimpleUploadedFile("avatar.png", PNG, content_type="image/png")
        response = client.post(
            reverse("auth-avatar"), {"avatar": upload}, format="multipart"
        )
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["user"]["has_avatar"])
        self.user.refresh_from_db()
        self.assertTrue(self.user.has_avatar)

        image = client.get(reverse("auth-avatar"))
        self.assertEqual(image.status_code, 200)
        self.assertEqual(image["Content-Type"], "image/png")
        self.assertEqual(image.content, PNG)

        removed = client.delete(reverse("auth-avatar"))
        self.assertEqual(removed.status_code, 200)
        self.assertFalse(removed.data["user"]["has_avatar"])
        self.user.refresh_from_db()
        self.assertFalse(self.user.has_avatar)
        self.assertEqual(client.get(reverse("auth-avatar")).status_code, 404)

    def test_me_and_admin_list_expose_correct_avatar_flag_without_blob(self):
        self.client.force_authenticate(user=self.user)
        with CaptureQueriesContext(connection) as captured:
            me = self.client.get(reverse("v1-auth:me"))
        self.assertEqual(me.status_code, 200)
        self.assertTrue(me.data["user"]["has_avatar"])
        for sql in _select_queries(captured):
            self.assertNotIn(AVATAR_COLUMN, sql)

        self.client.force_authenticate(user=self.admin)
        with CaptureQueriesContext(connection) as captured:
            listed = self.client.get(reverse("admin-users"))
        self.assertEqual(listed.status_code, 200)
        flags = {
            entry["id"]: entry["has_avatar"]
            for entry in listed.data["users"]
        }
        self.assertTrue(flags[self.user.pk])
        self.assertFalse(flags[self.admin.pk])
        selects = _select_queries(captured)
        self.assertTrue(selects)
        for sql in selects:
            self.assertNotIn(AVATAR_COLUMN, sql)

    def test_device_token_auth_defers_avatar_blob(self):
        _token, raw = DeviceToken.issue(self.user)
        client = APIClient()
        client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        with CaptureQueriesContext(connection) as captured:
            response = client.get(reverse("v1-auth:me"))
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["user"]["has_avatar"])
        selects = _select_queries(captured)
        self.assertTrue(selects)
        for sql in selects:
            self.assertNotIn(AVATAR_COLUMN, sql)

    def test_mcp_token_auth_defers_avatar_blob(self):
        _token, raw = McpToken.issue(self.user, "mcp-opt")
        client = APIClient()
        client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        with CaptureQueriesContext(connection) as captured:
            response = client.get("/api/v1/mcp/context/")
        self.assertEqual(response.status_code, 200)
        selects = _select_queries(captured)
        self.assertTrue(selects)
        for sql in selects:
            self.assertNotIn(AVATAR_COLUMN, sql)

    def test_session_user_defers_avatar_blob(self):
        client = APIClient()
        client.force_login(self.user)
        with CaptureQueriesContext(connection) as captured:
            response = client.get(reverse("v1-auth:me"))
        self.assertEqual(response.status_code, 200)
        self.assertTrue(response.data["user"]["has_avatar"])
        selects = _select_queries(captured)
        self.assertTrue(selects)
        for sql in selects:
            self.assertNotIn(AVATAR_COLUMN, sql)

    def test_avatar_endpoint_still_reads_deferred_avatar_for_token(self):
        _token, raw = DeviceToken.issue(self.user)
        client = APIClient()
        client.credentials(HTTP_AUTHORIZATION=f"Bearer {raw}")
        response = client.get(reverse("auth-avatar"))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.content, PNG)
        self.assertEqual(response["Content-Type"], "image/png")


class CoreNetCacheTests(SimpleTestCase):
    def setUp(self):
        net._cached_networks.cache_clear()

    def tearDown(self):
        net._cached_networks.cache_clear()

    @override_settings(
        TRUSTED_PROXY_CIDRS=["10.0.0.0/8", "cidr-non-valido"],
        SETUP_ALLOWED_CIDRS=["100.64.0.0/10"],
    )
    def test_cidr_parsing_is_cached_and_invalid_values_are_ignored(self):
        real = ipaddress.ip_network
        with patch(
            "core.net.ipaddress.ip_network", side_effect=real
        ) as mocked:
            request = SimpleNamespace(
                META={
                    "REMOTE_ADDR": "10.1.2.3",
                    "HTTP_X_FORWARDED_FOR": "203.0.113.9",
                }
            )
            for _ in range(3):
                self.assertEqual(str(net.get_client_ip(request)), "203.0.113.9")
            self.assertTrue(
                net.is_setup_address_allowed(ipaddress.ip_address("100.64.1.1"))
            )
            self.assertFalse(
                net.is_setup_address_allowed(ipaddress.ip_address("8.8.8.8"))
            )
        # Un parse per i due CIDR configurati (valido+invalido) più uno per
        # SETUP_ALLOWED_CIDRS, non uno per chiamata.
        self.assertEqual(mocked.call_count, 3)

    @override_settings(
        TRUSTED_PROXY_CIDRS=["10.0.0.0/8"],
        SETUP_ALLOWED_CIDRS=["100.64.0.0/10"],
    )
    def test_cache_key_respects_override_settings(self):
        request = SimpleNamespace(
            META={
                "REMOTE_ADDR": "10.1.2.3",
                "HTTP_X_FORWARDED_FOR": "203.0.113.9",
            }
        )
        self.assertEqual(str(net.get_client_ip(request)), "203.0.113.9")
        self.assertTrue(
            net.is_setup_address_allowed(ipaddress.ip_address("100.64.1.1"))
        )

        with override_settings(
            TRUSTED_PROXY_CIDRS=["192.168.0.0/16"],
            SETUP_ALLOWED_CIDRS=["172.16.0.0/12"],
        ):
            self.assertEqual(str(net.get_client_ip(request)), "10.1.2.3")
            self.assertFalse(
                net.is_setup_address_allowed(
                    ipaddress.ip_address("100.64.1.1")
                )
            )
            self.assertTrue(
                net.is_setup_address_allowed(
                    ipaddress.ip_address("172.16.0.10")
                )
            )

        # Tornando ai valori originali la cache continua a funzionare.
        self.assertEqual(str(net.get_client_ip(request)), "203.0.113.9")


class McpOperationsCacheTests(SimpleTestCase):
    def setUp(self):
        clear_operations_with_paths_cache()

    def tearDown(self):
        clear_operations_with_paths_cache()

    def test_operations_with_paths_is_cached_and_returns_copies(self):
        with patch("accounts.mcp.reverse", wraps=reverse) as mocked:
            first = operations_with_paths()
            calls_after_first = mocked.call_count
            self.assertGreater(calls_after_first, 0)
            second = operations_with_paths()
            self.assertEqual(mocked.call_count, calls_after_first)

        self.assertEqual(first, second)
        self.assertEqual(
            [item["id"] for item in first],
            [operation.id for operation in OPERATIONS],
        )
        self.assertTrue(all(item["path"].startswith("/api/v1/finance/") for item in first))

        first[0]["id"] = "mutato"
        first[0]["path"] = "/mutato/"
        first.clear()
        third = operations_with_paths()
        self.assertEqual(third[0]["id"], OPERATIONS[0].id)
        self.assertNotEqual(third[0]["path"], "/mutato/")

    def test_cache_can_be_cleared(self):
        operations_with_paths()
        clear_operations_with_paths_cache()
        with patch("accounts.mcp.reverse", wraps=reverse) as mocked:
            result = operations_with_paths()
        self.assertGreater(mocked.call_count, 0)
        self.assertEqual(len(result), len(OPERATIONS))
