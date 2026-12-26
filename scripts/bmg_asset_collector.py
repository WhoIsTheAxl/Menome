#!/usr/bin/env python3
"""Discover and download Blockman GO asset/file URLs through bmg_client.

Discovery uses only the signed API flow in scripts/bmg_client.py
(get_token, prepare_request, send_raw, diagnose_response). File downloads use
plain urllib with safe limits because bmg_client only returns decoded text.

What it does:
  1. Calls normal catalog/search/check-update/engine/map/config endpoints
     (paged, capped, rate limited) and extracts http(s) URLs from JSON responses.
  2. Applies extension, regex and host filter rules.
  3. Downloads files with concurrency, rate limit, timeout, retries/backoff,
     max file size and max total size limits.
  4. Validates content type and file magic, checks optional expected md5/size
     from check-update responses, deduplicates URLs and file hashes.
  5. Keeps a resumable manifest (URL, local path, size, sha256/md5, status)
     and a discovery cache. Supports --dry-run and a final summary report.

Credentials/secrets are read from environment variables or a JSON config file.
This script contains no keys or tokens. Environment variables:
  BMG_TOKEN      Access JWT (optional; otherwise tourist login/saved session)
  BMG_USER_ID    userId for BMG_TOKEN (optional)
  BMG_API_KEY    override bmg_client.API_KEY
  BMG_SECRET     override bmg_client.SECRET
  BMG_DEVICE_ID  override bmg_client.DEVICE_ID
  BMG_BASE       API base URL (default: bmg_client.BASE)
  BMG_OUT        output directory

Examples:
  python3 scripts/bmg_asset_collector.py --dry-run
  python3 scripts/bmg_asset_collector.py --sources catalog,maps --max-pages 1
  python3 scripts/bmg_asset_collector.py --sources engines --engine-platforms android --max-file-size 100M
  python3 scripts/bmg_asset_collector.py --ext zip,png,jpg --max-file-size 20M
  BMG_TOKEN=... BMG_USER_ID=... python3 scripts/bmg_asset_collector.py -v
  python3 scripts/bmg_asset_collector.py --config collector.json

Exit codes:
  0 success (no download failures)
  1 one or more downloads failed or unexpected error
  2 bad usage/config or request validation failed
  3 network error during API discovery
  4 authentication failure
  130 interrupted by user

Needs: pycryptodome (for bmg_client).
"""

import argparse
import base64
import hashlib
import html
import json
import logging
import os
import random
import re
import socket
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import Counter
from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import bmg_client  # noqa: E402

LOG = logging.getLogger("bmg.collector")

URL_RE = re.compile(r"""https?://[^\s"'<>\\]+""")
SIZE_RE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*([kmgt]?)(?:i?b)?\s*$", re.I)
GAME_ID_RE = re.compile(r"^g\d+g?$")

KNOWN_SOURCES = ("catalog", "search", "checkupdate", "engines", "maps", "home", "config")

# Known app-engine versions seen in game metadata and probe results. Used when
# `engines` runs without catalog data and without --engine-versions.
ENGINE_VERSION_SEEDS = (
    10111, 10112, 10113, 10114,
    20052, 20053, 20054, 20055, 20056, 20057, 20058, 20059, 20060, 20061,
    20062, 20063, 20064, 20065, 20066, 20067, 20068, 20069, 20070, 20071,
    20072, 20073, 20074, 20075, 20076, 20077, 20078, 20079, 20080, 20081,
    20082, 20083, 20084,
    30022, 30023, 30024, 30025, 30026, 30027, 30028, 30029, 30030, 30031,
    30032, 30033, 30034, 30035, 30036, 30037, 30038, 30039, 30040,
    40029, 40030, 40031, 40032, 40033, 40034, 40035, 40036, 40037, 40038,
    40039, 40040,
)
API_EXTRA_HEADERS = {"ram": "3680", "language": "en_US"}
MAX_BACKOFF_RETRY_AFTER = 30.0
DRY_RUN_PRINT_LIMIT = 50

DEFAULTS = {
    "out": "assets_out",
    "base": None,
    "token": None,
    "user_id": None,
    "api_key": None,
    "secret": None,
    "device_id": None,
    "sources": "catalog,search,checkupdate,maps,home,config",
    "keywords": ["bed"],
    "page_size": 20,
    "max_pages": 2,
    "max_results": 200,
    "max_games": 5,
    "game_ids": [],
    "engine_version": 10114,
    "engine_type": "v2",
    "engine_versions": [],
    "engine_platforms": "android",
    "max_file_size": "50M",
    "max_total_size": "500M",
    "concurrency": 4,
    "timeout": 25,
    "retries": 2,
    "backoff": 1.0,
    "max_backoff": 30.0,
    "rate_limit": 2.0,
    "api_delay": 0.25,
    "extensions": "zip,mod,png,jpg,jpeg,gif,webp,json,txt,bin,dat,ogg,mp3,wav",
    "include_regex": None,
    "exclude_regex": None,
    "include_host": [],
    "exclude_host": ["gw.sandboxol.com", "di.sandboxol.com"],
    "allow_no_ext": True,
    "magic_check": True,
    "verify_md5": True,
    "cache_ttl": 21600,
    "retry_failed": True,
    "dry_run": False,
    "log_file": None,
    "verbose": 0,
    "discovery": False,
    "max_discovery": False,
    "discovery_seconds": 300.0,
    "discovery_max_endpoints": 500,
    "discovery_output": None,
    "use_discovery": None,
}

ZIP_TYPES = {
    "application/zip",
    "application/x-zip",
    "application/x-zip-compressed",
    "application/octet-stream",
    "application/x-download",
    "application/force-download",
    "multipart/x-zip",
}


# ---------------------------------------------------------------------------
# Small helpers
# ---------------------------------------------------------------------------

def parse_size(value, name="size"):
    if isinstance(value, bool):
        raise bmg_client.BmgError("%s must be a size like 10M" % name, exit_code=2)
    if isinstance(value, int):
        if value <= 0:
            raise bmg_client.BmgError("%s must be greater than 0" % name, exit_code=2)
        return value
    m = SIZE_RE.match(str(value))
    if not m:
        raise bmg_client.BmgError(
            "%s is not a valid size: %r (use e.g. 500K, 20M, 1G)" % (name, value),
            exit_code=2,
        )
    number = float(m.group(1))
    unit = m.group(2).lower()
    mult = {"": 1, "k": 1024, "m": 1024 ** 2, "g": 1024 ** 3, "t": 1024 ** 4}[unit]
    result = int(number * mult)
    if result <= 0:
        raise bmg_client.BmgError("%s must be greater than 0" % name, exit_code=2)
    return result


def human_bytes(num):
    value = float(num or 0)
    for unit in ("B", "KiB", "MiB", "GiB", "TiB"):
        if abs(value) < 1024 or unit == "TiB":
            return "%.0f %s" % (value, unit) if unit == "B" else "%.1f %s" % (value, unit)
        value /= 1024.0
    return "%.1f TiB" % value


def iso_now():
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())


def as_list(value, sep=","):
    if value is None:
        return []
    if isinstance(value, (list, tuple)):
        return [str(v).strip() for v in value if str(v).strip()]
    return [part.strip() for part in str(value).split(sep) if part.strip()]


def normalize_url(raw):
    text = html.unescape(str(raw)).strip()
    text = text.rstrip(".,;:!?)]}'\"")
    if not text.startswith("http://") and not text.startswith("https://"):
        return None
    try:
        parts = urllib.parse.urlsplit(text)
    except ValueError:
        return None
    if parts.scheme.lower() not in ("http", "https") or not parts.netloc:
        return None
    scheme = parts.scheme.lower()
    netloc = parts.netloc.lower()
    path = parts.path or "/"
    return urllib.parse.urlunsplit((scheme, netloc, path, parts.query, ""))


def url_host(url):
    try:
        parts = urllib.parse.urlsplit(url)
        return (parts.hostname or "").lower()
    except ValueError:
        return ""


def url_ext(url):
    try:
        path = urllib.parse.urlsplit(url).path
    except ValueError:
        return None
    name = os.path.basename(urllib.parse.unquote(path).rstrip("/"))
    if "." not in name or name.startswith("."):
        return None
    return name.rsplit(".", 1)[1].lower()


def safe_host(url):
    host = url_host(url) or "host"
    host = re.sub(r"[^A-Za-z0-9._-]+", "_", host).strip("._") or "host"
    return host[:80]


def safe_name(url):
    try:
        path = urllib.parse.urlsplit(url).path
    except ValueError:
        path = ""
    base = os.path.basename(urllib.parse.unquote(path).rstrip("/"))
    base = re.sub(r"[^A-Za-z0-9._-]+", "_", base).strip("._") or "index"
    if len(base) > 120:
        stem, ext = os.path.splitext(base)
        base = stem[:100] + ext[:20]
    return base


class RateLimiter:
    """Global minimum-interval limiter shared by threads."""

    def __init__(self, rate_per_sec=0.0, min_interval=0.0):
        intervals = []
        if rate_per_sec and rate_per_sec > 0:
            intervals.append(1.0 / float(rate_per_sec))
        if min_interval and min_interval > 0:
            intervals.append(float(min_interval))
        self.interval = max(intervals) if intervals else 0.0
        self.lock = threading.Lock()
        self.next_time = 0.0

    def wait(self):
        if self.interval <= 0:
            return
        with self.lock:
            now = time.monotonic()
            at = max(now, self.next_time)
            self.next_time = at + self.interval
        delay = at - now
        if delay > 0:
            time.sleep(delay)


def retry_delay(attempt, backoff, max_backoff, retry_after=None):
    if retry_after:
        try:
            seconds = float(retry_after)
            if seconds >= 0:
                return min(seconds, max(max_backoff, 0.0) if max_backoff else seconds)
        except ValueError:
            pass
    base = max(float(backoff or 0.0), 0.0)
    if base == 0:
        return 0.0
    wait_s = min(base * (2 ** (attempt - 1)), max(float(max_backoff or 0.0), base))
    return wait_s * random.uniform(0.5, 1.0)


# ---------------------------------------------------------------------------
# Content validation
# ---------------------------------------------------------------------------

def content_type_ok(ext, content_type):
    ct = (content_type or "").split(";")[0].strip().lower()
    if not ct:
        return True
    if ct in ("text/html", "application/xhtml+xml"):
        return ext in ("html", "htm", "xhtml", "xml")
    if not ext:
        return ct not in ("text/html",)
    ext = ext.lower()
    if ext == "zip":
        return ct in ZIP_TYPES or ct.endswith("+zip") or "zip" in ct
    if ext in ("json", "txt", "xml", "csv"):
        return (
            ct.startswith("text/")
            or "json" in ct
            or "xml" in ct
            or ct in ("application/octet-stream", "application/x-download")
        )
    if ext in ("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "svg"):
        return ct.startswith("image/") or ct in ("application/octet-stream", "binary/octet-stream")
    if ext in ("mp3", "ogg", "wav", "m4a", "aac"):
        return ct.startswith("audio/") or ct in ("application/octet-stream", "binary/octet-stream")
    if ext in ("mp4", "webm", "mov"):
        return ct.startswith("video/") or ct in ("application/octet-stream", "binary/octet-stream")
    return True


IMAGE_EXTS = ("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico")


def detect_magic(head):
    if not head:
        return None
    if head.startswith((b"PK\x03\x04", b"PK\x05\x06", b"PK\x07\x08")):
        return "zip"
    if head.startswith(b"\x89PNG\r\n\x1a\n"):
        return "png"
    if head.startswith(b"\xff\xd8\xff"):
        return "jpeg"
    if head.startswith((b"GIF87a", b"GIF89a")):
        return "gif"
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "webp"
    if head.startswith(b"BM"):
        return "bmp"
    if head.startswith(b"\x00\x00\x01\x00"):
        return "ico"
    if head.startswith(b"%PDF"):
        return "pdf"
    stripped = head.lstrip(b"\xef\xbb\xbf \t\r\n")
    if stripped[:1] in (b"{", b"["):
        return "json"
    return None


def magic_ok(ext, head):
    """Validate content magic. Image extensions accept any image format because
    the CDN sometimes serves JPEG bytes under a .png or .webp name."""
    ext = (ext or "").lower()
    if ext == "svg":
        return True
    kind = detect_magic(head)
    if ext == "zip":
        return kind == "zip"
    if ext in IMAGE_EXTS:
        return kind in ("png", "jpeg", "gif", "webp", "bmp", "ico")
    if ext == "pdf":
        return kind == "pdf"
    if ext == "json":
        return kind == "json"
    return True


def remove_quiet(path):
    if not path:
        return
    try:
        os.unlink(path)
    except OSError:
        pass


# ---------------------------------------------------------------------------
# Logging
# ---------------------------------------------------------------------------

def setup_logging(cfg):
    verbose = int(cfg.get("verbose") or 0)
    level = logging.WARNING
    if verbose == 1 or cfg.get("discovery") or cfg.get("max_discovery"):
        level = logging.INFO
    if verbose >= 2:
        level = logging.DEBUG
    formatter = logging.Formatter("%(asctime)s %(levelname)-7s %(message)s", "%H:%M:%S")
    handlers = []
    stream = logging.StreamHandler(sys.stderr)
    stream.setLevel(level)
    stream.setFormatter(formatter)
    handlers.append(stream)
    log_file = cfg.get("log_file")
    if log_file:
        directory = os.path.dirname(os.path.abspath(log_file))
        if directory:
            os.makedirs(directory, exist_ok=True)
        fh = logging.FileHandler(log_file, encoding="utf-8")
        fh.setLevel(logging.DEBUG)
        fh.setFormatter(formatter)
        handlers.append(fh)
    LOG.handlers.clear()
    LOG.setLevel(logging.DEBUG)
    LOG.propagate = False
    for h in handlers:
        LOG.addHandler(h)
    # Route bmg_client request logs through the same handlers.
    bcl = bmg_client.LOG
    bcl.handlers.clear()
    bcl.propagate = False
    bcl.setLevel(logging.INFO if (verbose >= 1 or cfg.get("discovery") or cfg.get("max_discovery")) else logging.WARNING)
    for h in handlers:
        bcl.addHandler(h)
    return LOG


# ---------------------------------------------------------------------------
# Config and CLI
# ---------------------------------------------------------------------------

def build_parser():
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument("--config", help="JSON file with option keys (underscore names)")
    ap.add_argument("--out", help="output directory (default: %(default)s)")
    ap.add_argument("--base", help="API base URL (default: bmg_client.BASE)")
    ap.add_argument("--token", help="JWT Access-Token (or set BMG_TOKEN)")
    ap.add_argument("--user-id", dest="user_id", help="userId for the token")
    ap.add_argument("--sources", help="comma list: catalog,search,checkupdate,engines,maps,home,config")
    ap.add_argument("--keyword", action="append", default=None,
                    help="search keyword; repeatable (default: bed)")
    ap.add_argument("--page-size", type=int, default=None, help="API page size (default 20)")
    ap.add_argument("--max-pages", type=int, default=None,
                    help="max pages per paged source/keyword (default 2)")
    ap.add_argument("--max-results", type=int, default=None,
                    help="max unique URLs to collect (default 200)")
    ap.add_argument("--max-games", type=int, default=None,
                    help="max catalog game ids for check-update (default 5)")
    ap.add_argument("--game-ids", dest="game_ids", default=None,
                    help="comma list of game ids for check-update instead of catalog")
    ap.add_argument("--engine-version", type=int, default=None,
                    help="fallback engineVersion (default 10114)")
    ap.add_argument("--engine-type", default=None,
                    help="app-engine check-update engineType (default v2)")
    ap.add_argument("--engine-versions", default=None,
                    help="comma list of engine versions for engines source (default: known seeds + catalog)")
    ap.add_argument("--engine-platforms", default=None,
                    help="comma list of engine platforms: android,pc (default android)")
    ap.add_argument("--max-file-size", default=None,
                    help="max size per file, e.g. 20M (default 50M)")
    ap.add_argument("--max-total-size", default=None,
                    help="max total size in output dir, e.g. 500M; 0=unlimited")
    ap.add_argument("--concurrency", type=int, default=None, help="parallel downloads (default 4)")
    ap.add_argument("--timeout", type=int, default=None, help="timeout in seconds (default 25)")
    ap.add_argument("--retries", type=int, default=None, help="retries per request (default 2)")
    ap.add_argument("--backoff", type=float, default=None, help="retry backoff seconds (default 1.0)")
    ap.add_argument("--max-backoff", type=float, default=None,
                    help="retry backoff cap seconds (default 30)")
    ap.add_argument("--rate-limit", type=float, default=None,
                    help="download requests per second per process (default 2.0; 0=off)")
    ap.add_argument("--api-delay", type=float, default=None,
                    help="minimum seconds between API calls (default 0.25)")
    ap.add_argument("--ext", dest="extensions", default=None,
                    help="comma list of allowed extensions")
    ap.add_argument("--include-regex", default=None, help="only URLs matching this regex")
    ap.add_argument("--exclude-regex", default=None, help="skip URLs matching this regex")
    ap.add_argument("--include-host", default=None,
                    help="comma list of allowed hosts (optional)")
    ap.add_argument("--exclude-host", default=None,
                    help="comma list of blocked hosts (default excludes API hosts)")
    ap.add_argument("--allow-no-ext", dest="allow_no_ext", action="store_true", default=None,
                    help="allow URLs without a file extension")
    ap.add_argument("--no-allow-no-ext", dest="allow_no_ext", action="store_false",
                    help="skip URLs without a file extension")
    ap.add_argument("--magic-check", dest="magic_check", action="store_true", default=None,
                    help="validate file magic bytes (default on)")
    ap.add_argument("--no-magic-check", dest="magic_check", action="store_false",
                    help="disable file magic validation")
    ap.add_argument("--verify-md5", dest="verify_md5", action="store_true", default=None,
                    help="verify expected md5/size from check-update (default on)")
    ap.add_argument("--no-verify-md5", dest="verify_md5", action="store_false",
                    help="do not fail files on expected md5/size mismatch")
    ap.add_argument("--cache-ttl", type=int, default=None,
                    help="discovery cache TTL in seconds (default 21600; 0=off)")
    ap.add_argument("--retry-failed", dest="retry_failed", action="store_true", default=None,
                    help="retry failed entries on resume (default on)")
    ap.add_argument("--keep-failed", dest="retry_failed", action="store_false",
                    help="do not retry previously failed entries")
    ap.add_argument("--dry-run", dest="dry_run", action="store_true", default=None,
                    help="discover and show the plan; download and write nothing")
    ap.add_argument("--log-file", default=None, help="write logs to this file too")
    ap.add_argument("--discovery", dest="discovery", action="store_true", default=None,
                    help="run extended discovery: probe many endpoints, map results")
    ap.add_argument("--max-discovery", dest="max_discovery", action="store_true", default=None,
                    help="maximum discovery mode: enable discovery with no time/endpoint cap and high limits")
    ap.add_argument("--no-discovery", dest="discovery", action="store_false",
                    help="disable extended discovery")
    ap.add_argument("--discovery-seconds", type=float, default=None,
                    help="time budget for extended discovery in seconds (default 300; 0=until max endpoints)")
    ap.add_argument("--discovery-max-endpoints", type=int, default=None,
                    help="max endpoints to probe in extended discovery (default 500)")
    ap.add_argument("--discovery-output", default=None,
                    help="where to save the discovery map (default <out>/discovery/discovery_map.json)")
    ap.add_argument("--use-discovery", default=None,
                    help="load discovered URLs from a previous discovery map instead of live discovery")
    ap.add_argument("-v", "--verbose", action="count", default=None,
                    help="show progress; -vv for debug")
    return ap


def load_config(args):
    cfg = json.loads(json.dumps(DEFAULTS))
    cfg["game_ids"] = []
    cfg["engine_versions"] = []
    cfg["include_host"] = []
    cfg["exclude_host"] = list(DEFAULTS["exclude_host"])
    cfg["keywords"] = list(DEFAULTS["keywords"])

    if args.config:
        try:
            with open(args.config, "r", encoding="utf-8") as f:
                data = json.load(f)
        except OSError as e:
            raise bmg_client.BmgError("cannot read config %s: %s" % (args.config, e), exit_code=2)
        except json.JSONDecodeError as e:
            raise bmg_client.BmgError("config %s is not valid JSON: %s" % (args.config, e), exit_code=2)
        if not isinstance(data, dict):
            raise bmg_client.BmgError("config must be a JSON object", exit_code=2)
        for key, value in data.items():
            if key not in DEFAULTS:
                raise bmg_client.BmgError("unknown config key: %s" % key, exit_code=2)
            cfg[key] = value

    env_map = {
        "BMG_TOKEN": "token",
        "BMG_USER_ID": "user_id",
        "BMG_API_KEY": "api_key",
        "BMG_SECRET": "secret",
        "BMG_DEVICE_ID": "device_id",
        "BMG_BASE": "base",
        "BMG_OUT": "out",
    }
    for env_name, key in env_map.items():
        value = os.environ.get(env_name)
        if value:
            cfg[key] = value

    for key, value in vars(args).items():
        if key == "config" or value is None:
            continue
        cfg[key] = value

    cfg["sources"] = [s.lower() for s in as_list(cfg["sources"])]
    cfg["keywords"] = as_list(cfg["keywords"])
    cfg["game_ids"] = [g for g in as_list(cfg["game_ids"])]
    cfg["engine_platforms"] = [p.lower() for p in as_list(cfg["engine_platforms"])]
    cfg["extensions"] = [e.lower().lstrip(".") for e in as_list(cfg["extensions"])]
    cfg["include_host"] = [h.lower() for h in as_list(cfg["include_host"])]
    cfg["exclude_host"] = [h.lower() for h in as_list(cfg["exclude_host"])]
    cfg["max_file_size"] = parse_size(cfg["max_file_size"], "max_file_size")
    total = cfg["max_total_size"]
    if isinstance(total, str) and total.strip() in ("0", ""):
        cfg["max_total_size"] = 0
    elif isinstance(total, (int, float)) and not isinstance(total, bool):
        cfg["max_total_size"] = max(0, int(total))
    else:
        cfg["max_total_size"] = parse_size(total, "max_total_size")
    if cfg["max_total_size"] == 0:
        cfg["max_total_size"] = 0  # 0 means unlimited

    for key, lo, hi in (
        ("page_size", 1, 100),
        ("max_pages", 1, 1000),
        ("max_results", 1, 100000),
        ("max_games", 0, 1000),
        ("concurrency", 1, 64),
        ("timeout", 1, 600),
        ("retries", 0, 10),
        ("cache_ttl", 0, 10 ** 9),
        ("discovery_max_endpoints", 0, 100000),
        ("debug_unused", 0, 0),
    ):
        if key not in cfg:
            continue
        try:
            val = int(cfg[key])
        except (TypeError, ValueError):
            raise bmg_client.BmgError("%s must be an integer" % key, exit_code=2)
        if val < lo or val > hi:
            raise bmg_client.BmgError("%s must be between %d and %d" % (key, lo, hi), exit_code=2)
        cfg[key] = val
    for key in ("backoff", "max_backoff", "rate_limit", "api_delay", "discovery_seconds"):
        try:
            val = float(cfg[key])
        except (TypeError, ValueError):
            raise bmg_client.BmgError("%s must be a number" % key, exit_code=2)
        if val < 0:
            raise bmg_client.BmgError("%s must be 0 or greater" % key, exit_code=2)
        cfg[key] = val
    try:
        cfg["engine_version"] = int(cfg["engine_version"])
    except (TypeError, ValueError):
        raise bmg_client.BmgError("engine_version must be an integer", exit_code=2)
    cfg["engine_type"] = str(cfg["engine_type"])
    if not cfg["engine_type"]:
        raise bmg_client.BmgError("engine_type must not be empty", exit_code=2)
    engine_versions = []
    for value in as_list(cfg["engine_versions"]):
        try:
            ev = int(value)
        except ValueError:
            raise bmg_client.BmgError("engine_versions must be integers", exit_code=2)
        if ev <= 0:
            raise bmg_client.BmgError("engine_versions must be greater than 0", exit_code=2)
        engine_versions.append(ev)
    cfg["engine_versions"] = engine_versions
    bad_platforms = [p for p in cfg["engine_platforms"] if p not in ("android", "pc")]
    if bad_platforms:
        raise bmg_client.BmgError(
            "unknown engine platform(s): %s (known: android, pc)" % ", ".join(bad_platforms),
            exit_code=2,
        )
    if not cfg["engine_platforms"]:
        cfg["engine_platforms"] = ["android"]
    if not cfg["sources"]:
        raise bmg_client.BmgError("at least one source is required", exit_code=2)
    bad = [s for s in cfg["sources"] if s not in KNOWN_SOURCES]
    if bad:
        raise bmg_client.BmgError(
            "unknown source(s): %s (known: %s)" % (", ".join(bad), ", ".join(KNOWN_SOURCES)),
            exit_code=2,
        )
    cfg["base"] = (cfg.get("base") or bmg_client.BASE).strip().rstrip("/")
    cfg["dry_run"] = bool(cfg["dry_run"])
    cfg["discovery"] = bool(cfg["discovery"])
    cfg["max_discovery"] = bool(cfg["max_discovery"])
    if cfg["max_discovery"]:
        cfg["discovery"] = True
        cfg["discovery_seconds"] = 0.0
        cfg["discovery_max_endpoints"] = 0
        cfg["max_results"] = max(cfg["max_results"], 100000)
        cfg["max_pages"] = max(cfg["max_pages"], 50)
        cfg["max_games"] = max(cfg["max_games"], 62)
        cfg["max_total_size"] = max(cfg["max_total_size"], 10 * 1024 ** 3)
        LOG.info("max-discovery mode: discovery unlimited, high limits applied")
    cfg["allow_no_ext"] = bool(cfg["allow_no_ext"])
    cfg["magic_check"] = bool(cfg["magic_check"])
    cfg["verify_md5"] = bool(cfg["verify_md5"])
    cfg["retry_failed"] = bool(cfg["retry_failed"])
    cfg["verbose"] = int(cfg["verbose"] or 0)
    for key in ("token", "user_id", "api_key", "secret", "device_id"):
        if cfg.get(key) is not None:
            cfg[key] = str(cfg[key])
    if cfg.get("include_regex"):
        try:
            re.compile(cfg["include_regex"])
        except re.error as e:
            raise bmg_client.BmgError("invalid include_regex: %s" % e, exit_code=2)
    if cfg.get("exclude_regex"):
        try:
            re.compile(cfg["exclude_regex"])
        except re.error as e:
            raise bmg_client.BmgError("invalid exclude_regex: %s" % e, exit_code=2)
    return cfg


# ---------------------------------------------------------------------------
# Signed API access through bmg_client
# ---------------------------------------------------------------------------

def apply_client_overrides(cfg):
    """Apply credential/device overrides to the bmg_client module if given."""
    if cfg.get("api_key"):
        bmg_client.API_KEY = cfg["api_key"]
    if cfg.get("secret"):
        bmg_client.SECRET = cfg["secret"]
    if cfg.get("device_id"):
        bmg_client.DEVICE_ID = cfg["device_id"]


class ApiClient:
    def __init__(self, cfg):
        self.cfg = cfg
        self.base = bmg_client.validate_base(cfg["base"])
        self.token = cfg.get("token") or ""
        self.uid = cfg.get("user_id") or ""
        self.limiter = RateLimiter(rate_per_sec=0.0, min_interval=cfg["api_delay"])
        self.request_count = 0

    def _login(self, force=False):
        token, uid = bmg_client.get_token(
            force=force,
            base=self.base,
            timeout=self.cfg["timeout"],
            retries=self.cfg["retries"],
            quiet=True,
        )
        self.token = token
        self.uid = uid
        LOG.info("authenticated as userId=%s", uid)

    def _uid_from_token(self, token):
        try:
            parts = token.split(".")
            if len(parts) >= 2:
                pad = "=" * (-len(parts[1]) % 4)
                payload = json.loads(
                    base64.urlsafe_b64decode(parts[1] + pad).decode("utf-8")
                )
                if isinstance(payload, dict):
                    for key in ("userId", "userid", "uid", "sub"):
                        if payload.get(key):
                            return str(payload[key])
        except Exception:
            pass
        try:
            session = bmg_client.load_session()
            if session.get("userId"):
                return str(session["userId"])
        except Exception:
            pass
        return str(bmg_client.UID)

    def ensure_auth(self):
        if not self.token:
            self._login(force=False)
        elif not self.uid:
            self.uid = self._uid_from_token(self.token)

    def call(self, path, params=None):
        """GET one signed API path via bmg_client. Returns parsed JSON or None."""
        self.ensure_auth()
        params = [(str(k), "" if v is None else str(v)) for k, v in (params or [])]
        for attempt in (1, 2):
            rep = bmg_client.prepare_request(
                "GET", path,
                params=params,
                token=self.token,
                uid=self.uid,
                fill=False,
                base=self.base,
                extra_headers=API_EXTRA_HEADERS,
            )
            if rep["errors"]:
                LOG.warning("API %s skipped: %s", path, "; ".join(rep["errors"]))
                return None
            for warning in rep.get("warnings", []):
                LOG.debug("API warning for %s: %s", path, warning)
            self.limiter.wait()
            self.request_count += 1
            try:
                status, headers, text = bmg_client.send_raw(
                    "GET", rep["url"], rep["headers"], None,
                    timeout=self.cfg["timeout"], retries=self.cfg["retries"],
                )
            except bmg_client.BmgError as e:
                LOG.warning("API %s failed: %s", path, e)
                return None
            if bmg_client.is_auth_failure(status, text) and attempt == 1:
                LOG.info("session rejected for %s; minting a new tourist token", path)
                try:
                    self._login(force=True)
                except bmg_client.BmgError as e:
                    LOG.warning("re-login failed: %s", e)
                    return None
                continue
            ok, _code, diag = bmg_client.diagnose_response(
                status, text, path, rep["sign"]["signMode"], headers
            )
            obj = bmg_client.parse_json_obj(text)
            if not ok:
                if isinstance(obj, dict):
                    LOG.warning(
                        "API %s -> HTTP %s code=%s message=%s",
                        path, status, obj.get("code"), obj.get("message"),
                    )
                else:
                    LOG.warning("API %s -> HTTP %s (%s)", path, status,
                                "; ".join(diag) if diag else "request failed")
                return None
            if obj is None:
                LOG.warning("API %s returned non-JSON body", path)
                return None
            LOG.debug("API %s -> ok (%d bytes JSON-ish)", path, len(text))
            return obj
        return None

    def probe(self, path):
        """Probe one endpoint with auto-filled params for extended discovery."""
        self.ensure_auth()
        rep = bmg_client.prepare_request(
            "GET", path,
            params=[],
            token=self.token,
            uid=self.uid,
            fill=True,
            base=self.base,
            extra_headers=API_EXTRA_HEADERS,
        )
        if rep["errors"]:
            return None, rep
        self.limiter.wait()
        self.request_count += 1
        try:
            status, headers, text = bmg_client.send_raw(
                "GET", rep["url"], rep["headers"], None,
                timeout=self.cfg["timeout"], retries=0,
            )
        except bmg_client.BmgError as e:
            LOG.debug("probe %s failed: %s", path, e)
            return None, rep
        if bmg_client.is_auth_failure(status, text):
            LOG.info("session rejected during probe %s; minting a new tourist token", path)
            try:
                self._login(force=True)
            except bmg_client.BmgError as e:
                LOG.warning("re-login failed: %s", e)
        return (status, headers, text), rep


# ---------------------------------------------------------------------------
# Discovery
# ---------------------------------------------------------------------------

class Discovery:
    def __init__(self, api, cfg, cache):
        self.api = api
        self.cfg = cfg
        self.cache = cache if isinstance(cache, dict) else {}
        self.cache_dirty = False
        self.entries = {}
        self.mirror_index = {}
        self.game_engines = {}
        self.cap_reached = False
        self.request_count = 0

    # -- cache --------------------------------------------------------------
    def cached_call(self, path, params):
        key = path + "?" + "&".join("%s=%s" % (k, v) for k, v in params)
        now = time.time()
        cached = self.cache.get(key)
        if (self.cfg["cache_ttl"] > 0 and isinstance(cached, dict)
                and now - float(cached.get("at", 0)) < self.cfg["cache_ttl"]):
            LOG.debug("cache hit: %s", key)
            return cached.get("response")
        resp = self.api.call(path, params)
        if resp is not None:
            if self.cfg["cache_ttl"] > 0:
                self.cache[key] = {"at": now, "response": resp}
                self.cache_dirty = True
            self.request_count += 1
            return resp
        if isinstance(cached, dict) and "response" in cached:
            LOG.warning("API call failed; using stale cache for %s", key)
            return cached.get("response")
        return None

    # -- URL collection -----------------------------------------------------
    def add_url(self, raw_url, source, game_id=None, expected_md5=None,
                expected_size=None, mirrors=None):
        url = normalize_url(raw_url)
        if not url:
            return
        if url in self.mirror_index:
            primary = self.entries.get(self.mirror_index[url])
            if primary is not None and source not in primary["sources"]:
                primary["sources"].append(source)
            return
        if url in self.entries:
            entry = self.entries[url]
            if source not in entry["sources"]:
                entry["sources"].append(source)
            if game_id and not entry.get("game_id"):
                entry["game_id"] = game_id
            if expected_md5 and not entry.get("expected_md5"):
                entry["expected_md5"] = expected_md5
            if expected_size and not entry.get("expected_size"):
                entry["expected_size"] = expected_size
            return
        if self.cap_reached:
            return
        if len(self.entries) >= self.cfg["max_results"]:
            self.cap_reached = True
            LOG.warning("max_results=%d reached; stopping URL discovery",
                        self.cfg["max_results"])
            return
        entry = {
            "url": url,
            "sources": [source],
            "mirrors": [],
            "game_id": game_id,
            "expected_md5": expected_md5,
            "expected_size": expected_size,
        }
        self.entries[url] = entry
        for mirror in mirrors or []:
            murl = normalize_url(mirror)
            if not murl or murl == url or murl in self.mirror_index:
                continue
            if murl in self.entries:
                existing = self.entries.pop(murl)
                for src in existing.get("sources", []):
                    if src not in entry["sources"]:
                        entry["sources"].append(src)
                self.mirror_index[murl] = url
                continue
            entry["mirrors"].append(murl)
            self.mirror_index[murl] = url

    def extract_urls(self, obj, source, game_id=None):
        if isinstance(obj, str):
            if "http://" in obj or "https://" in obj:
                for found in URL_RE.findall(obj):
                    self.add_url(found, source, game_id=game_id)
            return
        if isinstance(obj, dict):
            gid = obj.get("gameId")
            if isinstance(gid, str) and GAME_ID_RE.match(gid):
                game_id = gid
            for value in obj.values():
                self.extract_urls(value, source, game_id=game_id)
            return
        if isinstance(obj, list):
            for value in obj:
                self.extract_urls(value, source, game_id=game_id)

    def collect_games(self, obj):
        if isinstance(obj, dict):
            gid = obj.get("gameId")
            if isinstance(gid, str) and GAME_ID_RE.match(gid):
                ev = obj.get("engineVersion")
                try:
                    if ev is not None:
                        self.game_engines[gid] = int(ev)
                except (TypeError, ValueError):
                    self.game_engines.setdefault(gid, self.cfg["engine_version"])
                else:
                    self.game_engines.setdefault(gid, self.cfg["engine_version"])
            for value in obj.values():
                self.collect_games(value)
        elif isinstance(obj, list):
            for value in obj:
                self.collect_games(value)

    def extract_checkupdate(self, resp, source, game_id=None, resource_prefix=None):
        if not isinstance(resp, dict):
            return
        data = resp.get("data")
        items = data if isinstance(data, list) else [data]
        for item in items:
            if not isinstance(item, dict):
                continue
            if resource_prefix:
                rtype = item.get("resourceType")
                if not (isinstance(rtype, str) and rtype.startswith(resource_prefix)):
                    continue
            for update in item.get("updates") or []:
                if not isinstance(update, dict):
                    continue
                url = update.get("url")
                mirrors = []
                for cdn in update.get("cdns") or []:
                    if not isinstance(cdn, dict):
                        continue
                    curl = cdn.get("url")
                    if not curl and cdn.get("cdnUrl"):
                        curl = "http://" + str(cdn["cdnUrl"])
                    if curl:
                        mirrors.append(curl)
                md5 = update.get("hash")
                if not (isinstance(md5, str) and re.fullmatch(r"[0-9a-fA-F]{32}", md5)):
                    md5 = None
                size = update.get("fileSize")
                if not isinstance(size, int) or isinstance(size, bool) or size <= 0:
                    size = None
                if url:
                    self.add_url(
                        url, source, game_id=game_id,
                        expected_md5=md5.lower() if md5 else None,
                        expected_size=size,
                        mirrors=mirrors,
                    )

    # -- sources ------------------------------------------------------------
    def discover_home(self):
        calls = [
            ("/game/api/v1/game-list/homepage/hot", []),
            ("/game/api/v2/game-list/homepage/recommend", []),
            ("/game/api/v1/category/list/by/language", []),
            ("/game/api/v1/games/all/open/party", []),
            ("/game/api/v1/app/categories", [("language", "en")]),
        ]
        for path, params in calls:
            if self.cap_reached:
                break
            resp = self.cached_call(path, params)
            if resp is None:
                continue
            self.collect_games(resp)
            self.extract_urls(resp, "home")

    def _paged(self, path, base_params, source):
        for page in range(1, self.cfg["max_pages"] + 1):
            if self.cap_reached:
                break
            params = list(base_params) + [
                ("pageNo", str(page)),
                ("pageSize", str(self.cfg["page_size"])),
            ]
            resp = self.cached_call(path, params)
            if resp is None:
                break
            self.collect_games(resp)
            self.extract_urls(resp, source)
            data = resp.get("data") if isinstance(resp, dict) else None
            if not isinstance(data, dict):
                break
            items = data.get("data")
            if not isinstance(items, list) or not items:
                break
            total_page = data.get("totalPage")
            try:
                if total_page is not None and page >= int(total_page):
                    break
            except (TypeError, ValueError):
                pass
            total_size = data.get("totalSize")
            try:
                if total_size is not None and page * self.cfg["page_size"] >= int(total_size):
                    break
            except (TypeError, ValueError):
                pass

    def discover_catalog(self):
        self._paged("/game/api/v1/games", [("language", "en")], "catalog")

    def discover_search(self):
        for keyword in self.cfg["keywords"]:
            if self.cap_reached:
                break
            if not keyword:
                continue
            self._paged(
                "/game/api/v1/game/info/search",
                [("keyword", keyword), ("language", "en")],
                "search",
            )

    def discover_checkupdate(self):
        engine_version = self.cfg["engine_version"]
        resp = self.cached_call(
            "/game/api/v2/games/preview/common/check-update",
            [
                ("engineVersion", str(engine_version)),
                ("commonResVersion", "0"),
                ("compressType", "0"),
            ],
        )
        if resp is not None:
            self.extract_checkupdate(resp, "checkupdate")
            self.extract_urls(resp, "checkupdate")

        if self.cfg["game_ids"]:
            game_ids = list(self.cfg["game_ids"])
        else:
            game_ids = sorted(self.game_engines.keys())[:self.cfg["max_games"]]
        LOG.info("check-update game ids: %s", ", ".join(game_ids) if game_ids else "(none)")
        for gid in game_ids:
            if self.cap_reached:
                break
            ev = self.game_engines.get(gid, engine_version)
            params = [
                ("engineVersion", str(ev)),
                ("commonResVersion", "0"),
                ("gameResVersion", "0"),
                ("gameType", gid),
                ("engineType", self.cfg["engine_type"]),
            ]
            resp = self.cached_call("/game/api/v2/games/app-engine/check-update", params)
            if resp is None:
                continue
            self.extract_checkupdate(resp, "checkupdate", game_id=gid)
            self.extract_urls(resp, "checkupdate", game_id=gid)

    def discover_engines(self):
        if self.cfg["engine_versions"]:
            versions = set(self.cfg["engine_versions"])
        else:
            versions = set(ENGINE_VERSION_SEEDS)
            versions.update(int(v) for v in self.game_engines.values() if v)
        platforms = self.cfg["engine_platforms"]
        LOG.info("engine discovery: %d versions, platforms=%s",
                 len(versions), ",".join(platforms))
        versions = sorted(versions)
        if "android" in platforms:
            for ev in versions:
                if not str(ev).startswith("4"):
                    continue
                if self.cap_reached:
                    break
                resp = self.cached_call(
                    "/game/api/v1/games/engine4/check-update",
                    [("engineVersion", str(ev)), ("gameType", "g1046")],
                )
                if resp is not None:
                    self.extract_checkupdate(resp, "engines", resource_prefix="ENGINE_COMMON")
        for platform in platforms:
            if platform == "android":
                path = "/game/api/v2/games/app-engine/check-update"
            elif platform == "pc":
                path = "/game/api/v2/games/pc-engine/check-update"
            else:
                continue
            for ev in versions:
                if str(ev).startswith("4"):
                    continue
                if self.cap_reached:
                    break
                et = "v" + str(ev)[0]
                params = [
                    ("engineVersion", str(ev)),
                    ("commonResVersion", "0"),
                    ("gameResVersion", "0"),
                    ("gameType", "g1046"),
                    ("engineType", et),
                ]
                resp = self.cached_call(path, params)
                if resp is not None:
                    self.extract_checkupdate(resp, "engines", resource_prefix="ENGINE_COMMON")

    def discover_maps(self):
        engines = set([10114, 20039, 30024])
        engines.update(self.game_engines.values())
        ev_list = [str(v) for v in sorted(engines)[:12]]
        base = [("mode", "CREATE"), ("limit", "10")]
        for path, extra in (
            ("/game/api/v1/gameroom/map/list", []),
            ("/game/api/v4/gameroom/map/list", [("includeArchive", "true")]),
        ):
            if self.cap_reached:
                break
            params = list(base) + [(k, v) for k, v in extra]
            params += [("evList", ev) for ev in ev_list]
            resp = self.cached_call(path, params)
            if resp is not None:
                self.extract_urls(resp, "maps")

    def discover_config(self):
        for path in (
            # /config/files/game_resource_config is omitted: the live server
            # rejects it with code=6 "AUTH FAILED, EMPTY PARAM" and returns no URLs.
            "/config/files/cdn-config",
            "/config/files/blockymods-bannerv2",
        ):
            if self.cap_reached:
                break
            resp = self.cached_call(path, [])
            if resp is not None:
                self.extract_urls(resp, "config")

    def _candidate_paths(self):
        candidates = []
        seen = set()
        # Prefer the clean APK endpoint list.
        txt_path = os.path.abspath(os.path.join(HERE, "..", "docs", "ENDPOINTS_3.36.1.txt"))
        if os.path.exists(txt_path):
            try:
                with open(txt_path, "r", encoding="utf-8") as f:
                    for line in f:
                        line = line.strip()
                        if not line or line.startswith("#"):
                            continue
                        if not line.startswith("/") or "?" in line:
                            continue
                        if line in seen:
                            continue
                        seen.add(line)
                        candidates.append(line)
            except OSError as e:
                LOG.warning("cannot read %s: %s", txt_path, e)
        # Add clean GET endpoints from bmg_endpoints.json that are not in the list.
        json_path = os.path.join(HERE, "bmg_endpoints.json")
        if os.path.exists(json_path):
            try:
                with open(json_path, "r", encoding="utf-8") as f:
                    data = json.load(f)
                for key, spec in (data.get("endpoints") or {}).items():
                    if not isinstance(spec, dict):
                        continue
                    if str(spec.get("http", "")).upper() != "GET":
                        continue
                    path = spec.get("path")
                    if not isinstance(path, str) or not path.startswith("/") or "?" in path:
                        continue
                    if path in seen:
                        continue
                    seen.add(path)
                    candidates.append(path)
            except (OSError, json.JSONDecodeError) as e:
                LOG.warning("cannot read %s: %s", json_path, e)
        return candidates

    def discover_extended(self, time_budget, max_endpoints):
        started = time.monotonic()
        candidates = self._candidate_paths()
        if max_endpoints and max_endpoints > 0:
            candidates = candidates[:max_endpoints]
        report = []
        LOG.info("extended discovery: %d candidate endpoints, budget=%ss",
                 len(candidates), time_budget if time_budget else "unlimited")
        LOG.info("extended discovery: probing endpoints now")
        for path in candidates:
            if time_budget and time_budget > 0:
                if (time.monotonic() - started) >= float(time_budget):
                    LOG.info("extended discovery time budget reached")
                    break
            result, rep = self.api.probe(path)
            record = {"path": path, "method": "GET"}
            if result is None:
                record["status"] = "skipped"
                record["errors"] = list(rep.get("errors") or []) if isinstance(rep, dict) else []
                report.append(record)
                LOG.info("probe %s -> skipped (%s)", path, "; ".join(record["errors"]) or "no request")
                continue
            status, headers, text = result
            record["http_status"] = status
            obj = bmg_client.parse_json_obj(text)
            code = obj.get("code") if isinstance(obj, dict) else None
            msg = obj.get("message") if isinstance(obj, dict) else None
            record["code"] = code
            record["message"] = msg
            before = len(self.entries)
            if obj is not None:
                self.extract_urls(obj, "discovery")
                try:
                    self.collect_games(obj)
                except Exception:
                    pass
            after = len(self.entries)
            record["new_urls"] = after - before
            ok = (200 <= status < 300) and code in (0, 1, None)
            record["status"] = "ok" if ok else "fail"
            report.append(record)
            LOG.info("probe %s -> HTTP %s code=%s new_urls=%d (total urls=%d)",
                     path, status, code, after - before, len(self.entries))
            if len(report) % 25 == 0:
                LOG.info("extended discovery progress: %d/%d probed, %d urls so far, %.1fs elapsed",
                         len(report), len(candidates), len(self.entries),
                         time.monotonic() - started)
        self.discovery_report = report
        self.discovery_stats = {
            "probed": len(report),
            "ok": sum(1 for r in report if r.get("status") == "ok"),
            "failed": sum(1 for r in report if r.get("status") not in ("ok", "skipped")),
            "skipped": sum(1 for r in report if r.get("status") == "skipped"),
            "urls_total": len(self.entries),
            "elapsed_seconds": round(time.monotonic() - started, 2),
        }
        LOG.info("extended discovery done: probed=%d ok=%d failed=%d skipped=%d urls=%d",
                 self.discovery_stats["probed"], self.discovery_stats["ok"],
                 self.discovery_stats["failed"], self.discovery_stats["skipped"],
                 self.discovery_stats["urls_total"])
        return self.entries

    def run(self, sources):
        if "home" in sources:
            self.discover_home()
        if "catalog" in sources:
            self.discover_catalog()
        if "search" in sources:
            self.discover_search()
        if "checkupdate" in sources:
            self.discover_checkupdate()
        if "engines" in sources:
            self.discover_engines()
        if "maps" in sources:
            self.discover_maps()
        if "config" in sources:
            self.discover_config()
        return self.entries


# ---------------------------------------------------------------------------
# Manifest, cache, paths
# ---------------------------------------------------------------------------

class Manifest:
    def __init__(self, out_dir, read_only=False):
        self.out_dir = out_dir
        self.path = os.path.join(out_dir, "manifest.json")
        self.entries = {}
        self.read_only = read_only

    def load(self):
        if not os.path.exists(self.path):
            return
        try:
            with open(self.path, "r", encoding="utf-8") as f:
                data = json.load(f)
        except (OSError, json.JSONDecodeError) as e:
            LOG.warning("cannot read manifest %s (%s); starting fresh", self.path, e)
            return
        entries = data.get("entries") if isinstance(data, dict) else None
        if not isinstance(entries, dict):
            return
        for url, entry in entries.items():
            if isinstance(entry, dict):
                entry.setdefault("url", url)
                self.entries[url] = entry

    def save(self):
        if self.read_only:
            return
        os.makedirs(self.out_dir, exist_ok=True)
        tmp = self.path + ".tmp.%d" % os.getpid()
        payload = {
            "version": 1,
            "updated_at": iso_now(),
            "entries": self.entries,
        }
        try:
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(payload, f, indent=1, sort_keys=True)
            os.replace(tmp, self.path)
        except OSError as e:
            remove_quiet(tmp)
            LOG.warning("cannot write manifest %s: %s", self.path, e)


def load_cache(out_dir, cfg):
    if cfg["cache_ttl"] <= 0:
        return {}
    path = os.path.join(out_dir, "cache", "discovery.json")
    if not os.path.exists(path):
        return {}
    try:
        with open(path, "r", encoding="utf-8") as f:
            data = json.load(f)
    except (OSError, json.JSONDecodeError) as e:
        LOG.warning("cannot read discovery cache %s: %s", path, e)
        return {}
    entries = data.get("entries") if isinstance(data, dict) else None
    return entries if isinstance(entries, dict) else {}


def save_cache(out_dir, cfg, cache):
    if cfg["cache_ttl"] <= 0 or cfg["dry_run"]:
        return
    now = time.time()
    pruned = {}
    for key, value in cache.items():
        if (isinstance(value, dict)
                and now - float(value.get("at", 0)) < cfg["cache_ttl"]):
            pruned[key] = value
    directory = os.path.join(out_dir, "cache")
    path = os.path.join(directory, "discovery.json")
    tmp = path + ".tmp.%d" % os.getpid()
    try:
        os.makedirs(directory, exist_ok=True)
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"version": 1, "saved_at": now, "entries": pruned}, f)
        os.replace(tmp, path)
    except OSError as e:
        remove_quiet(tmp)
        LOG.warning("cannot save discovery cache %s: %s", path, e)


def filter_reason(url, cfg):
    try:
        parts = urllib.parse.urlsplit(url)
    except ValueError:
        return "bad_url"
    if parts.scheme not in ("http", "https") or not parts.netloc:
        return "bad_url"
    if parts.username or parts.password:
        return "url_userinfo"
    host = (parts.hostname or "").lower()
    for rule in cfg["exclude_host"]:
        if rule.startswith("."):
            if host == rule[1:] or host.endswith(rule):
                return "excluded_host"
        elif host == rule:
            return "excluded_host"
    if cfg["include_host"]:
        matched = False
        for rule in cfg["include_host"]:
            if rule.startswith("."):
                if host == rule[1:] or host.endswith(rule):
                    matched = True
                    break
            elif host == rule:
                matched = True
                break
        if not matched:
            return "host_not_included"
    if cfg["include_regex"] and not re.search(cfg["include_regex"], url, re.I):
        return "not_included"
    if cfg["exclude_regex"] and re.search(cfg["exclude_regex"], url, re.I):
        return "excluded"
    ext = url_ext(url)
    if ext is None:
        if not cfg["allow_no_ext"]:
            return "no_extension"
    elif cfg["extensions"] and ext not in cfg["extensions"]:
        return "extension"
    return None


def allocate_path(url, out_dir, used_paths):
    host = safe_host(url)
    name = safe_name(url)
    stem, ext = os.path.splitext(name)
    candidates = [os.path.join("files", host, name)]
    tag = hashlib.sha1(url.encode("utf-8")).hexdigest()[:8]
    candidates.append(os.path.join("files", host, "%s-%s%s" % (stem, tag, ext)))
    for i in range(1, 50):
        candidates.append(os.path.join("files", host, "%s-%s-%d%s" % (stem, tag, i, ext)))
    for rel in candidates:
        rel = rel.replace("\\", "/")
        owner = used_paths.get(rel)
        if owner is not None and owner != url:
            continue
        if owner is None and os.path.exists(os.path.join(out_dir, rel)):
            continue
        return rel
    rel = os.path.join("files", host, "%s-%s%s" % (stem, uuid.uuid4().hex[:8], ext))
    return rel.replace("\\", "/")


def make_entry(meta):
    return {
        "url": meta["url"],
        "mirrors": list(meta.get("mirrors", [])),
        "sources": list(meta.get("sources", [])),
        "game_id": meta.get("game_id"),
        "expected_md5": meta.get("expected_md5"),
        "expected_size": meta.get("expected_size"),
        "local_path": None,
        "size": None,
        "sha256": None,
        "md5": None,
        "content_type": None,
        "http_status": None,
        "final_url": None,
        "status": "discovered",
        "error": None,
        "attempts": 0,
        "downloaded_at": None,
        "duplicate_of": None,
    }


def merge_entry(entry, meta):
    for key in ("mirrors", "sources"):
        known = entry.setdefault(key, [])
        for item in meta.get(key, []):
            if item not in known:
                known.append(item)
    for key in ("game_id", "expected_md5", "expected_size"):
        if entry.get(key) is None and meta.get(key) is not None:
            entry[key] = meta.get(key)


# ---------------------------------------------------------------------------
# Downloader
# ---------------------------------------------------------------------------

class SizeLimitError(Exception):
    pass


def download_one(task, cfg, limiter):
    url = task["url"]
    candidates = [url] + list(task.get("mirrors") or [])
    dest = task["dest"]
    ext = task["ext"]
    LOG.debug("download start %s -> %s", url, dest)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    last_error = None
    attempts_total = 0

    for cand in candidates:
        for attempt in range(1, cfg["retries"] + 2):
            attempts_total += 1
            limiter.wait()
            tmp = "%s.part.%d.%d" % (dest, os.getpid(), threading.get_ident())
            try:
                req = urllib.request.Request(
                    cand,
                    headers={"User-Agent": "okhttp/4.12.0", "Accept": "*/*"},
                    method="GET",
                )
                try:
                    resp = urllib.request.urlopen(req, timeout=cfg["timeout"])
                except urllib.error.HTTPError as e:
                    code = e.code
                    retry_after = e.headers.get("Retry-After") if e.headers else None
                    try:
                        e.close()
                    except Exception:
                        pass
                    last_error = "HTTP %d" % code
                    LOG.debug("HTTP %d from %s (attempt %d)", code, cand, attempt)
                    if code in (429, 502, 503, 504) and attempt <= cfg["retries"]:
                        wait_s = retry_delay(attempt, cfg["backoff"], cfg["max_backoff"],
                                             retry_after)
                        LOG.warning("HTTP %d from %s; retry in %.1fs (%d/%d)",
                                    code, cand, wait_s, attempt, cfg["retries"])
                        time.sleep(wait_s)
                        continue
                    if 400 <= code < 500:
                        break
                    if attempt <= cfg["retries"]:
                        time.sleep(retry_delay(attempt, cfg["backoff"], cfg["max_backoff"]))
                        continue
                    break
                except (urllib.error.URLError, socket.timeout, TimeoutError, OSError) as e:
                    last_error = str(getattr(e, "reason", e))
                    LOG.debug("network error for %s: %s (attempt %d)", cand, last_error, attempt)
                    if attempt <= cfg["retries"]:
                        wait_s = retry_delay(attempt, cfg["backoff"], cfg["max_backoff"])
                        LOG.warning("network error for %s: %s; retry in %.1fs (%d/%d)",
                                    cand, last_error, wait_s, attempt, cfg["retries"])
                        time.sleep(wait_s)
                        continue
                    break
                with resp:
                    status = getattr(resp, "status", 200)
                    headers = resp.headers
                    content_type = headers.get("Content-Type") or ""
                    if not content_type_ok(ext, content_type):
                        remove_quiet(tmp)
                        return {
                            "status": "failed_bad_content_type",
                            "content_type": content_type,
                            "http_status": status,
                            "error": "content-type %r not valid for .%s" % (content_type, ext),
                            "attempts": attempts_total,
                        }
                    cl_header = headers.get("Content-Length")
                    if cl_header:
                        try:
                            declared = int(cl_header)
                        except ValueError:
                            declared = None
                        if declared is not None and declared > cfg["max_file_size"]:
                            return {
                                "status": "skipped_size",
                                "content_type": content_type,
                                "http_status": status,
                                "size": declared,
                                "error": "declared size %d exceeds max_file_size %d"
                                         % (declared, cfg["max_file_size"]),
                                "attempts": attempts_total,
                            }
                    h256 = hashlib.sha256()
                    hmd5 = hashlib.md5()
                    total = 0
                    with open(tmp, "wb") as f:
                        while True:
                            chunk = resp.read(65536)
                            if not chunk:
                                break
                            total += len(chunk)
                            if total > cfg["max_file_size"]:
                                raise SizeLimitError()
                            h256.update(chunk)
                            hmd5.update(chunk)
                            f.write(chunk)
                if total == 0:
                    remove_quiet(tmp)
                    last_error = "empty file"
                    if attempt <= cfg["retries"]:
                        time.sleep(retry_delay(attempt, cfg["backoff"], cfg["max_backoff"]))
                        continue
                    break
                magic_type = None
                if cfg["magic_check"]:
                    with open(tmp, "rb") as f:
                        head = f.read(16)
                    magic_type = detect_magic(head)
                    if not magic_ok(ext or "", head):
                        remove_quiet(tmp)
                        return {
                            "status": "failed_bad_magic",
                            "content_type": content_type,
                            "http_status": status,
                            "error": "file magic does not match .%s (detected %s)"
                                     % (ext, magic_type),
                            "attempts": attempts_total,
                        }
                return {
                    "status": "ok",
                    "temp": tmp,
                    "size": total,
                    "sha256": h256.hexdigest(),
                    "md5": hmd5.hexdigest(),
                    "content_type": content_type,
                    "magic_type": magic_type,
                    "http_status": status,
                    "final_url": cand,
                    "attempts": attempts_total,
                }
            except SizeLimitError:
                remove_quiet(tmp)
                return {
                    "status": "skipped_size",
                    "error": "file exceeds max_file_size %d" % cfg["max_file_size"],
                    "attempts": attempts_total,
                }
            except Exception as e:
                remove_quiet(tmp)
                last_error = str(e)
                if attempt <= cfg["retries"]:
                    time.sleep(retry_delay(attempt, cfg["backoff"], cfg["max_backoff"]))
                    continue
                break
    return {
        "status": "failed",
        "error": last_error or "download failed",
        "attempts": attempts_total,
    }


# ---------------------------------------------------------------------------
# Main run
# ---------------------------------------------------------------------------

def existing_integrity_ok(entry, out_dir):
    rel = entry.get("local_path")
    if not rel:
        return False
    abs_path = os.path.join(out_dir, rel)
    if not os.path.isfile(abs_path):
        return False
    try:
        size = os.path.getsize(abs_path)
    except OSError:
        return False
    if entry.get("size") is not None and int(entry["size"]) != size:
        return False
    return True


def write_summary(out_dir, payload):
    try:
        os.makedirs(out_dir, exist_ok=True)
        path = os.path.join(out_dir, "summary.json")
        tmp = path + ".tmp.%d" % os.getpid()
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(payload, f, indent=1, sort_keys=True)
        os.replace(tmp, path)
        return path
    except OSError as e:
        LOG.warning("cannot write summary.json: %s", e)
        return None


def run(cfg):
    apply_client_overrides(cfg)
    out_dir = os.path.abspath(cfg["out"])
    if not cfg["dry_run"]:
        try:
            os.makedirs(out_dir, exist_ok=True)
        except OSError as e:
            raise bmg_client.BmgError(
                "cannot create output directory %s: %s" % (out_dir, e), exit_code=2
            )

    manifest = Manifest(out_dir, read_only=False)
    if os.path.exists(manifest.path):
        manifest.load()
    dry_manifest = None
    if cfg["dry_run"]:
        dry_manifest = Manifest(out_dir, read_only=True)
        dry_manifest.load()
        # Do not touch the real manifest during a dry run.
        manifest = dry_manifest

    cache = load_cache(out_dir, cfg)
    api = ApiClient(cfg)
    disc = Discovery(api, cfg, cache)
    started = time.monotonic()

    # Load a previous discovery map instead of live discovery.
    use_disc = cfg.get("use_discovery")
    if use_disc:
        try:
            with open(use_disc, "r", encoding="utf-8") as f:
                payload = json.load(f)
        except (OSError, json.JSONDecodeError) as e:
            raise bmg_client.BmgError("cannot read discovery map %s: %s" % (use_disc, e), exit_code=2)
        urls = []
        if isinstance(payload, dict):
            if isinstance(payload.get("urls"), list):
                urls = payload["urls"]
            elif isinstance(payload.get("entries"), dict):
                urls = list(payload["entries"].keys())
            elif isinstance(payload.get("discovered_urls"), list):
                urls = payload["discovered_urls"]
        elif isinstance(payload, list):
            urls = payload
        count = 0
        for raw in urls:
            disc.add_url(raw, "discovery_file")
            count += 1
        LOG.info("loaded %d URLs from discovery map %s; total unique=%d",
                 count, use_disc, len(disc.entries))
    else:
        LOG.info("discovery start: sources=%s max_results=%d max_pages=%d",
                 ",".join(cfg["sources"]), cfg["max_results"], cfg["max_pages"])
        disc.run(cfg["sources"])
        if disc.cache_dirty and not cfg["dry_run"]:
            save_cache(out_dir, cfg, disc.cache)
        LOG.info("discovery done: %d unique URLs, %d API calls",
                 len(disc.entries), disc.request_count)

    # Extended discovery: probe many endpoints to map and find more URLs.
    if cfg.get("discovery") and not use_disc:
        disc.discover_extended(cfg.get("discovery_seconds", 300.0),
                               cfg.get("discovery_max_endpoints", 500))
        if disc.cache_dirty and not cfg["dry_run"]:
            save_cache(out_dir, cfg, disc.cache)
        # Save discovery map for another run.
        out_path = cfg.get("discovery_output")
        if not out_path:
            out_path = os.path.join(out_dir, "discovery", "discovery_map.json")
        if not cfg["dry_run"]:
            try:
                os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
                payload = {
                    "version": 1,
                    "created_at": iso_now(),
                    "sources": cfg["sources"],
                    "discovered_urls": sorted(disc.entries.keys()),
                    "urls": sorted(disc.entries.keys()),
                    "entries": disc.entries,
                    "stats": getattr(disc, "discovery_stats", {}),
                    "endpoints": getattr(disc, "discovery_report", []),
                }
                tmp = out_path + ".tmp.%d" % os.getpid()
                with open(tmp, "w", encoding="utf-8") as f:
                    json.dump(payload, f, indent=1, sort_keys=True)
                os.replace(tmp, out_path)
                LOG.info("discovery map saved: %s", out_path)
            except OSError as e:
                LOG.warning("cannot write discovery map %s: %s", out_path, e)
        else:
            LOG.info("dry-run: discovery map would be saved to %s", out_path)

    # Index existing downloaded content.
    hash_to_path = {}
    used_paths = {}
    for url, entry in manifest.entries.items():
        rel = entry.get("local_path")
        if rel:
            used_paths[rel] = url
        status = entry.get("status")
        if status == "downloaded":
            if existing_integrity_ok(entry, out_dir):
                if entry.get("sha256"):
                    hash_to_path[entry["sha256"]] = rel
            else:
                LOG.info("manifest entry missing or changed on disk; will re-download: %s", url)
                entry["status"] = "pending"
                entry["error"] = "local file missing or size changed"
                entry["local_path"] = None
                if rel and used_paths.get(rel) == url:
                    del used_paths[rel]
        elif status == "duplicate":
            target = entry.get("duplicate_of")
            target_abs = os.path.join(out_dir, target) if target else None
            if not target or not os.path.isfile(target_abs):
                entry["status"] = "pending"
                entry["error"] = "duplicate target missing"
                entry["duplicate_of"] = None
                entry["local_path"] = None
        elif status in ("downloading", "discovered"):
            entry["status"] = "pending"

    base_total = sum(
        int(e.get("size") or 0)
        for e in manifest.entries.values()
        if e.get("status") == "downloaded"
    )

    skipped_filter = Counter()
    plan = []
    already_have = 0
    skipped_failed_kept = 0

    for url, meta in disc.entries.items():
        entry = manifest.entries.get(url)
        if entry is None:
            entry = make_entry(meta)
            manifest.entries[url] = entry
        else:
            merge_entry(entry, meta)

        reason = filter_reason(url, cfg)
        if reason:
            skipped_filter[reason] += 1
            if entry.get("status") not in ("downloaded", "duplicate"):
                entry["status"] = "skipped_" + reason
                entry["error"] = None
            LOG.debug("filtered (%s): %s", reason, url)
            continue

        status = entry.get("status")
        if status == "downloaded" and existing_integrity_ok(entry, out_dir):
            already_have += 1
            continue
        if status == "duplicate":
            target = entry.get("duplicate_of")
            if target and os.path.isfile(os.path.join(out_dir, target)):
                already_have += 1
                continue
        if status == "failed" and not cfg["retry_failed"]:
            skipped_failed_kept += 1
            continue

        if (not entry.get("local_path")
                or used_paths.get(entry["local_path"]) not in (None, url)):
            entry["local_path"] = allocate_path(url, out_dir, used_paths)
            used_paths[entry["local_path"]] = url
        if status not in ("pending", "downloading", "failed", "discovered"):
            entry["status"] = "pending"
        if status != "failed":
            entry["attempts"] = int(entry.get("attempts") or 0)
        else:
            entry["attempts"] = int(entry.get("attempts") or 0)
        plan.append(entry)

    elapsed_discovery = time.monotonic() - started

    if cfg["dry_run"]:
        print("dry-run plan: %d download(s), %d already present, %d filtered out"
              % (len(plan), already_have, sum(skipped_filter.values())))
        for entry in plan[:DRY_RUN_PRINT_LIMIT]:
            size_hint = entry.get("expected_size")
            hint = human_bytes(size_hint) if size_hint else "size ?"
            print("  [%s] %s -> %s" % (hint, entry["url"], entry.get("local_path")))
        if len(plan) > DRY_RUN_PRINT_LIMIT:
            print("  ... and %d more" % (len(plan) - DRY_RUN_PRINT_LIMIT))
        print("  manifest bytes already present: %s" % human_bytes(base_total))
        print("  max total size: %s"
              % (human_bytes(cfg["max_total_size"]) if cfg["max_total_size"] else "unlimited"))
        if skipped_filter:
            print("  filtered: %s" % ", ".join("%s=%d" % kv for kv in skipped_filter.most_common()))
        print("  dry-run: nothing written or downloaded")
        return bmg_client.EXIT_OK

    manifest.save()

    dl_limiter = RateLimiter(rate_per_sec=cfg["rate_limit"], min_interval=0.0)
    run_counts = Counter()
    run_bytes = 0
    next_index = 0
    planning_skipped_total = 0

    def handle_result(entry, res):
        nonlocal run_bytes
        entry["attempts"] = int(entry.get("attempts") or 0) + int(res.get("attempts") or 0)
        status = res.get("status")
        if status == "ok":
            temp = res.get("temp")
            size = res["size"]
            if cfg["verify_md5"] and entry.get("expected_size") is not None:
                if size != int(entry["expected_size"]):
                    remove_quiet(temp)
                    entry["status"] = "failed_checksum"
                    entry["error"] = "size mismatch: expected %s got %s" % (
                        entry["expected_size"], size)
                    run_counts["failed"] += 1
                    LOG.warning("checksum/size failed for %s: %s", entry["url"], entry["error"])
                    return
            if cfg["verify_md5"] and entry.get("expected_md5"):
                if res["md5"].lower() != str(entry["expected_md5"]).lower():
                    remove_quiet(temp)
                    entry["status"] = "failed_checksum"
                    entry["error"] = "md5 mismatch: expected %s got %s" % (
                        entry["expected_md5"], res["md5"])
                    run_counts["failed"] += 1
                    LOG.warning("checksum failed for %s: %s", entry["url"], entry["error"])
                    return
            sha = res["sha256"]
            if sha in hash_to_path:
                remove_quiet(temp)
                target = hash_to_path[sha]
                entry.update({
                    "status": "duplicate",
                    "local_path": target,
                    "duplicate_of": target,
                    "size": size,
                    "sha256": sha,
                    "md5": res["md5"],
                    "content_type": res.get("content_type"),
                    "magic_type": res.get("magic_type"),
                    "http_status": res.get("http_status"),
                    "final_url": res.get("final_url"),
                    "error": None,
                    "downloaded_at": iso_now(),
                })
                run_counts["duplicate"] += 1
                LOG.info("duplicate content skipped: %s == %s", entry["url"], target)
                return
            rel = entry["local_path"]
            dest_abs = os.path.join(out_dir, rel)
            try:
                os.makedirs(os.path.dirname(dest_abs), exist_ok=True)
                os.replace(temp, dest_abs)
            except OSError as e:
                remove_quiet(temp)
                entry["status"] = "failed"
                entry["error"] = "cannot move file into place: %s" % e
                run_counts["failed"] += 1
                LOG.warning("cannot save %s: %s", entry["url"], e)
                return
            entry.update({
                "status": "downloaded",
                "size": size,
                "sha256": sha,
                "md5": res["md5"],
                "content_type": res.get("content_type"),
                "magic_type": res.get("magic_type"),
                "http_status": res.get("http_status"),
                "final_url": res.get("final_url"),
                "error": None,
                "downloaded_at": iso_now(),
            })
            hash_to_path[sha] = rel
            run_bytes += size
            run_counts["downloaded"] += 1
            LOG.info("downloaded %s (%s) -> %s", entry["url"], human_bytes(size), rel)
            return
        if status and status.startswith("skipped_"):
            entry["status"] = status
            entry["error"] = res.get("error")
            if res.get("size") is not None:
                entry["size"] = res.get("size")
            entry["content_type"] = res.get("content_type")
            entry["http_status"] = res.get("http_status")
            run_counts[status] += 1
            LOG.warning("skipped %s: %s", entry["url"], entry.get("error"))
            return
        entry["status"] = "failed"
        entry["error"] = res.get("error") or "download failed"
        if res.get("http_status") is not None:
            entry["http_status"] = res.get("http_status")
        run_counts["failed"] += 1
        LOG.warning("failed %s: %s", entry["url"], entry.get("error"))

    try:
        with ThreadPoolExecutor(max_workers=cfg["concurrency"]) as executor:
            pending = {}
            while next_index < len(plan) or pending:
                while next_index < len(plan) and len(pending) < cfg["concurrency"]:
                    entry = plan[next_index]
                    next_index += 1
                    cap = cfg["max_total_size"]
                    if cap and (base_total + run_bytes) >= cap:
                        entry["status"] = "skipped_total_size"
                        entry["error"] = "max_total_size %d reached" % cap
                        planning_skipped_total += 1
                        run_counts["skipped_total_size"] += 1
                        manifest.save()
                        continue
                    expected = entry.get("expected_size")
                    if cap and expected and (base_total + run_bytes + int(expected)) > cap:
                        entry["status"] = "skipped_total_size"
                        entry["error"] = "max_total_size %d would be exceeded" % cap
                        planning_skipped_total += 1
                        run_counts["skipped_total_size"] += 1
                        manifest.save()
                        continue
                    entry["status"] = "downloading"
                    entry["error"] = None
                    dest_abs = os.path.join(out_dir, entry["local_path"])
                    task = {
                        "url": entry["url"],
                        "mirrors": list(entry.get("mirrors") or []),
                        "dest": dest_abs,
                        "ext": url_ext(entry["url"]),
                    }
                    future = executor.submit(download_one, task, cfg, dl_limiter)
                    pending[future] = entry
                if not pending:
                    break
                done, _ = wait(pending.keys(), return_when=FIRST_COMPLETED)
                for future in done:
                    entry = pending.pop(future)
                    try:
                        res = future.result()
                    except Exception as e:
                        res = {"status": "failed", "error": "worker error: %s" % e}
                    handle_result(entry, res)
                    manifest.save()
    except KeyboardInterrupt:
        LOG.warning("interrupted by user; saving manifest")
        manifest.save()
        raise

    manifest.save()
    elapsed = time.monotonic() - started
    totals = Counter(e.get("status") for e in manifest.entries.values())
    manifest_bytes = sum(
        int(e.get("size") or 0)
        for e in manifest.entries.values()
        if e.get("status") == "downloaded"
    )
    summary = {
        "finished_at": iso_now(),
        "dry_run": False,
        "base": api.base,
        "sources": cfg["sources"],
        "discovered_urls": len(disc.entries),
        "discovery_cap_reached": disc.cap_reached,
        "api_calls": disc.request_count,
        "filtered_out": dict(skipped_filter),
        "already_present": already_have,
        "skipped_failed_kept": skipped_failed_kept,
        "planned": len(plan),
        "run": dict(run_counts),
        "run_bytes": run_bytes,
        "max_total_size_skipped": planning_skipped_total,
        "manifest_totals": dict(totals),
        "manifest_bytes": manifest_bytes,
        "elapsed_seconds": round(elapsed, 2),
        "discovery_seconds": round(elapsed_discovery, 2),
        "manifest_path": manifest.path,
        "output_dir": out_dir,
    }
    summary_path = write_summary(out_dir, summary)

    print("\nSummary")
    print("  discovered URLs : %d%s" % (
        len(disc.entries), " (max_results cap reached)" if disc.cap_reached else ""))
    print("  API calls       : %d" % api.request_count)
    if skipped_filter:
        print("  filtered out    : %d (%s)" % (
            sum(skipped_filter.values()),
            ", ".join("%s=%d" % kv for kv in skipped_filter.most_common())))
    if skipped_failed_kept:
        print("  failed (kept)   : %d" % skipped_failed_kept)
    print("  already present : %d" % already_have)
    print("  planned         : %d" % len(plan))
    print("  downloaded      : %d (%s)" % (
        run_counts["downloaded"], human_bytes(run_bytes)))
    if run_counts["duplicate"]:
        print("  duplicates      : %d" % run_counts["duplicate"])
    skipped_limits = (run_counts["skipped_size"] + run_counts["skipped_bad_content_type"]
                      + run_counts["skipped_bad_magic"] + run_counts["skipped_total_size"])
    if skipped_limits:
        print("  skipped (limits): %d %s" % (
            skipped_limits,
            {k: run_counts[k] for k in (
                "skipped_size", "skipped_bad_content_type",
                "skipped_bad_magic", "skipped_total_size") if run_counts[k]}))
    print("  failed          : %d" % run_counts["failed"])
    print("  manifest totals : %s in %d downloaded file(s)" % (
        human_bytes(manifest_bytes), totals.get("downloaded", 0)))
    print("  elapsed         : %.1fs" % elapsed)
    print("  manifest        : %s" % manifest.path)
    if summary_path:
        print("  summary         : %s" % summary_path)
    return bmg_client.EXIT_OK if run_counts["failed"] == 0 else bmg_client.EXIT_ERROR


def main(argv=None):
    ap = build_parser()
    args = ap.parse_args(argv)
    try:
        cfg = load_config(args)
        setup_logging(cfg)
        return run(cfg)
    except bmg_client.BmgError as e:
        LOG.error("%s", e)
        if e.hint:
            LOG.error("hint: %s", e.hint)
        return e.exit_code
    except KeyboardInterrupt:
        print("ERROR: interrupted by user", file=sys.stderr)
        return 130
    except Exception as e:
        LOG.error("unexpected %s: %s", type(e).__name__, e)
        LOG.debug("traceback", exc_info=True)
        return bmg_client.EXIT_ERROR


if __name__ == "__main__":
    sys.exit(main())
