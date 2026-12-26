# Blockman GO server communication — complete reference

This is the consolidated guide to how the Blockman GO mobile client (app version
**3.36.1**, version code **5821**) talks to its servers. It merges the reverse
engineering, captured traffic, and live probes recorded in this workspace.
It also fills known gaps and adds reference tables that are useful in practice,
such as the game-id table.

Evidence grades used throughout:

- **[V]** — verified. Seen in captured traffic, a live response, or a file in
  this workspace.
- **[R]** — reported or read from decompiled code, but not confirmed live.
- **[I]** — inference.

Related files:

- `docs/ENDPOINTS_3.36.1.txt` — 844 unique paths extracted from the 3.36.1 APK.
- `scripts/bmg_endpoints.json` — 934 endpoint signatures (method + path) from
  the 3.36.1 dex Retrofit annotations.
- `scripts/bmg_path_set.py` — `PATH_SET` (146 paths), `FILTER_URLS`,
  `NO_TOKEN_PATHS`, `LIVE_NON_FILTERED`.
- `docs/SIGNING.md` — the signing algorithm write-up.
- `BMGOSERV.md` — earlier working notes (kept).
- `docs/GAMESERVER.md`, `docs/PROTOCOL.md` — the in-game (UDP) channel.
- `scripts/bmg_client.py` — working Python client that signs and validates calls.
- `scripts/probe_hosts.py` — reachability probe for the other hosts.

---

## 1. Big picture: what the client talks to

The game uses **three separate network paths** plus housekeeping hosts.

| Path | Transport | Purpose |
|---|---|---|
| **Main HTTP API** | HTTPS to `gw.sandboxol.com` | Login, account, profile, shop, friends, minigame catalog, rooms, config, resource updates. Every request is signed. |
| **Minigame game server** | RakNet over **UDP** on port **19130** or **19131** | The playable world: blocks, entities, gameplay packets. Not the HTTP API. |
| **Analytics (DI)** | HTTP/HTTPS to `di.sandboxol.com` | Event and telemetry upload with its own `x-di-*` headers. |

The client picks the API base URL at startup with `setBaseUrl` /
`setBackupBaseUrl`. On failure, `BaseUrlInterceptor` retries against the backup.
The production gateway is `https://gw.sandboxol.com` (behind Tencent EdgeOne).

---

## 2. Host map and reachability

Hosts found in the 3.36.1 APK, with the live probe result from
`scratchpad/host_probe_results.json` (Dec 2026) **[V]**:

| Host | Used for | Live probe |
|---|---|---|
| `gw.sandboxol.com` | Main signed HTTP API gateway | Works (signed calls succeed) |
| `di.sandboxol.com` | Analytics + server time | `GET /api/server-time` → `200 {"code":1,"data":<ms>}` |
| `bstaticgs.sandboxol.com` | CDN / file upload + game resources | `/files/upload/` → 200 (directory listing) |
| `wstaticgs.sandboxol.com` | CDN mirror (seen in check-update CDN lists) | [V] in CDN response |
| `txstaticgs.sandboxol.com` | CDN mirror (only appears in check-update CDN lists) | [V] in CDN response |
| `staticgs.sandboxol.com` | Static game images, maps, icons | Holds game covers, maps, icons |
| `static.sandboxol.com` | Static assets (avatars, images) | `/sandbox/avatar/male.png` → 200 |
| `static.sandboxol.cn` | Static assets | Map HEAD → 403; avatar URLs seen in API data |
| `test-staticgs.sandboxol.com` | Test CDN | Not probed |
| `gwbyte.sandboxol.com` | Unknown (Byte-style gateway; root is JSON 404) | Route not found at `/`; no known paths |
| `crashreport.sandboxol.com` | Crash reporting | Root is JSON 404; no known paths |
| `te-push.sandboxol.cn` | Push / message service | `/health` → 200 `OK` |
| `team.game.sandboxol.com:9921` | Game/team TCP service | TCP 9921 timed out |
| `www.blockmango.com` | Public website | 200 HTML |
| `points.blockmango.com` | Points / rewards web app (Next.js) | 200 HTML |
| `editorforum.blockmango.com` | Editor forum | DNS name does not resolve |
| `blockmango.onelink.me` | Deep links (OneLink) | Marketing host |
| `d32gv25kv9q34j.cloudfront.net` | Reported bootstrap/report base URL | [R] from third-party notes |

Notes:

- `di.sandboxol.com/api/server-time` is a **useful time source** for the
  `X-Time` header. It returns milliseconds since epoch in `data`.
- The check-update responses advertise three CDN hosts for the same file:
  `txstaticgs` (ratio 9), `wstaticgs` (ratio 1), `bstaticgs` (ratio 1). The
  `ratio` is a traffic-weight hint, and `base: false` appears on all of them. **[V]**
- The inspected APK shipped dev defaults (`192.168.1.105:8079`), so the retail
  base URL list is not a plain string in the APK. **[R]**

---

## 3. Client constants

| Item | Value |
|---|---|
| Package | `com.sandboxol.blockymods` |
| Package short name | `blockymods` |
| App version name | `3.36.1` |
| App version code | `5821` |
| API key (`X-ApiKey`) | `6aDtpIdzQdgGwrpP6HzuPA` |
| API secret | `9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s` |
| Engine version constant | `10114` (`assets/resources/Media/engineVersion.json`) |
| `md5` device header value (captured test device) | `5d0de77b0f4b93b44669f146e54b49d9` |
| `user-agent` | `okhttp/4.12.0` |

The native library (`libClothesPreview.so`) holds a map of **five**
api-key/secret pairs. Only the 4th is the retail pair:

| apiKey | secret |
|---|---|
| `uN8ATFLLk5dcOKCO_tE3OA` | `n5tclviKMDH_01Ku0OgJhCHYZIBEhhJaCuwHVWa-rSg` |
| `h0jCHbhVd9Fpkx-FGkxeRw` | `lOTB7DNdMMpdyUO-psJ5b2ivYGmU5RAy6j6bkpoMYcs` |
| `dM9XM3sxjfVI6AC77GS9rw` | `6aNQVhd8pP-Gg7_xM2PTEp92G-77tzHGnPKrwslxmAg` |
| **`6aDtpIdzQdgGwrpP6HzuPA`** | **`9EuDKGtoWAOWoQH1cRng-d5ihNN60hkGLaRiaZTk-6s`** |
| `VtmCOt10YvoAkDOh3fzpUw` | `Iro5CoAehBfdKYPKpFUy1hmfm263BNMwRhnqtJGErwc` |

Other strings found in the APK: `and.com.sandboxol.blockymods` (analytics app id),
`smoba`, `rongcloudKey: y745wfm8yg89v` (IM key returned by login).

---

## 4. Device identity and headers

### 4.1 Identity values needed for signing and auth

| Field | Source | Example |
|---|---|---|
| `bmg-device-id` / `userdeviceid` | Android SSAID (`Settings.Secure` `android_id`). If empty, a cached UUID. | `0b978b57c9bbdd7d` |
| `bmg-sign` | Shared preference `bm_ddh_id`, written by native code | `3+kNe/SX1R0IQeLktlFtGmGnBTBGa7G+Z6GrYGw3C+Q=` |
| `bmg-adid-sign` | SHA-1 of the advertising id (AAID); empty string if none | `da39a3ee5e6b4b0d3255bfef95601890afd80709` |
| `androidId` (used in `X-Sign`) | Same as `bmg-device-id` | `0b978b57c9bbdd7d` |
| `userId` | Logged-in account id | `2521167744`, tourist `5959118830` |

### 4.2 Every signed request carries these headers

Common values (names differ in case between endpoints; the server accepts the
lower-case form captured in traffic): **[V]**

| Header | Meaning |
|---|---|
| `X-ApiKey` | API key (retail above). |
| `X-Time` | Seconds since epoch, close to server time. |
| `X-Nonce` | Random UUID, new for each request. |
| `X-Sign` | See section 6. |
| `X-UrlPath` | Request path, without base URL. |
| `Access-Token` | AES-wrapped token (`wireToken`, section 7), or empty. |
| `userId` | Account id. Must match the token, else `401 code 6 permission denied!`. |
| `appVersion` / `appversion` | `5821`. |
| `appversionname` | `3.36.1`. |
| `packageName` / `packagenamefull` / `package_name_en` / `package-name` | `com.sandboxol.blockymods`. |
| `packagename` | `blockymods`. |
| `androidVersion` / `androidversion` | Android OS version, e.g. `29`. |
| `OS` / `os` | `android`. |
| `apptype` | `android`. |
| `applanguage` | e.g. `en`. |
| `userlanguage` / `language` / `userLanguage` | e.g. `en_US`. **Header**, not query. Some game endpoints return 400 without it. |
| `channel` | e.g. `sandbox`. |
| `clienttype` | `client`. |
| `env` | `prd`. |
| `region` | e.g. `SG`. |
| `uid_register_ts`, `device_register_ts` | Account / device registration time (seconds). Not always required. |
| `eventtype` | `app`. |
| `manufacturer`, `manufactor`, `brand`, `model`, `product`, `device`, `devicemodel`, `board` | Device identity. Required by auth-token; missing them gives `f: auth failed`. |
| `network`, `telecomoper`, `cpu`, `cpufrequency`, `dpi`, `screenheight`, `screenwidth`, `ram_memory`, `rom_memory`, `adid`, `apps_flyer_gaid`, `open_id`, `open_id_type`, `client_ip` | Extra device info the app sends. |
| `bmg-user-id` | Account id, for the auth-token flow. |
| `bmg-device-id`, `bmg-sign`, `bmg-adid-sign` | Device identity (above). |
| `ram` | Device RAM in MB. Sent to check-update endpoints. |
| `accept-encoding` | `gzip`. |
| `user-agent` | `okhttp/4.12.0`. |

Per-endpoint header parameters (for example `language`, `ram`) are listed in
`scripts/bmg_endpoints.json` under each endpoint's `headers` array.

---

## 5. Response envelope and error codes

All main-API responses use one JSON envelope: **[V]**

```json
{ "code": 1, "message": "SUCCESS", "data": { ... }, "other": null }
```

**Success is `code == 1`** on the live 3.36.1 gateway. Older notes and the local
mock use `code == 0`. The analytics endpoint uses `{"code":1}` too. Treat the
following as the reference:

| Response | Meaning |
|---|---|
| `200 {"code":1,...,"data":...}` | Success. |
| `200 {"code":6,"message":"f: auth failed"}` | auth-token rejected: missing device headers, wrong `q`, or wrong `bmg-user-id`. |
| `200 {"code":3,"message":"invalid params"}` | `q` did not decrypt, or androidId was empty/`0000000000000000`. |
| `200 {"code":3,"message":"can not parse input params"}` | auth-token refused by a server-side gate (see section 9.4). |
| `200 {"code":3,"message":"Authorization info required"}` | Signature OK, but `Access-Token` is empty. |
| `200 {"code":3,"message":"permission denied!"}` | Valid token, but the `userId` header does not match it. |
| `401 {"code":6,"message":"5: auth failed"}` | Signature OK, but the JWT in `Access-Token` was rejected (stale or invalid). |
| `400 {"code":100003,"message":"argument error"}` | Signature check failed, or a required gateway argument is missing. |
| `400 {"timestamp":...,"status":400,"error":"Bad Request","path":"/api/..."}` | Passed gateway auth; a downstream service wants more query params or headers. |
| `404 {"status":404,"error":"Not Found","path":"/api/..."}` | Passed gateway auth; the downstream path does not exist. |
| `405` | Wrong method for the route. |
| `200 {"code":2002,"message":"game not exist"}` | Game lookup endpoint is live but the game/engine parameter is missing or unknown. |
| `200 {"code":4,"message":"INNER ERROR"}` | Downstream service error (seen on `/game/api/v1/games/resource/version`). |

Gateway path rewriting **[V]**: the gateway strips the `/game/...` (and other
service) prefix before forwarding. The `path` in downstream errors is `/api/...`
or `/api/v1/...`. **The signature is still computed over the full original path**
(`/game/api/...`).

---

## 6. X-Sign algorithm (the main signature)

Full write-up: `docs/SIGNING.md`. Reference code: `scripts/sign_mock.py` and
`scripts/bmg_client.py`.

Definitions:

```
signStr = lowercase_hex( MD5( apiKey + urlPath + nonce + time + decodeUnicode(parseParams) + secret ) )
wireToken = base64( AES-128-ECB( ((accessToken + nonce) XOR 0x73) + PKCS#7, key = hex(MD5(secret))[:16] ) )
```

X-Sign choice:

```
if urlPath is filtered:   X-Sign = signStr
else:                     X-Sign = MD5( signStr + androidId )
```

### 6.1 parseParams

- **GET**: take the query string, split on `&`, sort keys (Java `TreeMap`),
  join repeat values for one key with `,`, join pairs with `&`, then
  URL-decode the result with Java `URLDecoder` (UTF-8). In Python this is
  `unquote_plus`: a literal `+` becomes a space, and `%2B` becomes `+`.
- **POST / PUT / DELETE**: `getSortedUrlParamsStr(url) + getSortedBodyParamsStr(body)`.
  For a JSON object or array body: parse, sort map keys, re-serialize as compact
  JSON (no spaces). Only `application/json` bodies are read; other content
  types give an empty string. Non-JSON bodies are used as-is.
- Other methods: empty string.

`decodeUnicode` replaces `\\uXXXX` (4 hex digits) with the character.

### 6.2 Filtered paths

Filtered paths use `X-Sign = signStr` (no `+ androidId`). The filter is:

- exact match against `SignConfig.PATH_SET` (146 paths, in
  `scripts/bmg_path_set.py`), plus
- prefix match on `/config/files/` and `/config/ml/files/`.

Key filtered paths:

- `/user/api/v5/account/auth-token`
- `/user/api/v3/account/tourist/login`
- `/user/api/v2/users/verify/user/security/settings`
- `/user/api/v1/visitor` (route exists in list, dead on live server)
- `/user/api/v1/account/tp/login`
- `/user/api/v1/account/pkg/grant-login`
- `/game/api/v2/games/preview/common/check-update`
- `/game/api/v1/games/so-resource/upgrade`
- `/config/files/...`, `/config/ml/files/...`
- `/api/data/app/events` (analytics pass-through; no signing)

**Live override [V]**: the 3.36.1 `PATH_SET` contains
`/game/api/v2/games/pc-engine/check-update`, but the live server rejects the
filtered form for it and requires `X-Sign = MD5(signStr + androidId)`. This is
recorded in `LIVE_NON_FILTERED` in `scripts/bmg_path_set.py`.
`/game/api/v2/games/app-engine/check-update` is **not** filtered either.
The client also forces an empty `Access-Token` for
`preview/common/check-update`, but the live endpoint works with or without one.

### 6.3 Verification status [V]

- `signStr` matches the captured `X-Sign` for auth-token and security-settings
  (both filtered).
- Non-filtered: live `GET /game/api/v1/games` succeeds with
  `MD5(signStr + androidId)` and fails with a wrong `androidId` or random sign
  (`400 code 100003 argument error`).
- Correct signature with no `Access-Token` gives
  `200 code 3 Authorization info required`.
- `wireToken` with the same nonce as `X-Nonce` is accepted by game endpoints
  when the JWT is fresh.

---

## 7. Access-Token (wire token)

The `Access-Token` header is **not** the JWT. It is a base64 AES ciphertext that
wraps the internal token and the nonce:

1. `key = first 16 ASCII characters of lowercase_hex(MD5(secret))`.
2. `plain = (accessToken + nonce)`, each byte XOR `0x73`.
3. Add PKCS#7 padding to a 16-byte multiple.
4. AES-128-ECB encrypt with `key`.
5. `wireToken = standard_base64(cipher)` (with `=` padding).

The `nonce` must be the **same** value as `X-Nonce`. The response's
`data.accessToken` is a separate **JWT** (HS256) used as the internal token in
step 2. Decoded JWT fields seen in a capture: `jti` = userId, `iat`, `sub`,
`iss: "Sandbox-Security-Basic"`, `exp` = iat + 14 days. **[V]**

Token lifecycle: each new login mints a new JWT and **invalidates the older
one** for that account/device. Use the newest token in the same run.

---

## 8. Auth flows

### 8.1 Tourist login (the working guest login) [V]

```
POST https://gw.sandboxol.com/user/api/v3/account/tourist/login?appType=android
Body: none or {}
Signature: filtered (X-Sign = signStr)
Access-Token: empty
```

The server also accepted `touristId=<id>` in query or JSON body. Neither is
needed. The response is the same envelope as auth-token:

```json
{"code":1,"message":"SUCCESS","data":{
  "userId":5959118830,
  "accessToken":"eyJhbGciOiJIUzI1NiJ9...",
  "clientIp":"...","country":"US","region":"SG",
  "isNewUser":0,"registerTime":1721170540,"deviceRegisterTime":1721170540,
  "needSetPwdFlag":false,"isCreatedNewAccount":false,
  "rongcloudKey":"y745wfm8yg89v",
  "engineResUrl":"http://bstaticgs.sandboxol.com/files/upload/",
  "engine4ResUrl":"http://bstaticgs.sandboxol.com"
}}
```

Use `data.userId` in the `userId` header with `data.accessToken`. One device
gets one stable tourist account (`5959118830` for the test device). Every call
mints a new token.

### 8.2 auth-token (mint a token for a known userId) [V]

```
GET https://gw.sandboxol.com/user/api/v5/account/auth-token?q=<RSA-encrypted>
Headers: common headers + bmg-user-id, bmg-device-id, bmg-sign, bmg-adid-sign
Signature: filtered
```

`q` is:

```
base64( RSA-PKCS#1-v1.5-encrypt( "<userId>\n<androidId>\n<nonce>" ) )
```

then percent-encoded into the URL. Public key:

```
MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCLzlsA+3wXCAph80r/xs1bWhVrsJSOQmSBTA0GaBpVIzXqFBaibDmYA3WJDM9rcQ7KpYSyrJ02iFlsN43RnizrHfS+xPtdwuxBQ2Clow5cYPZucqQYL9HIlbBLoighH2eGQqGlVadL7r384iKTz9mmckSUa8hhJzS+WwUAqVO3DwIDAQAB
```

Rules:

- The `androidId` inside `q` must equal `bmg-device-id`.
- The `nonce` inside `q` must equal `X-Nonce`.
- Send the device identity headers `manufacturer`, `manufactor`, `brand`,
  `model`, `product`, `device`, `devicemodel`, `board`. Without them the server
  returns `code 6 f: auth failed`.
- Success response: same `User` object as tourist login + `accessToken`,
  `nickName`, `sex`, `realNameStatus`, `country`, `region`, `registerTime`,
  `deviceRegisterTime`, `isNewDeviceNewUser`, `isNewUser`.

### 8.3 Visitor login (dead) [V]

```
POST /user/api/v1/visitor
Body: {"imei":"<device-id>"}
```

It is in the 3.36.1 endpoint list and is filtered, but live it returns
downstream 404 (`path: /api/v1/visitor`). Do not use it.

### 8.4 auth-token gate (open gap) [V]

During the Dec 2026 probe window, every auth-token call from the test host
started to return `200 {"code":3,"message":"can not parse input params"}`. It
did so for a valid `q` + all headers, a valid `q` without device headers,
`q=abc`, and no `q` at all. At first the endpoint minted tokens and returned
`code 1`. The change looks like a server-side quota or risk-control gate on the
endpoint/host, not a bad `q` or signature. The reliable token source is
tourist login (8.1). Re-test auth-token before relying on it.

### 8.5 Other auth routes seen in the 3.36.1 list [R]

`/user/api/v4/account/login`, `/user/api/v3/login`, `/user/api/v2/login`,
`/user/api/v3/register`, `/user/api/v4/account/register`, `/user/api/v1/login/encrypt`,
`/user/api/v1/account/tp/login`, `/user/api/v1/account/pkg/grant-login`,
`/user/api/v1/xiao/mi/login`, `/user/api/v1/hua/wei/login`,
`/user/api/v1/temporary/login`, `/user/api/v1/temporary/register`,
`/user/api/v1/account/email/login`. Their request bodies were not captured.

---

## 9. Signing and request checklist (to copy a valid call)

1. Get a fresh JWT: `POST /user/api/v3/account/tourist/login?appType=android`
   (or auth-token if it accepts mints). Use it immediately.
2. Prepare device fields (`bmg-device-id`, `bmg-sign`, `bmg-adid-sign`) and the
   common headers.
3. Pick `X-Time` (server time, seconds) and a new `X-Nonce` UUID.
4. Build `parseParams` per section 6.1.
5. `signStr = MD5(apiKey + urlPath + nonce + time + decodeUnicode(parseParams) + secret)`.
6. If filtered: `X-Sign = signStr`; else `X-Sign = MD5(signStr + androidId)`.
7. `Access-Token = base64(AES-128-ECB(((jwt + nonce) XOR 0x73) + PKCS7, key))`,
   or empty.
8. Add all headers (including `language: en_US`, `userId` matching the token).
9. For POST/PUT/DELETE, put the JSON body and sign URL params + sorted body.
10. Send to `https://gw.sandboxol.com`.

The client `scripts/bmg_client.py` does all of this automatically and validates
each request against the 934 endpoint signatures:

```bash
python3 scripts/bmg_client.py login
python3 scripts/bmg_client.py request GET /game/api/v1/games --param pageNo=1 --param pageSize=20
python3 scripts/bmg_client.py validate GET /game/api/v1/app/categories
python3 scripts/bmg_client.py probe
python3 scripts/bmg_client.py endpoints "map"
```

Exit codes: `0` OK, `1` local error, `2` usage/validation, `3` network, `4` auth,
`5` API/HTTP.

---

## 10. Endpoint catalogue

### 10.1 Size and shape

- **844 unique paths** in `docs/ENDPOINTS_3.36.1.txt` (3.36.1 APK).
- **934 endpoint signatures** (method + path + query/header/body params) in
  `scripts/bmg_endpoints.json` (933 from the dex, plus the manual
  `pc-engine/check-update` entry).
- Retrofit interfaces live in `com/sandboxol/.../web/`:
  `IUserApi`, `IGameApi`, `IHomeApi`, `IBackpackApi`, `ICurrencyApi`,
  `IEmailApi`, `IFixedApi`, `IModelApi`, `IScrapApi`, `ITransApi`, `IVipApi`,
  `IAnniversaryApi`, `IDressSaleApi`, `INewFriendApi`, `ILoginTempApi`,
  `ITribeApi`, `IFriendPublicApi`, `IDecorationApi`, `IShopApi`, etc.

Path families in the 3.36.1 list (useful to find related routes):

| Prefix | Area |
|---|---|
| `/user/api/...` | Account, login, profile, security, region, devices |
| `/game/api/...` | Catalog, rooms, game auth, resources, check-update |
| `/activity/api/...` | Events, tasks, passes, draws, rewards |
| `/clan/api/...`, `/friend/api/...` | Tribes/clans and friends |
| `/pay/api/...`, `/shop/api/...` | Payments, shop, subscriptions |
| `/msg/api/...` | Chat, IM, conversations, groups |
| `/mailbox/api/...` | Mail and attachments |
| `/decoration/api/...` | Character items and outfits |
| `/ranking/api/...`, `/datareport/api/...` | Ranks and reporting |
| `/config/files/...` | JSON config files (filtered) |
| `/editorproxy/...` | UGC editor / community content |
| `/geoinfo/api/...`, `/version`, `/gecko/server/v3/package` | Geo, version, hot update |

### 10.2 Verified live game endpoints (28, all HTTP 200) [V]

All use `MD5+device` signing unless marked "filtered". All sent the common
headers including `language: en_US`. Responses are in
`scratchpad/probe_results.json`; full bodies in the client's `probe` output.

| Method and path | Query | Result |
|---|---|---|
| `GET /game/api/v1/games` | `pageNo=1&pageSize=20&language=en` | `code 1 SUCCESS`; page `totalSize 1862`, `totalPage 94`. Also works with `typeId=0&order=online`. |
| `GET /game/api/v3/games` | same | `code 1 SUCCESS`; same page shape. |
| `GET /game/api/v1/game-list/homepage/hot` | none | `code 1 OK`; `totalSize 63`. |
| `GET /game/api/v2/game-list/homepage/recommend` | none | `code 1 OK`; array of cards (first `g1046` Bed Wars). |
| `GET /game/api/v1/category/list/by/language` | none | `code 1 SUCCESS`; 8 categories `{typeId, typeName, iconUrl}`. |
| `GET /game/api/v1/game-list/category/list` | none | `code 1 OK`; 9 categories `{id, name, subCategoryList}`. |
| `GET /game/api/v1/game-list/by/category` | `typeId=0&pageNo=1&pageSize=20&language=en` | `code 1 OK`; `totalSize 1296`. |
| `GET /game/api/v1/game/info/search` | `keyword=bed&pageNo=1&pageSize=10&language=en` | `code 1 SUCCESS`; `totalSize 157`. Includes UGC ids like `g2117733g`. |
| `GET /game/api/v2/game/revision/list/by/condition` | none | `code 1 SUCCESS`; `{typeId, tagId, pageInfo}`. |
| `GET /game/api/v2/game/revision/all/list/by/condition` | none | `code 1 SUCCESS`; array of sections. |
| `GET /game/api/v2/game/revision/all/list/by/condition/combine` | none | `code 1 OK`; same sections. |
| `GET /game/api/v1/bghall/game-entrance/ui-config` | none | `code 1 OK`; `{enable, refresh intervals, theme}`. |
| `GET /game/api/v1/games/all/open/party` | none | `code 1 SUCCESS`; array `{gameId, gameName, isNewEngine, onlineNumber, picUrl, gameDetail}`. |
| `GET /game/api/v1/games/engine` | none | `code 2002 "game not exist"` — needs a game/engine parameter. |
| `GET /game/api/v1/ping/server/list` | none | `code 1`; array `{region, clan, url}` (9 rows, all `http://<ip>:9914`). |
| `GET /game/api/v1/vip-privilege-game/vip-game-list` | none | `code 1 OK`; `totalSize 20`. |
| `GET /game/api/v1/vip-privilege-game/svip-game-list` | none | `code 1 OK`; `totalSize 20`. |
| `GET /game/api/v1/gameroom/recent/created` | `pageNo=1&pageSize=10` | `code 1 OK`; empty page for a fresh user. |
| `GET /game/api/v1/gameroom/recent/played` | `pageNo=1&pageSize=10` | `code 1 OK`; `{onlineRooms, offlineRooms}`. |
| `GET /game/api/v1/app/categories` | `language=en` | `code 1`; 6 tag groups. |
| `GET /game/api/v1/game/praise/online/info` | `gameIds=g1046,g1048` | `code 1`; map id → `{praiseNumber, onlineNumber}`. |
| `GET /game/api/v1/games/resource/version` | `ver=1&platform=armeabi-v7a` | `code 4 INNER ERROR`. Params accepted; live service errors for every `ver` tested. |
| `GET /game/api/v1/games/engine4/check-update` | `engineVersion=10114&gameType=g1046` | `code 1`; `ENGINE_COMMON_V4`, `needUpdate:false`. |
| `GET /game/api/v2/games/preview/common/check-update` | `engineVersion=10114&commonResVersion=0&compressType=0` | `code 1`; `ENGINE_COMMON_V1` `resVersion 41427002`, zip URL, CDNs. **Filtered.** |
| `GET /game/api/v2/games/app-engine/check-update` | `engineVersion=10114&commonResVersion=0&gameResVersion=0&gameType=g1046&engineType=v1` | `code 1`; `v1` gives common; `v2` gives common + GAME. |
| `GET /game/api/v2/games/pc-engine/check-update` | same | `v1` common; `v4` → `[]`. **Non-filtered (live override).** |
| `GET /game/api/v1/gameroom/map/list` | `mode=CREATE&limit=10&evList=10114&evList=20039&evList=30024` | `code 1 OK`; map array with `mapAddr`, `iconUrl`, `engineType`, `userNumOptions`. |
| `GET /game/api/v4/gameroom/map/list` | same + `includeArchive=true` | `code 1 OK`; same map list. |

### 10.3 Parameters for the resource endpoints [V]

From the 3.36.1 Retrofit annotations (`scripts/bmg_endpoints.json`):

| Endpoint | Query params (type) | Header params | X-Sign |
|---|---|---|---|
| `GET /game/api/v1/games/resource/version` | `ver` (int), `platform` (String, e.g. `armeabi-v7a`) | none | MD5+device |
| `GET /game/api/v1/games/engine4/check-update` | `engineVersion` (long), `gameType` (String) | none | MD5+device |
| `GET /game/api/v2/games/preview/common/check-update` | `engineVersion` (long), `commonResVersion` (long), `compressType` (int) | none | `signStr` (filtered) |
| `GET /game/api/v2/games/app-engine/check-update` | `engineVersion`, `commonResVersion`, `gameResVersion` (long), `gameType` (String), `engineType` (String) | `language`, `ram` (int) | MD5+device |
| `GET /game/api/v2/games/pc-engine/check-update` | same as app-engine | `language`, `ram` (int) | MD5+device (live) |
| `GET /game/api/v1/gameroom/map/list` | `mode` (`CREATE`), `limit` (int), `evList` (repeated long) | none | MD5+device |
| `GET /game/api/v4/gameroom/map/list` | same + `includeArchive` (boolean) | none | MD5+device |

Behavior notes:

- `engineType` is a **String** (`v1`, `v2`, `v4`), not an int. Other values give
  HTTP 400.
- `evList` is repeated query params (`evList=10114&evList=20039&...`). Missing
  or empty `evList` or wrong `mode` gives HTTP 400.
- `app-engine` with `engineType=v2`, `gameType=g1046` returns `ENGINE_COMMON_V1`
  plus `GAME` (`resVersion 41427003`, 77,085,515 bytes, 2974 files, hash
  `41a76e4a71292bc4e31c7a0a6d357fce`).
- `gameType` empty with `engineType=v1` gives
  `200 {"code":3,"message":"gameType can not be empty for game resource","data":[]}`.
- `compressType` (0 or 1) reorders/changes the CDN list base in the preview
  response.

### 10.4 Dead, missing, or legacy routes [V]

Passed gateway auth but 404 downstream: `/game/api/v1/game`,
`/game/api/v1/games/config/app`, `/game/api/v1/games/mode/config/app`,
`/game/api/v1/games/update/tip/info/app`. `GET /game/api/v1/room/password/clear`
gave 405 (not a GET route).

`/game/api/v1/games/so-resource/upgrade` with the filtered signature reaches
downstream HTTP 400 `Bad Request` (params unknown). With MD5+device signature
it fails gateway auth (`code 100003`).

Guessed paths that do not exist: `/game/api/v2/games/list`,
`/game/api/v1/games/list`, `/game/api/v2/games/map/list`,
`/game/api/v2/games/engine/list`. The list endpoint is `/game/api/v1/games`.

Legacy routes still accepted by the live server but **not** called by 3.36.1:
`/game/api/v1/game/revision/list/recommend`,
`/game/api/v2/games/recommendation`, `/user/api/v1/app/auth-token`. Do not use
them as the 3.36.1 reference.

---

## 11. Asset delivery (check-update, maps, CDN)

The client learns which resource zips to download from the check-update
endpoints. Response item shape:

```json
{
  "resVersion": 41427002,
  "resourceType": "ENGINE_COMMON_V1",
  "needUpdate": true,
  "updates": [{
    "url": "http://txstaticgs.sandboxol.com/sandbox/games/app-game-engine-resources/common/v1/0-41427002_common.1796912378180.zip",
    "hash": "924e773cd9311ae6069a4c493b4de885",
    "fileCount": 1320,
    "fileSize": 7056470,
    "cdns": [
      {"cdnId":"2","cdnUrl":"txstaticgs.sandboxol.com","ratio":9,"base":false},
      {"cdnId":"3","cdnUrl":"wstaticgs.sandboxol.com","ratio":1,"base":false},
      {"cdnId":"4","cdnUrl":"bstaticgs.sandboxol.com","ratio":1,"base":false}
    ]
  }]
}
```

Resource types seen: `ENGINE_COMMON_V1/V2/V3/V4`, `GAME`.
`engineType=v1` → common only; `v2`/`v3` → common + GAME; `v4` → `[]`
(V4 uses `/game/api/v1/games/engine4/check-update`). `pc-engine/check-update`
returns the same common + GAME URLs as `app-engine` for the same version.
Game zip URL pattern:
`http://<cdn>/sandbox/games/app-game-engine-resources/<ts>_<gameType>.<ts>.zip`.
Common zip URL pattern:
`http://<cdn>/sandbox/games/app-game-engine-resources/common/v1/0-<resVersion>_common.<ts>.zip`.

### 11.1 Engine common packages live (Dec 2026) [V]

`app-engine/check-update` with `gameType=g1046` returns a common package only
for the engine versions the server still maps. Probe results are in
`scratchpad/engine_probe_results.json`.

| Engine type | Versions with a common package |
|---|---|
| `v1` | `10111`–`10114` exact packages (1.9–7.1 MB zip); `10115`+ falls back to a 0.97 MB `10115` common package |
| `v2` | `20052`–`20084` range (not every value): `20052`, `20053`, `20056`, `20058`, `20060`–`20084` (e.g. `20074` 67 MB, `20084` 0.97 MB); `20090`+ clamps to latest `20084` |
| `v3` | `30022`–`30040` exact packages (34–82 MB); `30041`+ clamps to latest `30040` (51.8 MB) |
| `v4` (engine4 endpoint) | `40029`–`40040` exact `.mod` packages (6.8–7.9 MB) |

Old `1xxxx` engine versions (`10039`, `10068`, `10082`, `10096`, and the
other `100xx` values in game metadata) return no common package; the preview
common endpoint returns `code 11 "preview common engine configuration not found"`
for them. `20042`, `20077`, and most old `2xxxx`/`3xxxx` values return
`needUpdate:false` with no update, or no `ENGINE_COMMON` item at all. Game
metadata uses many more engine versions than the server serves common packages
for.

Old engine payloads are inside old APKs. The extractor
`scripts/extract_apk_engine.py` reads `assets/resources*/Media/engineVersion.json`,
`res.version`, and `lib/*/libBlockMan*.so` over HTTP Range without downloading
the whole APK, and can dump the full resource tree after one APK download.
Verified old-APK mappings:

| App APK | engine1 (v1) | engine2 (v2) | engine3 (v3) |
|---|---|---|---|
| 1.24.4 (`docs/APK.md`) | `10068` | `20042` | `30001` |
| 1.26.2 | `10069` | `20044` | `30001` |
| 2.9.2 | `10079` | `20052` | `30023` |
| 2.11.2 | `10082` | `20058` | `30029` |
| 2.14.3 | `10084` | `20062` | `30030` |
| 2.16.5 / 2.16.8 | `10086` | `20063` | `30032` |
| 2.22.3 | `10090` | `20072` | `30036` |
| 2.23.6 | `10090` | `20073` | `30037` |
| 2.24.1 | `10090` | `20074` | `30038` |
| 2.26.3 | `10093` | `20077` | none |
| 2.33.1 | `10093` | `20079` | none |
| 2.38.2 | `10096` (res `4.2294.0.8`) | `20081` | none |
| 2.42.1 | `10098` (`4.2300.0.9`) | `20081` | none |
| 2.43.3 | `10098` | `20082` | none |
| 2.47.1 | `10099` | `20083` | `libBlockManv4.so` |
| 3.36.1 | `10114` | `20084` | `40040` |

Collector: use `--sources engines --engine-platforms android --engine-versions ...`.
The default 50M file limit skips the largest zips; raise it with `--max-file-size`.
Inspected backend common packages (10114 and 10115) contain engine resources and
packed script containers (`sandboxol`, `res.pack`), not C++ engine source. See
`docs/ENGINE_CODE.md` for the public engine source trees and their Android support.
For old engines, use `scripts/extract_apk_engine.py --apk <APK or URL> --list`,
then extract with `--engine <version> --parts metadata,libs` (Range) or
`--parts all` (downloads the APK once, then extracts resources and libs).

Other asset URL shapes seen in API data **[V]**:

- Game cover: `http://staticgs.sandboxol.com/sandbox/games/images/<gameId>/<file>`
- UGC game cover: `http://staticgs.sandboxol.com/editorfile/editor/image/<hash>/<file>`
- Static avatar: `http://static.sandboxol.com/sandbox/avatar/male.png`
- Maps (from `gameroom/map/list`):
  `http://staticgs.sandboxol.com/sandbox/games/maps/<md5>.zip`
- Upload base (from login): `http://bstaticgs.sandboxol.com/files/upload/`
- Engine4 base: `http://bstaticgs.sandboxol.com`
- Older map path seen in APK/older notes: `http://static.sandboxol.cn/games/maps/<...>.zip`

Observed file hashes in check-update (Dec 2026): common
`924e773cd9311ae6069a4c493b4de885` (7,056,470 bytes), Bed Wars `GAME`
`41a76e4a71292bc4e31c7a0a6d357fce` (77,085,515 bytes), Jailbreak `g1014` zip
`0429a9d7e1278f39826170a04852ba0e` (11,667,540 bytes, 295 files in the update
response). One map zip downloaded and verified: `3ccbff28a4670813146893ebc73aec97.zip`
(488 KB) — the generic CREATE-mode "Random" and "Flat world" maps.

---

## 12. Analytics endpoint (di.sandboxol.com) and server time [V]

### 12.1 Events

```
POST https://di.sandboxol.com/api/data/app/events HTTP/1.1
x-di-timestamp: 1798026052728
x-di-appid: and.com.sandboxol.blockymods
x-di-sign: 055a67df533331825b85418008cef83ed9a63dd5
Content-Type: application/json; charset=utf-8
User-Agent: okhttp/4.12.0
```

- `x-di-timestamp` — milliseconds since epoch (13 digits).
- `x-di-appid` — `and.com.sandboxol.blockymods`.
- `x-di-sign` — 40 hex characters, looks like SHA-1. **Algorithm not yet
  reverse-engineered** (it is separate from `X-Sign`).
- Body: JSON **array** of event objects. Each has at least `env`,
  `os_platform`, `app_type`, `package_name`, `app_version`, `version_code`,
  `country`, `device_id`.
- Response: `200 {"code":1}` (success).
- Response headers include `X-Ratelimit-Limit: 2000`,
  `X-Ratelimit-Remaining`, `X-Ratelimit-Reset`, `EO-LOG-UUID`, `Server:
  TencentEdgeOne`.

### 12.2 Server time

```
GET http://di.sandboxol.com/api/server-time   →  {"code":1,"data":1798065417619}
```

`data` is milliseconds since epoch. Good source for setting `X-Time`.

---

## 13. The minigame (game server) channel

This is a **second protocol** separate from the HTTP API. Details:
`docs/PROTOCOL.md` (packet ids and payload types) and `docs/GAMESERVER.md`
(engine source, build, config, monitor).

- Transport: **RakNet over UDP**, ports **19130** or **19131**.
- Server address comes from the game/room data (`gaddr` → host:port, or the
  `ServerIP`/`ServerPort` in `ScriptSetting.csv` for local servers).
- Packet contract from `libBlockMan.so` RTTI symbols **[V]**:
  - Client → server: `NETWORK_DEFINE::C2SPacketType`, **155 ids** (range 2–178),
    91 typed + 64 void.
  - Server → client: `NETWORK_DEFINE::S2CPacketType`, **321 ids** (range 1–359),
    241 typed + 80 void.
  - Total **476 packet ids**. Most payloads are `int`, `string`, `bool`,
    `float`, `float[3]`, `int[3]`, `long`/`short`/`byte`/`int64`, `vector<T>`,
    or a named struct.
- Engine: the 2020 **engine-10068** server source is available in full (two
  identical copies: Volkr-Learn archive and
  `christiancombine/Blockmango-2020-src`). It builds for Linux (gcc-6, CMake
  3.16, Ubuntu 14.04 Docker), not Android by default.
- Server config is passed as `argv[1]` JSON (lowercase keys: `ip`, `port`,
  `logdir`, `scriptdir`, `mapdir`, `id`, `mapid`, `name`, `monitoraddr`,
  `maxplayer`, `gtype`, `userConf`, `dbconfig`, `redisConfig`). `argc == 1`
  uses `serverConfig.json` with capitalised keys (production schema).
- The engine connects to `monitorAddr` (`RoomClient.cpp`); the monitor protocol
  uses `R2G_CONNECT_REPLY`, `R2G_USER_ATTR`, etc.
- No prebuilt arm64 server binary exists publicly (Dec 2026); the Menome APK
  runs the x86_64 server through `box64`.

---

## 14. Game-ID table

There are two different "game id" tables. They overlap but are not the same.

### 14.1 Internal game-type table (`ScriptSetting.csv` in the APK) [V]

`ScriptSetting.csv` ships in the client `Media/Scripts/` folder. It maps each
**game-type id (`gNNNN`)** to the server plugin name, map path, server port,
engine version, and a Chinese remark. It has 62 data rows. It is a developer /
local-server table (all rows `Enable=0`, `ServerIP=127.0.0.1`), so the
`ServerIP` and `EngineVersion` columns are local defaults. The stable parts are
the ids, plugin names, map folders, and remarks.

| Game ID | Group | Plugin name | Map path | Port | Engine | Remark (CN) | Meaning (EN, gloss) |
|---|---|---|---|---|---|---|---|
| g1000 | — | Sample | maps/sample | 19130 | 90900 | 模板游戏 | Template game |
| g1001 | g1001_g1030 | HungryGame | maps/g1001/m1001_1 | 19130 | 90900 | 饥饿游戏 | Hungry Games |
| g1002 | g1001_g1030 | SkyWar | maps/g1002/m1002_1 | 19130 | 90900 | 空岛战争 | SkyWars |
| g1003 | g1001_g1030 | TeamHungryGame | maps/g1003/m301 | 19130 | 90900 | 饥饿游戏（组队） | Hungry Games (team) |
| g1007 | g1001_g1030 | BowSpleef | maps/g1007/m701 | 19130 | 90900 | 掘一死战 | Bow Spleef |
| g1008 | g1001_g1030 | BedWar | maps/g1008/m1008_2 | 19130 | 90007 | 起床战争 | Bed Wars |
| g1009 | g1001_g1030 | MurderMystery | maps/g1009/m901 | 19130 | 90900 | 神秘杀手 | Murder Mystery |
| g1010 | g1001_g1030 | TNTRun | maps/g1010/m1001 | 19130 | 90900 | TNT跑酷 | TNT Run |
| g1011 | g1001_g1030 | SnowballBattle | maps/g1011/m1101 | 19130 | 90900 | 雪球大作战 | Snowball Battle |
| g1012 | g1001_g1030 | SnowBattle | maps/g1012/m1201_1 | 19130 | 90900 | 雪球百人斩 | Snow Battle |
| g1013 | g1001_g1030 | ZombieInfecting | maps/g1013/m1301 | 19130 | 90900 | 生化危机 | Zombie Infecting |
| g1014 | g1001_g1030 | JailBreak | maps/g1014/m1401 | 19130 | 90900 | 警匪大战 | Jail Break |
| g1015 | g1001_g1030 | SandDigger | maps/g1015/m1501_1 | 19130 | 90900 | 夺宝奇兵 | Sand Digger |
| g1016 | g1001_g1030 | Chicken | maps/g1016/m1601 | 19130 | 90900 | 刺激战场 | Chicken |
| g1017 | g1001_g1030 | HideAndSeek | maps/g1017/m1701 | 19130 | 90900 | 躲猫猫 | Hide and Seek |
| g1018 | g1001_g1030 | EggWar | maps/g1018/m1018_1 | 19130 | 90900 | 龙蛋战争 | Egg War |
| g1019 | g1001_g1030 | CreepyAliens | maps/g1019/m1019_1 | 19130 | 90900 | 异星入侵 | Creepy Aliens |
| g1020 | g1001_g1030 | TinyTown | maps/g1020/m1020_1 | 19130 | 90900 | 迷你小镇 | Tiny Town |
| g1021 | g1001_g1030 | Parkour | maps/g1021/m1021_1 | 19130 | 90900 | 彩虹跑酷 | Parkour |
| g1022 | g1001_g1030 | FlagWar | maps/g1022/m1022_1 | 19130 | 90900 | 夺旗大战 | Flag War |
| g1023 | g1001_g1030 | BuildBattle | maps/g1023/m1023_1 | 19130 | 90900 | 建造战争 | Build Battle |
| g1024 | g1001_g1030 | JewelKnight | maps/g1024/m1024_1 | 19130 | 90900 | 宝石骑士 | Jewel Knight |
| g1025 | g1001_g1030 | Tycoon | maps/g1025/m1025_1 | 19130 | 90900 | 我的大亨 | Tycoon |
| g1026 | g1001_g1030 | ThrowPot | maps/g1026/m1026_1 | 19130 | 90900 | 丢锅大战 | Throw Pot |
| g1027 | g1001_g1030 | SkyRoyale | maps/g1027/m1027_1 | 19130 | 90900 | 空岛乱斗 | Sky Royale |
| g1028 | g1001_g1030 | Budokai | maps/g1028/m1028_2 | 19130 | 90900 | 比武大会 | Budokai |
| g1029 | g1001_g1030 | SuperWall | maps/g1029/m1029_1 | 19130 | 90900 | 超级战墙 | Super Wall |
| g1030 | g1001_g1030 | SnowmanBattle | maps/g1030/m1030_1 | 19130 | 90900 | 保卫雪人 | Snowman Battle |
| g1031 | g1031_g1060 | Ranchers | maps/g1031/m1031_1 | 19130 | 90900 | 大农场主 | Ranchers |
| g1032 | g1031_g1060 | GunBattleHall | maps/g1032/m1032_1 | 19130 | 90900 | 枪战大厅 | Gun Battle Hall |
| g1033 | g1031_g1060 | GBStrike | maps/g1033/m1033_2 | 19130 | 90900 | Strike枪战 | GB Strike |
| g1036 | g1031_g1060 | WatchCar | maps/g1036/m1036_1 | 19130 | 90900 | 守望推车 | Watch Car |
| g1037 | g1031_g1060 | HASHall | maps/g1037/m1037_1 | 19130 | 90900 | 躲猫猫大厅 | H&S Hall |
| g1038 | g1031_g1060 | HASHidden | maps/g1038/m1038_1 | 19130 | 90900 | 躲猫猫躲藏模式 | H&S Hidden |
| g1039 | g1031_g1060 | HASChase | maps/g1039/m1039_1 | 19130 | 90900 | 躲猫猫追逐模式 | H&S Chase |
| g1041 | g1031_g1060 | BirdSimulator | maps/g1041/m1041_2 | 19130 | 90900 | 小鸟模拟器 | Bird Simulator |
| g1042 | g1031_g1060 | PixelGunHall | maps/g1042/m1042_1 | 19130 | 90900 | 像素射击大厅 | Pixel Gun Hall |
| g1043 | g1031_g1060 | PixelGunGame | maps/g1043/m1043_1 | 19130 | 90900 | 像素射击团队 | Pixel Gun team |
| g1044 | g1031_g1060 | PixelGunGame | maps/g1044/m1044_1 | 19130 | 90900 | 像素射击个人 | Pixel Gun solo |
| g1045 | g1031_g1060 | PixelGunGame | maps/g1045/m1045_1 | 19130 | 90900 | 像素射击单挑 | Pixel Gun 1v1 |
| g1046 | g1001_g1030 | BedWar | maps/g1046/m1046_2 | 19131 | 90900 | 起床大厅 | Bed Wars hall |
| g1047 | g1031_g1060 | BlockCity | maps/g1047/m1047_1 | 19130 | 90900 | 家园 | Block City (home) |
| g1048 | g1031_g1060 | SkyBlock | maps/g1048/m1048_1 | 19130 | 90900 | 空岛生存主岛 | SkyBlock main island |
| g1049 | g1031_g1060 | SkyBlockMiningArea | maps/g1049/m1049_2 | 19130 | 90900 | 空岛生存矿洞 | SkyBlock mining area |
| g1050 | g1031_g1060 | SkyBlockProduct | maps/g1050/m1050_1 | 19130 | 90900 | 空岛生存自动化坑 | SkyBlock production pit |
| g1051 | g1031_g1060 | WalkingDead | maps/g1051/m1051_1 | 19130 | 90900 | 行尸走肉 | Walking Dead |
| g1052 | g1031_g1060 | BlockFort | maps/g1052/m1052_2 | 19130 | 90900 | 方块堡垒 | Block Fort |
| g1053 | g1031_g1060 | PixelGunGame | maps/g1053/m1053_1 | 19130 | 90900 | 像素射击吃鸡 | Pixel Gun battle royale |
| g1054 | g1031_g1060 | SkyWarLuckyBlock | maps/g1054/m1054_1 | 19130 | 90900 | 幸运方块(空岛) | Lucky Block SkyWars |
| g1055 | g1031_g1060 | LiftingSimulator | maps/g1055/m1055_1 | 19130 | 90900 | 健身模拟器 | Lifting Simulator |
| g1056 | g1031_g1060 | TowerDefense | maps/g1056/m1056_1 | 19131 | 90900 | 塔防 | Tower Defense |
| g1057 | g1031_g1060 | TowerDefenseHall | maps/g1057/m1057_1 | 19130 | 90900 | 塔防大厅 | Tower Defense Hall |
| g1058 | g1031_g1060 | SkyWarLuckyBlockHall | maps/g1058/m1058_1 | 19130 | 90900 | 幸运方块(空岛)大厅 | Lucky Block SkyWars hall |
| g1060 | g1031_g1060 | LSChampionShip | maps/g1060/m1060_1 | 19130 | 90900 | 健身模拟器锦标赛 | Lifting Simulator championship |
| g1061 | g1001_g1030 | BedWar | maps/g1061/m1061_1 | 19130 | 90900 | 起床solo | Bed Wars solo |
| g1062 | g1001_g1030 | BedWar | maps/g1062/m1062_1 | 19130 | 90900 | 起床双人 | Bed Wars duo |
| g3042 | g1031_g1060 | PixelGunHall | maps/g3042/ | 19130 | 90900 | 我爱冲锋大厅 | "I Love Rush" hall |
| g3043 | g1031_g1060 | PixelGunGame | maps/g3043/ | 19130 | 90900 | 我爱冲锋团队 | "I Love Rush" team |
| g3044 | g1031_g1060 | PixelGunGame | maps/g3044/ | 19130 | 90900 | 我爱冲锋个人 | "I Love Rush" solo |
| g3045 | g1031_g1060 | PixelGunGame | maps/g3045/ | 19130 | 90900 | 我爱冲锋单挑 | "I Love Rush" 1v1 |
| g9999 | — | GameTool | maps/template | 19130 | 90900 | 模板游戏 | Template (tool) |
| g9998 | — | Template | maps/template | 19130 | 90900 | 模板游戏 | Template |

Tips from the table:

- The **live catalog id and the server game-type id are not always the same**.
  `g1046` in the catalog is **Bed Wars**, and its `groupId` is `g1008`
  (the `BedWar` plugin). `g1008` is the core BedWars server type and `g1046`
  is the lobby/hall entry. Same pattern: `g1048` Sky Block → `groupId g1048`;
  `g1014` Jail Break → plugin `JailBreak`; `g1018` Egg War → plugin `EggWar`.
- Rows with the same plugin name (for example the seven `PixelGunGame` rows)
  are different modes of one game, told apart by map path and remark.
- Only `g1046` (Bed Wars hall) and `g1056` (Tower Defense) use port **19131**;
  all others use **19130**.
- `g1008` uses engine version `90007`; all other rows use `90900`.

### 14.2 Live public catalog (from the HTTP API) [V]

The live catalog is much larger than the table: `GET /game/api/v1/games`
reports `totalSize 1862` public games, including UGC games (ids like
`g2117733g`, `g2139613g`). The same id space `gNNNN` is used. Some examples seen
in `scratchpad/probe_results.json`:

| gameId | Title | engineVersion | engineType | Notes |
|---|---|---|---|---|
| g1046 | Bed Wars | 10114 | 1 | groupId g1008; 13,185 online |
| g1048 | Sky Block | 10114 | 1 | groupId g1048; 11,716 online |
| g1014 | Jail Break | 10114 | 0 | 2,589 online |
| g1018 | Egg War | 10113 | 0 | 803 online |
| g1023 | Build Battle | 10015 | 0 | 447 online |
| g1055 | WWE School Simulator | 10114 | 0 | plugin LiftingSimulator; VIP game |
| g1058 | Lucky Block: Skywars | 10059 | 0 | groupId g1058 |
| g1149 | Egg Lord | 10114 | 1 | — |
| g2033 | Anime Fighting Simulator | 20038 | 2 | new engine |
| g2034 | BUILD AT SEA | 20039 | 0 | UGC/community |
| g2046 | Night at the school | 20056 | 2 | — |
| g2037 | Horror 1VS4 | — | — | — |
| g2052 | Free City RP | — | — | — |
| g2117733g | Bedwars trainer | 30024 | 0 | UGC (`isUgcGame: 1`) |
| g2139613g | Bed - Hard Modee | 30024 | 0 | UGC |
| g1100 | (CREATE room game type) | — | — | map list `randomAiMap` / `offi-create-001` |

Catalog fields on a game card: `gameId`, `gameTitle`, `praiseNumber`,
`gameCoverPic`, `gameCoverPicIos`, `gameTypes`, `onlineNumber`,
`visitorEnter`, `version`, `isNewEngine`, `isUgcGame`, `engineVersion`,
`publishRegion`, `pcVersion`, `isVipPrivilegeGame`, `engineType`, `isGroup`,
`groupId`, `appVersion`, `createTime`, `likeability`, `ramRequire`.

`engineVersion` and `engineType` describe which engine build the game needs
(common values: engine version `10015`, `10114`, `20038`, `20039`, `30024`;
engine type `0`, `1`, `2`). The app's own constant is `10114`.

### 14.3 Category ids [V]

`GET /game/api/v1/category/list/by/language`:

| typeId | Name |
|---|---|
| 0 | All |
| 5 | Shooters |
| 15 | Multiplayer |
| 9 | Role Playing |
| 10 | Action |
| 11 | Adventure |
| 12 | Business Sim |
| 13 | Strategy |

`GET /game/api/v1/game-list/category/list`:

| id | Name |
|---|---|
| 0 | All games |
| 1 | Latest online |
| 2 | PVP |
| 3 | Lite games |
| 8 | role play |
| 9 | Horror/thriller |
| 10 | shooting |
| 11 | UGC |
| 12 | Make friends |

`GET /game/api/v1/app/categories` returns 6 tag groups (Genre, Theme,
Mechanics, Player Number, Competitiveness, Perspective) with 33 tags in
total, ids 1–33.

### 14.4 Game-region servers [V]

`GET /game/api/v1/ping/server/list` returned (Dec 2026) `{region, clan, url}`
rows, all on port `9914`:

| region | clan | url |
|---|---|---|
| 1001 | defaultClan | http://184.72.161.182:9914 |
| 1007 | defaultClan | http://35.194.7.114:9914 |
| 8001 | defaultClan | http://128.14.221.194:9914 |
| 8002 | brClan | http://128.14.215.82:9914 |
| 8002 | defaultClan | http://148.153.170.44:9914 |
| 8004 | defaultClan | http://103.78.86.60:9914 |
| 8005 | defaultClan | http://148.153.175.237:9914 |
| 8008 | defaultClan | http://35.244.6.237:9914 |
| 8009 | defaultClan | http://148.153.93.46:9914 |

The `region` values here are ping/gateway ids, not the `region` header (which
is `SG` etc.).

---

## 15. Useful details and fixes to earlier notes

- **Success code**: use `code == 1` for the 3.36.1 live API. Earlier notes say
  `code == 0`. The local mock and some older versions use `0`.
- **`language` is a header, not a query param** for most calls. Game list
  endpoints also accept `language` in the query, but the request header is
  required.
- **Filtered vs non-filtered**: `preview/common/check-update` is filtered;
  `app-engine` and `pc-engine` are not. `so-resource/upgrade` is filtered.
  The full exact list is `PATH_SET` in `scripts/bmg_path_set.py`.
- **`engineType` is a string**, not an int, on check-update.
- **`evList` is repeated**, not comma-joined.
- **`Access-Token` is the AES wire token**, not the JWT. The JWT goes inside it.
- **`X-Nonce` = nonce inside `q` = nonce inside `wireToken`** for one request.
- **`bmg-device-id` = `userdeviceid` = `androidId`** (the SSAID). The MD5 step
  uses this exact string.
- **`androidId` in auth-token `q` must match `bmg-device-id`**.
- **`md5` header** is a device/app fingerprint value, not a signature.
- **Gateway error bodies** show the stripped path (`/api/...`), but signatures
  use the full path (`/game/api/...`).
- **Tourist login is the practical guest login.** Visitor login is dead, and
  auth-token has been gated for the test host.
- **One token per login.** A new login invalidates the old token.
- **Old docs endpoint count** (~213 endpoints, 1.24.4) is from a different app
  version. The 3.36.1 surface is 844 paths / 934 signatures.
- **`www.blockmango.com` and `points.blockmango.com`** are the public web
  presence, not the API gateway.

---

## 16. Known gaps and open questions

1. **`x-di-sign` algorithm** (analytics). 40 hex chars, probably SHA-1 over
   timestamp + appid + body + a key. Not reverse-engineered.
2. **`so-resource/upgrade` query params**. Path is filtered and live; downstream
   answers 400 `Bad Request` because params are unknown. Not in the 3.36.1
   Retrofit signatures.
3. **`/user/api/v5/account/auth-token` server gate**. Returns
   `code 3 can not parse input params` regardless of input on the test host.
4. **`/game/api/v1/games/resource/version`** returns `code 4 INNER ERROR` for all
   tested `ver` values. Possible cause: the service needs another header or is
   disabled for Android.
5. **`gwbyte.sandboxol.com` and `crashreport.sandboxol.com`** are reachable but
   no API paths were extracted from the APK beyond the base URL.
6. **`team.game.sandboxol.com:9921`** TCP timed out; its role is unknown.
7. **Secret strings are not plain text in the dex**; they live in
   `libClothesPreview.so` (and were recovered from the native map there).
8. **Game-server arm64 client**: no prebuilt arm64 server binary; the Menome APK
   uses box64 + the x86_64 engine-10068 server. See `docs/GAMESERVER.md`.
9. **Non-GET bodies** for most endpoints are not captured yet. Use
   `scripts/bmg_client.py endpoints '<filter>'` to read each signature, then
   inspect the dex if a body shape is unclear.

---

## 17. Quick file map

| File | Contents |
|---|---|
| `docs/ENDPOINTS_3.36.1.txt` | 844 unique API paths from 3.36.1 |
| `scripts/bmg_endpoints.json` | 934 full endpoint signatures (method, path, params, headers) |
| `scripts/bmg_path_set.py` | `PATH_SET` (146), `FILTER_URLS`, `NO_TOKEN_PATHS`, `LIVE_NON_FILTERED` |
| `scripts/bmg_client.py` | signing client, validator, probe runner, endpoint search |
| `scripts/sign_mock.py` | minimal standalone signer |
| `scripts/probe_live.py`, `scripts/probe_auth.py` | earlier live probes |
| `scripts/probe_hosts.py` | multi-host reachability probe |
| `scratchpad/probe_results.json` | 28 live endpoint responses |
| `scratchpad/endpoint_probe_results.json` | 12 endpoint probes (with bodies) |
| `scratchpad/game_probe_results.json` | 23 game route probes (incl. 404/400) |
| `scratchpad/host_probe_results.json` | host reachability results |
| `docs/GAMESERVER.md`, `docs/PROTOCOL.md` | game server source, config, packet ids |
| `BMGOSERV.md` | original working notes (superseded by this file for overview) |
