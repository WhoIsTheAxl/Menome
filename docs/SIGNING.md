# URL signing (`X-Sign`) — reconstructed algorithm

Reverse-engineered from Blockman GO 3.36.1's `libClothesPreview.so`
(`EchoesRenderer.nativeGetUrlSign` → `FUN_004591f8`). Evidence grade: **[V]** for the
native control flow (decompiled), **[I]** for the runtime values of `pkSign`/`pkName`
(derived from the APK signature at runtime).

## Overview

For every signed HTTP request the client computes:

```
nativeResult = nativeGetUrlSign(accessToken, urlPath, apiKey, time, parseParams, nonce, env)
```

- If `accessToken` is empty: `nativeResult = signStr`
- Otherwise: `nativeResult = signStr + "|" + wireToken`

Java then does:

```
if urlPath in FILTER_URLS (or PATH_SET):  X-Sign = signStr
else:                                    X-Sign = MD5(signStr + androidId)
```

where `signStr` is the part before `|` (or the whole result).

## Constants

- `apiKey` (sent as `X-ApiKey`) = `6aDtpIdzQdgGwrpP6HzuPA` for the retail app.
- The native code keeps a map `apiKey -> secret` (5 entries, populated at library load):

| apiKey | secret |
|---|---|
| `uN8ATFLLk5dcOKCO_tE3OA` | `n5tclviKMDH_01Ku0OgJhCHYZIBEhhJaCuwHVWa-rSg` |
| `h0jCHbhVd9Fpkx-FGkxeRw` | `lOTB7DNdMMpdyUO-psJ5b2ivYGmU5RAy6j6bkpoMYcs` |
| `dM9XM3sxjfVI6AC77GS9rw` | `6aNQVhd8pP-Gg7_xM2PTEp92G-77tzHGnPKrwslxmAg` |
| `6aDtpIdzQdgGwrpP6HzuPA` | `9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s` |
| `VtmCOt10YvoAkDOh3fzpUw` | `Iro5CoAehBfdKYPKpFUy1hmfm263BNMwRhnqtJGErwc` |

The retail app uses the 4th entry, so `secret = "9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s"`.

## parseParams (SignParamsParser [V])

- `GET`: take the query string, split on `&` and `=`, group values by key in a
  `TreeMap` (sorted keys), join multiple values with `,`, join pairs with `&`,
  then `URLDecoder.decode(..., "UTF-8")` (a literal `+` becomes a space;
  okhttp encodes `+` as `%2B`, so base64 values keep `+`).
- `POST`/`PUT`/`DELETE`: `getSortedUrlParamsStr(url) + getSortedBodyParamsStr(body)`.
  If the body is a JSON object/array, parse it, sort map keys (TreeMap) and
  serialize as compact JSON (no spaces). Non-JSON bodies are used as-is.
- Other methods: empty string.
- Only `application/json` bodies are read; other content types give `""`.

## signStr

```
parseParams_decoded = decodeUnicode(parseParams)   # \uXXXX -> char
big = apiKey + urlPath + nonce + time + parseParams_decoded + secret
signStr = lowercase_hex(MD5(big))                 # 32 hex chars
```

`decodeUnicode` replaces `\\uXXXX` (4 hex digits) with the corresponding character
(SignConfig.UNICODE_REGEX).

## wireToken (only when accessToken is non-empty)

```
key   = first 16 ASCII chars of hex(MD5(secret))        # native MD5-hashes secret, then hex-encodes and truncates to 16 chars
plain = (accessToken + nonce), every byte XOR 0x73
padded = plain + PKCS#7 padding to a multiple of 16     # padding byte = pad length
cipher = AES-128-ECB-encrypt(padded, key)
wireToken = standard_base64(cipher)                     # with '=' padding
```

## Other headers

- `X-ApiKey` = `apiKey`
- `X-Time` = `time`
- `X-Nonce` = `nonce`
- `X-UrlPath` = `urlPath`
- `Access-Token` = `accessToken`

## Verified behaviour (live, Dec 2026) [V]

- Non-filtered: `X-Sign = MD5(signStr + androidId)` is accepted by the gateway.
  A wrong `androidId` or random `X-Sign` returns `400 code 100003 argument error`.
- Correct signature with no `Access-Token` returns `200 code 3 Authorization info required`.
- `Access-Token = wireToken(internalAccessToken + nonce)` with the same nonce as
  `X-Nonce` is accepted by game endpoints once the token is fresh.
- Filtered: `X-Sign = signStr` works (e.g. auth-token, security-settings).

## Reference implementation

`scripts/sign_mock.py` reproduces the algorithm in Python (requires `pycryptodome`).
It includes `parse_params(method, full_url, body)` for GET query and JSON body rules.
URL decoding follows Java `URLDecoder`: `+` becomes a space and `%2B` becomes
a literal `+` (Python `urllib.parse.unquote_plus`).

`scripts/bmg_client.py` builds, signs and validates complete requests. It reads
the endpoint signatures from `scripts/bmg_endpoints.json` (933 endpoints from
the 3.36.1 dex) and the filtered path set from `scripts/bmg_path_set.py`.
See `BMGOSERV.md` section 16b.
