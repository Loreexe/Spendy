#!/usr/bin/env python3
"""Verifica il contrasto AA dei token di apps/frontend/src/styles/tokens.css.

Uso: python3 docs/design/build/check_contrast.py
Esce con codice 1 se una coppia scende sotto 4.5:1 (testo piccolo).

Include anche il testo informativo degli oggetti della pagina Conti «Mazzo vivo»
(DC-128): --object-ink sulle carte e --object-ink-warm sui portafogli, entrambi
al 90% di opacità. Il brand/watermark SPENDY al 55% è decorativo e non è testato.
"""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[3]
TOKENS = ROOT / "apps/frontend/src/styles/tokens.css"

PAIRS = [
    ("text", "bg0"),
    ("muted", "bg0"),
    ("accent", "bg0"),
    ("danger", "bg0"),
    ("warn", "bg0"),
    ("info", "bg0"),
    ("up", "bg0"),
    ("down", "bg0"),
    ("accent-ink", "accent"),
    ("danger", "danger-soft"),
    ("warn", "warn-soft"),
    ("accent", "accent-soft"),
]

# Testo informativo degli oggetti: inchiostro proprio, fisso nei due temi.
# --object-ink sulle carte, --object-ink-warm sui portafogli in pelle.
# Il testo informativo piccolo usa alpha 0.90; il brand/watermark a 0.55 è
# decorativo e non è una coppia di testo AA.
# Non sono coppie semantiche: --mat-*-3, --chip-* e --aura-* sono accenti
# decorativi e non devono essere usati come fondo di testo.
OBJECT_INK_GROUPS = [
    (
        "object-ink",
        [
            "mat-green-1", "mat-green-2",
            "mat-blue-1", "mat-blue-2",
            "mat-clay-1", "mat-clay-2",
            "mat-plum-1", "mat-plum-2",
        ],
    ),
    (
        "object-ink-warm",
        [
            "wallet-cognac-1", "wallet-cognac-2", "wallet-cognac-3",
            "wallet-forest-1", "wallet-forest-2", "wallet-forest-3",
        ],
    ),
]
TEXT_ALPHA = 0.90


def parse_themes() -> dict[str, dict[str, str]]:
    text = TOKENS.read_text()
    themes: dict[str, dict[str, str]] = {}
    for match in re.finditer(r"\[data-theme=\"(dark|light)\"\]\s*\{(.*?)\}", text, re.S):
        theme, block = match.group(1), match.group(2)
        variables: dict[str, str] = {}
        for name, value in re.findall(r"--([a-z0-9-]+):\s*([^;]+);", block):
            value = value.strip()
            if re.fullmatch(r"#[0-9a-fA-F]{6}", value):
                variables[name] = value.lower()
        themes[theme] = variables
    return themes


def luminance(hex_color: str) -> float:
    channels = [int(hex_color[i : i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [
        c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
        for c in channels
    ]
    return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]


def blend(fg: str, bg: str, alpha: float) -> str:
    channels = [
        round(alpha * int(fg[i : i + 2], 16) + (1 - alpha) * int(bg[i : i + 2], 16))
        for i in (1, 3, 5)
    ]
    return "#" + "".join(f"{value:02x}" for value in channels)


def contrast(a: str, b: str) -> float:
    la, lb = luminance(a), luminance(b)
    high, low = max(la, lb), min(la, lb)
    return (high + 0.05) / (low + 0.05)


def main() -> int:
    themes = parse_themes()
    failures = 0
    for theme in ("dark", "light"):
        variables = themes.get(theme, {})
        print(f"\n{theme}:")
        for fg, bg in PAIRS:
            if fg not in variables or bg not in variables:
                print(f"  {fg} su {bg}: token mancante")
                failures += 1
                continue
            ratio = contrast(variables[fg], variables[bg])
            ok = ratio >= 4.5
            failures += 0 if ok else 1
            print(f"  {fg:10s} su {bg:12s} {ratio:5.2f}:1  {'AA ✓' if ok else 'SOTTO SOGLIA ✗'}")

    print("\nmateriali «Mazzo vivo» (testo informativo, inchiostro al 90%):")
    for ink_token, backgrounds in OBJECT_INK_GROUPS:
        ink = themes.get("dark", {}).get(ink_token)
        for name in backgrounds:
            if not ink or name not in themes.get("dark", {}):
                print(f"  --{ink_token} su --{name}: token mancante")
                failures += 1
                continue
            background = themes["dark"][name]
            ratio = contrast(blend(ink, background, TEXT_ALPHA), background)
            ok = ratio >= 4.5
            failures += 0 if ok else 1
            print(f"  {ink_token:17s} @90% su {name:18s} {ratio:5.2f}:1  {'AA ✓' if ok else 'SOTTO SOGLIA ✗'}")

    if failures:
        print(f"\n{failures} coppie sotto 4.5:1")
        return 1
    print("\nTutte le coppie superano 4.5:1 (AA, testo piccolo).")
    print("Nota: --mat-*-3, --chip-* e --aura-* non sono fondi di testo;")
    print("il brand/watermark SPENDY al 55% è decorativo e non è soggetto ad AA.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
