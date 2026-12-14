#!/usr/bin/env python3
"""Smoke test MCP contro un endpoint Spendy reale (staging/produzione).

Uso:
    MCP_URL=https://staging.example.com/mcp MCP_TOKEN=mcp_... \\
        python3 scripts/mcp_smoke_test.py

Opzioni:
    --url URL          alternativa a MCP_URL
    --token TOKEN      alternativa a MCP_TOKEN (meglio passarlo da ambiente)
    --write            prova anche una scrittura e verifica il tag AI
    --account ID       conto da usare con --write (alternativa MCP_ACCOUNT_ID)
    --expect-tools     elenco separato da virgole di tool attesi
    --denied NAME      tool che deve essere rifiutato (permesso assente)
    --timeout SECONDI  default 30

`--write` altera dati reali: crea un movimento sul conto indicato (o sul primo
conto esistente) e lo ripulisce sempre in un blocco `finally`. Non crea conti
automaticamente: se il profilo non ha conti, creane uno dedicato e passa
`--account ID`. Per la pulizia il token deve avere `transactions_delete`
(scrittura movimenti); se ha anche `trash.purge` il movimento viene rimosso
definitivamente dal cestino. Se la pulizia non riesce lo script esce 1 e
segnala cosa rimuovere manualmente. Usare preferibilmente un conto dedicato o
di staging: `--write` scrive comunque un movimento reale prima di rimuoverlo.

Non stampa il token. Esce 0 se tutti i controlli passano, 1 altrimenti.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import date

PROTOCOL_VERSION = "2025-06-18"


def rpc(url: str, token: str, method: str, params: dict | None, timeout: float):
    payload = {
        "jsonrpc": "2.0",
        "id": 1,
        "method": method,
        "params": params or {},
    }
    request = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Accept": "application/json, text/event-stream",
            "Authorization": f"Bearer {token}",
            "MCP-Protocol-Version": PROTOCOL_VERSION,
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:500]
        raise RuntimeError(f"HTTP {exc.code}: {detail}") from exc
    except urllib.error.URLError as exc:
        raise RuntimeError(f"endpoint non raggiungibile: {exc.reason}") from exc
    if raw.startswith("event:") or raw.startswith("data:"):
        for line in raw.splitlines():
            if line.startswith("data:"):
                raw = line[5:].strip()
                break
    data = json.loads(raw)
    if "error" in data:
        raise RuntimeError(f"errore MCP: {data['error']}")
    return data.get("result", {})


def content_text(result: dict) -> str:
    content = result.get("content") or []
    if not content:
        return ""
    item = content[0]
    return item.get("text", "") if isinstance(item, dict) else str(item)


def call_tool(url, token, name, arguments, timeout):
    result = rpc(
        url,
        token,
        "tools/call",
        {"name": name, "arguments": {"params": arguments}},
        timeout,
    )
    if result.get("isError"):
        raise RuntimeError(f"{name} ha restituito errore: {content_text(result)[:300]}")
    return result


def cleanup_movement(url, token, tools, transaction_id, timeout) -> list[str]:
    """Rimuove il movimento creato da --write; ritorna gli errori bloccanti."""
    if "transactions_delete" not in tools:
        return [
            f"transactions_delete non abilitato: il movimento {transaction_id} "
            "è rimasto sul profilo (abilita il permesso o eliminalo dal Cestino)"
        ]
    try:
        call_tool(
            url, token, "transactions_delete", {"id": transaction_id}, timeout
        )
    except Exception as exc:  # noqa: BLE001 - cleanup leggibile
        return [f"eliminazione del movimento {transaction_id} fallita: {exc}"]
    if "trash_purge" not in tools:
        print(
            f"cleanup: movimento {transaction_id} spostato nel cestino "
            "(trash_purge non abilitato: svuota il Cestino manualmente)",
            file=sys.stderr,
        )
        return []
    try:
        call_tool(
            url,
            token,
            "trash_purge",
            {"type": "movement", "id": transaction_id},
            timeout,
        )
    except Exception as exc:  # noqa: BLE001 - cleanup leggibile
        print(
            f"cleanup: movimento {transaction_id} spostato nel cestino ma non "
            f"eliminato definitivamente: {exc}",
            file=sys.stderr,
        )
    return []


def select_account(args, tools, timeout) -> str:
    accounts = json.loads(content_text(call_tool(
        args.url, args.token, "accounts_list", {}, timeout
    )))
    items = accounts.get("accounts") or []
    if args.account:
        for item in items:
            if str(item.get("id")) == str(args.account):
                return item["id"]
        raise RuntimeError(
            f"conto {args.account} non trovato in accounts_list"
        )
    if items:
        print(
            "write: ATTENZIONE: nessun --account indicato, uso il conto reale "
            f"{items[0].get('id')} ({items[0].get('name', '?')}) e rimuovo il "
            "movimento creato al termine",
            file=sys.stderr,
        )
        return items[0]["id"]
    raise RuntimeError(
        "nessun conto disponibile: crea un conto dedicato e passa --account ID "
        "(lo smoke test non crea conti automaticamente)"
    )


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default=os.environ.get("MCP_URL", ""))
    parser.add_argument("--token", default=os.environ.get("MCP_TOKEN", ""))
    parser.add_argument("--write", action="store_true")
    parser.add_argument(
        "--account",
        default=os.environ.get("MCP_ACCOUNT_ID", ""),
        help="ID del conto dedicato da usare con --write (default: MCP_ACCOUNT_ID)",
    )
    parser.add_argument("--expect-tools", default="")
    parser.add_argument("--denied", default="")
    parser.add_argument("--timeout", type=float, default=30.0)
    args = parser.parse_args(argv)
    if not args.url or not args.token:
        parser.error("servono MCP_URL e MCP_TOKEN (o --url/--token)")

    exit_code = 0
    transaction_id = None
    tools: list[str] = []
    try:
        init = rpc(args.url, args.token, "initialize", {
            "protocolVersion": PROTOCOL_VERSION,
            "capabilities": {},
            "clientInfo": {"name": "spendy-smoke", "version": "1.0"},
        }, args.timeout)
        server = init.get("serverInfo", {})
        print(f"initialize: {server.get('name')} {server.get('version')}")

        tools = sorted(
            tool["name"]
            for tool in rpc(args.url, args.token, "tools/list", {}, args.timeout)["tools"]
        )
        print("tools:", ", ".join(tools) if tools else "(nessuno)")
        if not tools:
            raise RuntimeError("tools/list vuoto: controlla permessi/token/servizio")
        if args.expect_tools:
            expected = {name.strip() for name in args.expect_tools.split(",") if name.strip()}
            if set(tools) != expected:
                raise RuntimeError(f"tool inattesi: attesi {sorted(expected)}, ottenuti {tools}")

        if args.denied:
            result = rpc(
                args.url,
                args.token,
                "tools/call",
                {"name": args.denied, "arguments": {"params": {}}},
                args.timeout,
            )
            if not result.get("isError"):
                raise RuntimeError(f"{args.denied} non è stato rifiutato")
            print(f"denied: {args.denied} rifiutato correttamente")

        if args.write:
            print(
                "write: ATTENZIONE: --write crea un movimento reale e lo "
                "rimuove al termine (serve transactions_delete)",
                file=sys.stderr,
            )
            account_id = select_account(args, tools, args.timeout)
            description = f"Smoke MCP {date.today().isoformat()}"
            created_result = call_tool(args.url, args.token, "transactions_create", {
                "kind": "expense",
                "date": date.today().isoformat(),
                "description": description,
                "amount": "1.00",
                "account": account_id,
            }, args.timeout)
            created = {}
            try:
                parsed = json.loads(content_text(created_result))
                if isinstance(parsed, dict):
                    created = parsed
            except (TypeError, ValueError):
                created = {}
            raw_id = created.get("id")
            if raw_id is not None:
                transaction_id = raw_id

            listed = json.loads(content_text(call_tool(
                args.url, args.token, "transactions_list", {"limit": 10}, args.timeout
            )))
            target = next(
                (item for item in listed.get("transactions", []) if item.get("description") == description),
                None,
            )
            if target is None:
                raise RuntimeError("movimento creato non trovato in transactions_list")
            if transaction_id is None:
                transaction_id = target.get("id")
            if transaction_id is None:
                raise RuntimeError("movimento creato senza id, impossibile ripulirlo")
            if "AI" not in (target.get("tags") or []):
                raise RuntimeError("tag AI assente sul movimento creato via MCP")
            print("write: movimento creato con tag AI")
    except Exception as exc:  # noqa: BLE001 - smoke test leggibile
        print(f"MCP SMOKE TEST FALLITO: {exc}", file=sys.stderr)
        exit_code = 1
    finally:
        if transaction_id is not None:
            cleanup_errors = cleanup_movement(
                args.url, args.token, tools, transaction_id, args.timeout
            )
            for error in cleanup_errors:
                print(f"MCP SMOKE TEST FALLITO (cleanup): {error}", file=sys.stderr)
            if cleanup_errors:
                exit_code = 1
            elif exit_code == 0:
                print(f"cleanup: movimento {transaction_id} rimosso")

    if exit_code == 0:
        print("MCP SMOKE TEST: OK")
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
