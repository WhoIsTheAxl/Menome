#!/usr/bin/env python3
"""Probe the hosts found in the Blockman GO 3.36.1 APK besides gw.sandboxol.com.

Each entry is (scheme, host, port, method, path, needs_sign). Hosts that are
plain HTTP file/CDN servers or health endpoints are probed directly; the main
API gateway is already covered by scripts/bmg_client.py probe.

Results are written to scratchpad/host_probe_results.json.
"""

import json
import os
import socket
import time
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "scratchpad", "host_probe_results.json")

UA = "okhttp/4.12.0"

# (label, url, method)
PROBES = [
    ("di server-time", "http://di.sandboxol.com/api/server-time", "GET"),
    ("bstaticgs upload dir", "http://bstaticgs.sandboxol.com/files/upload/", "GET"),
    ("staticgs dress icons", "https://staticgs.sandboxol.com/sandbox/dresses/icons/icons/", "GET"),
    ("static.sandboxol avatar", "http://static.sandboxol.com/sandbox/avatar/male.png", "GET"),
    ("static.sandboxol.cn map", "http://static.sandboxol.cn/games/maps/g1008.1782991492140.zip", "HEAD"),
    ("gwbyte root", "https://gwbyte.sandboxol.com/", "GET"),
    ("crashreport root", "https://crashreport.sandboxol.com/", "GET"),
    ("te-push health", "https://te-push.sandboxol.cn/health", "GET"),
    ("te-push root", "https://te-push.sandboxol.cn/", "GET"),
    ("blockmango root", "https://www.blockmango.com/", "GET"),
    ("editorforum root", "https://editorforum.blockmango.com/", "GET"),
    ("points root", "https://points.blockmango.com/", "GET"),
]


def probe(url, method):
    req = urllib.request.Request(url, method=method, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            body = r.read(300)
            return r.status, dict(r.headers), body.decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        try:
            body = e.read(300)
        except Exception:
            body = b""
        return e.code, dict(e.headers), body.decode("utf-8", "replace")
    except Exception as e:
        return None, {}, str(e)


def tcp_probe(host, port):
    try:
        s = socket.create_connection((host, port), timeout=10)
        s.close()
        return "open"
    except Exception as e:
        return "closed: %s" % e


def main():
    results = []
    for label, url, method in PROBES:
        st, hdr, body = probe(url, method)
        print("%-28s %-6s %s -> %s" % (label, method, url, st))
        if body and st and st < 400:
            print("     body: " + " ".join(body.split())[:120])
        results.append({
            "label": label,
            "url": url,
            "method": method,
            "status": st,
            "content_type": hdr.get("Content-Type"),
            "body_preview": body[:200] if isinstance(body, str) else str(body)[:200],
        })
    # TCP game server
    gs = tcp_probe("team.game.sandboxol.com", 9921)
    print("game server TCP 9921:", gs)
    results.append({"label": "game server TCP", "host": "team.game.sandboxol.com",
                    "port": 9921, "status": gs})

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump({"probed_at": int(time.time()), "results": results}, f, indent=1)
    print("saved:", OUT)



if __name__ == "__main__":
    main()
