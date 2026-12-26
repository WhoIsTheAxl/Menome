# Blockman GO API Client (3.36.1)

A Python client for Blockman GO's gateway (`gw.sandboxol.com`). It reproduces the app's request signing, device headers, wire token, and JSON body rules, so you can call the live endpoints directly.

## Short description

Reverse-engineered Blockman GO 3.36.1 HTTP client. Auto-fills signing headers (`X-Sign`, `X-Nonce`, `X-Time`, `X-UrlPath`), the AES-wrapped `Access-Token`, device headers, and validates each request against the 934 endpoint signatures extracted from the APK.

## Requirements

- Python 3.8+
- `pycryptodome` (`pip install pycryptodome`)

## Quick start

```bash
# Mint a tourist (guest) session
python3 scripts/bmg_client.py login

# Call an endpoint
python3 scripts/bmg_client.py request GET /game/api/v1/games --param pageNo=1 --param pageSize=20

# Validate without sending
python3 scripts/bmg_client.py validate GET /game/api/v1/app/categories

# Probe all 28 verified game endpoints
python3 scripts/bmg_client.py probe

# Search extracted endpoint signatures
python3 scripts/bmg_client.py endpoints "map"
```

## How signing works

- `X-Sign = signStr` for filtered paths, else `MD5(signStr + androidId)`.
- `signStr = MD5(apiKey + path + nonce + time + parseParams + secret)`.
- `parseParams` sorts query keys, joins repeat values with `,`, then decodes with Java `URLDecoder` (`unquote_plus`).
- `Access-Token = base64(AES-128-ECB((jwt + nonce) XOR 0x73, key = first 16 hex of MD5(secret)))`, same nonce as `X-Nonce`.
- Filtered paths come from `SignConfig.PATH_SET` plus `/config/files/` and `/config/ml/files/` prefixes.

See `docs/SIGNING.md` for full details.

## Auth

Tourist (guest) login is the token source. The auth-token endpoint is gated server-side. Each login invalidates older tokens for that device. The client caches the JWT in `scratchpad/bmg_session.json`.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Success |
| 1 | Local / unexpected error |
| 2 | Usage or validation error |
| 3 | Network error (DNS, TLS, timeout, refused) |
| 4 | Authentication failure |
| 5 | API / HTTP error |

## Verbose logging

- `-v` — request and signing logs.
- `-vv` — adds headers and debug details (parseParams, signStr, etc.).

## Retries

Default 2 retries on network errors and HTTP 429/502/503/504 for GET/HEAD. Use `--retries N` and `--retry-all` for other methods.

## Files

- `scripts/bmg_client.py` — the client.
- `scripts/bmg_endpoints.json` — 934 extracted endpoint signatures.
- `scripts/bmg_path_set.py` — 146 `PATH_SET` paths, `FILTER_URLS`, `NO_TOKEN_PATHS`, `LIVE_NON_FILTERED`.
- `docs/SIGNING.md`, `docs/SERVER_API.md`, `BMGOSERV.md` — documentation.

## License

Provided as-is for research and interoperability. Use responsibly.
"