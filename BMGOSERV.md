# Blockman GO server communication (BMGOSERV)

This file documents how a client talks to the Blockman GO HTTP API.
It combines reverse-engineered code and captured live traffic.
Evidence grade: **[V]** where verified against captured traffic,
**[R]** where from code or third-party reports, **[I]** for inferences.

The authoritative endpoint list for app version 3.36.1 (version code 5821) is
[`docs/ENDPOINTS_3.36.1.txt`](docs/ENDPOINTS_3.36.1.txt) (844 paths extracted
from the APK). Use paths from that list. Older routes from other app versions
or from the local mock are marked as legacy.

## 1. Two channels

1. **HTTP API** — login, profile, shop, friends, minigames, config, assets.
   REST over HTTP/HTTPS. Every request is signed (see section 6).
2. **Game server** — the minigame world (blocks, entities, gameplay).
   RakNet over UDP on port `19130` or `19131`. Not covered here.

## 2. Servers

| Host | Use |
|---|---|
| `https://gw.sandboxol.com` | Main API gateway (Tencent EdgeOne). Confirmed reachable. |
| `https://di.sandboxol.com` | Analytics / data reporting (see section 12). |
| `https://d32gv25kv9q34j.cloudfront.net` | Reported bootstrap / report base URL. |
| `http://di.sandboxol.com` | Report base URL for Huawei builds. |

The client discovers the base URL at startup via `setBaseUrl` / `setBackupBaseUrl`
and retries against the backup via `BaseUrlInterceptor`.

## 3. Device identity (needed for every signed request)

| Field | Source | Example |
|---|---|---|
| `bmg-device-id` | Android SSAID (`Settings.Secure.getString("android_id")`). If empty, a cached UUID is used. | `0b978b57c9bbdd7d` |
| `bmg-sign` | Shared preference key `"bm_ddh_id"` (set by native code). | `3+kNe/SX1R0IQeLktlFtGmGnBTBGa7G+Z6GrYGw3C+Q=` |
| `bmg-adid-sign` | SHA-1 of the advertising ID (AAID). Empty string if no AAID. | `da39a3ee5e6b4b0d3255bfef95601890afd80709` |
| `androidId` (for X-Sign) | Same value as `bmg-device-id`. | `0b978b57c9bbdd7d` |
| `userId` | The logged-in user id. | `2521167744` |

## 4. Common request headers

Every signed request carries these headers (from `SignConfig` and `SignInterceptor`).

| Header | Meaning |
|---|---|
| `X-ApiKey` | API key. Retail value: `6aDtpIdzQdgGwrpP6HzuPA`. |
| `X-Time` | Server-aligned time, seconds since epoch. |
| `X-Nonce` | A random UUID (per request). |
| `X-Sign` | See section 6. |
| `X-UrlPath` | The request path (without base URL). |
| `Access-Token` | The wire token (section 7), or empty. |
| `userId` | The logged-in user id. |
| `appVersion` / `appversion` | App version code (e.g. `5821`). |
| `appversionname` | App version name (e.g. `3.36.1`). |
| `packageName` / `packagenamefull` | `com.sandboxol.blockymods`. |
| `packagename` | `blockymods`. |
| `androidVersion` / `androidversion` | Android OS version (e.g. `29`). |
| `OS` / `os` | `android`. |
| `apptype` | `android`. |
| `applanguage` | e.g. `en`. |
| `channel` | e.g. `sandbox`. |
| `env` | `prd`. |
| `region` | e.g. `SG`. |
| `userlanguage` | e.g. `en_US`. |
| `language` | e.g. `en_US`. Header, not query. Some game endpoints (for example `/game/api/v1/games` and `/game/api/v3/games`) return HTTP 400 `Bad Request` without it. |
| `userdeviceid` | Same as `bmg-device-id`. |
| `md5` | `5d0de77b0f4b93b44669f146e54b49d9` (device/app fingerprint). |
| `uid_register_ts` | Account registration time. Present in app traffic. |
| `device_register_ts` | Device registration time. Present in app traffic. |
| `eventtype` | `app`. Present in app traffic. |
| `manufacturer`, `manufactor`, `brand`, `model`, `product`, `device`, `devicemodel`, `board` | Device identity. Required by auth-token (without them: `f: auth failed`). |
| `network`, `telecomoper`, `cpu`, `cpufrequency`, `dpi`, `screenheight`, `screenwidth`, `ram_memory`, `rom_memory`, `adid`, `apps_flyer_gaid`, `open_id`, `open_id_type`, `client_ip` | Other device info sent by the app. |
| `bmg-user-id` | The user id (for auth-token flow). |
| `bmg-device-id` | Android SSAID. |
| `bmg-sign` | The device signature (`bm_ddh_id`). |
| `bmg-adid-sign` | SHA-1 of AAID. |
| `package-name` | `com.sandboxol.blockymods`. |
| `accept-encoding` | `gzip`. |
| `user-agent` | `okhttp/4.12.0`. |

## 5. Envelope

All responses use one envelope:

```json
{ "code": 1, "message": "SUCCESS", "data": { ... }, "other": null }
```

Observed codes: `code == 1` with data means success for auth-token and
security-settings. `code == 0` also appears in some endpoints. Treat any
response with a non-null `data` and no error message as success.

## 6. Signing algorithm (X-Sign)

The algorithm is computed in native code (`libClothesPreview.so`,
`EchoesRenderer.nativeGetUrlSign` -> `FUN_004591f8`). The Java side
(`SignCalculator`, `SignInterceptor`) calls it and post-processes.

### Constants

- `apiKey` (sent as `X-ApiKey`) = `6aDtpIdzQdgGwrpP6HzuPA` for retail.
- The native code keeps a map `apiKey -> secret` (5 entries):

| apiKey | secret |
|---|---|
| `uN8ATFLLk5dcOKCO_tE3OA` | `n5tclviKMDH_01Ku0OgJhCHYZIBEhhJaCuwHVWa-rSg` |
| `h0jCHbhVd9Fpkx-FGkxeRw` | `lOTB7DNdMMpdyUO-psJ5b2ivYGmU5RAy6j6bkpoMYcs` |
| `dM9XM3sxjfVI6AC77GS9rw` | `6aNQVhd8pP-Gg7_xM2PTEp92G-77tzHGnPKrwslxmAg` |
| `6aDtpIdzQdgGwrpP6HzuPA` | `9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s` |
| `VtmCOt10YvoAkDOh3fzpUw` | `Iro5CoAehBfdKYPKpFUy1hmfm263BNMwRhnqtJGErwc` |

Retail uses the 4th entry. So `secret = "9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s"`.

### Steps

1. `secret = SECRET_MAP[apiKey]`.
2. Build `parseParams`:
   - GET: take the query string, split on `&`, sort keys (TreeMap), join with `&`,
     then URL-decode (UTF-8). If a key has multiple values, join them with `,`.
   - POST/PUT/DELETE: `getSortedUrlParamsStr(url) + getSortedBodyParamsStr(body)`.
     Body params are parsed as JSON (object or array) and re-serialized sorted.
3. `decodeUnicode`: replace `\\uXXXX` (4 hex digits) with the character.
4. `signStr = lowercase_hex(MD5(apiKey + urlPath + nonce + time + decodeUnicode(parseParams) + secret))`.
5. If `accessToken` (the internal request token) is non-empty:
   `wireToken = base64(AES-128-ECB((accessToken + nonce) XOR 0x73 + PKCS#7, key = first 16 hex chars of MD5(secret)))`.
   `nativeResult = signStr + "|" + wireToken`.
   Otherwise `nativeResult = signStr`.
6. Java splits on `|`: `strArr[0] = signStr`, `strArr[2] = wireToken`.
7. If the URL is filtered (section 8): `X-Sign = strArr[0]` (signStr).
   Otherwise: `X-Sign = MD5(strArr[0] + androidId)`.
8. `Access-Token` header = `strArr[2]` (wireToken) if present, else empty.

### Verification against captured traffic [V]

For the auth-token request:
- `signStr` computed from the formula equals the captured `X-Sign`
  (`5d1bef5ae3d8de00ee40855edd9f2ff6`).
- The auth-token path is filtered, so `X-Sign = signStr`. Confirmed.

For the security-settings request:
- `signStr` equals the captured `X-Sign` (`58b8cba526b25e66a414e02cbbd288d6`).
- That path is also filtered. Confirmed.

Live verification against `gw.sandboxol.com` (Dec 2026) [V]:
- `GET /game/api/v1/games?pageNo=1&pageSize=20&language=en` with the
  non-filtered formula `X-Sign = MD5(signStr + androidId)` and a fresh
  `Access-Token` returned HTTP 200 `{"code":1,...}` with real catalog data.
- The same call with a wrong `androidId` (or a random `X-Sign`) returned
  `400 {"code":100003,"message":"argument error"}`. So the non-filtered
  formula is correct and a bad signature is reported as `argument error`.
- With a correct signature but no `Access-Token`, the server returned
  `200 {"code":3,"message":"Authorization info required"}`.

### POST/PUT/DELETE parseParams [V]

`parseParams = getSortedUrlParamsStr(url) + getSortedBodyParamsStr(body)`.
For a JSON object or array body, `getSortedBodyParamsStr` parses the JSON,
sorts map keys, and re-serializes it as compact JSON (no spaces). So for
`POST /user/api/v1/visitor` with `{"imei":"..."}` the signed `parseParams`
is `{"imei":"..."}`. URL params are decoded with Java `URLDecoder`, which
turns a literal `+` into a space (okhttp encodes `+` as `%2B`, so a base64
`q` value keeps its `+`).

## 7. wireToken (Access-Token header)

The `Access-Token` header is not the JWT. It is the `wireToken`:
a base64 (standard, with `=`) AES-128-ECB ciphertext.

- key = first 16 ASCII characters of `hex(MD5(secret))` (native MD5-hashes secret, hex-encodes, truncates to 16 chars)
- plaintext = `(accessToken + nonce)`, every byte XOR `0x73`
- PKCS#7 padding to a multiple of 16
- cipher = AES-128-ECB-encrypt(padded, key)
- `wireToken = base64(cipher)`

The server decrypts this to recover the internal access token and nonce.
The response's `data.accessToken` is a separate JWT used for other purposes.

## 8. Filtered URLs (X-Sign = signStr, no MD5 with androidId)

These paths use `X-Sign = signStr` directly. The list includes all of `PATH_SET`
(about 120 paths) plus prefix matches.

Key entries:
- `/user/api/v5/account/auth-token`
- `/user/api/v2/users/verify/user/security/settings`
- `/user/api/v1/visitor`
- `/user/api/v3/account/tourist/login`
- `/user/api/v1/account/tp/login`
- `/user/api/v1/account/pkg/grant-login`
- `/game/api/v2/games/preview/common/check-update`
- `/config/files/...` and `/config/ml/files/...` (prefix match)
- `/api/data/app/events` (pass-through, no signing at all)

Live check (Dec 23 2026) [V]: `preview/common/check-update` is filtered
(`X-Sign = signStr`). `pc-engine/check-update` and `app-engine/check-update`
are **not** filtered; they need `X-Sign = MD5(signStr + androidId)`. The wrong
mode returns `400 {"code":100003,"message":"argument error"}`.

Note: the 3.36.1 `SignConfig.PATH_SET` contains 146 paths, including both
`preview/common/check-update` and `pc-engine/check-update`. The live server
still rejects `X-Sign = signStr` for `pc-engine/check-update` and requires the
MD5+device form. Client code (`SignInterceptor`) also forces an empty
`Access-Token` for `preview/common/check-update`; the live endpoint works
with or without a token. `app-engine/check-update` is not in `PATH_SET`.
The extracted path set is in `scripts/bmg_path_set.py`, with the live
override for `pc-engine/check-update`.

## 9. auth-token flow (mint a token for a known userId)

Required device headers: this endpoint returns `{"code":6,"message":"f: auth failed"}`
when the device identity headers are missing. Send at least the group
`manufacturer`, `manufactor`, `brand`, `model`, `product`, `device`,
`devicemodel`, `board` (the full captured set is in section 10). This group
alone was verified to make auth-token succeed; `uid_register_ts`,
`device_register_ts` and `eventtype` are not required for it.

Also: the `androidId` inside `q` must equal `bmg-device-id`. An empty string
or `0000000000000000` returns `{"code":3,"message":"invalid params"}`.
The nonce inside `q` must equal `X-Nonce`.

### Step 1: build the `q` query parameter

For `/user/api/v5/account/auth-token`, the client adds a query param `q`.
Its value is an RSA encryption (PKCS#1 v1.5) of:

```
<userId>\n<androidId>\n<nonce>
```

using the public key `SignConfig.Q_PARAMS_PUBLIC_KEY`:

```
MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCLzlsA+3wXCAph80r/xs1bWhVrsJSOQmSBTA0GaBpVIzXqFBaibDmYA3WJDM9rcQ7KpYSyrJ02iFlsN43RnizrHfS+xPtdwuxBQ2Clow5cYPZucqQYL9HIlbBLoighH2eGQqGlVadL7r384iKTz9mmckSUa8hhJzS+WwUAqVO3DwIDAQAB
```

The ciphertext is base64-encoded and then percent-encoded into the URL.

### Step 2: send the request

```
GET https://gw.sandboxol.com/user/api/v5/account/auth-token?q=<encoded> HTTP/2.0
```

Headers: all common headers from section 4, plus `bmg-user-id`, `bmg-device-id`,
`bmg-sign`, `bmg-adid-sign`, and the signing headers. `X-Sign = signStr`
(filtered). `Access-Token = wireToken` (or empty for a fresh session).

### Step 3: read the response

```json
{
  "code": 1,
  "message": null,
  "data": {
    "userId": 2521167744,
    "accessToken": "eyJhbGciOiJIUzI1NiJ9....",
    "clientIp": "160.30.69.8",
    "country": "PH",
    "region": "SG",
    "nickName": "._AxlPlayz_.",
    "sex": 1,
    "realNameStatus": -1,
    "rongcloudKey": "y745wfm8yg89v",
    "engineResUrl": "http://bstaticgs.sandboxol.com/files/upload/",
    "engine4ResUrl": "http://bstaticgs.sandboxol.com",
    "registerTime": 1600397476,
    "deviceRegisterTime": 1721170540,
    "isNewUser": 0,
    "isNewDeviceNewUser": 0,
    "needSetPwdFlag": false,
    "isCreatedNewAccount": false
  },
  "other": null
}
```

The `data.accessToken` is the JWT to use for later calls.

## 9b. Auth/token error codes observed live [V]

| Response | Meaning |
|---|---|
| `200 {"code":6,"message":"f: auth failed"}` | auth-token rejected: missing device headers, wrong `q`, or wrong `bmg-user-id`. |
| `200 {"code":3,"message":"invalid params"}` | `q` did not decrypt or had an empty/wrong androidId. |
| `200 {"code":3,"message":"can not parse input params"}` | auth-token refused. Seen after several successful mints in a short window, and still on Dec 23 2026 for every auth-token call from the test host (valid `q`, invalid `q`, no `q`, and missing device headers all gave this same reply). This looks like a server-side gate on the endpoint or the host, not a problem with `q` or the signature. Use tourist login (section 14) to get a token while this gate is active. |
| `200 {"code":3,"message":"Authorization info required"}` | signature OK, but `Access-Token` is empty. |
| `401 {"code":6,"message":"5: auth failed"}` | signature OK, but the JWT in `Access-Token` was not accepted. Mint a fresh token with auth-token and retry. A JWT is only valid for the current session: minting a new one (or the app logging in again) invalidates the old one, so the token must be minted and used in the same script run. |
| `400 {"code":100003,"message":"argument error"}` | signature check failed (wrong `X-Sign`), or a required gateway argument is missing. |
| `400 {"timestamp":...,"status":400,"error":"Bad Request","path":...}` | request passed gateway auth; the downstream service wants other query params or headers. Example: `/game/api/v1/games` returns this when the `language` request header is missing. |
| `404 {"status":404,"error":"Not Found","path":...}` | gateway auth passed; the path does not exist downstream. |

The `/game/...` prefix is stripped by the gateway before forwarding (the
`path` in downstream errors is `/api/...`), but `X-Sign` is computed over
the full `/game/...` path.

### Working game endpoints verified live [V]

Live probe on Dec 23 2026 used a token from tourist login (section 14),
not auth-token. All paths below are in `docs/ENDPOINTS_3.36.1.txt`. The
signature mode is `MD5+device` unless noted. All requests included the common
headers from section 4, including `language: en_US`.

| Method and path | Query | Response (HTTP 200) |
|---|---|---|
| `GET /game/api/v1/games` | `pageNo=1&pageSize=20&language=en` | `code 1 SUCCESS`; page `pageNo 1, pageSize 20, totalPage 94, totalSize 1862`, `data` array of game cards. Also works with `typeId=0&order=online`. |
| `GET /game/api/v3/games` | `pageNo=1&pageSize=20&language=en` | `code 1 SUCCESS`; same page shape, `totalSize 1862`. |
| `GET /game/api/v1/game-list/homepage/hot` | none | `code 1 OK`; page `pageNo 0, pageSize 12, totalPage 6, totalSize 63`. |
| `GET /game/api/v2/game-list/homepage/recommend` | none | `code 1 OK`; `data` is an array of recommended game cards (first is Bed Wars `g1046`). |
| `GET /game/api/v1/category/list/by/language` | none | `code 1 SUCCESS`; array of 8 categories: `{typeId, typeName, iconUrl}`. |
| `GET /game/api/v1/game-list/category/list` | none | `code 1 OK`; array of 9 categories: `{id, name, subCategoryList}`. |
| `GET /game/api/v1/game-list/by/category` | `typeId=0&pageNo=1&pageSize=20&language=en` | `code 1 OK`; page `totalSize 1296`. |
| `GET /game/api/v1/game/info/search` | `keyword=bed&pageNo=1&pageSize=10&language=en` | `code 1 SUCCESS`; page `totalSize 157` (search hits for bed games). |
| `GET /game/api/v2/game/revision/list/by/condition` | none | `code 1 SUCCESS`; `{typeId:0, tagId:0, pageInfo:{pageNo:0, pageSize:30, totalPage:44, totalSize:1296, data:[...]}}`. |
| `GET /game/api/v2/game/revision/all/list/by/condition` | none | `code 1 SUCCESS`; array of sections (`areaName`, `code`, `outsideSort`, `listType`, ...). |
| `GET /game/api/v2/game/revision/all/list/by/condition/combine` | none | `code 1 OK`; array of sections, same shape. |
| `GET /game/api/v1/bghall/game-entrance/ui-config` | none | `code 1 OK`; object with `enable`, refresh intervals, `theme`. |
| `GET /game/api/v1/games/all/open/party` | none | `code 1 SUCCESS`; array `{gameId, gameName, isNewEngine, onlineNumber, picUrl, ...}`. |
| `GET /game/api/v1/games/engine` | none | HTTP 200, `code 2002 "game not exist"` (endpoint live; needs a game/engine param). |
| `GET /game/api/v1/ping/server/list` | none | `code 1`; array `{region, clan, url}` with game server URLs. |
| `GET /game/api/v1/vip-privilege-game/vip-game-list` | none | `code 1 OK`; page `pageNo 0, pageSize 30, totalSize 20`. |
| `GET /game/api/v1/vip-privilege-game/svip-game-list` | none | `code 1 OK`; page `totalSize 20`. |
| `GET /game/api/v1/gameroom/recent/created` | `pageNo=1&pageSize=10` | `code 1 OK`; empty page for the fresh tourist user. |
| `GET /game/api/v1/gameroom/recent/played` | `pageNo=1&pageSize=10` | `code 1 OK`; `{onlineRooms:[], offlineRooms:[]}`. |
| `GET /game/api/v1/app/categories` | `language=en` | `code 1`; array of 6 category groups (`id`, `name`, `iconUrl`, `tags[{id,name}]`). |
| `GET /game/api/v1/game/praise/online/info` | `gameIds=g1046,g1048` | `code 1 success`; map of game id to `{praiseNumber, onlineNumber}`. |
| `GET /game/api/v1/games/engine4/check-update` | `engineVersion=10114&gameType=g1046` | `code 1 success`; `[{resVersion:null, resourceType:"ENGINE_COMMON_V4", updates:[], needUpdate:false}]`. |
| `GET /game/api/v2/games/preview/common/check-update` | `engineVersion=10114&commonResVersion=0&compressType=0` | `code 1 success`; `ENGINE_COMMON_V1` entry with `resVersion 41427002`, update zip URL and CDN list. Filtered signature; no Access-Token needed. |
| `GET /game/api/v2/games/app-engine/check-update` | `engineVersion=10114&commonResVersion=0&gameResVersion=0&gameType=g1046&engineType=v1` | `code 1 success`; `engineType=v1` returns the `ENGINE_COMMON_V1` entry; `engineType=v2` returns two entries, the second is `GAME` with a zip URL, `hash` and `fileSize` (Bed Wars `g1046`). Non-filtered signature. |
| `GET /game/api/v2/games/pc-engine/check-update` | same query as app-engine | `code 1 success`; `engineType=v1` returns the `ENGINE_COMMON_V1` entry; `engineType=v4` returns `data: []`. Non-filtered signature (live override; see section 8). |
| `GET /game/api/v1/gameroom/map/list` | `mode=CREATE&limit=10&evList=10114&evList=20039&evList=30024` | `code 1 OK`; array of maps (`mapId`, `mode`, `name`, `gameType`, `mapAddr`, `iconUrl`, `engineType`, `userNumOptions`, `defaultRole.perms`, ...). |
| `GET /game/api/v4/gameroom/map/list` | same + `includeArchive=true` | `code 1 OK`; same map list. |
| `GET /game/api/v1/games/resource/version` | `ver=1&platform=armeabi-v7a` | HTTP 200 `{"code":4,"message":"INNER ERROR","data":null,"other":null}`. The params are accepted (without them: HTTP 400), but the live service returns an error for every `ver` value tested (`0`, `1`, `5821`, `10114`, `41427002`, `999999999`). |

### Required params for resource/version and check-update [V]

These come from the Retrofit annotations in the 3.36.1 dex
(`scripts/bmg_endpoints.json` has 933 extracted signatures plus a manual
pc-engine entry, 934 total):

| Endpoint | Query params (type) | Header params | X-Sign |
|---|---|---|---|
| `GET /game/api/v1/games/resource/version` | `ver` (int), `platform` (String; the app passes `armeabi-v7a`) | none | MD5+device |
| `GET /game/api/v1/games/engine4/check-update` | `engineVersion` (long), `gameType` (String) | none | MD5+device |
| `GET /game/api/v2/games/preview/common/check-update` | `engineVersion` (long), `commonResVersion` (long), `compressType` (int) | none | `signStr` (filtered) |
| `GET /game/api/v2/games/app-engine/check-update` | `engineVersion` (long), `commonResVersion` (long), `gameResVersion` (long), `gameType` (String), `engineType` (String: `v1`, `v2`, ...) | `language`, `ram` (int) | MD5+device |
| `GET /game/api/v2/games/pc-engine/check-update` | `engineVersion` (long), `commonResVersion` (long), `gameResVersion` (long), `gameType` (String), `engineType` (String: `v1`, `v2`, `v4`) | `language`, `ram` (int) | MD5+device (live) |
| `GET /game/api/v1/gameroom/map/list` | `mode` (String: `CREATE`), `limit` (int), `evList` (repeated long) | none | MD5+device |
| `GET /game/api/v4/gameroom/map/list` | same + `includeArchive` (boolean) | none | MD5+device |

Observed detail for the check-update endpoints:

- `engineType` is a **String**, not an int. Values other than `v1`/`v2`/`v4`
  (for example `0`, `1`, `bedwars`) give HTTP 400 `Bad Request`.
- `app-engine/check-update` with `engineType=v2` and `gameType=g1046`
  returns a `GAME` resource with `resVersion 41427003`, a zip URL under
  `.../app-game-engine-resources/`, `hash`, `fileCount 2974` and
  `fileSize 77085515`. `gameType` empty with `engineType=v1` gives
  `200 {"code":3,"message":"gameType can not be empty for game resource","data":[]}`.
- The `ram` header was not required for app-engine in the live test, but the
  app sends it and a value like `3680` is accepted.
- `compressType` (`0` or `1`) changes the CDN list order/base in the preview
  response; `commonResVersion=0` and `1` both returned an update entry.
- `evList` is encoded as repeated query params (`evList=10114&evList=20039&...`).
  An empty `evList=`, mode values other than `CREATE`, or a missing `evList`
  give HTTP 400. The app builds `evList` from the v1/v2/v4 engine versions.
- `so-resource/upgrade` is not in the Retrofit signatures (only in
  `SignConfig.PATH_SET`). It is filtered: `X-Sign = signStr` passes gateway
  auth and reaches downstream HTTP 400 `Bad Request`; the MD5+device
  signature gives `400 code 100003 argument error`. Its query params are
  still unknown.

Paths that passed gateway auth but returned 404 downstream (`Not Found`):

- `GET /game/api/v1/game` (with or without `gameId=...`)
- `GET /game/api/v1/games/config/app`
- `GET /game/api/v1/games/mode/config/app`
- `GET /game/api/v1/games/update/tip/info/app`

Other results: `GET /game/api/v1/games/so-resource/upgrade` with the filtered
signature reaches downstream HTTP 400 `Bad Request` (params unknown; see
above), and `GET /game/api/v1/room/password/clear` gave 405 (not a GET route).

Earlier live run (auth-token user) also verified the legacy aliases
`/game/api/v1/game/revision/list/recommend` and
`/game/api/v2/games/recommendation`. They are accepted by the server but are
not in the 3.36.1 list.

Guessed paths that do not exist: `/game/api/v2/games/list`,
`/game/api/v1/games/list`, `/game/api/v2/games/map/list`,
`/game/api/v2/games/engine/list`. The list endpoint is
`/game/api/v1/games` (not `/list`).

### Live probe log (Dec 23 2026)

The probe minted a token successfully earlier in the day, then the auth-token
endpoint started to reply `200 {"code":3,"message":"can not parse input params"}`.
A later run (`python3 scripts/probe_live.py`) still got that reply, so no game
endpoint could be tested. Diagnostic calls showed the same reply with:

- a valid RSA `q` and all device headers,
- a valid RSA `q` without the device identity headers,
- `q=abc`,
- no `q` at all.

The endpoint still returned HTTP 200 and `X-Path: /user/api/v5/account/auth-token`.
This rules out a wrong `q`, missing device headers, and the signature. It does
not rule out a server-side quota or risk-control block for this user or host.

A later run on Dec 23 2026 got a usable token with tourist login
(`POST /user/api/v3/account/tourist/login?appType=android`, section 14). One
call to auth-token still gave `can not parse input params`. The tourist token
was used for all game endpoint probes in the table above. Tourist login needs
no token, and its response has `data.userId` (for this device `5959118830`) and
`data.accessToken`. Use that `userId` in the `userId` header; a different user
id gives `401 {"code":6,"message":"permission denied!"}`. Every tourist
login call mints a new token; use the newest one in the same run.

## 10. Captured request #1: auth-token [V]

Request:

```
GET https://gw.sandboxol.com/user/api/v5/account/auth-token?q=U5H78cdlnM3OpoO916eouJBQz%2FdNDTq%2FpVPgoArGNPFEwRjRXWF5ZjvXeYCU8cs3biJOmnNLlkNSYvzyrqPxno2HLLHvHZ59LTWlHKZ0z4X9o9WyJbS5Zh6W%2FjFqV2yfZH5FaQFzB1FRV5gI31nzL3cSIy28TulIXADfAFVEzRs%3D HTTP/2.0
bmg-user-id: 2521167744
bmg-device-id: 0b978b57c9bbdd7d
bmg-sign: 3+kNe/SX1R0IQeLktlFtGmGnBTBGa7G+Z6GrYGw3C+Q=
bmg-adid-sign: da39a3ee5e6b4b0d3255bfef95601890afd80709
package-name: com.sandboxol.blockymods
userid: 2521167744
packagename: blockymods
packagenamefull: com.sandboxol.blockymods
androidversion: 29
os: android
apptype: android
applanguage: en
appversion: 5821
appversionname: 3.36.1
channel: sandbox
uid_register_ts: 1600397476
device_register_ts: 1721170540
eventtype: app
userdeviceid: 0b978b57c9bbdd7d
userlanguage: en_US
region: SG
clienttype: client
env: prd
package_name_en: com.sandboxol.blockymods
md5: 5d0de77b0f4b93b44669f146e54b49d9
adid:
telecomoper: Globe
manufacturer: HUAWEI_ART-L28
manufactor: HUAWEI_ART-L28
network: wifi
brand: HUAWEI
model: ART-L28
product: ART-L28
device: HWART-H
devicemodel: ART-L28
board: ART-L28
cpu: CPU architecture: 8
cpufrequency: 1949000
dpi: 1.7
screenheight: 1491
screenwidth: 720
ram_memory: 3680
rom_memory: 52058
apps_flyer_gaid:
open_id: null
open_id_type: 0
client_ip:
x-apikey: 6aDtpIdzQdgGwrpP6HzuPA
x-nonce: eb0fe3ff-358b-4998-8402-3bc0a7e1ff5a
x-time: 1798027426
x-sign: 5d1bef5ae3d8de00ee40855edd9f2ff6
x-urlpath: /user/api/v5/account/auth-token
access-token: ELPJaCzz5+V0e25U08NkzF3yNgcLHlLBeYSU4fJvPkN8EEIj8HmxhqkvGeItI/IAqKxOF5r1MKlWRZSX0Wn1IQ6l5Dj7iDcF5YmZ1LJNlCu6uDZsTPRaids4yAIoacNWWZxenYleli5Hp1ddvdAsxrydT1rXZO5QnM5Ajhcs4LYvvYL1QpQ/ptigdCnZTAfrlvr9SVhaxG5NBpeOPCOPH3+AZfnjWIimqHNpvNa9IlhBmKbTKa+s1kKAC1mjsz8FrlffzwpaE8z6oGmBLFucTisC6fz+CHCa/yvg82FEfT976IhpCNU9LpZchgS+/4LEbA+GIhbbyh4NLbkFexBrkQ==
accept-encoding: gzip
user-agent: okhttp/4.12.0
```

Response:

```json
{"code":1,"message":null,"data":{"userId":2521167744,"accessToken":"eyJhbGciOiJIUzI1NiJ9.eyJqdGkiOiIyNTIxMTY3NzQ0IiwiaWF0IjoxNzk4MDI3NDI3LCJzdWIiOiIyMDI2MTIyMyAxMjAzNDcxMTgiLCJpc3MiOiJTYW5kYm94LVNlY3VyaXR5LUJhc2ljIiwiZXhwIjoxNzk5MjM3MDI3fQ.PpUqWvsEYTYsfkH3J51fzPCL_5qB_W0KrnXo8oaqucw","clientIp":"160.30.69.8","httpDN":null,"httpsDN":null,"country":"PH","region":"SG","cuboOpenId":null,"isNewUser":0,"registerTime":1600397476,"redirectUrl":null,"deviceRegisterTime":1721170540,"isNewDeviceNewUser":0,"needSetPwdFlag":false,"isCreatedNewAccount":false,"rongcloudKey":"y745wfm8yg89v","engineResUrl":"http://bstaticgs.sandboxol.com/files/upload/","engine4ResUrl":"http://bstaticgs.sandboxol.com","nickName":"._AxlPlayz_.","sex":1,"realNameStatus":-1,"realNameAdult":null},"other":null}
```

## 11. Captured request #2: security settings [V]

Request:

```
GET https://gw.sandboxol.com/user/api/v2/users/verify/user/security/settings?userId=2521167744 HTTP/2.0
language: en_US
userid: 2521167744
packagename: blockymods
packagenamefull: com.sandboxol.blockymods
androidversion: 29
os: android
apptype: android
applanguage: en
appversion: 5821
appversionname: 3.36.1
channel: sandbox
uid_register_ts: 1600397476
device_register_ts: 1721170540
eventtype: app
userdeviceid: 0b978b57c9bbdd7d
userlanguage: en_US
region: SG
clienttype: client
env: prd
package_name_en: com.sandboxol.blockymods
md5: 5d0de77b0f4b93b44669f146e54b49d9
x-apikey: 6aDtpIdzQdgGwrpP6HzuPA
x-nonce: bb0de56f-dbb5-424f-97e6-a8ffd15aa695
x-time: 1798027427
x-sign: 58b8cba526b25e66a414e02cbbd288d6
x-urlpath: /user/api/v2/users/verify/user/security/settings
access-token: ELPJaCzz5+V0e25U08NkzF3yNgcLHlLBeYSU4fJvPkN8EEIj8HmxhqkvGeItI/IAqKxOF5r1MKlWRZSX0Wn1IblH9yjbRAfyncPKHI44MJelN4B+kDsNNJ2QsFbEKqzqMTK9s64eDhtj54lX1d9l97ydT1rXZO5QnM5Ajhcs4LYvvYL1QpQ/ptigdCnZTAfrlvr9SVhaxG5NBpeOPCOPH2b/eDICZSviJpMtGD4DfcaGieW+qUNiPnPsi8XE7gP30pZVqeaqNuGfSPicdXrZOlFazGYJV7dEG3T8wbj9CvZ+gY8RgjwKWtKsgrPByEch22pw136IeX9sXPVzwjDoTg==
accept-encoding: gzip
user-agent: okhttp/4.12.0
```

Response:

```json
{"code":1,"message":"SUCCESS","data":{"userId":2521167744,"email":"","bindEmail":true,"secretQuestionList":[{"id":1,"question":"What's your mother's name?"},{"id":2,"question":"What's your father's name?"}],"ids":[1,2],"country":"PH","region":"SG"},"other":null}
```

## 12. Analytics endpoint (di.sandboxol.com) [V]

```
POST https://di.sandboxol.com/api/data/app/events HTTP/1.1
x-di-timestamp: 1798026052728
x-di-appid: and.com.sandboxol.blockymods
x-di-sign: 055a67df533331825b85418008cef83ed9a63dd5
Content-Type: application/json; charset=utf-8
Content-Length: 2425
Host: di.sandboxol.com
Connection: Keep-Alive
Accept-Encoding: gzip
User-Agent: okhttp/4.12.0
```

Body: a JSON array of event objects. Each object contains at least
`env`, `os_platform`, `app_type`, `package_name`, `app_version`,
`version_code`, `country`, `device_id`.

Response:

```json
{"code":1}
```

Note: here `code == 1` means success, and the signing uses separate
`x-di-*` headers (40 hex chars, looks like SHA-1). The algorithm is not
yet reverse-engineered.

## 13. Visitor (guest) login [V]

```
POST /user/api/v1/visitor
Body: {"imei":"<device-id>"}
```

Live check (Dec 23 2026): this path returns HTTP 404 from downstream
(`{"status":404,"error":"Not Found","path":"/api/v1/visitor"}`) with the
filtered signature. It is in the 3.36.1 endpoint list but the live service
does not serve it. With the non-filtered signature it gives `argument error`.

## 14. Tourist login [V]

This is the working guest login for 3.36.1. It needs no token.

```
POST https://gw.sandboxol.com/user/api/v3/account/tourist/login?appType=android
```

- Signature: filtered, so `X-Sign = signStr`.
- Body: none, or `{}`. The server also accepted query `touristId=<id>` and a
  JSON body with `touristId`, but neither is needed. All of them returned the
  same account for this device.
- Headers: the common headers from section 4 (including `language: en_US`),
  with `Access-Token: ` empty.
- The response is the same envelope as auth-token. `data.userId` is the
  account id and `data.accessToken` is the JWT. Response (cut):

```json
{"code":1,"message":"SUCCESS","data":{"userId":5959118830,"accessToken":"eyJhbGciOiJIUzI1NiJ9...","clientIp":"147.135.105.108","country":"US","region":"SG","isNewUser":0,"registerTime":1721170540,"deviceRegisterTime":1721170540,...}}
```

Each call mints a new `accessToken` and invalidates the older one. Use the
newest token, and send its `userId` in the `userId` header.

## 15. How to replicate a valid request (checklist)

1. Get a fresh JWT with `/user/api/v3/account/tourist/login?appType=android`
   (section 14). If you need a specific existing account, use auth-token
   (section 9) when it accepts mints. Use the token immediately, because a new
   login invalidates the old one.
2. Get the device fields: Android SSAID, `bm_ddh_id`, AAID.
3. Compute `X-Time` (server-aligned seconds) and a fresh `X-Nonce` UUID.
4. Build `parseParams` per section 6 step 2.
5. `signStr = MD5(apiKey + urlPath + nonce + time + decodeUnicode(parseParams) + secret)`.
6. If the URL is filtered (section 8): `X-Sign = signStr`. Else `X-Sign = MD5(signStr + androidId)`.
7. If you have an internal access token: `wireToken = AES-ECB(first 16 hex chars of MD5(secret), (token+nonce) XOR 0x73 + PKCS7)` base64; set `Access-Token = wireToken`. Else leave it empty.
8. Add all common headers from section 4.
9. For auth-token: build the `q` param by RSA-encrypting `userId\nandroidId\nnonce`
   with the public key, base64, and percent-encode.
10. Send over HTTPS to `gw.sandboxol.com`.

## 16b. Probe script [V]

`scripts/probe_live.py` is a complete runnable version of the earlier probe:
it gets a fresh JWT from tourist login (section 14), adds the device and
`language` headers, signs GET query and JSON bodies per the Java parser, and
calls game endpoints from the 3.36.1 list (`docs/ENDPOINTS_3.36.1.txt`). It
uses `pycryptodome`. `scripts/probe_auth.py` tries visitor, tourist and other
auth endpoints.

### Automatic client: `scripts/bmg_client.py` [V]

This is the general client that fills headers and bodies, signs the request
and validates it against the 3.36.1 Retrofit signatures.

- `scripts/bmg_endpoints.json` — 934 endpoint signatures (933 extracted from
  the 3.36.1 dex, plus the manual `pc-engine/check-update` entry) with
  method, path, query/path/header/body params and types.
- `scripts/bmg_path_set.py` — the 146 paths from `SignConfig.PATH_SET`,
  `FILTER_URLS`, `NO_TOKEN_PATHS` and `LIVE_NON_FILTERED`.
- `scripts/bmg_client.py` — CLI and library:
  - `python3 scripts/bmg_client.py login` mints a tourist JWT and saves it
    to `scratchpad/bmg_session.json`.
  - `python3 scripts/bmg_client.py request GET /game/api/v1/games` builds,
    validates and sends a signed request. It auto-fills device headers,
    `language`, `ram`, common query defaults (`pageNo`, `pageSize`, ...),
    `X-ApiKey`, `X-Nonce`, `X-Time`, `X-Sign`, `X-UrlPath`, wire
    `Access-Token`, and userId. It mints a tourist token automatically when
    no session exists, and re-mints once on a session error.
  - `--param k=v` (repeatable, also fills `{path}` placeholders), `--query`
    for a raw query, `--body` JSON or `@file`, `--header k:v`, `--no-auth`,
    `--sign-mode auto|plain|md5`, `--show`, `--output`, `--force`.
  - `-v` logs request/signing steps to stderr; `-vv` adds request and response
    headers, `parseParams` and body previews. Tokens are redacted in logs.
  - `--timeout N`, `--retries N` (default 2), `--retry-all`. GET/HEAD retry on
    network errors and HTTP 429/502/503/504. Other methods retry only with
    `--retry-all`.
  - Failures return a message, a hint, and an exit code: `0` OK, `1` local or
    unexpected error, `2` validation/usage error, `3` network error, `4` auth
    error, `5` API/HTTP error. Responses are diagnosed (401/400/code 100003,
    code 3/4/6/2002, 404, 429, 5xx). A corrupt or expired token is refreshed
    once; validation ignores a corrupt session file.
  - `python3 scripts/bmg_client.py validate ...` checks the request against
    the APK signature without sending it (exit 2 on validation errors).
  - `python3 scripts/bmg_client.py probe` runs the 28 verified endpoints
    above and writes full responses to `scratchpad/probe_results.json`. It
    keeps going after a failed endpoint and exits 5 if any endpoint fails.
  - `python3 scripts/bmg_client.py endpoints 'check-update'` searches the
    extracted endpoint list and prints param names and types.

Live check (Dec 23 2026): `probe` returned HTTP 200 on all 28 endpoints;
`request GET /game/api/v1/gameroom/map/list` and
`request GET /game/api/v2/games/app-engine/check-update` returned valid data
with auto-filled params; `validate POST /user/api/v1/visitor --body ...`
reported `validation: OK (signStr (filtered))`.

`parseParams` URL decoding uses Java `URLDecoder` rules, so `+` becomes a
space and `%2B` becomes a literal `+` (Python `unquote_plus`).

### Version note

The local mock (`localapi-server/`) and some earlier notes use routes from
other app versions. In particular `/game/api/v1/game/revision/list/recommend`,
`/game/api/v2/games/recommendation`, `/game/api/v1/app/auth-token` and
`/user/api/v1/app/auth-token` are **legacy aliases**. They are not in the
3.36.1 list. For 3.36.1 use `/user/api/v5/account/auth-token` and the 3.36.1
game paths above.

## 16. Reference implementation

`scripts/sign_mock.py` reproduces the signing algorithm in Python
(requires `pycryptodome`). `docs/SIGNING.md` has the full algorithm write-up.

## 17. Notes

- Retail base URLs and exact server IPs are not in the inspected APK.
- The signing algorithm requires the APK's package signature bytes for
  `pkSign`/`pkName` at runtime; for mocking, use the constants above.
- All claims about hosts and endpoints are **[R]** unless marked **[V]**.
- Captured traffic is from app version 3.36.1 (version code 5821).
