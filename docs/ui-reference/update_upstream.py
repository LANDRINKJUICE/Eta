#!/usr/bin/env python3
"""Check/refresh the Eta UI upstream reference snapshot (docs only).

Usage:
  python3 docs/ui-reference/update_upstream.py --check
  python3 docs/ui-reference/update_upstream.py --update

Pinned SHAs live in docs/ui-reference/SOURCES.md; counts in COMPLETENESS.md.
This script never touches app source.
"""
from __future__ import annotations

import argparse
import json
import urllib.request

UPSTREAM = {
    "shadcn-ui": ("shadcn-ui/ui", "main", "b37b8de86abf8da35698ac8a0249118959330ed6"),
    "fluentui": ("microsoft/fluentui", "master", "5c5f85992e8ceef8187f985a5d7fe58bd1ddc024"),
    "miuix": ("compose-miuix-ui/miuix", "main", "b316aa37fc7485c11fb3fa72fbab0ea7a4ff3aad"),
    "lucide": ("lucide-icons/lucide", "main", "4b22f8baf30548409000fb1ce59d00d634ccd4b6"),
}
API = "https://api.github.com"


def head_sha(repo: str, branch: str) -> str:
    url = f"{API}/repos/{repo}/commits/{branch}"
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "eta-ui-reference"}), timeout=30) as r:
        return json.load(r)["sha"]


def check() -> bool:
    changed = False
    for name, (repo, branch, pinned) in UPSTREAM.items():
        try:
            live = head_sha(repo, branch)
            print(f"{name}: pinned {pinned[:8]} / live {live[:8]} {'NEW' if live != pinned else 'ok'}")
            changed |= live != pinned
        except Exception as exc:  # noqa: BLE001 - report only
            print(f"{name}: check failed: {exc}")
    return changed


def update() -> None:
    # The snapshot is refreshed manually after --check reports NEW:
    # download the four trees at the new SHAs, recalc MANIFEST/COMPLETENESS, update SOURCES.md.
    print("No upload performed by this stub; follow UPDATE.md after --check reports NEW.")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--check", action="store_true")
    p.add_argument("--update", action="store_true")
    a = p.parse_args()
    if a.check:
        raise SystemExit(1 if check() else 0)
    if a.update:
        update()
    else:
        p.print_help()
