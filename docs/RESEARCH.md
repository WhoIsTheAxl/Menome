# ReMenome — research findings

Research notes on Blockman Go 1.24.4. Grades: **[V]** verified by inspecting a real artifact,
**[R]** reported by a third-party project, **[C]** community, **[I]** inference.

**Status change:** this round produced the first **[V]** evidence, including the app itself. The 1.24.4
APK was downloaded, hashed and unwrapped read-only, alongside the client's own game table
(`ScriptSetting.csv`) and a 149 MiB map pack — see [`APK.md`](APK.md) and
[`MAPPACK.md`](MAPPACK.md). The APK's resource tree, its script tree and its native library
*strings* are now first-hand. No decompiled code was read and no packet has been captured, so the
engine's behaviour and the protocol below are still entirely **[R]**.

## 1. What the target actually is

Blockman Go is a free-to-play sandbox/voxel app published as `com.sandboxol.blockymods` on Google Play
(100M+ installs) and on the App Store. It combines a block world with a library of minigames and a
social layer (friends, group chat, clans). **[R]**

Version facts now nailed down:

| Release | Version code | Date | Changelog |
|---|---|---|---|
| 1.24.1 | — | 2020-12-09 | New game: Mist Escape; storage management optimisation |
| 1.24.2 | — | 2020-12-10 | same notes |
| 1.24.3 | — | 2020-12-11 | same notes |
| **1.24.4** | **4003** | **2020-12-12** | **same notes** |
| 1.25.3 | — | 2020-12-18 | Christmas + New Year events; Galaxy Royal decoration |
| 1.25.6 | — | 2020-12-26 | same + bug fixes |
| 2.12.3 | — | 2021-11 | — |
| 3.0.0 | — | 2025-11-21 | "Blockman Go 3.0", eighth anniversary, new look |
| 3.29.3 / 3.33.1 | — | 2026-10 / 2026-11-23 | current line; "V3.33.1" on the official site |

The changelog for the whole 1.24.x cluster is literally "New game: Mist Escape" plus a storage fix.
So **1.24.4 is the 2020 line, not a recent build**, and the "V3.x" label is a 2025-26 release line.
Menome targets the older one deliberately. **[V]** for dates/version code, **[R]** for the current
version from the official site.

APK availability for 1.24.4, relevant to the "obtain a real client" step:

- APKMirror lists three variants with version code 4003: `arm-v7a` 152.95 MB, `arm64-v8a` 155.55 MB,
  and a bundle of 169.82 MB (base 126.29 MB + 19 splits). **[R]**
- APK4Fun lists a 126.29 MB v1.24.4 APK — the same size as the base APK, not the bundle. **[R]**
- APKPure / Uptodown / APKCombo have index pages but no verified 1.24.4 listing. **[R]**

Note the arm64 variant exists for 1.24.4, which matters against the extracted engine tree's
`armeabi-v7a`-only build claim.

Publisher names vary: *Blockman GO studio*, *Sandbox NETWK. TEC.*, *GVERSE INTERNATIONAL PTE. LTD.*
**[R]**

## 2. What Volkr-Learn actually is

This needed correcting. Volkr-Learn is **not** a general reverse-engineering wiki, not a game-server
emulator and not an engine source reconstruction. Per its own README:

> "Blockman GO 1.24.4 (custom build `com.disabngo.blockynexus`) rebuilt as a fully local single APK —
> the game carries its own API server on `127.0.0.1`, no PC, no tunnel, no internet."

> "Engine 10068 / GameServer integration | out of scope this phase"
> "RongCloud chat transport | offline shim"

It decompiles the 1.24.4 client (`apktool` + `jadx`, 6 dexes), rewires every HTTP host to a loopback
NanoHTTPD server, and replaces the app's REST API with local state. Its own status table claims a full
decompile, 18 Retrofit interfaces / 213 annotated endpoints, 334 routed endpoints all state-backed,
588/588 host checks and 334/334 on-device route assertions. Those are its claims, not reproduced here.

Why it still matters enormously to Menome:

- It is the **only source that names 1.24.4 explicitly and consistently**, and the only one whose
  artifacts (the game table, the resource archives) can be inspected.
- Its docs describe **how the client decides where to connect** — the bootstrap `setBaseUrl` /
  `setBackupBaseUrl`, the `BaseUrlInterceptor` failover, and the per-game `ServerIP`/`ServerPort` in
  the table. That is the groundwork for LAN.
- It proves the HTTP layer is replaceable, which is the prerequisite for offline and LAN-only play.
- It is honest about the boundary: the game socket / game server phase is deferred, so it says nothing
  verified about the gameplay protocol.

Its stated internals, from its own `ARCHITECTURE.md`:

- Primary API host `https://d32gv25kv9q34j.cloudfront.net`, plus a backup tunnel host; local build
  rewires both to `127.0.0.1:18080`. `versionCode 4003`, target platform 29.
- Headers injected by the interceptor: `Access-Token`, `userId`, `appVersion`, `packageName`,
  `androidVersion`, `OS: android`; failover counter in `token.https.count`.
- `usesCleartextTraffic="true"` and a cleartext network-security config — plain `http://127.0.0.1` is
  permitted app-wide, so no TLS interception is needed.
- Response envelope `{"code":N,"message":"...","data":...}`; `code==1` = success, `4/5/429/504` =
  server error, HTTP 401 = forced re-login, anything else runs through per-domain error mappers.
- RSA password contract: `RSA/ECB/PKCS1Padding`, hardcoded 1024-bit X.509 public key, 117-byte chunks,
  Base64 no-wrap; v2 password flows only, v1 login/register send plaintext. Its build swaps the client
  public key for a local one (`scripts/patch_rsa_key.py`).
- Asset model: `ScriptSetting.csv` seeded as the game catalog (59 real games), a 1,165-skin catalog,
  map and dress packs downloaded from GitHub Releases, icons streamed with a CDN proxy fallback.
- Anvil/NBT, Lua, packet formats: **not covered**. Its `NEXT_SESSION_README` repeats "NO GameServer
  work" as a standing instruction across ~50 sessions.

## 3. Engine

The client is **native C++**, not Java/Unity:

- Engine internally called **"Lord"**, a platform-abstract layer with a **GLES2** renderer. **[R]**
- On Android packaged as a native shared library loaded from a Java activity. **[R]**
- A **Win32 shell** exists in the extracted sources, described as legacy. **[R]**
- Game logic lives in a **shared** module linked into both client and server: blocks, chunks, entities,
  NBT, items/inventory, tile entities, triggers, AI and the network protocol. **[R]**
- **Lua scripting** on both sides (LuaJIT in the dependency list) with a C++→Lua binding layer. **[R]**
- Prebuilt third-party deps: FreeImage, FreeType, Lua/LuaJIT, RapidXML, RapidJSON, zlib, g3log, libxl,
  nedmalloc, opengles_v2, pfs, dirent. **[R]**
- Build constraints: 32-bit `armeabi-v7a` only, NDK r17c, legacy `gnustl_static` (removed in NDK r22);
  arm64 needs a `gnustl → c++_shared` migration. **[R]**

That tension with §1 is now resolved, and the fork was the misleading side: the shipped 1.24.4 client is
**`arm64-v8a` with `libc++_shared.so`**, not `gnustl`. The "32-bit only, NDK r17c, `gnustl_static`"
constraint describes the extracted engine fork, not the retail app. **[V]**

From the APK, verified: `libBlockMan.so` (38.8 MB) contains the string **`Lua 5.1`** and `LORD::`
symbols, so the engine really is called "Lord" and the scripting level is **Lua 5.1** — not LuaJIT at a
newer language level, as the dependency list implied. There are also **three** engine libraries,
`libBlockMan.so` / `libBlockManv2.so` / `libBlockManv3.so`, matching three resource trees at
`engineVersion` 10068 / 20042 / 30001 (see [`APK.md`](APK.md) §5). **Menome must think in engine
generations, not in one engine.**

## 4. Client/server model and network protocol

The game is **server-authoritative**; the client never generates the world. **[R]**

Now partly verified at the configuration layer. The client's `ScriptSetting.csv` carries, per game,
`ServerIP` and `ServerPort`:

- `127.0.0.1` and **`19130`** for all but two rows; `g1046` (Bedwars Hall) and `g1056` (Tower Defense)
  use `19131`. In the local build the IP is loopback because it was rewired. **[V]**
- That means **where to connect is per-game data read by the client**, which is the single most useful
  fact for LAN: a listen server only has to be reachable at that address, no packet rewriting needed to
  address it. **[V]** for the mechanism, **[I]** for retail behaviour.

Unverified protocol layer, from the engine fork (`C2SPackets.h` / `S2CPackets.h`, RakNet over UDP):
`C2SRequestChunk`, `C2SRequestChunkBulk`, `S2CChunkData`, `S2CBlockChange`, `S2CMultiBlockChange`,
`S2CWorldInfo`; `DataPacket` / `NetDataStream` / `Serializer` for the wire format. **[R]**

Also reported: one `RoomManager` room per running world with a fixed seed, Anvil chunk persistence,
MySQL/Redis for profiles/rooms/economy, and a chat module separate from the game protocol. **[R]**

### LAN implications

- The address is configurable per game, and the dispatch response can also carry it (`gaddr` as
  `host:port`, split by the client). Either path can point a client at a LAN host. **[R]**
- No LAN mode or listen server exists in the original; the engine fork lists LAN co-op as backlog and
  declares peer-to-peer/listen-server out of scope. **[R]**
- Still missing: the actual packet contract, so no LAN session can be completed. Addressability is
  solved; authority and payload are not.

## 5. HTTP API surface

Separate from the gameplay protocol, and the best-mapped layer:

- 18 Retrofit interfaces / 213 endpoints across auth, economy, shop, dress, scrap, clan, friends,
  group chat, pay/wallet/VIP, events, video, platform. **[R]**
- Auth: visitor/register/login ×3/token renew/logout; **`X-Sign`** is required by the live API. **[R]**
- A local replacement server is demonstrated to work (NanoHTTPD, 334 routes, persistent JSON state,
  URL rewiring, watchdog resurrection). **[R]**
- `X-Sign`'s algorithm is not published; the wrapper that failed on it is discontinued. **[R]**

This layer is the one Menome can build on first, and it is where the LAN/offline work starts.

## 6. Modding and injection precedent

The proven model, still **[R]**: extra `classesNN.dex` plus `libBGFX.so` per ABI in `assets/`, a smali
patch of `BlockManEchoesActivity.onCreate()`, storage + `SYSTEM_ALERT_WINDOW` permissions, and
behaviour driven by **hardcoded native offsets** found with IDA/Ghidra and re-found per version. The
executor targets 2.117.1, is unmaintained, and withholds its anti-cheat bypass.

For Menome's modding system, the verified pack format points at a much better surface: **mods as data**
— `config.yml`, `AppProps.csv`, `KeepItem.csv`, `SkillConfig.csv`, `lang/*.lang`, and name-addressed
texture replacement — rather than offsets. Lua remains the likely code surface. **[I]**

## 7. Resources and assets

Full detail in [`RESOURCES.md`](RESOURCES.md), map format in [`MAPPACK.md`](MAPPACK.md). Summary:

- A map pack is **Anvil region files + `config.yml` + four CSVs + two `lang` files +
  `checksums.md5`** (verified on `m1008_1`, 11 files). A map is data, not a world save. **[V]**
- `map_index.json` lists every map with `mapId`, `mapName`, `mapIcon`, `mapZipUrl`, `mapSpawnPos`; 71
  entries matched 1:1 the 71 map zips in the inspected pack. **[V]**
- Old map versions ship alongside current ones (`m1014_old`). **[V]**
- `checksums.md5` covers every file in the map, so editing a map means re-signing it. **[V]**
- The APK's own resource layer is **verified**: `assets/resources/{resource.cfg,res.version,game.ini,
  recipe/,Media/}` — 7,024 files, 210.7 MB — plus two overlay trees, `resourcesv2` and `resourcesv3`.
  There are no `res_archive_part*` archives in the APK at all; those are third-party dumps of this
  tree. See [`APK.md`](APK.md) §3 and §5. **[V]**
- **Game logic ships as readable Lua 5.1 source** — 861 `.lua` files, not bytecode. Almost all of it is
  Bedwars (40 `BaseGame` + 1,795 `ClientGame` files); Eggwars, Skyblock-main and Jailbreak have no
  `BaseGame` directory at all. **[V]**
- **No map zips and no `map_index.json` ship in the APK.** The only terrain is nine loose Bedwars
  `.mca` region files under `GameSetting/…/BedWar/map/`. **[V]**
- Community texture overrides use `data/texture_replacements/<page>/<texture>.png`. **[C]**
- A `.ktx → PNG` conversion tool exists, confirming a KTX texture container in use. **[R]**

## 8. Game Creation System precedent

Blockman Go ships a **Game Editor** app: name + template, a level work screen, multi-level games,
publishing via "Multiplayer Testing" / "My Games" / "Excellent Games". A PC editor exists but is gated
behind a Discord request. **[R]**

The verified pack format makes the system concrete: a created game needs terrain, a rules file,
item/skill tables and localisation — all data. Menome's creation tool can target exactly that shape,
and the Game Version System falls out of it (a version is a map pack). **[I]**

## 9. What could not be established

- No official SDK, API documentation or file-format spec exists publicly. **[R]**
- No verified packet contract, packet ids or payload layouts for 1.24.4 — no capture inspected. **[I]**
- No `X-Sign` algorithm. **[R]**
- ~~No verification that 1.24.4 uses the `ScriptSetting.csv` schema~~ — **verified**: the APK ships the
  identical file, `md5 f1e9c87d…`. Caveat: it is the same bytes as Volkr-Learn's copy, so it is one
  source, not two. **[V]**
- What the `EngineVersion` scale 90007 / 90900 *means*, now that 10068 / 20042 / 30001 are known to be
  engine builds with their own resource trees. **[I]**
- ~~No confirmation that a retail APK ships `resource.cfg` / `Media/` internally~~ — **verified**, see
  [`APK.md`](APK.md). **[V]**
- **New:** whether the inspected build is representative of pristine retail at all — it is re-signed by
  bundletool and its `game.ini` points at a private `192.168.1.105`. **[I]**
- Why only `g1008` has engine/script level `90007` while every other row is `90900`. **[I]**
- No official "Game Version System" documentation; the feature name is unverified. What exists is the
  map-variant mechanism. **[I]**
- No evidence of an official LAN mode at any version. **[I]**
- Anti-cheat details are deliberately withheld by the executor project. **[R]**

## 10. Recommended next steps

0. **Done:** the 1.24.4 APK was obtained, hashed and triaged read-only — see [`APK.md`](APK.md).
1. **Re-check the two `game.ini`/engine-version findings on the `arm-v7a` APK.** The inspected file is
   re-signed and carries a private LAN host in its resource updater, so these few facts need a second
   source before anything is built on them. Cheap and decisive.
2. **Read one Bedwars rules file end to end** (`BaseGame/…/BedWar/main/game/config/BaseGameConfig.lua`,
   `GainsConfig.lua`, `KillBroadCastConfig.lua`). That is the smallest *complete* rules reference in
   existence and the real start of Phase 1 — it is readable source, not a hypothesis.
3. **Diff the three `resource.cfg` trees** to learn the overlay order the client uses across engine
   generations 10068 / 20042 / 30001.
4. **Read the other three modes' `config.yml`** (Eggwars, Jailbreak, Skyblock) from the map pack and diff
   them against Bedwars — still the only way to compare modes, since the APK ships no `BaseGame` logic
   for them.
5. **Enumerate the packet protocol** from the native library — still the hard dependency for LAN, and
   still not obtainable from the APK.
6. **Decide the modding surface** (data packs + Lua first, offsets only as fallback) and the asset
   route (a/b/c in `PLAN.md`).
