#!/usr/bin/env python3
"""Signed probe for the Blockman GO gateway (gw.sandboxol.com).

  * mints a fresh JWT with /user/api/v3/account/tourist/login (guest login;
    works while /user/api/v5/account/auth-token is gated). auth_token() is
    kept for the RSA auth-token flow.
  * sends the device identity headers and the `language` header
  * signs GET query params sorted and POST bodies as sorted compact JSON
  * uses paths extracted from the 3.36.1 APK (docs/ENDPOINTS_3.36.1.txt)

Needs: pip install pycryptodome
"""

import base64
import gzip
import hashlib
import json
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from Crypto.Cipher import AES, PKCS1_v1_5
from Crypto.PublicKey import RSA

API_KEY = "6aDtpIdzQdgGwrpP6HzuPA"
SECRET = "9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s"
UID = "2521167744"
DEVICE_ID = "0b978b57c9bbdd7d"
BMG_SIGN = "3+kNe/SX1R0IQeLktlFtGmGnBTBGa7G+Z6GrYGw3C+Q="
ADID_SIGN = "da39a3ee5e6b4b0d3255bfef95601890afd80709"
BASE = "https://gw.sandboxol.com"
Q_PARAMS_PUBLIC_KEY = (
    "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCLzlsA+3wXCAph80r/xs1bWhVrsJSO"
    "QmSBTA0GaBpVIzXqFbaibDmYA3WJDM9rcQ7KpYSyrJ02iFlsN43RnizrHfS+xPtdwuxB"
    "Q2Clow5cYPZucqQYL9HIlbBLoighH2eGQqGlVadL7r384iKTz9mmckSUa8hhJzS+WwUA"
    "qVO3DwIDAQAB"
)

# Headers mirrored from the captured app traffic. The device identity group
# (manufacturer..board) is required by auth-token: without it the server
# answers {"code":6,"message":"f: auth failed"}.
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


def md5_hex(s):
    return hashlib.md5(s.encode("utf-8")).hexdigest()


def wire_token(jwt, nonce):
    key = hashlib.md5(SECRET.encode("utf-8")).hexdigest()[:16].encode("ascii")
    pt = bytearray((jwt + nonce).encode("utf-8"))
    for i in range(len(pt)):
        pt[i] ^= 0x73
    pad = 16 - (len(pt) % 16)
    pt += bytes([pad]) * pad
    return base64.b64encode(AES.new(key, AES.MODE_ECB).encrypt(bytes(pt))).decode("ascii")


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
        "userid": uid,
    }
    h.update(DEVICE_HEADERS)
    return h


def sorted_url_params(query):
    if not query:
        return ""
    groups = {}
    for part in query.split("&"):
        if "=" not in part:
            continue
        key, value = part.split("=", 1)
        groups.setdefault(key, []).append(value)
    joined = "&".join(k + "=" + ",".join(groups[k]) for k in sorted(groups))
    return urllib.parse.unquote_plus(joined)


def sorted_body_params(body):
    if body is None:
        return ""
    s = json.dumps(body, separators=(",", ":")) if not isinstance(body, str) else body
    s = s.strip()
    if not s or s[0] not in "[{":
        return s
    return json.dumps(json.loads(s), sort_keys=True, separators=(",", ":"))


def send(method, path, query, headers, body=None):
    url = BASE + path + ("?" + query if query else "")
    data = None
    if body is not None:
        data = (json.dumps(body, separators=(",", ":")) if not isinstance(body, str) else body).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(url, headers=headers, data=data, method=method)
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = resp.read()
            if resp.headers.get("Content-Encoding") == "gzip":
                raw = gzip.decompress(raw)
            return resp.status, raw.decode("utf-8", "ignore")
    except urllib.error.HTTPError as e:
        raw = e.read()
        if e.headers.get("Content-Encoding") == "gzip":
            raw = gzip.decompress(raw)
        return e.code, raw.decode("utf-8", "ignore")


def auth_token():
    """Mint a fresh JWT. Returns (jwt, raw_body)."""
    pem = (
        "-----BEGIN PUBLIC KEY-----\n"
        + "\n".join(Q_PARAMS_PUBLIC_KEY[i:i + 64] for i in range(0, len(Q_PARAMS_PUBLIC_KEY), 64))
        + "\n-----END PUBLIC KEY-----\n"
    )
    rsa_key = RSA.import_key(pem)
    nonce = str(uuid.uuid4())
    now = str(int(time.time()))
    plain = "%s\n%s\n%s" % (UID, DEVICE_ID, nonce)
    q = base64.b64encode(PKCS1_v1_5.new(rsa_key).encrypt(plain.encode("utf-8"))).decode("ascii")
    path = "/user/api/v5/account/auth-token"
    params = "q=" + urllib.parse.quote(q, safe="")
    sign_str = md5_hex(API_KEY + path + nonce + now + urllib.parse.unquote(params) + SECRET)
    h = base_headers()
    h.update({
        "bmg-user-id": UID,
        "X-ApiKey": API_KEY,
        "X-Nonce": nonce,
        "X-Time": now,
        "X-Sign": sign_str,  # filtered path
        "X-UrlPath": path,
        "userId": UID,
        "Access-Token": "",
    })
    st, txt = send("GET", path, params, h)
    try:
        jwt = json.loads(txt)["data"]["accessToken"]
    except Exception:
        jwt = None
    return jwt, txt


def tourist_login():
    """Guest login via /user/api/v3/account/tourist/login (works when
    auth-token is gated). Returns (jwt, userId, raw_body)."""
    path = "/user/api/v3/account/tourist/login"
    nonce = str(uuid.uuid4())
    now = str(int(time.time()))
    query = "appType=android"
    sign_str = md5_hex(API_KEY + path + nonce + now + sorted_url_params(query) + SECRET)
    h = base_headers()
    h.update({
        "X-ApiKey": API_KEY,
        "X-Nonce": nonce,
        "X-Time": now,
        "X-Sign": sign_str,  # filtered path
        "X-UrlPath": path,
        "Access-Token": "",
    })
    st, txt = send("POST", path, query, h, {})
    try:
        data = json.loads(txt)["data"]
        return data["accessToken"], str(data["userId"]), txt
    except Exception:
        return None, None, txt


def signed_call(method, path, query="", body=None, jwt=None, filtered=False, uid=UID):
    nonce = str(uuid.uuid4())
    now = str(int(time.time()))
    params = ""
    if method.upper() == "GET":
        params = sorted_url_params(query)
    elif method.upper() in ("POST", "PUT", "DELETE"):
        params = sorted_url_params(query) + sorted_body_params(body)
    sign_str = md5_hex(API_KEY + path + nonce + now + params + SECRET)
    xsign = sign_str if filtered else md5_hex(sign_str + DEVICE_ID)
    h = base_headers(uid)
    h.update({
        "X-ApiKey": API_KEY,
        "X-Nonce": nonce,
        "X-Time": now,
        "X-Sign": xsign,
        "X-UrlPath": path,
        "userId": uid,
        "Access-Token": wire_token(jwt, nonce) if jwt else "",
    })
    return send(method, path, query, h, body)


PROBES = [
    # (filtered, method, path, query) — paths from the 3.36.1 APK endpoint list.
    (False, "GET", "/game/api/v1/games", "pageNo=1&pageSize=20&language=en"),
    (False, "GET", "/game/api/v3/games", "pageNo=1&pageSize=20&language=en"),
    (False, "GET", "/game/api/v1/game-list/homepage/hot", ""),
    (False, "GET", "/game/api/v2/game-list/homepage/recommend", ""),
    (False, "GET", "/game/api/v1/category/list/by/language", ""),
    (False, "GET", "/game/api/v1/game-list/category/list", ""),
    (False, "GET", "/game/api/v1/game-list/by/category", "typeId=0&pageNo=1&pageSize=20&language=en"),
    (False, "GET", "/game/api/v1/game/info/search", "keyword=bed&pageNo=1&pageSize=10&language=en"),
    (False, "GET", "/game/api/v2/game/revision/list/by/condition", ""),
    (False, "GET", "/game/api/v2/game/revision/all/list/by/condition", ""),
    (False, "GET", "/game/api/v2/game/revision/all/list/by/condition/combine", ""),
    (False, "GET", "/game/api/v1/bghall/game-entrance/ui-config", ""),
    (False, "GET", "/game/api/v1/games/all/open/party", ""),
    (False, "GET", "/game/api/v1/games/engine", ""),
    (False, "GET", "/game/api/v1/ping/server/list", ""),
    (False, "GET", "/game/api/v1/vip-privilege-game/vip-game-list", ""),
    (False, "GET", "/game/api/v1/vip-privilege-game/svip-game-list", ""),
    (False, "GET", "/game/api/v1/gameroom/recent/created", "pageNo=1&pageSize=10"),
    (False, "GET", "/game/api/v1/gameroom/recent/played", "pageNo=1&pageSize=10"),
    # Missing required query params (HTTP 400 Bad Request downstream).
    (False, "GET", "/game/api/v1/games/resource/version", ""),
    (False, "GET", "/game/api/v2/games/app-engine/check-update", ""),
    (True, "GET", "/game/api/v2/games/preview/common/check-update", ""),
    (False, "GET", "/game/api/v2/games/pc-engine/check-update", ""),
]


def main():
    jwt, uid, raw = tourist_login()
    print("=== tourist login ===")
    print("user:", uid, "jwt:", (jwt[:48] + "...") if jwt else None)
    if not jwt:
        print(raw[:400])
        return
    for filtered, method, path, query in PROBES:
        st, txt = signed_call(method, path, query=query, jwt=jwt, filtered=filtered, uid=uid)
        print("\n=== %s %s%s ===" % (method, path, "?" + query if query else ""))
        print(st, txt[:1500])


if __name__ == "__main__":
    main()
