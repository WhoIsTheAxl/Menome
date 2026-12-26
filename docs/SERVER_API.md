# Talking to the Blockman GO servers

This document describes how a client talks to the Blockman GO HTTP API and game servers.
It is written from reverse-engineered material. Evidence grade: **[V]** where inspected,
**[R]** where reported by third-party projects, **[I]** for inferences.

## Two different servers

Blockman GO uses two separate channels:

1. **HTTP API** — login, profile, shop, friends, minigame lists, config, assets.
   Uses REST over HTTP/HTTPS. Every request is signed (see `docs/SIGNING.md`).
2. **Game server** — the actual minigame world (blocks, entities, gameplay).
   Uses RakNet over UDP on port `19130` (or `19131`). Not documented here; see
   `docs/PROTOCOL.md` and `docs/GAMESERVER.md`.

## Base URL discovery (bootstrap)

Observed API gateway host: `https://gw.sandboxol.com` (Tencent EdgeOne).

On startup the client gets the API base URL from a bootstrap step:

- `setBaseUrl(url)` / `setBackupBaseUrl(url)` — stored in the client.
- `BaseUrlInterceptor` — on failure, retries against the backup URL.
- The host is typically `https://d32gv25kv9q34j.cloudfront.net` (reported by Volkr-Learn).
- Retail values differ; the inspected APK shipped a dev default `192.168.1.105:8079`.

The client then uses this base URL for all REST calls. The path is appended to it.

## Getting an Access-Token

The `Access-Token` header is required for most endpoints. There are three common ways to obtain one:

1. **Visitor (guest) login** — `POST /user/api/v1/visitor` with body `{"imei":"<device-id>"}`.
   Live check (Dec 23 2026): returns 404 from downstream (`/api/v1/visitor`) with
   the filtered signature. Not usable on the live server.
2. **Tourist login** — `POST /user/api/v3/account/tourist/login?appType=android`.
   Live-verified on Dec 23 2026: filtered signature (`X-Sign = signStr`), no body
   needed, no token needed. Returns a `User` envelope with `data.userId` and
   `data.accessToken`. Use that `userId` in the `userId` header. Each call mints
   a new token and invalidates the old one. This works while auth-token is gated.
3. **Auth-token (existing user)** — `GET /user/api/v5/account/auth-token` with header
   `bmg-user-id: <userId>` and the device/signature headers. Returns `AuthTokenResponse`
   with `accessToken`. This is the path to mint a token for an already-known userId.

For (3), the client also sends `ticket` and `randomstr` query params (from the captcha
system) and `bmg-adid-sign` (SHA1 of the advertising id). These may be empty for some
accounts. The server may reject the call if the device id or signature does not match
the one bound to that userId.

## Common request headers

Every signed request carries these headers (from `SignConfig` and `SignInterceptor`):

| Header | Meaning |
|---|---|
| `X-ApiKey` | The API key (`6aDtpIdzQdgGwrpP6HzuPA` for retail). |
| `X-Time` | Server-aligned time, seconds since epoch. |
| `X-Nonce` | A random UUID (per request). |
| `X-Sign` | `MD5(signStr + androidId)` (or `signStr` for filtered URLs). |
| `X-UrlPath` | The request path (without base URL). |
| `Access-Token` | The logged-in user's token, or empty. |
| `userId` | The logged-in user's id (reported). |
| `language` | e.g. `en_US`. Header, not query. Some game endpoints (for example `/game/api/v1/games`) return HTTP 400 `Bad Request` without it. |
| `appVersion` | App version (e.g. `1.24.4`). |
| `packageName` | `com.sandboxol.blockymods`. |
| `androidVersion` | Android OS version. |
| `OS` | `android`. |

## Envelope

All responses use one envelope:

```json
{ "code": 0, "message": "ok", "data": { ... } }
```

- `code == 0` means success.
- The client maps non-zero codes to errors (see `ErrorCodes.java` in the local API server).

## Signing (X-Sign)

See `docs/SIGNING.md` for the exact algorithm and `scripts/sign_mock.py` for a runnable
implementation. Summary:

1. `secret = SECRET_MAP[apiKey]`.
2. `signStr = hex(MD5(apiKey + urlPath + nonce + time + decodeUnicode(parseParams) + secret))`.
3. If `accessToken` is non-empty, `nativeResult = signStr + "|" + wireToken`,
   where `wireToken = base64(AES-128-ECB((accessToken+nonce) XOR 0x73 + PKCS#7, MD5(secret)))`.
4. `X-Sign = MD5(signStr + androidId)` unless the URL is in the filtered set
   (`/config/files/`, `/config/ml/files/`, or `PATH_SET`), in which case `X-Sign = signStr`.

`parseParams` is the query string or body params encoded as a single string; the client
decodes `\\uXXXX` sequences before signing.

## Filtered URLs (no MD5 with androidId)

These paths use `X-Sign = signStr` directly:

- `/game/api/v2/games/preview/common/check-update` (confirmed live)
- Note: `/game/api/v2/games/pc-engine/check-update` and `/game/api/v2/games/app-engine/check-update` are **not** filtered; they need `MD5(signStr + androidId)` (confirmed live).
- `/user/api/v1/account/email/tp-auth/login/code/send`
- `/user/api/v1/account/tp/list-public`
- `/user/api/v1/account/tp/login`
- `/user/api/v1/account/pkg/grant-login`
- `/config/files/...` and `/config/ml/files/...` (prefix match)
- `/api/data/app/events` (pass-through, no sign change)

## Endpoints

The client defines ~18 Retrofit interfaces with ~213 endpoints total. The full list lives in
the decompiled APK under `com/sandboxol/center/web/` (`IUserApi`, `IGameApi`, `IHomeApi`,
`IBackpackApi`, `ICurrencyApi`, `IEmailApi`, `IFixedApi`, `IModelApi`, `IScrapApi`,
`ITransApi`, `IVipApi`, `IAnniversaryApi`, `IDressSaleApi`, `INewFriendApi`, `ILoginTempApi`,
`ITribeApi`, etc.). Each method carries `@GET`/`@POST`/`@PUT`/`@DELETE` with a path.

The authoritative list for **version 3.36.1 (5821)** is
[`docs/ENDPOINTS_3.36.1.txt`](ENDPOINTS_3.36.1.txt) — 844 paths extracted from
the APK. Use those paths when you talk to the live servers.

Examples from the 3.36.1 list:

- `GET /user/api/v5/account/auth-token` (uses `ADD_Q_PARAMS_PATH_SET`).
- `GET /game/api/v1/games` (game list; also `GET /game/api/v3/games`).
- `GET /game/api/v1/game-list/homepage/hot`
- `GET /game/api/v2/game-list/homepage/recommend`
- `GET /game/api/v1/game-list/category/list`
- `GET /game/api/v1/category/list/by/language`
- `GET /game/api/v1/game` (the 3.36.1 list has no `{gameId}` suffix; check the
  query for the detail call).
- `GET /game/api/v2/games/preview/common/check-update` (filtered, no MD5).
  Query: `engineVersion`, `commonResVersion`, `compressType`. Live-verified.
- `GET /game/api/v2/games/app-engine/check-update` (MD5+device). Query:
  `engineVersion`, `commonResVersion`, `gameResVersion`, `gameType`,
  `engineType` (`v1`, `v2`, ...). Headers: `language`, `ram`. Live-verified.
- `GET /game/api/v2/games/pc-engine/check-update` (MD5+device on the live
  server, although `PATH_SET` lists it). Same query as app-engine. Live-verified.
- `GET /game/api/v1/games/engine4/check-update` (MD5+device). Query:
  `engineVersion`, `gameType`. Live-verified.
- `GET /game/api/v1/games/resource/version` (MD5+device). Query: `ver` (int),
  `platform` (String, e.g. `armeabi-v7a`). The live service returns
  `code 4 INNER ERROR`; see `BMGOSERV.md` section 16b.

`scripts/bmg_client.py` automates the headers, signing, body JSON rules and
parameter validation against 934 endpoint signatures (933 extracted from the
3.36.1 dex plus the manual `pc-engine/check-update` entry) in
`scripts/bmg_endpoints.json`. See `BMGOSERV.md` section 16b for commands.
- `/config/files/...` and `/config/ml/files/...` (prefix match, filtered).
- `POST /api/data/app/events` (pass-through; analytics on `di.sandboxol.com`).

### Legacy routes (not in 3.36.1)

These routes appear in the local mock (`localapi-server/`) and in older notes.
They are from other app versions or are server-side aliases. Do not use them as
the 3.36.1 reference:

- `GET /game/api/v1/game/revision/list/recommend` — legacy alias; the 3.36.1 list
  has `/game/api/v2/game/revision/list/by/condition`.
- `GET /game/api/v2/games/recommendation` — legacy alias; the 3.36.1 list has
  `/game/api/v2/game-list/homepage/recommend` and `/game/api/v1/game-list/homepage/hot`.
- `GET /game/api/v1/game/revision/list/by/condition` and
  `/game/api/v1/game/revision/list/more` — older `v1` forms; the 3.36.1 list has
  the `v2` forms.
- `GET /user/api/v1/app/auth-token` — legacy alias; 3.36.1 uses
  `/user/api/v5/account/auth-token`.
- `GET /game/api/v1/games/{gameId}/rank` — not in the 3.36.1 list; this route is
  from older clients (Volkr).
- `GET /game/api/v1/game/revision/list/recommend` and
  `/game/api/v2/games/recommendation` were live-verified on `gw.sandboxol.com`
  in Dec 2026, so the server still accepts them. The 3.36.1 app does not call
  them.

The local API server (`localapi-server/`) implements a subset of these for offline play;
its handlers are the best reference for request/response shapes.

## Request/response example

A typical signed request (path from the 3.36.1 list):

```
GET /game/api/v1/games?pageNo=1&pageSize=20&language=en HTTP/1.1
Host: gw.sandboxol.com
X-ApiKey: 6aDtpIdzQdgGwrpP6HzuPA
X-Time: 1798027426
X-Nonce: eb0fe3ff-358b-4998-8402-3bc0a7e1ff5a
X-Sign: <MD5(signStr + androidId)>
X-UrlPath: /game/api/v1/games
Access-Token: <wireToken>
userId: <id>
appVersion: 5821
appversionname: 3.36.1
packageName: com.sandboxol.blockymods
androidVersion: 29
OS: android
```

See `BMGOSERV.md` section 9 for a full live-verified exchange.

Response:

```json
{ "code": 0, "message": "ok", "data": { "rank": [ ... ] } }
```

## Game server (minigame) connection

For gameplay, the client connects to a game server over RakNet/UDP:

- Port `19130` or `19131` (from `ScriptSetting.csv`).
- The client obtains `ServerIP` and `ServerPort` from the game table or from the HTTP API
  (`gaddr` → host:port join path, reported by Volkr-Learn).
- The engine version must match: `90007` for Bedwars base, `90900` elsewhere.

## Data reporting (analytics) channel [V]

A separate host collects client analytics/events:

- Host: `https://di.sandboxol.com`
- Endpoint: `POST /api/data/app/events`
- Content-Type: `application/json; charset=utf-8`
- Body: a JSON array of event objects. Each object contains at least:
  `env`, `os_platform`, `app_type`, `package_name`, `app_version`,
  `version_code`, `country`, `device_id` (truncated in the capture below).

Request headers (observed, PCAPDroid capture):

```
POST /api/data/app/events HTTP/1.1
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

- `x-di-timestamp` — millisecond Unix timestamp (13 digits).
- `x-di-appid` — `and.com.sandboxol.blockymods` (app id string).
- `x-di-sign` — 40 hex characters, looks like SHA-1. Algorithm not yet
  reverse-engineered (not part of the main `X-Sign` flow).

Request body (truncated capture):

```json
[{"env":"prd","os_platform":"android","app_type":"mobile","package_name":"com.sandboxol.blockymods","app_version":"3.36.1","version_code":5821,"country":"PH","device_id":"0b978b57c9..."}]
```

Response:

```
HTTP/1.1 200 OK
Content-Type: application/json; charset=utf-8
X-Ratelimit-Limit: 2000
X-Ratelimit-Remaining: 1963
X-Ratelimit-Reset: 1798026055
Server: TencentEdgeOne
Content-Length: 10
Connection: keep-alive
Date: Wed, 23 Dec 2026 11:40:54 GMT
EO-LOG-UUID: 7977335395219096917
EO-Cache-Status: MISS

{"code":1}
```

Note: the response envelope here uses `{"code":1}` for success (different from the
main API where `code == 0` means success). The full body (2425 bytes) was not
captured; only the leading event object is shown above.

## Notes

- Retail base URLs and exact server IPs are not in the inspected APK (it shipped dev defaults).
- The signing algorithm requires the APK's package signature bytes for `pkSign`/`pkName`
  at runtime; for mocking, use the constants above.
- All claims about hosts and endpoints are **[R]** unless marked **[V]**.
