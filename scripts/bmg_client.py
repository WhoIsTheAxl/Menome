#!/usr/bin/env python3
"""Blockman GO 3.36.1 HTTP client with automatic signing, headers and validation.

It fills the device headers, the signing headers (X-ApiKey, X-Time, X-Nonce,
X-Sign, X-UrlPath), the wire Access-Token, the language/ram headers, and the
JSON body rules. It also checks the request against the Retrofit signatures
extracted from the 3.36.1 APK (scripts/bmg_endpoints.json, 933 endpoints).

Commands:
  login      Mint a fresh tourist JWT and save it to scratchpad/bmg_session.json.
  request    Build, validate and send one signed request.
  validate   Build and validate one request without sending it.
  probe      Run the verified 3.36.1 game endpoints and save the responses.
  endpoints  Search the extracted endpoint signatures.

Examples:
  python3 scripts/bmg_client.py request GET /game/api/v1/games \
      --param pageNo=1 --param pageSize=20
  python3 scripts/bmg_client.py request POST /user/api/v1/visitor \
      --body '{"imei":"0b978b57c9bbdd7d"}'
  python3 scripts/bmg_client.py request GET /game/api/v2/games/app-engine/check-update \
      --param engineVersion=10114 --param commonResVersion=0 \
      --param gameResVersion=0 --param gameType=g1046 --param engineType=v1 --show
  python3 scripts/bmg_client.py validate GET /game/api/v1/app/categories
  python3 scripts/bmg_client.py probe -v

Exit codes:
  0 success
  1 unexpected or local failure
  2 request validation failed or bad usage
  3 network error (DNS, TLS, timeout, connection)
  4 authentication failure (login or rejected token)
  5 API or HTTP error response

Use -v for request/signing logs and -vv for debug details (headers, parseParams).
Use --retries N and --retry-all to control retries on transient failures.

Needs: pip install pycryptodome
"""

import argparse
import base64
import gzip
import hashlib
import json
import logging
import os
import re
import socket
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from Crypto.Cipher import AES

try:
    from bmg_path_set import (
        FILTER_URLS,
        LIVE_NON_FILTERED,
        NO_TOKEN_PATHS,
        PATH_SET,
    )
except ImportError:  # allow running from another directory
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    from bmg_path_set import (
        FILTER_URLS,
        LIVE_NON_FILTERED,
        NO_TOKEN_PATHS,
        PATH_SET,
    )

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
ENDPOINTS_FILE = os.path.join(HERE, "bmg_endpoints.json")
SESSION_FILE = os.path.join(ROOT, "scratchpad", "bmg_session.json")

API_KEY = "6aDtpIdzQdgGwrpP6HzuPA"
SECRET = "9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s"
BASE = "https://gw.sandboxol.com"
UID = "2521167744"
DEVICE_ID = "0b978b57c9bbdd7d"
BMG_SIGN = "3+kNe/SX1R0IQeLktlFtGmGnBTBGa7G+Z6GrYGw3C+Q="
ADID_SIGN = "da39a3ee5e6b4b0d3255bfef95601890afd80709"

EXIT_OK = 0
EXIT_ERROR = 1
EXIT_USAGE = 2
EXIT_NETWORK = 3
EXIT_AUTH = 4
EXIT_API = 5

ALLOWED_METHODS = {"GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS"}
SENSITIVE_HEADERS = {"access-token", "authorization", "cookie", "set-cookie"}

LOG = logging.getLogger("bmg.client")


class BmgError(Exception):
    """An expected failure with a message, an optional hint and an exit code."""

    def __init__(self, message, hint=None, exit_code=EXIT_ERROR):
        super().__init__(message)
        self.hint = hint
        self.exit_code = exit_code


DEVICE_HEADERS = {
    "adid": "",
    "telecomoper": "Globe",
    "manufacturer": "HUAWEI_ART-L28",
    "manufactor": "HUAWEI_ART-L28",
    "network": "wifi",
    "brand": "HUAWEI",
    "model": "ART-L28",
    "product": "ART-L28",
    "device": "HWART-H",
    "devicemodel": "ART-L28",
    "board": "ART-L28",
    "cpu": "CPU architecture: 8",
    "cpufrequency": "1949000",
    "dpi": "1.7",
    "screenheight": "1491",
    "screenwidth": "720",
    "ram_memory": "3680",
    "rom_memory": "52058",
    "apps_flyer_gaid": "",
    "open_id": "null",
    "open_id_type": "0",
    "client_ip": "",
}

# Values the app normally sends for common required parameters. The client
# fills these when the caller does not pass them.
DEFAULT_PARAMS = {
    "language": "en",
    "appType": "android",
    "appVersion": "5821",
    "os": "android",
    "pageNo": "1",
    "pageSize": "20",
    "typeId": "0",
    "keyword": "bed",
    "gameId": "g1046",
    "gameIds": "g1046",
    "ver": "1",
    "platform": "armeabi-v7a",
    "engineVersion": "10114",
    "commonResVersion": "0",
    "gameResVersion": "0",
    "compressType": "0",
    "gameType": "g1046",
    "engineType": "v1",
    "mode": "CREATE",
    "limit": "10",
    "evList": "10114",
    "includeArchive": "true",
    "categoryId": "0",
    "subCategoryId": "0",
    "filterMain": "0",
    "showNum": "6",
    "isFilter": "0",
    "filterTypeId": "0",
    "filterTagId": "0",
}

DEFAULT_HEADERS = {
    "language": "en_US",
    "ram": "3680",
}

# Verified 3.36.1 endpoints. Each tuple is (method, path, query).
VERIFIED_PROBES = [
    ("GET", "/game/api/v1/games", "pageNo=1&pageSize=20&language=en"),
    ("GET", "/game/api/v3/games", "pageNo=1&pageSize=20&language=en"),
    ("GET", "/game/api/v1/game-list/homepage/hot", ""),
    ("GET", "/game/api/v2/game-list/homepage/recommend", ""),
    ("GET", "/game/api/v1/category/list/by/language", ""),
    ("GET", "/game/api/v1/game-list/category/list", ""),
    ("GET", "/game/api/v1/game-list/by/category",
     "typeId=0&pageNo=1&pageSize=20&language=en"),
    ("GET", "/game/api/v1/game/info/search", "keyword=bed&pageNo=1&pageSize=10&language=en"),
    ("GET", "/game/api/v2/game/revision/list/by/condition", ""),
    ("GET", "/game/api/v2/game/revision/all/list/by/condition", ""),
    ("GET", "/game/api/v2/game/revision/all/list/by/condition/combine", ""),
    ("GET", "/game/api/v1/bghall/game-entrance/ui-config", ""),
    ("GET", "/game/api/v1/games/all/open/party", ""),
    ("GET", "/game/api/v1/games/engine", ""),
    ("GET", "/game/api/v1/ping/server/list", ""),
    ("GET", "/game/api/v1/vip-privilege-game/vip-game-list", ""),
    ("GET", "/game/api/v1/vip-privilege-game/svip-game-list", ""),
    ("GET", "/game/api/v1/gameroom/recent/created", "pageNo=1&pageSize=10"),
    ("GET", "/game/api/v1/gameroom/recent/played", "pageNo=1&pageSize=10"),
    ("GET", "/game/api/v1/app/categories", "language=en"),
    ("GET", "/game/api/v1/game/praise/online/info", "gameIds=g1046,g1048"),
    ("GET", "/game/api/v1/games/resource/version", "ver=1&platform=armeabi-v7a"),
    ("GET", "/game/api/v1/games/engine4/check-update",
     "engineVersion=10114&gameType=g1046"),
    ("GET", "/game/api/v2/games/preview/common/check-update",
     "engineVersion=10114&commonResVersion=0&compressType=0"),
    ("GET", "/game/api/v2/games/app-engine/check-update",
     "engineVersion=10114&commonResVersion=0&gameResVersion=0&gameType=g1046&engineType=v1"),
    ("GET", "/game/api/v2/games/pc-engine/check-update",
     "engineVersion=10114&commonResVersion=0&gameResVersion=0&gameType=g1046&engineType=v1"),
    ("GET", "/game/api/v1/gameroom/map/list",
     "mode=CREATE&limit=10&evList=10114&evList=20039&evList=30024"),
    ("GET", "/game/api/v4/gameroom/map/list",
     "mode=CREATE&limit=10&evList=10114&evList=20039&evList=30024&includeArchive=true"),
]

UNICODE_RE = re.compile(r"\\u([0-9a-fA-F]{4})")


def setup_logging(verbosity):
    level = logging.WARNING
    if verbosity == 1:
        level = logging.INFO
    elif verbosity >= 2:
        level = logging.DEBUG
    handler = logging.StreamHandler(sys.stderr)
    handler.setFormatter(logging.Formatter("%(levelname)-7s %(message)s"))
    LOG.handlers.clear()
    LOG.addHandler(handler)
    LOG.setLevel(level)
    LOG.propagate = False


def eprint(*args):
    print(*args, file=sys.stderr)


def redact(value, keep=12):
    if not value:
        return "(empty)"
    text = str(value)
    if len(text) <= keep:
        return "(redacted, %d chars)" % len(text)
    return text[:keep] + "...(redacted, %d chars)" % len(text)


def preview(text, limit=500):
    if not text:
        return "(empty)"
    s = " ".join(str(text).split())
    return s if len(s) <= limit else s[:limit] + "...(%d chars total)" % len(s)


def md5_hex(s):
    return hashlib.md5(s.encode("utf-8")).hexdigest()


def decode_unicode(s):
    return UNICODE_RE.sub(lambda m: chr(int(m.group(1), 16)), s)


def wire_token(access_token, nonce):
    key = hashlib.md5(SECRET.encode("utf-8")).hexdigest()[:16].encode("ascii")
    pt = bytearray((access_token + nonce).encode("utf-8"))
    for i in range(len(pt)):
        pt[i] ^= 0x73
    pad = 16 - (len(pt) % 16)
    pt += bytes([pad]) * pad
    return base64.b64encode(AES.new(key, AES.MODE_ECB).encrypt(bytes(pt))).decode("ascii")


def java_url_decode(s):
    # Java URLDecoder: '+' becomes space, %XX becomes the byte.
    return urllib.parse.unquote_plus(s, encoding="utf-8", errors="replace")


def sorted_url_params(query):
    """SignParamsParser.getSortedUrlParamsStr: sort query keys, join multiple
    values with ',', then URL-decode with Java URLDecoder semantics."""
    if not query:
        return ""
    groups = {}
    for part in query.split("&"):
        if "=" not in part:
            continue
        key, value = part.split("=", 1)
        groups.setdefault(key, []).append(value)
    joined = "&".join(k + "=" + ",".join(groups[k]) for k in sorted(groups))
    return java_url_decode(joined)


def sorted_body_params(body):
    if body is None:
        return ""
    s = body if isinstance(body, str) else json.dumps(body, separators=(",", ":"))
    s = s.strip()
    if not s or s[0] not in "[{":
        return s
    try:
        return json.dumps(json.loads(s), sort_keys=True, separators=(",", ":"))
    except (ValueError, TypeError):
        # Invalid JSON was already reported during validation; sign raw text.
        return s


def parse_params(method, full_url, body=""):
    m = method.upper()
    if m == "GET":
        return sorted_url_params(full_url.split("?", 1)[1] if "?" in full_url else "")
    if m in ("POST", "PUT", "DELETE"):
        q = full_url.split("?", 1)[1] if "?" in full_url else ""
        return sorted_url_params(q) + sorted_body_params(body)
    return ""


def is_filtered(path, mode="auto"):
    """True when X-Sign = signStr (no MD5 with androidId)."""
    if mode == "plain":
        return True
    if mode == "md5":
        return False
    if path in LIVE_NON_FILTERED:
        return False
    if path in PATH_SET:
        return True
    return any(path.startswith(p) for p in FILTER_URLS)


def base_headers(uid=UID):
    h = {
        "package-name": "com.sandboxol.blockymods",
        "packagename": "blockymods",
        "packagenamefull": "com.sandboxol.blockymods",
        "androidversion": "29",
        "os": "android",
        "apptype": "android",
        "applanguage": "en",
        "appversion": "5821",
        "appversionname": "3.36.1",
        "channel": "sandbox",
        "env": "prd",
        "region": "SG",
        "userlanguage": "en_US",
        "language": "en_US",
        "uid_register_ts": "1721170540",
        "device_register_ts": "1721170540",
        "eventtype": "app",
        "userdeviceid": DEVICE_ID,
        "clienttype": "client",
        "package_name_en": "com.sandboxol.blockymods",
        "md5": "5d0de77b0f4b93b44669f146e54b49d9",
        "bmg-device-id": DEVICE_ID,
        "bmg-sign": BMG_SIGN,
        "bmg-adid-sign": ADID_SIGN,
        "accept-encoding": "gzip",
        "user-agent": "okhttp/4.12.0",
        "userid": str(uid),
    }
    h.update(DEVICE_HEADERS)
    return h


def header_value(headers, name):
    if not headers:
        return None
    for k, v in headers.items():
        if k.lower() == name.lower():
            return v
    return None


def decode_body(raw, headers):
    if (header_value(headers, "Content-Encoding") or "").lower() == "gzip":
        try:
            raw = gzip.decompress(raw)
        except Exception as e:
            LOG.warning("could not decompress gzip response body: %s", e)
    return raw.decode("utf-8", "replace")


def classify_network_error(url, exc, timeout):
    reason = getattr(exc, "reason", exc)
    host = urllib.parse.urlsplit(url).netloc or url
    text = str(reason)
    if isinstance(reason, (socket.timeout, TimeoutError)) or "timed out" in text.lower():
        return BmgError(
            "request timed out after %ss: %s" % (timeout, url),
            hint="Increase --timeout or check network connectivity.",
            exit_code=EXIT_NETWORK,
        )
    if isinstance(reason, socket.gaierror):
        return BmgError(
            "DNS lookup failed for %s: %s" % (host, reason),
            hint="Check the host name, DNS and internet connection.",
            exit_code=EXIT_NETWORK,
        )
    if isinstance(reason, ssl.SSLError):
        return BmgError(
            "TLS/SSL error for %s: %s" % (host, reason),
            hint="Check the system clock, certificate store and HTTPS proxy.",
            exit_code=EXIT_NETWORK,
        )
    if isinstance(reason, ConnectionRefusedError) or "refused" in text.lower():
        return BmgError(
            "connection refused by %s" % host,
            hint="Check the --base URL and that the server is reachable.",
            exit_code=EXIT_NETWORK,
        )
    return BmgError(
        "network error for %s: %s" % (url, reason),
        hint="Check network connectivity, proxy settings and the --base URL.",
        exit_code=EXIT_NETWORK,
    )


def send_raw(method, url, headers, body_bytes=None, timeout=25, retries=2,
             retry_all=False):
    """Send one HTTP request with retries on transient failures.

    GET/HEAD are retried on network errors and HTTP 429/502/503/504. Other
    methods are retried only when retry_all is True, so a POST is not sent
    twice by accident. Returns (status, headers, text).
    """
    method_u = method.upper()
    safe_to_retry = method_u in ("GET", "HEAD") or retry_all
    attempts = 1 + max(0, retries) if safe_to_retry else 1
    if not safe_to_retry and retries > 0:
        LOG.debug("%s is not idempotent; retries are off (use --retry-all to enable)", method_u)

    for attempt in range(1, attempts + 1):
        LOG.debug("%s %s (attempt %d/%d, timeout=%ss)", method_u, url, attempt, attempts, timeout)
        if LOG.isEnabledFor(logging.DEBUG):
            for k in sorted(headers):
                v = redact(headers[k]) if k.lower() in SENSITIVE_HEADERS else headers[k]
                LOG.debug("  > %s: %s", k, v)
            if body_bytes is not None:
                LOG.debug("  > body (%d bytes): %s", len(body_bytes),
                          preview(body_bytes.decode("utf-8", "replace")))
        start = time.monotonic()
        try:
            req = urllib.request.Request(url, headers=headers, data=body_bytes, method=method_u)
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read()
                status = resp.status
                resp_headers = dict(resp.headers)
            txt = decode_body(raw, resp_headers)
            elapsed = (time.monotonic() - start) * 1000
            LOG.info("%s %s -> HTTP %d (%d ms, %d bytes)", method_u, url, status, elapsed, len(txt))
            if LOG.isEnabledFor(logging.DEBUG):
                for k in sorted(resp_headers):
                    v = redact(resp_headers[k]) if k.lower() in SENSITIVE_HEADERS else resp_headers[k]
                    LOG.debug("  < %s: %s", k, v)
                LOG.debug("  < body: %s", preview(txt))
            return status, resp_headers, txt
        except urllib.error.HTTPError as e:
            try:
                raw = e.read()
            except Exception as read_err:
                LOG.debug("could not read HTTP error body: %s", read_err)
                raw = b""
            status = e.code
            resp_headers = dict(e.headers) if e.headers else {}
            txt = decode_body(raw, resp_headers)
            elapsed = (time.monotonic() - start) * 1000
            LOG.info("%s %s -> HTTP %d (%d ms, %d bytes)", method_u, url, status, elapsed, len(txt))
            if LOG.isEnabledFor(logging.DEBUG):
                LOG.debug("  < error body: %s", preview(txt))
            if status in (429, 502, 503, 504) and attempt < attempts:
                wait = min(2 ** attempt, 10)
                LOG.warning("HTTP %d from %s; retrying in %ss (attempt %d/%d)",
                            status, url, wait, attempt, attempts)
                time.sleep(wait)
                continue
            return status, resp_headers, txt
        except ValueError as e:
            raise BmgError(
                "invalid request URL or header: %s" % e,
                hint="Check the path and --base URL. Header values must be text.",
                exit_code=EXIT_USAGE,
            )
        except (urllib.error.URLError, socket.timeout, TimeoutError, ssl.SSLError, OSError) as e:
            err = classify_network_error(url, e, timeout)
            if attempt < attempts:
                wait = min(2 ** attempt, 10)
                LOG.warning("network error: %s; retrying in %ss (attempt %d/%d)",
                            err, wait, attempt, attempts)
                time.sleep(wait)
                continue
            raise err
    raise BmgError("request failed after %d attempts: %s" % (attempts, url),
                   exit_code=EXIT_NETWORK)


def parse_json_obj(text):
    try:
        return json.loads(text)
    except Exception:
        return None


def jwt_exp(token):
    try:
        parts = str(token).split(".")
        if len(parts) < 2:
            return None
        pad = "=" * (-len(parts[1]) % 4)
        payload = json.loads(base64.urlsafe_b64decode(parts[1] + pad).decode("utf-8"))
        exp = payload.get("exp")
        return int(exp) if exp is not None else None
    except Exception:
        return None


def tourist_login(base=BASE, timeout=25, retries=2, retry_all=False):
    """Guest login. Needs no token. Returns (jwt, userId, raw_body)."""
    path = "/user/api/v3/account/tourist/login"
    nonce = str(uuid.uuid4())
    now = str(int(time.time()))
    query = "appType=android"
    params = sorted_url_params(query)
    sign_str = md5_hex(API_KEY + path + nonce + now + params + SECRET)
    h = base_headers()
    h.update({
        "X-ApiKey": API_KEY,
        "X-Nonce": nonce,
        "X-Time": now,
        "X-Sign": sign_str,  # filtered path
        "X-UrlPath": path,
        "Access-Token": "",
        "Content-Type": "application/json; charset=utf-8",
    })
    LOG.info("minting tourist token via POST %s%s", base, path)
    st, _, txt = send_raw("POST", base + path + "?" + query, h, b"{}",
                          timeout=timeout, retries=retries, retry_all=retry_all)
    obj = parse_json_obj(txt)
    code = obj.get("code") if isinstance(obj, dict) else None
    msg = obj.get("message") if isinstance(obj, dict) else None
    data = obj.get("data") if isinstance(obj, dict) else None
    if not isinstance(obj, dict) or not isinstance(data, dict) or not data.get("accessToken"):
        detail = "HTTP %d, code=%s, message=%s" % (st, code, msg)
        if not txt.strip():
            detail += ", empty body"
        else:
            detail += ", body=" + preview(txt, 300)
        raise BmgError(
            "tourist login failed (%s)" % detail,
            hint="The login endpoint may be blocked, rate-limited or changed. Retry later; use -v for details.",
            exit_code=EXIT_AUTH,
        )
    jwt = str(data["accessToken"])
    uid = str(data.get("userId", ""))
    if not uid:
        raise BmgError(
            "tourist login response has no userId",
            hint="The server response format may have changed. Use -vv to inspect it.",
            exit_code=EXIT_AUTH,
        )
    return jwt, uid, txt


def load_session():
    if not os.path.exists(SESSION_FILE):
        return {}
    try:
        with open(SESSION_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
    except json.JSONDecodeError as e:
        LOG.warning("session file is corrupt (%s); ignoring it: %s", SESSION_FILE, e)
        return {}
    except OSError as e:
        LOG.warning("cannot read session file (%s): %s", SESSION_FILE, e)
        return {}
    if not isinstance(data, dict) or not isinstance(data.get("jwt"), str) or not data["jwt"]:
        LOG.warning("session file has no valid jwt field; ignoring it: %s", SESSION_FILE)
        return {}
    return data


def save_session(jwt, uid):
    directory = os.path.dirname(SESSION_FILE)
    if directory:
        try:
            os.makedirs(directory, exist_ok=True)
        except OSError as e:
            raise BmgError(
                "cannot create session directory %s: %s" % (directory, e),
                hint="Check directory permissions for scratchpad/.",
                exit_code=EXIT_ERROR,
            )
    tmp = SESSION_FILE + ".tmp.%d" % os.getpid()
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"userId": str(uid), "jwt": jwt, "mintedAt": int(time.time())}, f)
        try:
            os.chmod(tmp, 0o600)
        except OSError:
            pass
        os.replace(tmp, SESSION_FILE)
    except OSError as e:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise BmgError(
            "cannot save session to %s: %s" % (SESSION_FILE, e),
            hint="Check that scratchpad/ exists and is writable.",
            exit_code=EXIT_ERROR,
        )


def get_token(force=False, base=BASE, timeout=25, retries=2, retry_all=False,
              quiet=True):
    if not force:
        session = load_session()
        jwt = session.get("jwt")
        uid = str(session.get("userId", UID))
        if jwt:
            exp = jwt_exp(jwt)
            if exp is not None and exp <= time.time() + 30:
                LOG.info("saved token expired at %s; minting a new tourist token",
                         time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(exp)))
            else:
                LOG.info("using saved tourist session: userId=%s token=%s",
                         uid, redact(jwt, 16))
                return jwt, uid
        elif session:
            LOG.warning("saved session has no jwt; minting a new tourist token")
    jwt, uid, _raw = tourist_login(base=base, timeout=timeout, retries=retries,
                                   retry_all=retry_all)
    save_session(jwt, uid)
    LOG.info("tourist login ok: userId=%s token=%s (saved to %s)",
             uid, redact(jwt, 16), SESSION_FILE)
    if not quiet:
        print("tourist login ok: userId=%s jwt=%s..." % (uid, jwt[:24]))
    return jwt, uid


def load_endpoints():
    try:
        with open(ENDPOINTS_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
        endpoints = data.get("endpoints", {}) if isinstance(data, dict) else {}
        if not isinstance(endpoints, dict):
            return {}, "endpoint catalog has an unexpected format"
        return endpoints, None
    except FileNotFoundError:
        return {}, "endpoint catalog not found: %s" % ENDPOINTS_FILE
    except json.JSONDecodeError as e:
        return {}, "endpoint catalog is not valid JSON: %s" % e
    except OSError as e:
        return {}, "cannot read endpoint catalog: %s" % e


ENDPOINTS, ENDPOINTS_ERROR = load_endpoints()


def _template_regex(template):
    parts = template.split("/")
    pattern = "/".join("[^/]+" if re.fullmatch(r"\{[^/]+\}", p) else re.escape(p)
                       for p in parts)
    return "^" + pattern + "$"


def find_spec(method, path):
    """Find a Retrofit signature. Returns (entry, note) or (None, note)."""
    m = method.upper()
    exact = ENDPOINTS.get(m + " " + path)
    if exact:
        return exact, None
    candidates = []
    for key in sorted(ENDPOINTS):
        entry = ENDPOINTS[key]
        if entry.get("http") != m:
            continue
        t = entry.get("path", "")
        if t == path:
            candidates.append((key, entry))
        elif "{" in t and re.match(_template_regex(t), path):
            candidates.append((key, entry))
    if candidates:
        key, entry = candidates[0]
        if len(candidates) > 1:
            note = "ambiguous endpoint signature (%s); using %s" % (
                ", ".join(k for k, _ in candidates[:4]), key)
            return entry, note
        return entry, None
    same_path = [k for k in sorted(ENDPOINTS) if ENDPOINTS[k].get("path") == path]
    if same_path:
        return None, "path exists with another method: " + ", ".join(same_path[:4])
    if ENDPOINTS_ERROR:
        return None, "no signature check: " + ENDPOINTS_ERROR
    return None, "no signature in bmg_endpoints.json (%d APK endpoints)" % len(ENDPOINTS)


def parse_pairs(raw_query):
    if not raw_query:
        return []
    return urllib.parse.parse_qsl(raw_query.lstrip("?"), keep_blank_values=True)


def check_type(value, typ):
    t = (typ or "").lower()
    if t in ("int", "integer", "long", "short", "byte"):
        try:
            int(value)
            return True
        except Exception:
            return False
    if t in ("float", "double"):
        try:
            float(value)
            return True
        except Exception:
            return False
    if t == "boolean":
        return value.lower() in ("true", "false")
    return True


def validate_base(base):
    text = (base or "").strip().rstrip("/")
    parts = urllib.parse.urlsplit(text)
    if parts.scheme not in ("http", "https") or not parts.netloc:
        raise BmgError(
            "invalid --base URL: %r" % base,
            hint="Use an http:// or https:// URL, for example https://gw.sandboxol.com",
            exit_code=EXIT_USAGE,
        )
    return text


def prepare_request(method, path, params=None, raw_query="", body=None,
                    extra_headers=None, token="", uid=UID, sign_mode="auto",
                    no_auth=False, fill=True, base=BASE):
    """Validate and fill one request. Returns a dict with the final request and
    a report (filled params, notes, warnings, errors)."""
    method = str(method).strip().upper()
    params = list(params or [])
    warnings = []
    notes = []
    errors = []
    filled = []

    if method not in ALLOWED_METHODS:
        errors.append("unsupported HTTP method: %r" % method)

    original_path = str(path or "").strip()
    if not original_path:
        errors.append("path must not be empty (example: /game/api/v1/games)")
        original_path = "/"
    if original_path.startswith("http://") or original_path.startswith("https://"):
        errors.append("path must be relative like /game/api/...; set the host with --base")
        parsed = urllib.parse.urlsplit(original_path)
        original_path = parsed.path or "/"
        if parsed.query:
            notes.append("moved query from the path into raw query: " + parsed.query)
            raw_query = raw_query or parsed.query
    if "?" in original_path:
        head, tail = original_path.split("?", 1)
        errors.append("path must not contain '?'; pass the query with --query or --param")
        notes.append("moved query from the path into raw query: " + tail)
        raw_query = raw_query or tail
        original_path = head
    path = original_path
    if not path.startswith("/"):
        path = "/" + path
    if re.search(r"\s", path):
        errors.append("path must not contain whitespace: %r" % path)

    spec, note = find_spec(method, path)
    if note:
        warnings.append(note)

    query_spec = []
    path_spec = []
    header_spec = []
    body_spec = []
    if spec and spec.get("params") is not None:
        spec_params = spec.get("params", [])
        query_spec = [p for p in spec_params if p.get("kind") == "query"]
        path_spec = [p for p in spec_params if p.get("kind") == "path"]
        header_spec = [p for p in spec_params if p.get("kind") == "header"]
        body_spec = [p for p in spec_params if p.get("kind") == "body"]
        given_keys = {k for k, _ in params}

        # Path placeholders.
        for p in path_spec:
            name = p["name"]
            if "{" + name + "}" not in path:
                continue
            val = None
            for i, (k, v) in enumerate(params):
                if k == name:
                    val = v
                    del params[i]
                    break
            if val is None and fill and name in DEFAULT_PARAMS:
                val = DEFAULT_PARAMS[name]
                filled.append("path:" + name + "=" + val)
            if val is None:
                errors.append("missing required path param: " + name)
            else:
                path = path.replace("{" + name + "}", urllib.parse.quote(str(val), safe=""))

        # Query params with known defaults.
        if fill:
            for p in query_spec:
                name = p["name"]
                if name in given_keys:
                    continue
                if name in DEFAULT_PARAMS:
                    params.append((name, DEFAULT_PARAMS[name]))
                    filled.append("query:" + name + "=" + DEFAULT_PARAMS[name])

        # Body requirement.
        if body_spec and body is None:
            errors.append("endpoint expects a JSON body (@Body); pass --body JSON or @file, or --empty-body")

    # Body checks.
    body_text = None
    content_type = None
    if body is not None:
        if isinstance(body, str) and body.startswith("@") and len(body) > 1:
            try:
                with open(body[1:], "r", encoding="utf-8") as f:
                    body = f.read()
            except OSError as e:
                errors.append("cannot read body file %s: %s" % (body[1:], e))
                body = None
        if body is not None:
            if isinstance(body, (dict, list)):
                try:
                    body_text = json.dumps(body, separators=(",", ":"))
                except (TypeError, ValueError) as e:
                    errors.append("cannot encode JSON body: %s" % e)
                    body_text = None
                else:
                    content_type = "application/json; charset=utf-8"
            else:
                body = str(body)
                body_text = body
                s = body.strip()
                if s[:1] in ("{", "["):
                    try:
                        json.loads(s)
                        content_type = "application/json; charset=utf-8"
                    except json.JSONDecodeError as e:
                        errors.append("body is not valid JSON: %s (line %d column %d)"
                                      % (e.msg, e.lineno, e.colno))
                        content_type = "application/json; charset=utf-8"
                else:
                    content_type = "application/json; charset=utf-8"
                    warnings.append("body is not a JSON object/array; signing uses it as raw text")
            if method == "GET" and body_text:
                warnings.append("GET request has a body; HTTP GET bodies are not included in X-Sign")

    # Merge, validate and encode query pairs.
    all_pairs = parse_pairs(raw_query) + params
    all_pairs = [(str(k), "" if v is None else str(v)) for k, v in all_pairs]
    query_spec_map = {p["name"]: p for p in query_spec}
    query_spec_names = set(query_spec_map)
    expanded = []
    unknown_seen = set()
    for k, v in all_pairs:
        if not k.strip():
            errors.append("query or path param has an empty name: %r" % k)
            continue
        p = query_spec_map.get(k)
        if spec and k not in query_spec_names and k not in unknown_seen:
            warnings.append("query param not in endpoint signature: " + k)
            unknown_seen.add(k)
        if p and p.get("type") == "List":
            value_text = v.strip()
            if not value_text:
                errors.append("query param %s is a List and must not be empty" % k)
                continue
            for one in value_text.split(","):
                one = one.strip()
                if not one:
                    errors.append("query param %s has an empty List item" % k)
                else:
                    expanded.append((k, one))
        else:
            expanded.append((k, v))
    for k, v in expanded:
        if k in query_spec_map:
            p = query_spec_map[k]
            if p.get("type") == "List":
                if not v.strip():
                    errors.append("query param %s is a List and must not be empty" % k)
            elif not check_type(v, p.get("type")):
                errors.append("query param %s=%r is not %s" % (k, v, p.get("type")))
    # Missing optional query params are notes, not warnings.
    if spec:
        present_keys = {k for k, _ in expanded}
        for p in query_spec:
            if p["name"] not in present_keys:
                notes.append("query param not set (may be optional): %s:%s"
                             % (p["name"], p.get("type", "?")))
    all_pairs = expanded
    query = urllib.parse.urlencode(all_pairs) if all_pairs else ""

    # Base headers and overrides.
    headers = base_headers(uid)
    if extra_headers:
        for k, v in extra_headers.items():
            key = str(k).strip()
            if not key:
                errors.append("header has an empty name")
                continue
            val = "" if v is None else str(v)
            if "\n" in val or "\r" in val:
                errors.append("header %s contains a newline" % key)
                continue
            headers[key] = val

    # Header params from the signature.
    for p in header_spec:
        name = p["name"]
        if header_value(headers, name) is None:
            if name in DEFAULT_HEADERS:
                headers[name] = DEFAULT_HEADERS[name]
                filled.append("header:" + name + "=" + DEFAULT_HEADERS[name])
            else:
                notes.append("header param not set (may be optional): " + name)

    # Sign.
    nonce = str(uuid.uuid4())
    now = str(int(time.time()))
    access_token = token or ""
    if path in NO_TOKEN_PATHS:
        if access_token:
            LOG.debug("path is in NO_TOKEN_PATHS; forcing an empty Access-Token")
        access_token = ""
    if no_auth:
        access_token = ""
    full_url = path + ("?" + query if query else "")
    try:
        params_str = parse_params(method, full_url, body_text or "")
    except Exception as e:
        errors.append("cannot build signing string: %s" % e)
        params_str = ""
    decoded = decode_unicode(params_str)
    sign_str = md5_hex(API_KEY + path + nonce + now + decoded + SECRET)
    wire = wire_token(access_token, nonce) if access_token else ""
    filtered = is_filtered(path, sign_mode)
    xsign = sign_str if filtered else md5_hex(sign_str + DEVICE_ID)

    headers.update({
        "X-ApiKey": API_KEY,
        "X-Nonce": nonce,
        "X-Time": now,
        "X-Sign": xsign,
        "X-UrlPath": path,
        "Access-Token": wire,
    })
    headers["userId"] = str(uid)
    if body_text is not None and header_value(headers, "Content-Type") is None:
        headers["Content-Type"] = content_type

    LOG.debug("prepared %s %s", method, path)
    LOG.debug("  sign mode: %s", "signStr (filtered)" if filtered else "MD5(signStr+androidId)")
    LOG.debug("  parseParams: %r", decoded)
    LOG.debug("  signStr: %s", sign_str)
    LOG.debug("  X-Sign: %s", xsign)
    LOG.debug("  Access-Token: %s", redact(wire, 16) if wire else "(empty)")
    LOG.debug("  query pairs: %s", all_pairs)

    return {
        "method": method,
        "path": path,
        "url": base + path + ("?" + query if query else ""),
        "query": query,
        "headers": headers,
        "body": body_text,
        "sign": {
            "nonce": nonce,
            "time": now,
            "parseParams": decoded,
            "signStr": sign_str,
            "wireToken": wire,
            "XSign": xsign,
            "filtered": filtered,
            "signMode": "signStr (filtered)" if filtered else "MD5(signStr+androidId)",
        },
        "signature": spec,
        "filled": filled,
        "notes": notes,
        "warnings": warnings,
        "errors": errors,
    }


def print_report(rep, show=False, notes=False):
    for f in rep["filled"]:
        print("filled   :", f)
    if notes:
        for n in rep.get("notes", []):
            print("note     :", n)
    for w in rep["warnings"]:
        print("warn     :", w)
    for e in rep["errors"]:
        print("ERROR    :", e)
    if rep["signature"]:
        s = rep["signature"]
        print("endpoint : %s %s  [%s.%s]" % (s.get("http"), s.get("path"),
                                             s.get("class", "").split("/")[-1], s.get("method")))
        ps = ", ".join("%s %s:%s" % (p["kind"], p["name"], p.get("type", "?"))
                       for p in s.get("params", []))
        if ps:
            print("params   :", ps)
    if show:
        print("request  : %s %s" % (rep["method"], rep["url"]))
        print("X-UrlPath:", rep["path"])
        print("X-Sign   :", rep["sign"]["XSign"], "[" + rep["sign"]["signMode"] + "]")
        print("signStr  :", rep["sign"]["signStr"])
        print("parseParams:", rep["sign"]["parseParams"])
        print("Access-Token:", redact(rep["sign"]["wireToken"], 32))
        if rep["body"] is not None:
            print("body     :", rep["body"][:500])


def is_auth_failure(status, text):
    if status in (401, 403):
        return True
    obj = parse_json_obj(text)
    if isinstance(obj, dict):
        code = obj.get("code")
        msg = str(obj.get("message") or "").lower()
        if code == 6 and ("permission denied" in msg or "auth failed" in msg):
            return True
        if code == 3 and "authorization info required" in msg:
            return True
    return False


def diagnose_response(status, text, path, sign_mode, headers=None):
    """Explain a failed response. Returns (ok, exit_code, lines)."""
    lines = []
    obj = parse_json_obj(text)
    code = obj.get("code") if isinstance(obj, dict) else None
    msg = str(obj.get("message") or "") if isinstance(obj, dict) else ""
    msg_l = msg.lower()

    if 200 <= status < 300 and (code in (0, 1) or code is None):
        return True, EXIT_OK, lines

    exit_code = EXIT_API
    auth_api = code == 6 and ("permission denied" in msg_l or "auth failed" in msg_l)
    need_auth = code == 3 and "authorization info required" in msg_l
    if status in (401, 403) or auth_api or need_auth:
        exit_code = EXIT_AUTH

    if status in (401, 403):
        lines.append("diagnosis: authentication failed (HTTP %d)" % status)
        lines.append("hint: the session is invalid or expired, or userId does not match the token. Run 'login --force'.")
    elif status == 400 and code == 100003:
        lines.append("diagnosis: gateway rejected the request signature (code 100003 argument error)")
        lines.append("hint: current signing mode is %s. Check the path, query encoding and JSON body; try --sign-mode plain or md5 to compare." % sign_mode)
    elif status == 400:
        lines.append("diagnosis: downstream HTTP 400 Bad Request")
        lines.append("hint: a required query param is missing or invalid, or a required header (language, ram) is missing. Run 'endpoints %s' to see the signature." % path)
    elif status == 404:
        lines.append("diagnosis: HTTP 404 Not Found")
        lines.append("hint: the path is wrong or not served by the live service. Search the 3.36.1 paths with 'endpoints <text>'.")
    elif status == 405:
        lines.append("diagnosis: HTTP 405 Method Not Allowed")
        lines.append("hint: use the HTTP method from the endpoint signature. Run 'endpoints %s'." % path)
    elif status == 429:
        lines.append("diagnosis: rate limited (HTTP 429)")
        retry_after = header_value(headers, "Retry-After")
        if retry_after:
            lines.append("retry-after: %s" % retry_after)
        lines.append("hint: wait and retry. Use --retries for transient errors.")
    elif status >= 500:
        lines.append("diagnosis: server error (HTTP %d)" % status)
        lines.append("hint: the remote service failed. Retry later; transient errors are retried automatically for GET.")
    elif 200 <= status < 300:
        lines.append("diagnosis: HTTP %d but the API returned an error" % status)
    else:
        lines.append("diagnosis: HTTP %d request failed" % status)

    if isinstance(obj, dict) and code is not None:
        lines.append("api: code=%s message=%s" % (code, msg or "(no message)"))

    if auth_api:
        lines.append("hint: refresh the session with 'login --force' and keep the userId header equal to the login userId.")
    elif need_auth:
        lines.append("hint: Access-Token is empty or rejected. Do not use --no-auth for this endpoint.")
    elif code == 3 and "can not parse input params" in msg_l:
        lines.append("hint: auth-token is gated on the server. Use tourist login or another endpoint.")
    elif code == 4:
        lines.append("hint: the live service returned an internal error for these params (seen on games/resource/version).")
    elif code == 2002:
        lines.append("hint: the endpoint is live but the game id was not found. Pass a valid --param gameId=gXXXX and engine params.")
    elif "gametype can not be empty" in msg_l:
        lines.append("hint: pass --param gameType=g1046 (or another game id).")

    if not text.strip() and status >= 400:
        lines.append("response body: (empty)")
    return False, exit_code, lines


def parse_param_args(items):
    params = []
    for idx, item in enumerate(items, 1):
        if "=" in item:
            k, v = item.split("=", 1)
        else:
            k, v = item, ""
        k = k.strip()
        if not k:
            raise BmgError(
                "--param #%d has an empty name: %r" % (idx, item),
                hint="Use --param key=value.",
                exit_code=EXIT_USAGE,
            )
        params.append((k, v))
    return params


def parse_header_args(items):
    headers = {}
    for idx, item in enumerate(items, 1):
        if ":" not in item:
            raise BmgError(
                "--header #%d is malformed: %r" % (idx, item),
                hint="Use --header 'Name: value'.",
                exit_code=EXIT_USAGE,
            )
        k, v = item.split(":", 1)
        k = k.strip()
        if not k:
            raise BmgError(
                "--header #%d has an empty name: %r" % (idx, item),
                hint="Use --header 'Name: value'.",
                exit_code=EXIT_USAGE,
            )
        headers[k] = v.strip()
    return headers


def positive_int(text):
    try:
        value = int(text)
    except ValueError:
        raise argparse.ArgumentTypeError("must be an integer")
    if value <= 0:
        raise argparse.ArgumentTypeError("must be greater than 0")
    return value


def nonneg_int(text):
    try:
        value = int(text)
    except ValueError:
        raise argparse.ArgumentTypeError("must be an integer")
    if value < 0:
        raise argparse.ArgumentTypeError("must be 0 or greater")
    return value


def build_parser():
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    sub = ap.add_subparsers(dest="cmd", required=True)

    def add_verbose(p):
        p.add_argument("-v", "--verbose", action="count", default=0,
                       help="show request/signing logs; -vv adds headers and debug details")

    def add_net_args(p, timeout=25, retries=2):
        p.add_argument("--base", default=BASE, help="server base URL (default: %s)" % BASE)
        p.add_argument("--timeout", type=positive_int, default=timeout,
                       help="per-request timeout in seconds (default: %(default)s)")
        p.add_argument("--retries", type=nonneg_int, default=retries,
                       help="retries for transient errors on safe requests (default: %(default)s)")
        p.add_argument("--retry-all", action="store_true",
                       help="also retry POST/PUT/DELETE on network errors and HTTP 429/502/503/504")

    p = sub.add_parser("login", help="mint a new tourist token")
    p.add_argument("--force", action="store_true", help="mint even if a token is saved")
    add_net_args(p)
    add_verbose(p)

    def add_req_args(p):
        p.add_argument("method", help="HTTP method, e.g. GET or POST")
        p.add_argument("path", help="API path, e.g. /game/api/v1/games")
        p.add_argument("--param", "-p", action="append", default=[], metavar="k=v",
                       help="query param; repeat for multiple values; path params are substituted too")
        p.add_argument("--query", "-q", default="", help="raw query string")
        p.add_argument("--body", "-b", default=None,
                       help="JSON string, raw string, or @file")
        p.add_argument("--empty-body", action="store_true", help="send {} as body")
        p.add_argument("--header", "-H", action="append", default=[], metavar="k:v",
                       help="extra or override header; repeatable")
        p.add_argument("--no-auth", action="store_true", help="send an empty Access-Token")
        p.add_argument("--token", default=None, help="use this JWT instead of the saved session")
        p.add_argument("--user-id", default=None, help="override the userId header")
        p.add_argument("--sign-mode", choices=["auto", "plain", "md5"], default="auto",
                       help="auto=follow SignConfig + live overrides; plain=X-Sign=signStr; md5=X-Sign=MD5(signStr+androidId)")
        p.add_argument("--no-fill", action="store_true", help="do not fill missing params from defaults")
        p.add_argument("--show", action="store_true", help="print prepared headers/signature")
        p.add_argument("--force", action="store_true", help="send even if validation reports an error")
        p.add_argument("--output", default=None, help="write full response body to this file")
        add_net_args(p)
        add_verbose(p)

    add_req_args(sub.add_parser("request", help="build, validate and send one request"))
    add_req_args(sub.add_parser("validate", help="build and validate one request without sending"))

    p = sub.add_parser("probe", help="probe the verified 3.36.1 game endpoints")
    p.add_argument("--output", default=os.path.join(ROOT, "scratchpad", "probe_results.json"))
    add_net_args(p)
    add_verbose(p)

    p = sub.add_parser("endpoints", help="search extracted endpoint signatures")
    p.add_argument("filter", nargs="?", default="", help="substring or method e.g. 'GET /game/api'")
    p.add_argument("--limit", type=nonneg_int, default=80, help="max rows to print (default: %(default)s)")
    add_verbose(p)
    return ap


def run_login(args):
    base = validate_base(args.base)
    token, uid = get_token(force=True, base=base, timeout=args.timeout,
                           retries=args.retries, retry_all=args.retry_all, quiet=True)
    print("login ok: userId=%s jwt=%s... (saved to %s)" % (uid, token[:32], SESSION_FILE))
    return EXIT_OK


def run_endpoints(args):
    q = args.filter.lower()
    rows = [k for k in sorted(ENDPOINTS) if q in k.lower()]
    for k in rows[:args.limit]:
        entry = ENDPOINTS[k]
        ps = ", ".join("%s:%s" % (p["name"], p.get("type", "?"))
                       for p in entry.get("params", []))
        print("%-58s %s" % (k, ps))
    if ENDPOINTS_ERROR:
        print("warn: " + ENDPOINTS_ERROR)
    print("%d matching endpoints (showing %d)" % (len(rows), min(len(rows), args.limit)))
    return EXIT_OK


def run_probe(args):
    base = validate_base(args.base)
    token, uid = get_token(base=base, timeout=args.timeout,
                           retries=args.retries, retry_all=args.retry_all)
    print("tourist userId:", uid)
    results = []
    ok = 0
    failed = 0
    for method, path, query in VERIFIED_PROBES:
        try:
            rep = prepare_request(method, path, raw_query=query, token=token, uid=uid,
                                  fill=False, base=base)
            if rep["errors"]:
                print("SKIP %-48s %s" % (path, "; ".join(rep["errors"])))
                results.append({"method": method, "path": path, "query": query,
                                "error": rep["errors"]})
                failed += 1
                continue
            body_bytes = rep["body"].encode("utf-8") if rep["body"] is not None else None
            st, hdr, txt = send_raw(method, rep["url"], rep["headers"], body_bytes,
                                    timeout=args.timeout, retries=args.retries,
                                    retry_all=args.retry_all)
            if is_auth_failure(st, txt):
                LOG.info("session rejected during probe; minting a new tourist token")
                token, uid = get_token(force=True, base=base, timeout=args.timeout,
                                       retries=args.retries, retry_all=args.retry_all)
                rep = prepare_request(method, path, raw_query=query, token=token, uid=uid,
                                      fill=False, base=base)
                body_bytes = rep["body"].encode("utf-8") if rep["body"] is not None else None
                st, hdr, txt = send_raw(method, rep["url"], rep["headers"], body_bytes,
                                        timeout=args.timeout, retries=args.retries,
                                        retry_all=args.retry_all)
            is_ok, code, diag = diagnose_response(st, txt, path, rep["sign"]["signMode"], hdr)
            if st == 200:
                ok += 1
            else:
                failed += 1
            print("%-4s %-58s ?%s" % (st, path, query))
            if not is_ok and diag:
                if st == 200:
                    obj = parse_json_obj(txt)
                    msg = obj.get("message") if isinstance(obj, dict) else None
                    code_val = obj.get("code") if isinstance(obj, dict) else None
                    print("     note: HTTP 200 but API code=%s message=%s" % (code_val, msg))
                else:
                    for line in diag:
                        print("     " + line)
            results.append({"method": method, "path": path, "query": query,
                            "status": st, "body": txt})
        except BmgError as e:
            LOG.warning("probe failed for %s %s: %s", method, path, e)
            print("ERR  %-58s ?%s  %s" % (path, query, e))
            if e.hint:
                print("     hint: " + e.hint)
            results.append({"method": method, "path": path, "query": query,
                            "error": str(e), "hint": e.hint})
            failed += 1
    try:
        directory = os.path.dirname(args.output)
        if directory:
            os.makedirs(directory, exist_ok=True)
        with open(args.output, "w", encoding="utf-8") as f:
            json.dump(results, f, indent=1)
    except OSError as e:
        raise BmgError(
            "cannot write probe output to %s: %s" % (args.output, e),
            hint="Check the --output path and directory permissions.",
            exit_code=EXIT_ERROR,
        )
    print("%d/%d endpoints returned HTTP 200. %d failed. Full results: %s"
          % (ok, len(VERIFIED_PROBES), failed, args.output))
    return EXIT_OK if failed == 0 else EXIT_API


def run_request(args):
    base = validate_base(args.base)
    params = parse_param_args(args.param)
    extra_headers = parse_header_args(args.header)

    token = ""
    uid = args.user_id or UID
    if args.token is not None:
        token = args.token
        if token.count(".") != 2:
            LOG.warning("--token does not look like a JWT (expected 3 dot-separated parts)")
        exp = jwt_exp(token)
        if exp is not None and exp <= time.time():
            LOG.warning("--token is already expired (exp=%s); the server may reject it",
                        time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(exp)))
    elif not args.no_auth:
        token, uid2 = get_token(base=base, timeout=args.timeout,
                                retries=args.retries, retry_all=args.retry_all)
        if not args.user_id:
            uid = uid2

    body = args.body
    if args.empty_body and body is None:
        body = {}

    rep = prepare_request(
        args.method, args.path, params=params, raw_query=args.query, body=body,
        extra_headers=extra_headers, token=token, uid=uid,
        sign_mode=args.sign_mode, no_auth=args.no_auth, fill=not args.no_fill,
        base=base,
    )
    print_report(rep, show=args.show, notes=args.show or args.cmd == "validate")

    if args.cmd == "validate":
        if rep["errors"]:
            print("validation: FAILED (%d error(s))" % len(rep["errors"]))
            return EXIT_USAGE
        print("validation: OK (%s)" % rep["sign"]["signMode"])
        return EXIT_OK

    if rep["errors"] and not args.force:
        print("not sent: fix the errors above or pass --force")
        return EXIT_USAGE

    body_bytes = rep["body"].encode("utf-8") if rep["body"] is not None else None
    try:
        st, hdr, txt = send_raw(rep["method"], rep["url"], rep["headers"], body_bytes,
                                timeout=args.timeout, retries=args.retries,
                                retry_all=args.retry_all)
    except BmgError:
        raise

    if is_auth_failure(st, txt) and token and not args.no_auth and args.token is None:
        LOG.info("session rejected; minting a new tourist token and retrying once")
        token, uid2 = get_token(force=True, base=base, timeout=args.timeout,
                                retries=args.retries, retry_all=args.retry_all)
        if not args.user_id:
            uid = uid2
        rep = prepare_request(
            args.method, args.path, params=params, raw_query=args.query, body=body,
            extra_headers=extra_headers, token=token, uid=uid,
            sign_mode=args.sign_mode, no_auth=args.no_auth, fill=not args.no_fill,
            base=base,
        )
        body_bytes = rep["body"].encode("utf-8") if rep["body"] is not None else None
        st, hdr, txt = send_raw(rep["method"], rep["url"], rep["headers"], body_bytes,
                                timeout=args.timeout, retries=args.retries,
                                retry_all=args.retry_all)

    is_ok, exit_code, diag = diagnose_response(st, txt, rep["path"],
                                               rep["sign"]["signMode"], hdr)
    print("HTTP", st)
    if not is_ok:
        for line in diag:
            print(line)
    if args.output:
        try:
            directory = os.path.dirname(args.output)
            if directory:
                os.makedirs(directory, exist_ok=True)
            with open(args.output, "w", encoding="utf-8") as f:
                f.write(txt)
        except OSError as e:
            raise BmgError(
                "cannot write response body to %s: %s" % (args.output, e),
                hint="Check the --output path and directory permissions.",
                exit_code=EXIT_ERROR,
            )
    if txt:
        print(txt)
    else:
        print("(empty response body)")
    return exit_code


def dispatch(args):
    if args.cmd == "login":
        return run_login(args)
    if args.cmd == "endpoints":
        return run_endpoints(args)
    if args.cmd == "probe":
        return run_probe(args)
    if args.cmd in ("request", "validate"):
        return run_request(args)
    raise BmgError("unknown command: %s" % args.cmd, exit_code=EXIT_USAGE)


def main(argv=None):
    ap = build_parser()
    args = ap.parse_args(argv)
    setup_logging(getattr(args, "verbose", 0))
    try:
        return dispatch(args)
    except BmgError as e:
        eprint("ERROR:", str(e))
        if e.hint:
            eprint("hint :", e.hint)
        return e.exit_code
    except KeyboardInterrupt:
        eprint("ERROR: interrupted by user")
        return 130
    except Exception as e:
        LOG.debug("unexpected error", exc_info=True)
        eprint("ERROR: unexpected %s: %s" % (type(e).__name__, e))
        eprint("hint : run again with -vv to show the traceback.")
        return EXIT_ERROR


if __name__ == "__main__":
    sys.exit(main())
