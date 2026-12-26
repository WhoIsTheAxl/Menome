# Asset Collector (`scripts/bmg_asset_collector.py`)

A single-file Python script. It discovers URLs of asset and file resources from
Blockman GO backend endpoints through the existing `scripts/bmg_client.py` module,
then downloads those files with limits, dedup, resume, and a manifest.

It uses only the signed API flow exposed by `bmg_client`. Asset downloads use
plain urllib, because `bmg_client` returns decoded text and cannot stream binary
safely.

## Requirements

- Python 3.12+
- `pycryptodome` (used by `bmg_client`)
- Network access to `https://gw.sandboxol.com`

Install the dependency if it is missing:

```
pip install pycryptodome
```

## Credentials and secrets

The script has no keys or tokens in it. It reads them in this order, highest
first:

1. Command line flags
2. Environment variables
3. JSON config file (`--config`)
4. Defaults

Environment variables:

- `BMG_TOKEN` - access JWT. Optional. If missing, the script logs in as a
  tourist.
- `BMG_USER_ID` - userId for `BMG_TOKEN`.
- `BMG_API_KEY` - override `bmg_client.API_KEY`.
- `BMG_SECRET` - override `bmg_client.SECRET`.
- `BMG_DEVICE_ID` - override `bmg_client.DEVICE_ID`.
- `BMG_BASE` - API base URL. Default is `bmg_client.BASE`.
- `BMG_OUT` - output directory.

## Quick start

Dry run, no files written:

```
python3 scripts/bmg_asset_collector.py --dry-run
```

Run with defaults (catalog, search, check-update, maps, home, config):

```
python3 scripts/bmg_asset_collector.py
```

Catalog and maps only, one page each:

```
python3 scripts/bmg_asset_collector.py --sources catalog,maps --max-pages 1
```

Limit file size and types:

```
python3 scripts/bmg_asset_collector.py --ext zip,png,jpg --max-file-size 20M
```

Use a saved token:

```
BMG_TOKEN=... BMG_USER_ID=... python3 scripts/bmg_asset_collector.py -v
```

Use a config file:

```
python3 scripts/bmg_asset_collector.py --config collector.json
```

Help:

```
python3 scripts/bmg_asset_collector.py --help
```

## How it works

1. Load config. Read defaults, then the JSON config file, then env vars, then
   CLI flags. Validate ranges and regexes.
2. Apply overrides. `BMG_API_KEY`, `BMG_SECRET`, `BMG_DEVICE_ID` are written to
   the `bmg_client` module attributes at runtime.
3. Authenticate. Use `BMG_TOKEN` if given. Otherwise call tourist login through
   `bmg_client.get_token`. On an auth failure mid-run, mint a new token once.
4. Discover URLs. Call the selected sources in this order:
   `home`, `catalog`, `search`, `checkupdate`, `engines`, `maps`, `config`. Extract http(s)
   URLs from JSON responses. Collect game ids and engine versions for
   check-update. Store CDN mirror URLs as fallback mirrors, not as separate
   downloads. Cap unique URLs at `--max-results`.
5. Filter. Drop URLs by host, regex, extension, and other rules. Log counts.
6. Plan downloads. Skip already downloaded files with intact size. Handle
   duplicate content by hash. Enforce `--max-total-size`.
7. Download. Thread pool with a rate limiter. Each file: retries with
   exponential backoff and `Retry-After`, timeout, max file size, content type
   check, magic bytes check, optional expected md5/size check from check-update.
8. Dedup. SHA-256 hash. If a hash was seen before, remove the new file and
   mark the entry as a duplicate pointing at the first file.
9. Manifest. Write `manifest.json` after each result. Atomic write.
10. Cache. Save discovery cache with TTL in `cache/discovery.json`.
11. Summary. Print and write `summary.json`. Return exit code.

Discovery calls go through `bmg_client` (`get_token`, `prepare_request`,
`send_raw`, `diagnose_response`, `is_auth_failure`). Asset downloads use urllib
with no auth headers.

## Sources

`--sources` accepts a comma list of these names:

- `home` - homepage hot/recommend, categories, open party.
- `catalog` - paged game list (`/game/api/v1/games`).
- `search` - paged search per keyword (`/game/api/v1/game/info/search`).
- `checkupdate` - common check-update plus per-game app-engine check-update.
- `engines` - engine common packages (`ENGINE_COMMON_V1/V2/V3/V4`).
  Queries `app-engine/check-update` for `v1`/`v2`/`v3`, `engine4/check-update`
  for `4xxx` versions, and `pc-engine/check-update` when `pc` is enabled.
  Default versions are the known seeds plus engine versions from catalog data.
- `maps` - map lists v1 and v4.
- `config` - `/config/files/cdn-config` and `blockymods-bannerv2`.
  (`game_resource_config` is omitted: the live server rejects it with
  code=6 "AUTH FAILED, EMPTY PARAM" and returns no URLs.)

Unknown names fail with exit code 2. `engines` is opt-in: the default source
list does not include it.

## Arguments

### General

- `--config PATH` - JSON file with option keys (underscore names).
- `--out DIR` - output directory. Default `assets_out`. Env `BMG_OUT`.
- `--base URL` - API base URL. Default `bmg_client.BASE`. Env `BMG_BASE`.
- `--token JWT` - access token. Env `BMG_TOKEN`.
- `--user-id ID` - userId for the token. Env `BMG_USER_ID`.
- `-v`, `--verbose` - show progress. Repeat (`-vv`) for debug.

### Discovery

- `--sources LIST` - comma list of sources. Default
  `catalog,search,checkupdate,maps,home,config`.
- `--keyword TEXT` - search keyword. Repeatable. Default `bed`.
- `--page-size N` - API page size. Default 20. Range 1-100.
- `--max-pages N` - max pages per paged source/keyword. Default 2. Range 1-1000.
- `--max-results N` - max unique URLs to collect. Default 200. Range 1-100000.
- `--max-games N` - max catalog game ids for check-update. Default 5. Range 0-1000.
- `--game-ids LIST` - comma list of game ids for check-update instead of catalog.
- `--engine-version N` - fallback engineVersion. Default 10114.
- `--engine-type TEXT` - app-engine check-update engineType. Default `v2`.
- `--engine-versions LIST` - comma list of engine versions for `engines`
  source. Default: known seeds plus engine versions from catalog data.
- `--engine-platforms LIST` - comma list of `android`, `pc`. Default `android`.

### Downloads

- `--max-file-size SIZE` - max size per file, e.g. `20M`. Default 50M.
- `--max-total-size SIZE` - max total size in output dir. `0` = unlimited. Default 500M.
- `--concurrency N` - parallel downloads. Default 4. Range 1-64.
- `--timeout N` - timeout in seconds. Default 25. Range 1-600.
- `--retries N` - retries per request. Default 2. Range 0-10.
- `--backoff SECONDS` - retry backoff base. Default 1.0.
- `--max-backoff SECONDS` - retry backoff cap. Default 30.
- `--rate-limit N` - download requests per second. Default 2.0. `0` = off.
- `--api-delay SECONDS` - minimum seconds between API calls. Default 0.25.

### Filters

- `--ext LIST` - comma list of allowed extensions. Default
  `zip,mod,png,jpg,jpeg,gif,webp,json,txt,bin,dat,ogg,mp3,wav`.
  `mod` is for the V4 engine package.
- `--include-regex REGEX` - only URLs matching this regex.
- `--exclude-regex REGEX` - skip URLs matching this regex.
- `--include-host LIST` - comma list of allowed hosts. Optional.
- `--exclude-host LIST` - comma list of blocked hosts. Default excludes API hosts.
- `--allow-no-ext` / `--no-allow-no-ext` - allow URLs without an extension. Default on.
- `--magic-check` / `--no-magic-check` - validate file magic bytes. Default on.
- `--verify-md5` / `--no-verify-md5` - verify expected md5/size from check-update.
  Default on.

### Cache and resume

- `--cache-ttl SECONDS` - discovery cache TTL. Default 21600. `0` = off.
- `--retry-failed` / `--keep-failed` - retry failed entries on resume. Default retry.

### Mode

- `--dry-run` - discover and print the plan. Download and write nothing.
- `--discovery` / `--no-discovery` - run extended discovery (default off).
- `--discovery-seconds N` - time budget for extended discovery (default 300).
- `--discovery-max-endpoints N` - max endpoints to probe (default 500).
- `--discovery-output PATH` - where to save the discovery map.
- `--use-discovery PATH` - load discovered URLs from a previous map.
- `--max-discovery` - maximum discovery mode shortcut.
- `--max-discovery` - maximum discovery mode: discovery on, no time or endpoint cap, high limits.

### Logging

- `--log-file PATH` - write logs to this file too.

## Engines

Engine packages are larger than default limits. Example:

```bash
python3 scripts/bmg_asset_collector.py --sources engines \
  --engine-platforms android --engine-versions 10114,20084,30040,40040 \
  --max-file-size 100M --max-total-size 2G
```

Found live engine packages are listed in `SERVER_COMMUNICATION.md` section 11.
The server returns no engine common package for old versions such as 10068,
10082, 10096, 10039, or most old `1xxxx`/`2xxxx` versions.

### Old engine versions (`100xx` and older packages)

For versions the server no longer serves, extract the engine from an old APK.
`scripts/extract_apk_engine.py` accepts a local APK or an HTTP(S) URL:

```bash
# List engine versions found in the APK (Range reads only, no full download)
python3 scripts/extract_apk_engine.py --apk URL_OR_PATH --list

# Extract metadata and native library for engine 10096 over HTTP Range
python3 scripts/extract_apk_engine.py --apk URL_OR_PATH --engine 10096 \
  --parts metadata,libs --out assets_out/engines

# Extract the full engine (resources + libs + metadata); a URL is downloaded once
python3 scripts/extract_apk_engine.py --apk URL_OR_PATH --engine 10096 \
  --parts all --out assets_out/engines
```

Options: `--engine` (comma list, default all found), `--generation` (`v1`,
`v2`, `v3`, `v4`, or `all`), `--parts` (`metadata,resources,libs`), `--abi`
(comma list), `--out` (default `assets_out/engines`), `--apk-cache` (where a
remote APK is saved for full extraction). Output layout:

```
assets_out/engines/<engineVersion>/
  meta/        engineVersion.json, res.version, game.ini, engine.json
  resources/   files from assets/resources[vN]/ (when --parts includes resources)
  lib/<abi>/   libBlockMan*.so for that generation
  manifest.json
```

Library names map by generation: `libBlockMan.so` (v1 / `100xx`),
`libBlockManv2.so` (v2 / `200xx`), `libBlockManv3.so` (v3 / `300xx`),
`libBlockManv4.so` (v4 / `400xx`). For `--parts metadata,libs` on a URL the
script reads only the ZIP index and selected entries with HTTP Range requests.
With `resources`, it downloads the APK once to `--apk-cache` (default
`scratchpad/apk_cache`) and extracts locally.

Verified old APK mappings (engine1/engine2/engine3) are in
`SERVER_COMMUNICATION.md` section 11.1. For example, `10096` is in Blockman GO
**2.38.2**, `10082` in **2.11.2**, and `10068` in **1.24.4**. On apk.watch, an
old version page can be resolved through
`https://apk.watch/download?file_id=<id>/blockman-go-multiplayer-games`; the
base64 `b` query value on the resulting `apk.watch/go/` link decodes to the
temporary CDN APK URL.

## Size format

Sizes accept `K`, `M`, `G`, `T` (binary, 1024 base). Examples: `500K`, `20M`,
`1G`. Plain numbers are bytes.

## Config file

A JSON object with option keys in underscore form. Unknown keys fail. Example:

```json
{
  "sources": ["catalog", "maps"],
  "max_pages": 1,
  "max_results": 50,
  "ext": ["zip", "png"],
  "max_file_size": "20M",
  "verbose": 1
}
```

Config precedence: CLI > env > JSON config > defaults.

## Output layout

```
assets_out/
  manifest.json
  summary.json
  cache/
    discovery.json
  files/
    <host>/
      <filename>
```

- `manifest.json` - one entry per URL: url, local_path, size, sha256, md5,
  content_type, status, error, attempts, sources, game_id, expected_md5,
  expected_size, mirrors, etc.
- `summary.json` - run report.
- `cache/discovery.json` - cached API responses with TTL.
- `files/<host>/<name>` - downloaded files.

## Resume behavior

On start, the script reads `manifest.json`. Entries already downloaded with an
intact file size are skipped. Duplicate entries are kept if their target exists.
Failed entries are retried by default. Use `--keep-failed` to skip them.

## Discovery mode

`--discovery` runs an extended discovery phase after the normal sources. It
probes many endpoints from `docs/ENDPOINTS_3.36.1.txt` and
`scripts/bmg_endpoints.json` (GET, no query string), maps which ones succeed,
extracts any URLs, and saves a discovery map for another run.

- `--discovery-seconds N` - time budget in seconds. Default 300. `0` = until
  `--discovery-max-endpoints`.
- `--discovery-max-endpoints N` - max endpoints to probe. Default 500.
- `--discovery-output PATH` - where to save the map. Default
  `<out>/discovery/discovery_map.json`.

Use a saved map in another run:

```
python3 scripts/bmg_asset_collector.py --use-discovery out/discovery/discovery_map.json
```

The map contains `urls`, `discovered_urls`, `entries`, `stats`, and `endpoints`.

## Dry run

With `--dry-run`, the script discovers URLs and prints the plan, but downloads
and writes nothing. It still reads the existing manifest for "already present"
counts. It does not touch the real manifest. In discovery mode, the map is not
written during a dry run.

## Exit codes

- 0 - success, no download failures
- 1 - one or more downloads failed, or unexpected error
- 2 - bad usage, config, or validation
- 3 - network error during API discovery
- 4 - authentication failure
- 130 - interrupted by user (Ctrl+C)

## Filter reasons in manifest

Entries can be marked skipped with these reasons: `excluded_host`,
`host_not_included`, `not_included`, `excluded`, `no_extension`, `extension`,
`bad_url`, `url_userinfo`.

## Image magic note

Image extensions (png, jpg, jpeg, gif, webp, bmp, ico) accept any image magic
format. The CDN sometimes serves JPEG bytes under a `.png` or `.webp` name.

## CDN mirrors

Mirror URLs from check-update `cdns[]` are stored as fallbacks. They are tried
only if the primary URL fails.

## Limits and safety

- Max results cap stops discovery early.
- Max file size rejects oversize files by Content-Length and during streaming.
- Max total size skips further downloads once reached.
- Content type and magic bytes are validated.
- Optional expected md5/size from check-update is verified.
- URLs with userinfo are rejected.
- Hosts `gw.sandboxol.com` and `di.sandboxol.com` are excluded by default.

## What is not tested

Retry/backoff failure paths, md5 mismatch handling, total-size cap, and JSON
config loading were not exercised in the initial checks. Compile, help, dry-run,
and a live 3-file download were tested and passed.