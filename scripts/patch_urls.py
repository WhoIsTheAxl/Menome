#!/usr/bin/env python3
"""patch_urls.py — rewire the 1.24.4 client's API hosts to Menome's embedded
loopback server.

Scans every smali file under apktool_out: several API holder classes
(FriendApi, RankingApi, ...) hardcode the CloudFront host in their own
<clinit>, not only App/BaseApplication. Changed for Menome: the loopback
origin is configurable (MENOME_LOCAL_API).

Also rewrites the first-party content hosts (`static.sandboxol.com`,
`static.sandboxol.cn`), the dead resource host `mods.sandboxol.com` (also the
BaseUrlInterceptor backup, so a failed local request cannot retry into a dead
host), and the CloudFront API hosts.

It deliberately does **not** try to rewrite the map list. The 1.24.4 APK was
read directly (2026-12-03, sha256 e58ceb78…3b1e48) and contains no
`map_index`, `mapZipUrl` or `sandbox/games/maps` string, and no `staticgs`
host; the dexes carry `durl`/`downurl` instead, so the map bundle URL is
supplied by the server and a const-string patch cannot reach it. See
`docs/SCANNER.md` §3 and `docs/IMPLEMENTATION.md` §1.

Idempotent: running twice is a no-op. Only touches const-string values,
preserving any path suffix. Tunnel host is matched by TLD regex (never spelled
out); first-party hosts by exact string, with a path boundary so a lookalike
domain is never rewritten.
"""
import os
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
APKTOOL_DIR = Path(os.environ.get("MENOME_APKTOOL_DIR",
                                  str(REPO / "build" / "apktool_out")))

LOOPBACK = os.environ.get("MENOME_LOCAL_API", "http://127.0.0.1:18080")
PATCHED_PREFIXES = ("http://127.0.0.1", LOOPBACK.rstrip("/"))
# any https host on a two-label dynamic-DNS style domain ending .dev
TUNNEL_RE = re.compile(r"https://[A-Za-z0-9-]+\.[A-Za-z0-9-]+\.dev")

# First-party API hosts hardcoded in individual API holder classes.
API_HOSTS = (
    "https://d32gv25kv9q34j.cloudfront.net",
    "http://depz1z6xv9td2.cloudfront.net",
)
# First-party content hosts + the dead resource/backup host mods.sandboxol.com.
# The latter is also BaseApplication's default base/backup URL; pointing it at
# loopback keeps BaseUrlInterceptor's retry on the local server instead of
# failing against a dead DNS name (which surfaced as the "List refresh failed"
# toast).
CONTENT_HOSTS = (
    "https://static.sandboxol.com",
    "http://static.sandboxol.com",
    "https://static.sandboxol.cn",
    "http://static.sandboxol.cn",
    "https://mods.sandboxol.com",
    "http://mods.sandboxol.com",
)
HOST_NEEDLES = tuple(
    h.encode("ascii") for h in API_HOSTS + CONTENT_HOSTS
) + (b".dev",)

CONST_STRING = re.compile(r'(const-string(?:/jumbo)?\s+\S+,\s*")([^"]+)(")')


def at_host(value: str, host: str) -> bool:
    """True only for host itself or host + "/…" — not host.evil.com."""
    if not value.startswith(host):
        return False
    rest = value[len(host):]
    return rest == "" or rest.startswith("/")


def rewrite(value: str):
    """Return (url, kind): kind is "api", "content", or None when untouched."""
    if value.startswith(PATCHED_PREFIXES):
        return value, None  # already patched
    new = TUNNEL_RE.sub(LOOPBACK, value)
    if new != value:
        return new, "api"
    for host in API_HOSTS:
        if at_host(new, host):
            return LOOPBACK + new[len(host):], "api"
    for host in CONTENT_HOSTS:
        if at_host(new, host):
            return LOOPBACK + new[len(host):], "content"
    return new, None


def main() -> int:
    if not APKTOOL_DIR.exists():
        sys.exit(f"error: {APKTOOL_DIR} not found — run apktool d first")
    total = 0
    found = 0
    files = sorted(APKTOOL_DIR.rglob("*.smali"))
    for path in files:
        raw = path.read_bytes()
        if not any(needle in raw for needle in HOST_NEEDLES):
            continue
        found += 1
        text = raw.decode("utf-8", errors="ignore")
        counts = {"api": 0, "content": 0}

        def sub(m):
            new_val, kind = rewrite(m.group(2))
            if kind is not None:
                counts[kind] += 1
            return m.group(1) + new_val + m.group(3)

        new_text = CONST_STRING.sub(sub, text)
        count = counts["api"] + counts["content"]
        if count == 0:
            continue
        path.write_text(new_text, encoding="utf-8")
        total += count
        print(f"patched {counts['api']} API + {counts['content']} content-host "
              f"const-string(s) in {path.relative_to(APKTOOL_DIR)}")
    if not files:
        sys.exit(f"error: no smali files found under {APKTOOL_DIR}")
    if total == 0:
        print("warning: nothing patched (already patched or pattern drift)")
    else:
        print(f"OK — {total} URL(s) now point at {LOOPBACK}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
