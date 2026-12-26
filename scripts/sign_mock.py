#!/usr/bin/env python3
"""Reconstructed Blockman GO 3.36.1 URL signing algorithm.

Recovered from libClothesPreview.so (nativeGetUrlSign / FUN_004591f8).
See docs/SIGNING.md for the full derivation.
"""

import argparse
import base64
import hashlib
import json
import re
from urllib.parse import unquote_plus

from Crypto.Cipher import AES
from Crypto.Util.Padding import pad

# apiKey -> secret (runtime map populated by _INIT_8 in libClothesPreview.so)
SECRET_MAP = {
    "uN8ATFLLk5dcOKCO_tE3OA": "n5tclviKMDH_01Ku0OgJhCHYZIBEhhJaCuwHVWa-rSg",
    "h0jCHbhVd9Fpkx-FGkxeRw": "lOTB7DNdMMpdyUO-psJ5b2ivYGmU5RAy6j6bkpoMYcs",
    "dM9XM3sxjfVI6AC77GS9rw": "6aNQVhd8pP-Gg7_xM2PTEp92G-77tzHGnPKrwslxmAg",
    "6aDtpIdzQdgGwrpP6HzuPA": "9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s",
    "VtmCOt10YvoAkDOh3fzpUw": "Iro5CoAehBfdKYPKpFUy1hmfm263BNMwRhnqtJGErwc",
}

UNICODE_RE = re.compile(r"\\u([0-9a-fA-F]{4})")


def decode_unicode(s: str) -> str:
    return UNICODE_RE.sub(lambda m: chr(int(m.group(1), 16)), s)


def md5_hex(s: str) -> str:
    return hashlib.md5(s.encode("utf-8")).hexdigest()


def aes_ecb_encrypt(plaintext: str, secret: str) -> str:
    # Native MD5-hashes the secret, then takes the hex string and uses only its
    # first 16 ASCII characters as the AES key (NOT the raw 16-byte digest).
    key = hashlib.md5(secret.encode("utf-8")).hexdigest()[:16].encode("ascii")
    buf = bytearray((ord(c) ^ 0x73) for c in plaintext)
    # PKCS#7 padding (native pads with the padding length, 1..16)
    pad_len = 16 - (len(buf) % 16)
    if pad_len == 0:
        pad_len = 16
    buf += bytes([pad_len] * pad_len)
    cipher = AES.new(key, AES.MODE_ECB)
    ct = cipher.encrypt(bytes(buf))
    return base64.b64encode(ct).decode("ascii")


def sorted_url_params(full_url):
    """Java SignParamsParser.getSortedUrlParamsStr: sort query keys, join values
    with ',', then URL-decode (Java URLDecoder, so '+' becomes a space)."""
    if "?" not in full_url:
        return ""
    query = full_url.split("?", 1)[1]
    groups = {}
    order = []
    for part in query.split("&"):
        if "=" not in part:
            continue
        key, value = part.split("=", 1)
        if key not in groups:
            groups[key] = []
            order.append(key)
        groups[key].append(value)
    pairs = []
    for key in sorted(groups):
        pairs.append(key + "=" + ",".join(groups[key]))
    return unquote_plus("&".join(pairs), encoding="utf-8")


def sorted_body_params(body):
    """Sorted compact JSON for object/array bodies; raw text otherwise."""
    s = body.strip() if body else ""
    if not s or s[0] not in "[{":
        return s
    return json.dumps(json.loads(s), sort_keys=True, separators=(",", ":"))


def parse_params(method, full_url, body=""):
    """Java SignParamsParser.parseParamsStr."""
    m = method.upper()
    if m == "GET":
        return sorted_url_params(full_url)
    if m in ("POST", "PUT", "DELETE"):
        return sorted_url_params(full_url) + sorted_body_params(body)
    return ""


def get_sign(accessToken, urlPath, apiKey, time, parseParams, nonce):
    secret = SECRET_MAP[apiKey]
    decoded_params = decode_unicode(parseParams)
    # big string: apiKey + urlPath + nonce + time + decoded_params + secret
    big = apiKey + urlPath + nonce + time + decoded_params + secret
    sign_str = md5_hex(big)  # hex, lowercase, 32 chars

    native_result = sign_str
    if accessToken:
        wire = aes_ecb_encrypt(accessToken + nonce, secret)
        native_result = sign_str + "|" + wire
    return native_result, sign_str, (wire if accessToken else None)


def x_sign(sign_str, android_id, filtered=False):
    if filtered:
        return sign_str
    return md5_hex(sign_str + android_id)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--access-token", default="")
    ap.add_argument("--url-path", required=True)
    ap.add_argument("--api-key", default="6aDtpIdzQdgGwrpP6HzuPA")
    ap.add_argument("--time", required=True)
    ap.add_argument("--method", default="GET")
    ap.add_argument("--query", default="")
    ap.add_argument("--body", default="")
    ap.add_argument("--params", default=None,
                    help="raw parseParams; overrides query/body parsing")
    ap.add_argument("--nonce", required=True)
    ap.add_argument("--android-id", required=True)
    ap.add_argument("--filtered", action="store_true")
    args = ap.parse_args()

    full_url = args.url_path + ("?" + args.query if args.query else "")
    params = args.params if args.params is not None else parse_params(
        args.method, full_url, args.body
    )

    native_result, sign_str, wire = get_sign(
        args.access_token, args.url_path, args.api_key, args.time, params, args.nonce
    )
    xs = x_sign(sign_str, args.android_id, args.filtered)
    print("native_result:", native_result)
    print("sign_str     :", sign_str)
    print("wire_token   :", wire)
    print("X-Sign       :", xs)


if __name__ == "__main__":
    main()
