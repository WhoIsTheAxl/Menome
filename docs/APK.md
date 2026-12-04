# The 1.24.4 APK — triage report

The first artifact inspected that is **the app itself**, not a pack or a fork's copy. It was downloaded,
hashed and unwrapped read-only: no decompilation of code, no patching, nothing executed. Every quoted
number below came from the file in this workspace.

Grades as in `RESEARCH.md`. This document is **[V]** for *what this file contains*. It is **not** [V]
for *what retail 1.24.4 contains*, for one reason explained in §1.

## 1. Source and integrity — read this first

- **Bytes:** 163,103,923 (155.55 MiB), single `arm64-v8a` APK, not a split bundle.
- **SHA-256:** `e58ceb78a55e5bc0ad006a6b8c44ac2c1c16c41834fb57e7048a8179f93b1e48`
- **Origin:** a shared Dropbox link supplied by the project owner; the size matches APKMirror's
  `arm64-v8a` 1.24.4 variant and the `4003` version code matches the verified release.
- **Signature: not the publisher's.** `META-INF/` carries `BNDLTOOL.SF` / `BNDLTOOL.RSA` and the
  manifest says `Created-By: BundleTool`. The certificate subject is
  `CN=Android, O=Google Inc., OU=Android` — bundletool's default re-signing key, not Blockman Go's.
  So this file was rebuilt from an **AAB by bundletool** (APKMirror's normal practice for
  bundle-only releases). Contents are probably faithful; authorship and integrity are not provable
  from the file alone.
- **A second oddity:** `assets/resources/game.ini` points at a private LAN address,
  `httpServer = http://192.168.1.105:8079/patch/android/` (listed twice, then `versionFile =
  res.version`, `fileListName = filelist.list`). Either a shipped development default that the app
  overwrites at runtime, or this copy has been modified. **Unresolved**, and the reason this document
  does not claim to describe pristine retail.

Practical consequence: **treat every finding here as "this build",** and re-check the few that
architecture depends on (the fetch mechanism, `EngineVersion` values) against a second source — the
`arm-v7a` APK or the APKMirror bundle — before relying on them.

## 2. Package facts

Verified from the binary manifest:

| Field | Value |
|---|---|
| Package | `com.sandboxol.blockymods` |
| App name | `Blockman GO` |
| `versionName` | `1.24.4` |
| `versionCode` | `4003` |
| `minSdkVersion` | `16` |
| `targetSdkVersion` | `29` |
| Entry activity | `com.sandboxol.blockymods.view.activity.start.StartActivity` |
| Signed | yes (v1 block present, see §1 for whose key) |
| `usesCleartextTraffic` | present |

Two cross-checks land: `4003` and `1.24.4` match the version table exactly, and
`usesCleartextTraffic` confirms Volkr-Learn's claim that plain `http://` is permitted app-wide — which
is what makes a loopback or LAN replacement server possible without TLS interception. **[V]**

Legacy activities are still in the manifest: `com.sandboxol.blockmango.BlockManEchoesActivity` (the
exact class the public executor patches in smali), plus `com.sandboxol.blocky.activity.StartMcActivity`
and `com.sandboxol.blocky.service.McProcessChangeDataService`. The injection surface described in
`ARCHITECTURE.md` §6 is therefore real and still shipped. **[V]** for existence, **[R]** for the method.

## 3. The layout

12,032 zip entries. `assets/` is 7,535 files / 227.7 MB of it, of which the engine resource tree
(`assets/resources/Media/`) is **7,024 files / 210.7 MB** — i.e. the game art dominates the download.

| Top level | Entries | What it is |
|---|---|---|
| `assets/` | 7,535 | engine resource tree, JSON configs, ad SDK payloads |
| `res/` | 4,064 | standard Android UI resources (`layout/`, `drawable-*/`, `mipmap-*/`) |
| `classes*.dex` | 5 | Java/Kotlin app code, 31.7 MB total |
| `lib/arm64-v8a/` | 12 | native libraries, see §7 |
| `kotlin/` | 265 | Kotlin stdlib metadata |
| `META-INF/` | 63 | signature + `androidx.*.version` markers |

There are **no `res_archive_part*` archives** anywhere in the file. Those split `.tar.xz` dumps
described in `RESOURCES.md` are dumps of *this* tree published by a third party, not something the APK
ships. That resolves the ambiguity that document flagged. **[V]**

## 4. The game table — the file we already had, byte for byte

`assets/resources/Media/Scripts/ScriptSetting.csv` is in the APK, and it is **identical** to the copy
Volkr-Learn publishes: same 62 data rows, same `md5 f1e9c87d661cbf7905190e0cb111379a`.

That cuts both ways, and the honest reading matters:

- **Good:** the table in `MAPPACK.md` is not a fork's invention. It is the client's own file, so the
  roster, `MapName`, `ServerIP`/`ServerPort` and `EngineVersion` columns are real. Note the retail
  `MapName` values carry a path prefix (`maps/g1008/m1008_2`), which is consistent with the fork's
  normalisation.
- **Weaker than it looked:** Volkr-Learn's copy is no longer *independent corroboration* of the retail
  table. Both are the same bytes, from the same lineage. One source, not two.

Also in the APK: `assets/game_list.json`, **85 ids** — the client's display catalogue, and it is not
the same set as the table:

- 38 ids appear in both.
- **24 table ids are absent from `game_list.json`** (including all four Bedwars ids `g1008`,
  `g1046`, `g1061`, `g1062`, plus `g1018`, `g1048`–`g1050`, `g1014`, the `g30xx` rows and the three
  templates) — so the table is a superset of what the client currently advertises.
- **47 ids are in `game_list.json` only, and every one of them is a `g2…` id** — `g2001`–`g2035`,
  `g2000523`, `g20000031`, `g20047352`, … Those are **player-created games**: the Game Creation
  System's catalogue is server-driven, and the client just lists ids it is given. That is the first
  direct evidence for the creation system as an id space rather than a separate mode. **[V]** for the
  id range, **[I]** for the reading.

## 5. The resource tree, and three engine generations shipped at once

`assets/resources/` is the engine's resource root, exactly as the extracted tree described:

```
assets/resources/
├── resource.cfg                master search-path manifest ("FileSystem = Media/" etc.)
├── game.ini                    resource updater: httpServer, versionFile, fileListName
├── res.version                 {"version":"4.770.0.0","filelistmd5":"f9bd6e2d…","fileCount":7500}
├── game_res_version.json       {"g1046": 41238531}
├── version.json                {"version":1}
├── recipe/                     471 entries
└── Media/                      7,024 entries, 210.7 MB
    ├── Scripts/    2,730     ├── Skins/      1,767     ├── Textures/    819
    ├── Actor/        611     ├── GUI/          534     ├── Effects/     310
    ├── Sound/        106     ├── LordCore/      67     ├── Setting/      33
    ├── Decorate/      26     ├── Lang/          17     └── engineVersion.json
```

`LordCore/` in the shipped tree, plus `LORD::` mangled symbols in `libBlockMan.so`, confirm the
engine's internal name is genuinely **"Lord"** — that claim is now **[V]**, not just a fork's README.

**Three engine generations ship side by side:**

| Tree | `engineVersion.json` | `res.version` | `fileCount` |
|---|---|---|---|
| `assets/resources` | **10068** | `4.770.0.0` | 7,500 |
| `assets/resourcesv2` | **20042** | `4.790.0.0` | 26,114 |
| `assets/resourcesv3` | **30001** | `4.644.0.0` | 23,585 |

`resourcesv2` and `resourcesv3` are **overlay trees**, not full copies: their `resource.cfg` says
"old engine — so the new engine and the old engine can de-duplicate; the new engine uses the old
engine's resources directly" and mounts `../app_resources/Media/…`. All three share the same
`filelistmd5`, which is probably a placeholder rather than a real filelist hash.

This is the single most useful result in the triage. The client is a **multi-generation resource
engine**: one `Media/` root at engine 10068, plus overlay roots for engine 20042 and 30001. "Game
Version System" in Menome is not a bolt-on — the shipped client already does exactly this shape,
keyed by a resource version tuple. **[V]** for the mechanism, **[I]** for how versions map to games.

It also settles a contradiction: `engineVersion.json` is **10068**, matching "Engine 10068" in the
protocol work, while `ScriptSetting.csv`'s `EngineVersion` column is `90007`/`90900`. Those are two
different scales — a script/plugin compatibility level per game, not the engine build. **[I]** on
what the 9xxxx scale means.

## 6. The game logic ships as readable Lua — and almost all of it is Bedwars

`Media/Scripts/` holds **861 `.lua` files**, and they are **plain text source**, not bytecode: the
first bytes are `---\n--- Generated by EmmyLua…`, and files start with `require "base.define.BlockID"`
and friends. `libBlockMan.so` reports **`Lua 5.1`**, so that is the language level.

Three trees, by role:

| Tree | Files | Contents |
|---|---|---|
| `BaseGame/` | 220 | shared/server-side game logic, per game group |
| `ClientGame/` | 2,359 | client-side UI, shops, animation, custom shop handlers |
| `GameSetting/` | 220 | per-game **data**: CSV, YAML, map regions, `plugins/` |

Per-game distribution is stark:

| Game dir | `BaseGame` | `ClientGame` | `GameSetting` |
|---|---|---|---|
| **`BedWar`** | **40** | **1,795** | yes (CSV, YML, `map/`, `plugins/`) |
| `TowerDefense` | 44 | 45 | — |
| `TowerDefenseHall` | 30 | 25 | — |
| `SkyBlock` | **0** | 51 | 19 + 18 (mining / production) |
| `LiftingSimulator` | 0 | 66 | — |
| `SkyWarLuckyBlock` | 1 | 28 | — |
| every other mode | **0** | 2 (a stub) | — |

So: **Bedwars is effectively the only minigame whose rules ship readable.** Eggwars, Skyblock-main
and Jailbreak have no `BaseGame` directory at all — their logic lives with the map pack or the
server. Menome's four-game slate is therefore not equally tractable, and the plan should stop
pretending it is: **Bedwars is the one game we can read end to end**, and it is the right first port
for exactly that reason.

What Bedwars ships, readable: `main/common/config/` (`Define`, `ItemConfig`, `StoreConfig`,
`CustomShopConfig`, `LicenseConfig`, `TaskConfig`, `BlockShopConfig`, `BuffConfig`, `SoundConfig`),
`info/` (`GameInfo`, `PlayerInfo`, `TeamInfo`), `manager/`, and `game/config/` (`Area`,
`BaseGameConfig`, `BlockConfig`, `CommandSettingConfig`, `CustomSceneConfig`, `ExpConfig`,
`GainsConfig`, `HonourConfig`, `KillBroadCastConfig`, …).

## 7. Native libraries — arm64, `c++_shared`, and the vendored SDKs

12 libraries, all `arm64-v8a`:

| Library | Size | What it is |
|---|---|---|
| `libBlockMan.so` | 38.8 MB | the engine; contains `Lua 5.1`, `LORD::` symbols |
| `libBlockManv3.so` | 14.1 MB | engine generation 3 |
| `libBlockManv2.so` | 10.5 MB | engine generation 2 |
| `libClothesPreview.so` | 6.5 MB | avatar/cosmetic mesh preview |
| `libtersafe2.so` | 4.66 MB | Tencent anti-cheat |
| `libfmod.so` | 1.14 MB | audio |
| `libRongIMLib.so` | 1.07 MB | RongCloud IM — confirms the chat transport |
| `libc++_shared.so` | 1.06 MB | **`c++_shared`, not `gnustl`** |
| `libsqlite.so`, `libtprt.so`, `libpush.so`, `libtencentloc.so` | < 1 MB | storage, tracking, push, location |

Two corrections follow. First, **the shipped 1.24.4 client is arm64 and already uses
`c++_shared`** — the "32-bit `armeabi-v7a`-only, NDK r17c, `gnustl_static`" constraint in
`ARCHITECTURE.md` describes the *extracted engine fork*, not the retail app. The migration that
document treated as a prerequisite has already happened in the real client. Second, the three
`libBlockMan*.so` libraries match the three resource trees: **one native library per engine
generation.**

That also explains the `LORD` symbol duplication in a 38.8 MB library, and means a Menome build
targeting 1.24.4-era assets must think in *generations*, not in one engine.

The same RTTI names give up the **packet contract** without any decompilation: `strings` shows
`C2SPacket<C2SPacketType10, NETWORK_DEFINE::PacketPlayerActionType>`-style names, i.e. the
`C2SPacketType` / `S2CPacketType` enums with their payload types — **155 client→server and 321
server→client ids**. Documented in [`PROTOCOL.md`](PROTOCOL.md).

## 8. Maps: not shipped, except one

**There are zero `.zip` files and no `map_index.json` in the APK.** The 71-map pack and its registry
belong to the fork and to the distribution channel, not to the client.

The only terrain in the file is nine Anvil region files:

```
Media/Scripts/GameSetting/g1001_g1030/BedWar/map/r.0.0.mca … r.5.0.mca
```

`r.0.0.mca` is 2,039,808 B and starts `00 00 02 01` — a standard Anvil location table, not gzip.
A 6×1 region strip is a small map, and it sits inside the *game setting* directory rather than a
`maps/` root, so this is the local/offline map a mode can carry rather than the retail map pipeline.

Together with `game.ini` (`versionFile`/`fileListName`, an `httpServer` patch root) this answers the
top open question: **the table ships, the map index and the maps do not.** Version selection is
therefore "local table + fetched pack", not "install-time bundle". **[V]** for what is and is not in
the file, **[I]** for the retail flow, given §1's caveat.

## 9. Hosts

Real first-party hosts found in the dex: `static.sandboxol.com` (18 references),
`mods.sandboxol.com`, `www.blockmango.net`. The rest are ad/analytics SDKs (AdColony, Vungle,
AppLovin, Supersonic, AdMob, Facebook, Firebase/Crashlytics, Umeng, Pangle).
`assets/networks.json` is just a list of those ad networks with their detection classes.

`mods.sandboxol.com` is the useful one: it is the resource/mod host, as distinct from
`static.sandboxol.com` (content) and the CloudFront API host Volkr-Learn names.

## 10. What this answers

Against `PLAN.md` §9:

1. **Does a retail-era APK ship `ScriptSetting.csv`, a map index and maps, or fetch them?**
   **Answered for this build:** the CSV ships; no index and no map zips; `game.ini` describes a
   `patch/android/` fetch (`res.version` + `filelist.list`). → "local table + fetched pack".
2. **What is the 1.24.4 packet contract?** **Partly answered:** ids and payload types were read
   from the library's RTTI ([`PROTOCOL.md`](PROTOCOL.md)); field order and framing still need a
   capture.
3. **What distinguishes `EngineVersion` 90007 from 90900, and how either relates to "Engine 10068"?**
   **Partly answered:** 10068/20042/30001 are engine builds with their own resource trees; 90007 and
   90900 are a separate per-game script scale. What 9xxxx *means* is still open.
6. **Can the client be pointed at a LAN endpoint?** **Confirmed at the configuration layer:** the
   address is per-game data in a file the client reads, and cleartext is allowed. The retail `game.ini`
   host question is now the thing to check, not the principle.
7. **Is the official editor's format the same pack shape?** **Partly:** a mode can carry loose
   `.mca` regions plus its own CSVs/YML inside the resource tree, so region files are not
   zip-only. A full exported game has still not been compared with `m1008_1`.

## 11. What this still does not answer

- Whether a **pristine** retail APK matches this file (§1) — the two things to re-check on a second
  source are `game.ini` and the `EngineVersion` values.
- What the `9xxxx` script scale means, or why only `g1008` differs.
- How the client chooses between the three engine generations, and whether a game id pins a resource
  version tuple.
- Anything about packets, ids or payloads.
- What `checksums.md5` is enforced against, now that map zips are known to be fetched.
- Whether the `g2…` ids in `game_list.json` are player-created games (see §4) — the reading, not the
  ids, is an inference.
- What `X-Sign` is, and how login works against a replacement HTTP layer.

## 12. Next

- [x] Download, hash and list the APK — done (sha256 `e58ceb78…`, 12,032 entries).
- [x] Check for `ScriptSetting.csv`, `map_index.json`, map zips, `resource.cfg`, `Media/` — done.
- [x] Read the manifest — done (1.24.4 / 4003 / minSdk 16 / targetSdk 29 / cleartext).
- [x] Inventory the native libraries — done (arm64, `c++_shared`, Lua 5.1, three engine libs).
- [ ] Re-check `game.ini` and the engine versions on the `arm-v7a` APK, to settle §1's caveat.
- [x] Read one Bedwars rules file in full (`main/game/config/BaseGameConfig.lua`,
      `KillBroadCastConfig.lua`, `GainsConfig.lua`) — done; `TeamConfig.lua` was read end to end and
      the rules are written down in [`BEDWARS.md`](BEDWARS.md). The `setting/*.csv` tables it loads
      are **not** in the APK.
- [x] Extract the packet enum and payload types from `libBlockMan.so` — done (155 C2S / 321 S2C);
      see [`PROTOCOL.md`](PROTOCOL.md).
- [ ] Diff `resources` / `resourcesv2` / `resourcesv3` `resource.cfg` to understand the overlay order.
- [ ] Open `Media/Scripts/GameSetting/g1001_g1030/BedWar/plugins/block_plugin/` — custom blocks.
- [ ] Open the `r.0.0.mca` region file and confirm it holds chunks (NBT decompression).

Carry the caveat from §1 into everything built on this: it is one build, re-signed, with one
unexplained LAN address in its resource updater config.
