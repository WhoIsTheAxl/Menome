#!/usr/bin/env python3
"""patch_urls.py — rewire the 1.24.4 client's API hosts to Menome's embedded
loopback server.

Ported from Volkr-Learn's scripts/patch_urls.py: same anchors (App.smali,
BaseApplication.smali), same const-string rewrite, same CloudFront/tunnel
matching. Changed for Menome: the loopback origin is configurable
(MENOME_LOCAL_API) and a missing App.smali is a warning rather than a
failure, because the retail 1.24.4 APK does not necessarily use the custom
build's class layout.

Also rewrites the first-party **content** host, not only the API host:
`static.sandboxol.com` carries icons and loose assets.

It deliberately does **not** try to rewrite the map list. The 1.24.4 APK was
read directly (2026-12-03, sha256 e58ceb78…3b1e48) and contains no
`map_index`, `mapZipUrl` or `sandbox/games/maps` string, and no `staticgs`
host; the dexes carry `durl`/`downurl` instead, so the map bundle URL is
supplied by the server and a const-string patch cannot reach it. See
`docs/SCANNER.md` §3 and `docs/IMPLEMENTATION.md` §1.

Idempotent: running twice is a no-op. Only touches const-string values with
the https:// scheme, preserving any path suffix. Tunnel host is matched by TLD
regex (never spelled out); CloudFront and content hosts by exact string, with
a path boundary so a lookalike domain is never rewritten.
"""
import os
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR",
                                  str(REPO / "build" / "apktool_out")))
TARGETS = ["App.smali", "BaseApplication.smali"]

LOOPBACK = os.environ.get("MENOME_LOCAL_API", "http://127.0.0.1:18080")
PATCHED_PREFIXES = ("http://127.0.0.1", LOOPBACK.rstrip("/"))
PRIMARY_EXACT = "https://d32gv25kv9q34j.cloudfront.net"
# any https host on a two-label dynamic-DNS style domain ending .dev
TUNNEL_RE = re.compile(r"https://[A-Za-z0-9-]+\.[A-Za-z0-9-]+\.dev")

# First-party content host, verified present in classes.dex, classes2.dex and
# classes3.dex of the 1.24.4 APK (docs/SOURCES.md, 2026-12-03). The map list
# is NOT here: the APK has no `map_index`/`mapZipUrl`/`sandbox/games/maps`
# literal and no `staticgs.sandboxol.com`, and the client gets the map bundle
# URL from the server's `durl`/`downurl` instead (docs/SCANNER.md §3).
# `mods.sandboxol.com` is the resource/mod host and is deliberately not
# rewritten; `static.resquared.studio` is the offline pack's host and is not in
# the retail client at all.
CONTENT_EXACT = ("https://static.sandboxol.com",)

CONST_STRING = re.compile(r'(const-string\s+\S+,\s*")([^"]+)(")')


def at_host(value: str, host: str) -> bool:
    """True only for host itself or host + "/…" — not host.evil.com."""
    if not value.startswith(host):
        return False
    rest = value[len(host):]
    return rest == "" or rest.startswith("/")


def rewrite(value: str):
    """Return (url, kind): kind is "api", "map", or None when untouched."""
    if value.startswith(PATCHED_PREFIXES):
        return value, None  # already patched
    new = TUNNEL_RE.sub(LOOPBACK, value)
    if new != value:
        return new, "api"
    if at_host(new, PRIMARY_EXACT):
        return LOOPBACK + new[len(PRIMARY_EXACT):], "api"
    for host in CONTENT_EXACT:
        if at_host(new, host):
            return LOOPBACK + new[len(host):], "content"
    return new, None


def main() -> int:
    if not APKTOOL_DIR.exists():
        sys.exit(f"error: {APKTOOL_DIR} not found — run apktool d first")
    total = 0
    found = 0
    for name in TARGETS:
        matches = list(APKTOOL_DIR.rglob(name))
        if not matches:
            print(f"skip: {name} not in this APK (still fine if the other target is)")
            continue
        found += 1
        path = matches[0]
        text = path.read_text(encoding="utf-8", errors="ignore")
        counts = {"api": 0, "content": 0}

        def sub(m):
            new_val, kind = rewrite(m.group(2))
            if kind is not None:
                counts[kind] += 1
            return m.group(1) + new_val + m.group(3)

        text = CONST_STRING.sub(sub, text)
        path.write_text(text, encoding="utf-8")
        count = counts["api"] + counts["content"]
        total += count
        print(f"patched {counts['api']} API + {counts['content']} content-host "
              f"const-string(s) in {path.relative_to(APKTOOL_DIR)}")
    if found == 0:
        sys.exit(f"error: none of {TARGETS} found under {APKTOOL_DIR}")
    if total == 0:
        print("warning: nothing patched (already patched or pattern drift)")
    else:
        print(f"OK — {total} URL(s) now point at {LOOPBACK}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
