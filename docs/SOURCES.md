# Sources

Everything in `docs/` traces back to these. Almost all are third-party reverse-engineering projects, not
official documentation. Reliability is noted per source because it varies a lot.

Sources marked **inspected** were downloaded and opened in this workspace; their quoted contents are
**[V]**. Everything else is **[R]** (a project's own docs) or **[C]** (community).

## Inspected artifacts

### Volkr-Learn — `ScriptSetting.csv` (1.24.4 client game table)
- https://raw.githubusercontent.com/Axl-Is-Coding/Volkr-Learn/main/ScriptSetting.csv
- **Inspected:** yes — the raw file was read, 9 columns × 62 data rows.
- **Contributed:** the game-id → script class → default map → engine version → server host/port mapping
  for all 59 real games, including all four Menome target games (`g1008`/`g1046`/`g1061`/`g1062`
  Bedwars, `g1018` Eggwars, `g1048`–`g1050` Skyblock, `g1014` Jailbreak), `EngineVersion` 90007 for
  Bedwars base and 90900 elsewhere, and ports `19130` / `19131`.
- **Reliability:** highest in the set for data. It is the client's own table from a 1.24.4-derived
  build. Caveat: `ServerIP` values are loopback because the build was patched; retail values differ.

### `maps.zip` — 1.24.4 map pack
- https://www.mediafire.com/file/6uehoy7icfs01nx/maps.zip/file (149.46 MiB, uploaded 2026-12-01)
- **Inspected:** yes — 105 entries: 71 map archives, 27 game icons, `map_index.json`, `index.html`,
  and an inner `m1008_1.zip` opened in full (11 files, incl. two `.mca` regions, `config.yml`, four
  CSVs, two lang files, `checksums.md5`).
- **Contributed:** the verified map-pack format, the map registry schema (71/71 map↔index), map id
  variant naming (`_1..4`, `_1n..4n`, `_old`, `o`), Bedwars `config.yml` schema (teams, beds,
  generators, kits, store prices), CSV schemas (`AppProps`, `KeepItem`, `SkillConfig`), and per-map
  checksum verification.
- **Reliability:** contents verified directly. Caveats: packaged by `ugo-offline-master` (a fork of the
  app's offline mode), hosted at `static.resquared.studio`, so neither the host nor the default values
  are official. Structure strongly matches engine-native conventions but retail equivalence is **[I]**.

### Internet Archive — BlockmanGO map archive metadata
- https://archive.org/details/blockmango · https://archive.org/metadata/blockmango
- **Inspected:** yes — 66 files listed, including `g1001 Survival Games.zip`, `g1008 Bedwars (old).zip`,
  `g1014 Jail Break.zip`, `g1014L Jail Break.zip`, `g1018 Egg War.zip`, `g1042 Build and Shoot
  (Lobby).zip`, `g1046 Bed Wars (Lobby).zip`, `g1048 Sky Block.zip`, `g1049 SkyBlockMiningArea.zip`,
  `g1050 Sky Block Event Zone.zip`, `g1061 Bed Wars (Single mode).zip`, `g1063 Bed Wars
  (4v4v4v4).zip`, `g1065 BedWar 10V10.zip`, `g1071 Clan Wars.zip`.
- **Contributed:** ids and per-variant map zips; evidence that later builds add ids (`g1063`–`g1065`,
  `g1071`/`g1072`) that are absent from the 1.24.4 table; a 2024-07-20 `app-ultramods-offline-rel`
  APK in the same collection.
- **Reliability:** community upload, contents listed by the Archive's own API (**[V]** for names and
  sizes); the description's claim that they were extracted with "ultrago offline mode" is the
  uploader's (**[C]**). Notable: this collection and the MediaFire pack are **different builds** —
  the MediaFire index has no `m1071`/`m1072`, the Archive has no variant index.

### Volkr-Learn — README, ARCHITECTURE, PATCH_PLAN, NEXT_SESSION_README
- https://github.com/Axl-Is-Coding/Volkr-Learn (branch `main`)
- **Inspected:** all four raw documents read in full.
- **Contributed:** the correct characterization (a local single-APK rebuild, not an emulator); API host
  `d32gv25kv9q34j.cloudfront.net`; bootstrap `setBaseUrl`/`setBackupBaseUrl`; `BaseUrlInterceptor`
  failover and the header list (`Access-Token`, `userId`, `appVersion`, `packageName`, `androidVersion`,
  `OS`); `usesCleartextTraffic` + network-security config; envelope `{code,message,data}` and the
  client's error-code mapping; RSA/ECB/PKCS1 password contract; the 18-interface / 213-endpoint API
  surface; the dispatch `gaddr` → host:port join path; seeded catalogs (59 games, 1,165 skins) and
  GitHub-release-hosted packs; "Engine 10068 / GameServer integration out of scope this phase";
  RongCloud chat as a non-HTTP offline shim; `versionCode 4003`, target platform 29.
- **Reliability:** high as a description of its own build; its 588/588 and 334/334 test claims are
  its own and were not reproduced here. No licence statement was found — do not assume the decompiled
  code or extracted assets are redistributable.

### The 1.24.4 APK — `com.sandboxol.blockymods_1.24.4-4003`
- Shared Dropbox link supplied by the project owner (the `st=` token expires; durable provenance is
  APKMirror's 1.24.4 release page):
  `https://www.dropbox.com/scl/fi/bvz86iamvwkooo67esdj5/com.sandboxol.blockymods_1.24.4-4003_minAPI16-arm64-v8a-nodpi-_apkmirror.com.apk?rlkey=jau1pa4eraqu51whlejccta9k&st=3evpbv97&dl=1`
- **Inspected:** yes, read-only and not checked in — 163,103,923 bytes, sha256
  `e58ceb78a55e5bc0ad006a6b8c44ac2c1c16c41834fb57e7048a8179f93b1e48`, 12,032 entries. **Re-downloaded
  and hash-checked 2026-12-03** (same size, same sha256) and byte-scanned for the scan campaign's
  literals: no `staticgs`, `map_index`, `mapZipUrl`, `mapSpawnPos` or `sandbox/games/maps` string
  exists in it — see [`SCANNER.md`](SCANNER.md) §3. The zip listing
  was enumerated, the manifest parsed, `assets/game_list.json` / `game.ini` / `res.version` and the
  `engineVersion.json` files read, `ScriptSetting.csv` extracted and compared, and strings pulled from
  the dexes and `libBlockMan.so`. **No code was decompiled and nothing was executed.**
- **Contributed:** the package facts (`1.24.4` / `4003` / minSdk 16 / targetSdk 29 / cleartext); the
  verified `assets/resources` tree (7,024 files) and the two overlay trees at engine **20042** and
  **30001** against the base **10068**; the byte-identical `ScriptSetting.csv`; the `res.version` /
  `game.ini` fetch mechanism; the 861 plain-text Lua scripts and their per-game distribution; the
  `lib/arm64-v8a` inventory (`c++_shared`, Lua 5.1, three engine libraries); and the fact that no map
  index or map zips ship. See [`APK.md`](APK.md).
- **Reliability:** high for *what this file contains*, with two caveats that stop it being authoritative
  for pristine retail. (1) `META-INF/BNDLTOOL.SF` / `BNDLTOOL.RSA` and `Created-By: BundleTool` with a
  `CN=Android, O=Google Inc.` certificate mean it was **rebuilt from an AAB by bundletool**, not signed
  by the publisher. (2) `assets/resources/game.ini` points at a private `192.168.1.105:8079` host. Either
  is a shipped development default or this copy has been modified — unresolved, so re-check `game.ini`
  and the engine versions on the `arm-v7a` APK before building on them.

## Primary technical sources (third-party projects)

### Blockman-GO-engine-10039 — extracted engine source tree
- https://github.com/Disable-OP/Blockman-GO-engine-10039
- `docs/ARCHITECTURE.md`, `docs/PROJECT_STRUCTURE.md`, `docs/ROADMAP.md`, `README.md`
- **Contributed:** engine module structure ("Lord", GLES2), client/server topology, RakNet/UDP :19130,
  packet naming, worldgen pipeline, Anvil/NBT persistence, Lua scripting, `engine-res-main` tree,
  third-party dependency list, build realities (`armeabi-v7a`, NDK r17c, `gnustl`), LAN co-op as backlog.
- **Reliability:** the most detailed technical source found, but it describes its own target state
  and says so explicitly ("not necessarily the current state"); milestones are in progress. Treat as a
  model of a related build, not a 1.24.4 spec.
- **Caveat:** licence TBD; the repo states the source was extracted and must not be distributed.

### BGFXTeam Open Source — executor
- https://github.com/kingkm00/BGFXTeam---Open-Source
- **Contributed:** the injection model (extra dex, `libBGFX.so` per ABI, smali patch of
  `BlockManEchoesActivity.onCreate`, `SYSTEM_ALERT_WINDOW`), offset-based hooking with IDA/Ghidra,
  per-version maintenance, anti-cheat bypass deliberately withheld.
- **Reliability:** concrete as a method; targets 2.117.1, unmaintained, GPL-3.0.
- **Caveat:** likely treated as cheating; relevant to Menome's legal posture.

### BolderDev/api3 — "Blockman Forge" dispatcher/room server
- https://github.com/BolderDev/api3
- **Contributed:** an API dispatcher and room server, "Mainly compatible with Blockman GO v1.9.17".
  Not the game engine server — no worldgen, no Anvil, no Lua scripts. A separate project from
  BoldDev (bolddev.tech), who claims to be "working on blockman go private engines 10039 and 10068"
  but has no published binary or repository.
- **Reliability:** community, early-stage. Grade **[C]**.

### ZNFDev/BlockmanGO-Android-GameServer
- https://github.com/ZNFDev/BlockmanGO-Android-GameServer
- **Contributed:** server-side attempt with C2S/S2C packets, sessions, state sync; login/handshake
  "implemented / improving", gameplay sync "partial"; one commit.
- **Reliability:** Apache-2.0, early-stage. Corroboration, not a spec.

### darkkpy/blockmango — API wrapper
- https://github.com/darkkpy/blockmango
- **Contributed:** `X-Sign` requirement and why older wrappers broke; discontinued.
- **Reliability:** MIT, discontinued; good evidence of the current auth requirement.

### Sonys9/blockmango-protocol
- https://github.com/Sonys9/blockmango-protocol
- **Contributed:** packet-capture research into raw traffic. No complete protocol spec could be
  verified from it.

### AnikuHere/blockmanvercel
- https://github.com/AnikuHere/blockmanvercel
- **Contributed:** deployment of server/API infrastructure; explicitly **excludes** the minigame engine
  and client. Not a complete private-server stack.

### DaDoge925/bmgo-ktx-to-png
- https://github.com/DaDoge925/bmgo-ktx-to-png
- **Contributed:** confirms a KTX texture container in the asset pipeline. Scope beyond that unknown.

## Version / release sources

### APKMirror — version release pages
- https://www.apkmirror.com/apk/blockman-go-studio/blockman-go-blocky-mods/
- 1.24.1/1.24.2/1.24.3/1.24.4/1.25.3/1.25.6/2.12.3/3.0.0 release pages
- **Contributed:** exact dates and changelogs ("New game: Mist Escape", storage optimisation; 1.25.x
  events), version code **4003** for 1.24.4, and variant sizes (arm-v7a 152.95 MB, arm64-v8a
  155.55 MB, bundle 169.82 MB / base 126.29 MB + 19 splits), 3.0.0 dated 2025-11-21.
- **Reliability:** third-party archive, but the most precise version data available.

### APK4Fun — 1.24.4 listing
- https://www.apk4fun.com/apk/791331
- **Contributed:** a 126.29 MB v1.24.4 APK — matching APKMirror's base APK, not the bundle.

### Official YouTube — Blockman Go 3.0
- https://www.youtube.com/watch?v=-by8CcurWj8
- **Contributed:** "Blockman Go 3.0" as the eighth-anniversary update, new look, more games.

## Community / wiki sources

### namu.wiki / namu.moe — Blockman Go pages
- https://namu.wiki/w/Blockman%20Go, `/미니게임`, `/Bed Wars`, `/Bed Wars/맵`;
  English mirrors at en.namu.wiki and namu.moe
- **Contributed:** mode details — Bed Wars modes/tiers/lobby NPCs/rune wizard/chest merchant/ranked;
  Egg Wars 4×4 and no runes; Sky Wars, Lucky Block, Sky Royale rules; SkyBlock zones; Wool Wars;
  Hide and Seek; 1v1; Maze PVP; Jail Break; and the Game Editor flow.
- **Reliability:** detailed but community-maintained and machine-translated; some entries are dated.
  Grade **[C]**.

### Fandom — Blockman GO : Blocky Mods Wiki
- https://blockman-go-blocky-mods.fandom.com/wiki/Category:Games
- Bed Wars, Egg Wars, Jail Break (+ `/Criminal`), SkyBlock, game lists
- **Contributed:** Bed Wars teams/modes/shops/maps; Egg Wars ore/generator sections (under
  construction); Jail Break police/criminal roles, locations and merchants.
- **Reliability:** undated fandom wiki, largely describing later states. Grade **[C]**.

### FlameAstro BlockMan Go fan page
- https://flameastro.github.io/blockman-go · https://github.com/flameastro/blockman-go
- **Contributed:** concise mode descriptions, Gcubes pricing, launch history (2015 platform, 2017
  Blocky Mods), custom minigames via the editor.
- **Reliability:** fan site. Grade **[C]**.

### Facebook texture-pack post
- https://www.facebook.com/groups/143372231167499/posts/266774815493906
- **Contributed:** the `data/texture_replacements/<page_name>/<texture_name>.png` layout and the
  zip-pack install model.
- **Reliability:** single social post, weakest grade. Most important to verify, since the visual-mod
  design depends on it.

### Google Play — standalone minigame listings
- https://play.google.com/store/apps/details?id=com.sandboxol.indiegame.eggwars
- https://play.google.com/store/apps/details?id=com.sandboxol.indiegame.jailbreak
- **Contributed:** Egg Wars 16 players / 4 teams / island generators / merchants / central island /
  destroy eggs; Jail Break roles. Current store copy, not 1.24.4-specific.

## Official / storefront sources

### blockmango.com
- https://www.blockmango.com/
- **Contributed:** current version **V3.33.1 (2026/11/23)**, package `com.sandboxol.blockymods`, iOS
  App Store ID `1426189000`, publisher strings, "Pioneering Role Play Platform".
- **Reliability:** official, so authoritative for the *current* version — which is why the 1.24.4 target
  is a deliberate choice, not a default.

### Google Play / App Store listings
- https://play.google.com/store/apps/details?id=com.sandboxol.blockymods
- https://apps.apple.com/us/app/blockman-go/id1426189000
- **Contributed:** 100M+ installs, up-to-50-players claim, mode list, VIP/MVP pricing, App Store size
  ~524.8 MB, contact addresses and Discord. Store copy; no technical detail. Current listing
  changelog is 3.29.3 ("Optimize Activity Interface").

### Terms of service
- https://store.blockmango.com/en/terms (effective 2026-04-01)
- https://www.blockmango.com/usage-terms-en.html (Blockman Editor)
- **Contributed:** prohibitions on copying, reverse-engineering, modification and distribution;
  cheat detection that may scan device processes and memory; restrictions on derivative works.
- **Reliability:** official and the strongest evidence of account and redistribution risk.

### Disable-OP scan campaign — 2020 Sept–Nov map archives
- https://github.com/Disable-OP/Scaning-for-2020-Sept-Nov-maps-BG
- **Inspected:** yes — cloned read-only into `/tmp`; `scan/spec_v1.json`,
  `scan/spec_halloween_core.json`, `scan/grid_plan.json`, `scan/grid_worker.py`,
  `scan/verify_map.py`, `scan/zipcheck.py` and `results/final/unique_accounting.json` were read, and two
  of its four test files were run. Nothing was copied into this repository.
- **Contributed:** the CDN object path `sandbox/games/maps/{map_id}.{ts_ms}.zip` on
  `staticgs.sandboxol.com` (the same key shape this project's pack mirrors), the direct-probe + full-CRC
  verification discipline, and one complete negative result: 18,000,252 of 18,000,252 candidates returned
  404 across both 2020 deploy clusters, 0 archives verified (as of 2026-10-05).
- **Reliability:** high for what its own code does (read directly) and for its committed accounting;
  its 2020 host is **not the 1.24.4 client's host** — the APK never names `staticgs` and has no map-list
  literal, so its host assumption is era-specific. Full assessment in [`SCANNER.md`](SCANNER.md).

### christiancombine/Blockmango-2020-src — engine-10068 source + client + maps
- https://github.com/christiancombine/Blockmango-2020-src
- **Inspected:** yes — the tree was listed through the GitHub API (53,121 entries) and its
  `README.md`, `serverConfig.json`, `engine-10068/dev/deploy/*`, `dev/server/CMakeLists.txt`,
  `dev/server/src/main.cpp`, `dev/server/src/Server.cpp` and `res/server/resource.cfg` were read;
  its `dev/server/src/**` was compared file-by-file by git blob SHA with Volkr's copy. Nothing was
  cloned in full (695 MiB) and nothing was copied into this repository.
- **Contributed:** the complete engine-10068 source tree — `dev/` (server, client, logic, deploy),
  `engine-core/`, `minecraft-1.6.2/`, `res/` and a reference `serverConfig.json` — **and
  `engine-map/`, the primary map set**: one map per game for eight games (3,159 entries, 221 MB),
  every one matching the APK's `ScriptSetting.csv` default `MapName` exactly. See
  [`MAPPACK.md`](MAPPACK.md) §13.
  Also the proof that this copy and Volkr's `Project Archive Part1` are the **same tree**:
  141/142 `dev/server/src` files identical after CRLF→LF, 1 identical byte-for-byte, 0 real
  differences. See [`GAMESERVER.md`](GAMESERVER.md).
- **Reliability:** high for its contents (read directly); the README says it needs VS2022 + CMake and
  is not authoritative for rights. It is a Windows-oriented cut (prebuilt `client/game.exe`), so the
  arm64 build path is still an inference.

### Volkr-Learn `Project Archive Part1` — the engine-10068 source as shipped
- `https://raw.githubusercontent.com/Axl-Is-Coding/Volkr-Learn/main/project_archive_part1.tar.xz.{aa,ab,ac}`
  (43,719,140 bytes when concatenated; `xz -t` valid; 5,218 entries) plus
  `project_archive_part2.tar.xz` (16,506,640 bytes). The repo root also carries the
  `Project Archive Part1/` tree, `res_archive_part1..6` chunks and `skin.json`.
- **Inspected:** yes — part 1 was downloaded, concatenated, xz-verified and extracted read-only into
  `/tmp`; `dev/server/src/`, `dev/deploy/*`, `dev/server/CMakeLists.txt`, `dev/server/src/main.cpp`
  and `dev/server/src/Server.cpp` were read and the tree was diffed by blob SHA against the
  christiancombine copy.
- **Contributed:** the same engine-10068 server source, plus the actual build recipe —
  `dev/deploy/build_server.sh` (CMake over `engine-core/dev/engine`, `dev/logic`, `dev/server`) and
  `dev/deploy/Dockerfile` (Ubuntu 14.04, gcc-6, CMake 3.16), and `dev/deploy/build_and_deploy.sh`'s
  runtime file list (`resource.cfg`, `Media/engineVersion.json`, `Media/Scripts/ScriptSetting.csv`,
  `Media/Setting/*.csv`, `GameSetting`, `GameTip`, `recipe/`, `bt/`).
- **Reliability:** high for what the archive contains (read directly). Its own README states
  "Engine 10068 / GameServer integration out of scope this phase", so the archive is provenance, not
  a Menome deliverable. The Volkr repo currently has **no GitHub releases**, so the `localapi-assets`
  pack URLs are not downloadable from it.

### Engine Code source catalog (Dec 2026)
- See [`ENGINE_CODE.md`](ENGINE_CODE.md) for the full catalog and Android compatibility.
- Inspected trees: `Disable-OP/Blockman-GO-engine-10039` and
  `Winshell-User/Blockman-GO-engine-10039` (Android client + Android in-process
  server); Volkr-Learn `Project Archive Part1`,
  `christiancombine/Blockmango-2020-src`, `Winshell-User/Blockman-GO-engine-10068`,
  and `combinelarp/engine-10068-reloadedlabs` (engine 10068; Android client
  shell present, server Linux/Windows only; reloadedlabs checked Dec 2026:
  server source is stock 10068, its Android build is client-only and uses the
  older `gnustl_static` setup; see [`GAMESERVER.md`](GAMESERVER.md) §10);
  `combinelarp/Engine-10096`
  (incomplete Win32-only source reconstruction);
  `Disable-OP/engine-10021-GameServer` (Rust mobile game server, not Lord
  engine source).
- Live backend checks (Dec 26 2026): engine update endpoints and inspected
  `ENGINE_COMMON_V1` packages 10114/10115 contain resources and packed script
  containers (`sandboxol`, `res.pack`), not C++ source; config endpoints return
  APK URLs only.

## Sources explicitly not relied on

- `blockman-go.net/blog/updates` — SEO filler with invented patch notes; excluded.
- `adventuregamestore.com/...private-server...` — generic, self-contradicting SEO; excluded.
- `app.sensortower.com` — third-party estimates; used only for the list of standalone apps.
- Planet Minecraft / MCPEDL "Blockman Go" packs — **Minecraft** recreations, not Blockman Go
  resources. Recorded to avoid future confusion.
