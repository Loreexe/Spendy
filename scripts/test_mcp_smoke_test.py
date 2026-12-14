import contextlib
import importlib.util
import io
import json
import unittest
from pathlib import Path
from unittest import mock

MODULE_PATH = Path(__file__).with_name("mcp_smoke_test.py")
SPEC = importlib.util.spec_from_file_location("mcp_smoke_test", MODULE_PATH)
smoke = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(smoke)


class FakeMcp:
    def __init__(self, tools, accounts=None, fail_tag=False, purge_fail=False):
        self.tools = list(tools)
        self.accounts = list(accounts or [])
        self.fail_tag = fail_tag
        self.purge_fail = purge_fail
        self.calls = []
        self.transactions = {}
        self.next_id = 501

    def _text_result(self, payload):
        return {
            "content": [{"type": "text", "text": json.dumps(payload)}],
        }

    def rpc(self, url, token, method, params, timeout):
        if method == "initialize":
            return {"serverInfo": {"name": "Spendy", "version": "0.12.2"}}
        if method == "tools/list":
            return {"tools": [{"name": name} for name in self.tools]}
        if method != "tools/call":
            raise AssertionError(f"metodo inatteso: {method}")
        name = params["name"]
        arguments = params["arguments"]["params"]
        self.calls.append((name, dict(arguments)))
        if name == "accounts_list":
            return self._text_result({"accounts": self.accounts})
        if name == "accounts_create":
            return self._text_result({"id": 99, "name": arguments.get("name")})
        if name == "transactions_create":
            transaction_id = self.next_id
            self.next_id += 1
            self.transactions[transaction_id] = {
                "id": transaction_id,
                "description": arguments.get("description"),
                "account": arguments.get("account"),
                "tags": [] if self.fail_tag else ["AI"],
            }
            return self._text_result(self.transactions[transaction_id])
        if name == "transactions_list":
            return self._text_result(
                {"transactions": list(self.transactions.values())}
            )
        if name == "transactions_delete":
            transaction_id = arguments.get("id")
            if transaction_id not in self.transactions:
                return {
                    "isError": True,
                    "content": [{"type": "text", "text": "movimento non trovato"}],
                }
            self.transactions[transaction_id]["deleted"] = True
            return self._text_result({})
        if name == "trash_purge":
            if self.purge_fail:
                return {
                    "isError": True,
                    "content": [{"type": "text", "text": "cestino non disponibile"}],
                }
            self.transactions.pop(arguments.get("id"), None)
            return self._text_result({})
        if name in self.tools:
            return self._text_result({})
        return {
            "isError": True,
            "content": [{"type": "text", "text": "tool sconosciuto"}],
        }


BASE_TOOLS = [
    "accounts_list",
    "transactions_list",
    "transactions_create",
    "transactions_delete",
    "trash_purge",
]


class McpSmokeTestTests(unittest.TestCase):
    def run_smoke(self, backend, extra_args):
        stdout = io.StringIO()
        stderr = io.StringIO()
        with mock.patch.object(smoke, "rpc", backend.rpc):
            with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
                code = smoke.main(
                    [
                        "--url",
                        "http://mcp.test/mcp",
                        "--token",
                        "mcp_test",
                        "--timeout",
                        "1",
                    ]
                    + extra_args
                )
        return code, stdout.getvalue(), stderr.getvalue()

    def called_names(self, backend):
        return [name for name, _ in backend.calls]

    def test_read_only_smoke_does_not_write(self):
        backend = FakeMcp(["accounts_list"])
        code, stdout, _ = self.run_smoke(backend, [])
        self.assertEqual(code, 0)
        self.assertIn("MCP SMOKE TEST: OK", stdout)
        self.assertEqual(backend.calls, [])

    def test_write_uses_account_and_cleans_movement(self):
        backend = FakeMcp(BASE_TOOLS, accounts=[{"id": 7, "name": "Test"}])
        code, stdout, _ = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 0)
        self.assertIn("MCP SMOKE TEST: OK", stdout)
        names = self.called_names(backend)
        self.assertIn("transactions_create", names)
        self.assertIn("transactions_delete", names)
        self.assertIn("trash_purge", names)
        created = next(
            arguments
            for name, arguments in backend.calls
            if name == "transactions_create"
        )
        self.assertEqual(created["account"], 7)
        deleted = next(
            arguments
            for name, arguments in backend.calls
            if name == "transactions_delete"
        )
        self.assertEqual(deleted["id"], 501)
        purged = next(
            arguments
            for name, arguments in backend.calls
            if name == "trash_purge"
        )
        self.assertEqual(purged, {"type": "movement", "id": 501})
        self.assertEqual(backend.transactions, {})

    def test_write_without_accounts_does_not_create_account(self):
        tools = BASE_TOOLS + ["accounts_create"]
        backend = FakeMcp(tools, accounts=[])
        code, _, stderr = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 1)
        self.assertNotIn("accounts_create", self.called_names(backend))
        self.assertIn("conto 7 non trovato", stderr)

        backend = FakeMcp(tools, accounts=[])
        code, _, stderr = self.run_smoke(backend, ["--write"])
        self.assertEqual(code, 1)
        self.assertNotIn("accounts_create", self.called_names(backend))
        self.assertIn("nessun conto disponibile", stderr)

    def test_write_uses_first_existing_account_with_warning(self):
        backend = FakeMcp(
            BASE_TOOLS, accounts=[{"id": 8, "name": "Contanti"}]
        )
        code, _, stderr = self.run_smoke(backend, ["--write"])
        self.assertEqual(code, 0)
        self.assertIn("ATTENZIONE", stderr)
        created = next(
            arguments
            for name, arguments in backend.calls
            if name == "transactions_create"
        )
        self.assertEqual(created["account"], 8)
        self.assertIn("transactions_delete", self.called_names(backend))

    def test_cleanup_runs_when_tag_verification_fails(self):
        backend = FakeMcp(
            BASE_TOOLS,
            accounts=[{"id": 7, "name": "Test"}],
            fail_tag=True,
        )
        code, _, stderr = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 1)
        self.assertIn("tag AI assente", stderr)
        names = self.called_names(backend)
        self.assertIn("transactions_delete", names)
        self.assertIn("trash_purge", names)
        self.assertEqual(backend.transactions, {})

    def test_cleanup_failure_is_reported_and_fails(self):
        tools = [name for name in BASE_TOOLS if name != "transactions_delete"]
        backend = FakeMcp(tools, accounts=[{"id": 7, "name": "Test"}])
        code, stdout, stderr = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 1)
        self.assertNotIn("MCP SMOKE TEST: OK", stdout)
        self.assertIn("transactions_delete non abilitato", stderr)

    def test_missing_purge_warns_but_soft_delete_succeeds(self):
        tools = [name for name in BASE_TOOLS if name != "trash_purge"]
        backend = FakeMcp(tools, accounts=[{"id": 7, "name": "Test"}])
        code, stdout, stderr = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 0)
        self.assertIn("MCP SMOKE TEST: OK", stdout)
        self.assertIn("trash_purge non abilitato", stderr)
        self.assertIn("transactions_delete", self.called_names(backend))

    def test_purge_failure_is_warned(self):
        backend = FakeMcp(
            BASE_TOOLS,
            accounts=[{"id": 7, "name": "Test"}],
            purge_fail=True,
        )
        code, stdout, stderr = self.run_smoke(
            backend, ["--write", "--account", "7"]
        )
        self.assertEqual(code, 0)
        self.assertIn("MCP SMOKE TEST: OK", stdout)
        self.assertIn("non eliminato definitivamente", stderr)


if __name__ == "__main__":
    unittest.main()
