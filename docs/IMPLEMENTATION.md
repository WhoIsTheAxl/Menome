# Implementation — Volkr-Learn's local server, re-hosted on Menome's assets

Menome's first code lands here: the embedded on-device API server that Volkr-Learn
(`github.com/Axl-Is-Coding/Volkr-Learn`, branch `main`) ships as `classes6.dex`, plus the patch
pipeline that puts it inside the client. It is **the same server and the same patches**, with one
deliberate change — its asset links now point at Menome's own release instead of Volkr-Learn's.

Reuse basis: Volkr-Learn carries no `LICENSE` file and is owned by the same account as this project
(`Axl-Is-Coding` / `WhoIsTheAxl`), so the transfer is the owner reusing their own code. That is a
statement about provenance, not about Blockman Go's own rights — see
[`PLAN.md`](PLAN.md#7-licensing-and-legal-risk).

## 1. What came over

| Path | Size | What it is |
|---|---|---|
| `localapi-server/src/com/localapi/` | 606 KiB, 24 files | the embedded server: `LocalServer` boot + watchdog, `LocalHttpd` (NanoHTTPD on `127.0.0.1:18080`), `RoutingTable` (334 routes), `Handlers` (state-backed logic), domain classes (shop, dress, clan, friends, mail, skins, maps, game server), `StateStore` (persistent JSON), `RsaCipher` (login keypair), `L` (logging) |
| `scripts/build_server_dex.sh` | unchanged | compiles the server with ecj and dexes it with d8 into `classes6.dex` |
| `scripts/build_signed_apk.sh` | 2 edits | decompile → patch → rebuild → inject dex → sign; output renamed `Menome-localapi.apk`, bootstrap target discovered instead of hardcoded |
| `scripts/patch_urls.py` | 3 edits | rewires the client's API **and content-host** const-strings to the loopback server (the map list itself is server-supplied) |
| `scripts/patch_bootstrap.py` | rewritten | inserts `LocalServer.startIfNeeded` into the app's `Application` subclass |
| `scripts/patch_rsa_key.py`, `patch_killlog.py`, `patch_tribeguide.py`, `fetch_release_asset.py` | 1 edit (repo default) | RSA key swap; kill-site stack logging; clan-guide overlay off; release-asset downloader |
| `.github/workflows/build-release.yml` | rewritten names | base APK → patched build → release, artefact `Menome-localapi` |

### The game server source — now present

`GameServerManager` used to be the client-side half only. The engine-10068 **server source is now
available in full**, in two independent copies that were compared file by file: Volkr-Learn's
`Project Archive Part1` (`project_archive_part1.tar.xz.aa/.ab/.ac` in the repo root) and
`christiancombine/Blockmango-2020-src` (`engine-10068/`). All 142 `dev/server/src` files match by
git blob SHA after line-ending normalisation — 0 real differences. Volkr's own deploy scripts build
it as a **Linux x86_64** binary with CMake in an Ubuntu 14.04/gcc-6 container (`GameServer_d`); the
**arm64 `libgameserver.so`** that rides in the APK is not produced by either copy and is still
unverified. See [`GAMESERVER.md`](GAMESERVER.md).

The same repository supplies `engine-map/` — the **primary map set**, one map per game for eight
games, all eight matching `ScriptSetting.csv`'s default `MapName` exactly (`m1001_1`, `m1008_2`,
`m1401`, `m1046_2`, `m1048_1`, `m1049_2`, `m1061_1`, `m1062_1`). Its `maps/<game>/<mapId>` layout
is exactly the tree `GameServerManager`'s `mapdir` and `Server.cpp` load, so the primaries need no
zip or index; the 71-map pack stays the variant catalogue for later versioning. Caveat, now
measured: the four Bedwars-family primaries are **rules-only builds** — no `.mca` terrain in the
directory and none in their own `checksums.md5`, while the engine loads terrain only from `.mca`
(`AnvilManager`) and `dynamic/*.schematic` is runtime placement only. The pack's same/nearest copies
do carry the regions, so the four need their terrain paired in from the pack. See
[`MAPPACK.md`](MAPPACK.md) §13.1.

Reading that source also fixed a real bug: `main.cpp` only accepts the lowercase schema this
manager writes when it is passed as `argv[1]`; with no argument it reads `serverConfig.json` in the
capitalised production schema, where our file would abort on the missing `gameId`.
`GameServerManager.startIfPossible` now passes the JSON text as `argv[1]`, keeping
`serverConfig.json` on disk for diagnostics. Verified against the source, not yet against a running
binary.

### The one behavioural change: asset links

Volkr-Learn's server fetched every pack from its own release
(`github.com/Disable-OP/Local-Blockman-GO-1.24.4/releases/download/localapi-assets/`). Those four
links are now in one new class, `localapi-server/src/com/localapi/AssetHosts.java`, and default to
Menome's:

| Pack | Old URL (Volkr) | New URL (Menome) |
|---|---|---|
| maps | `…/localapi-assets/maps.tar.gz` | `…/menome-assets/maps.tar.gz` |
| skins | `…/localapi-assets/skins.tar.gz` | `…/menome-assets/skins.tar.gz` |
| dress | `…/localapi-assets/decorate_merged_v31.1623125813504.zip` | `…/menome-assets/decorate_merged_v31.1623125813504.zip` |
| game server | `…/localapi-assets/libgameserver-arm64.so` + `gameserver-runtime-g1008.tar.gz` | `…/menome-assets/…` |

The base is `https://github.com/WhoIsTheAxl/Menome/releases/download/menome-assets`
(`menome.assets.origin`, `menome.assets.release`), and each link keeps a per-run override:
`menome.assets.mapPackUrl`, `menome.assets.iconPackUrl`, `menome.assets.dressPackUrl`,
`menome.assets.gsReleaseBase`, `menome.assets.releaseBase`.

Only the origin moved. File names and the pinned hashes stayed because the packs are the same bytes:
`MapAssets.PACK_SHA256` (`e86ac824…ba5672`) and `DressRes.PACK_MD5` (`ae133c31…1859c7c`) still pin the
official packs, and the dress pack name still carries its CDN timestamp. So a pack copied unchanged to
Menome's release verifies exactly as it did on Volkr-Learn's.

**The packs are not uploaded yet.** Until they are, each download fails its best-effort budget on boot
(3 attempts) and the server keeps answering with the client's own values — the same graceful state
Volkr-Learn had before its first asset upload. Nothing is wedged.

### The patch scope: the content host, not the map list

`patch_urls.py` rewrites the API host **and** the first-party content host `static.sandboxol.com`.
It does not, and cannot, rewire the map list itself, and reading the actual APK settled that:

- **The 1.24.4 APK was downloaded and read again.** 163,103,923 bytes, sha256
  `e58ceb78…3b1e48` — identical to the file recorded in [`SOURCES.md`](SOURCES.md), so the
  conclusion is about the build this project targets. **[V]**
- **No map-list literal exists in it.** A case-insensitive byte scan of every entry (dexes, native
  libraries, resources) found no `map_index`, `mapZipUrl`, `mapSpawnPos` or `sandbox/games/maps`
  string. `map_index` occurs only once in each of `libBlockManv2.so`/`libBlockManv3.so` — engine
  generations 2 and 3, not this client's generation-1 library — and not as a URL. **[V]**
- **No `staticgs` host exists in it either.** The dex hosts are `static.sandboxol.com`,
  `static.sandboxol.cn`, `mods.sandboxol.com`, `www.blockmango.net` and two CloudFront hosts
  (`d32gv25kv9q34j…`, `depz1z6xv9td2…`). The scan campaign in [`SCANNER.md`](SCANNER.md) probes
  `staticgs.sandboxol.com`, which this client never names. **[V]**
- **So the map list comes from the server.** The dexes carry `durl` and `downurl` (17 and 8
  occurrences in `classes.dex`), which is the dispatch/`game-res` flow
  [`MapAssets.java`](../localapi-server/src/com/localapi/MapAssets.java) already implements. A
  const-string patch cannot reach a URL the server supplies. **[V]** for the literals, **[I]** for the
  exact JSON field the client reads.
- **What the patch does buy** is the content host: icons and loose assets on
  `static.sandboxol.com` now point at the loopback server. Nothing else in that host family is
  rewritten — `mods.sandboxol.com` is the resource/mod host and stays untouched. **[V]**

`static.resquared.studio` — the host the verified map pack points at — is **not** in the retail APK,
so it is deliberately not in the rewrite: it belongs to the offline pack, not to this client.

## 2. What was checked here

- **Compiles.** All 22 shipped server sources compile clean with a JDK 17 `javac` at `-source 8
  -target 8` against `nanohttpd 2.3.1`, the Android 4.1.1.4 stubs and `org.json 20231013` → 29 class
  files, exit 0. The two host-rig classes (`HostTest`, `HostBootTest`) compile too.
- **Boots and answers real HTTP.** `HostTest` started on `127.0.0.1:18081` with a temp state dir, and
  `GET /game/api/v1/games/resource/version` returned
  `200 {"code":1,"message":"ok","data":{"md5":"","update":false,"url":""}}`; an unmapped route returns
  the server's own generic `code:1` body.
- **The asset links resolve to Menome.** A probe against the compiled classes printed
  `https://github.com/WhoIsTheAxl/Menome/releases/download/menome-assets/…` for all four packs, and
  `-Dmenome.assets.origin=…` overrode it as designed.
- **Scripts parse.** `python3 -m py_compile scripts/*.py` and `bash -n scripts/*.sh` both pass.
- **The RSA key swap is consistent.** `patch_rsa_key.py`'s local key is byte-identical to
  `RsaCipher.PUBLIC_KEY_B64` (216 chars, compared programmatically).

## 3. What was not checked — and what it needs

- **No APK was built and no dex was produced.** There is no base APK in this workspace and no Android
  build toolchain here (apktool/aapt2/d8 are downloaded by the scripts). So `build_signed_apk.sh` has
  not run end to end. Its two host-tier steps (compile + dex) are the ones this pass could reproduce,
  and only the compile half was.
- **The map list cannot be patched, only served.** The APK shows no map-list const-string; the URL
  comes from the API's `durl`/`downurl`. So the loopback server is the only place the 1.24.4 map
  list can be redirected, and only if it answers that flow. The scanner's host (`staticgs`) is not
  this era's host at all.
- **The smali anchors are unverified on the retail 1.24.4 tree.** `patch_urls.py` still targets
  `App.smali` / `BaseApplication.smali`, and `patch_bootstrap.py` now discovers the
  `BaseApplication` subclass instead of hardcoding Volkr's `com/disabngo/blockynexus/App.smali` —
  because the retail package (`com.sandboxol.blockymods`) does not use that class. Whether the retail
  app's `Application` subclass calls `BaseApplication.onCreate()` in the same shape is an inference; a
  decompiled retail APK settles it in one run.
- **`patch_killlog.py` / `patch_tribeguide.py` are diagnostics, not functionality.** They are carried
  over unchanged; their class anchors are retail classes (`com/sandboxol/blockmango/EchoesHelper`,
  `…/dialog`), but neither was re-run here.
- **No asset pack is uploaded to `menome-assets`**, and the GitHub Releases API is unauthenticated from
  a device — these URLs only work because release downloads are public.
- **No mirrors.** The README promises "GitHub Releases, with mirrors as backup"; this port only has the
  primary. A mirror would be a second `AssetHosts` list plus a per-pack fallback loop, not yet written.
- **No on-device run.** Nothing was installed, and no client request reached this server.

## 4. How to build

```bash
# base APK from Menome's own releases (asset name it looks for)
GH_TOKEN=… python3 scripts/fetch_release_asset.py base-apk-1.24.4.apk base.apk
BASE_APK=$PWD/base.apk ./scripts/build_signed_apk.sh
# → dist/Menome-localapi.apk
```

`scripts/build_server_dex.sh` needs a JRE 17+ on `PATH`; it downloads ecj, NanoHTTPD, d8 and the
Android stubs into `.javatools/` on first run. That path is how the compile check above was
reproduced, with a plain JDK instead of the pinned ecj.

## 5. Next steps, in order

1. Upload the four packs to a `menome-assets` release (maps, skins, dress, game server) and confirm the
   pinned hashes still match byte-for-byte.
2. Decompile the retail APK once and check the two patch anchors against the real smali tree.
3. Build and run a patched APK on a device; drive the game through login → catalog → map download.
4. Then the mirrors, and the harness that re-runs the client-tier route assertions.
