"""Test del servizio MCP: token, errori HTTP e filtro tools/list."""
from __future__ import annotations

import asyncio
import unittest
from urllib.error import HTTPError, URLError
from unittest.mock import patch

import server


class FakeResponse:
    headers = {"Content-Type": "application/json"}

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self):
        return b"{}"


class BearerTests(unittest.TestCase):
    def test_bearer_value(self):
        self.assertEqual(server._bearer_value("Bearer mcp_abc"), "mcp_abc")
        self.assertEqual(server._bearer_value("bearer mcp_abc"), "mcp_abc")
        self.assertEqual(server._bearer_value("mcp_abc"), "")
        self.assertEqual(server._bearer_value(""), "")


class EnabledOperationsTests(unittest.TestCase):
    def test_401_becomes_actionable_error(self):
        error = HTTPError("http://backend", 401, "Unauthorized", {}, None)
        with patch("server._fetch_json", side_effect=error):
            with self.assertRaisesRegex(ValueError, "401"):
                server.fetch_enabled_operations("Bearer mcp_x")

    def test_permissions_are_returned(self):
        payload = {"permissions": {"accounts.list": "read"}}
        with patch("server._fetch_json", return_value=payload):
            self.assertEqual(
                server.fetch_enabled_operations("Bearer mcp_x"),
                {"accounts.list"},
            )


class CatalogTests(unittest.TestCase):
    def test_catalog_retries_then_succeeds(self):
        payload = {"operations": [{"id": "accounts.list"}]}
        with patch(
            "server._fetch_json",
            side_effect=[URLError("down"), payload],
        ) as fetch, patch("server.time.sleep") as sleep:
            operations = server.load_operations(retries=3, delay=1)
        self.assertEqual(operations, payload["operations"])
        self.assertEqual(fetch.call_count, 2)
        sleep.assert_called_once_with(1)

    def test_empty_catalog_fails_startup(self):
        with patch(
            "server._fetch_json", return_value={"operations": []}
        ), patch("server.time.sleep") as sleep:
            with self.assertRaisesRegex(RuntimeError, "Catalogo MCP non caricato"):
                server.load_operations(retries=2, delay=1)
        self.assertEqual(sleep.call_count, 1)

    def test_unreachable_catalog_fails_startup(self):
        with patch("server._fetch_json", side_effect=URLError("down")), patch(
            "server.time.sleep"
        ):
            with self.assertRaisesRegex(RuntimeError, "dopo 1 tentativi"):
                server.load_operations(retries=1, delay=0)

    def test_build_app_fails_when_catalog_missing(self):
        with patch(
            "server.load_operations",
            side_effect=RuntimeError("Catalogo MCP non caricato"),
        ):
            with self.assertRaisesRegex(RuntimeError, "non caricato"):
                server.build_app()

    def test_health_reports_loaded_catalog(self):
        self.assertEqual(
            server.health_payload(12),
            ({"status": "ok", "catalog": "loaded", "tools": 12}, 200),
        )

    def test_health_reports_zero_tools_as_unhealthy(self):
        self.assertEqual(
            server.health_payload(0),
            ({"status": "error", "catalog": "not_loaded", "tools": 0}, 503),
        )


class BackendCallTests(unittest.TestCase):
    operation = {
        "id": "accounts.get",
        "path": "/api/v1/finance/accounts/{id}/",
        "method": "GET",
        "needs_id": True,
    }

    def _headers(self, request):
        return {key.lower(): value for key, value in request.header_items()}

    def test_id_is_url_encoded(self):
        with patch("server.urlopen", return_value=FakeResponse()) as urlopen:
            server._call_backend(
                "Bearer mcp_x",
                self.operation,
                {"id": "a/b c?x=1"},
            )
        request = urlopen.call_args[0][0]
        self.assertTrue(
            request.full_url.endswith("/accounts/a%2Fb%20c%3Fx%3D1/"),
            request.full_url,
        )

    def test_dot_segments_and_empty_id_are_rejected(self):
        for bad_id in ("", "   ", ".", ".."):
            with self.assertRaises(ValueError):
                server._call_backend(
                    "Bearer mcp_x", self.operation, {"id": bad_id}
                )

    def test_forwarded_for_is_sanitized_and_forwarded(self):
        operation = {
            "id": "accounts.list",
            "path": "/api/v1/finance/accounts/",
            "method": "GET",
            "needs_id": False,
        }
        with patch("server.urlopen", return_value=FakeResponse()) as urlopen:
            server._call_backend(
                "Bearer mcp_x",
                operation,
                {},
                forwarded_for="203.0.113.7, not-an-ip, 10.0.0.2",
            )
        request = urlopen.call_args[0][0]
        headers = self._headers(request)
        self.assertEqual(
            headers.get("x-forwarded-for"), "203.0.113.7, 10.0.0.2"
        )
        self.assertNotIn("x-real-ip", headers)
        self.assertNotIn("cookie", headers)

    def test_forwarded_for_headers_from_nginx(self):
        self.assertEqual(
            server._extract_forwarded_for(
                {
                    "X-Forwarded-For": "203.0.113.9, garbage",
                    "X-Real-IP": "198.51.100.2",
                }
            ),
            "203.0.113.9",
        )
        self.assertEqual(
            server._extract_forwarded_for(
                {"X-Real-IP": "198.51.100.2", "X-Other": "ignored"}
            ),
            "198.51.100.2",
        )
        self.assertEqual(
            server._extract_forwarded_for(
                [(b"x-forwarded-for", b"2001:db8::1")]
            ),
            "2001:db8::1",
        )


class ListToolsTests(unittest.TestCase):
    def setUp(self):
        self.server = server.SpendyMCPServer("test")

        async def dummy(ctx, params=None):  # pragma: no cover - schema soltanto
            return {}

        self.server.add_tool(dummy, name="accounts_list")
        server.TOOL_TO_OPERATION["accounts_list"] = "accounts.list"
        self.context = server._current_authorization.set("Bearer device-token")

    def tearDown(self):
        server._current_authorization.reset(self.context)

    def test_device_token_is_rejected_with_clear_message(self):
        with self.assertRaisesRegex(ValueError, "mcp_"):
            asyncio.run(self.server.list_tools())

    def test_valid_token_filters_tools(self):
        server._current_authorization.set("Bearer mcp_x")
        with patch(
            "server.fetch_enabled_operations", return_value={"accounts.list"}
        ):
            tools = asyncio.run(self.server.list_tools())
        self.assertEqual([tool.name for tool in tools], ["accounts_list"])

    def test_valid_token_without_permissions_returns_nothing(self):
        server._current_authorization.set("Bearer mcp_x")
        with patch("server.fetch_enabled_operations", return_value=set()):
            tools = asyncio.run(self.server.list_tools())
        self.assertEqual(tools, [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
