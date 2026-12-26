# Engine Code — source trees, Android support, and backend limits

**Engine Code** here means the C++ source tree of Blockman GO's "Lord" engine
(client, shared logic, engine core, game server, and resource tree), like the
engine-10068 source shipped in Volkr-Learn's `Project Archive Part1`.

Grades: **[V]** verified by direct inspection, **[R]** reported by a project or
search result, **[C]** community, **[I]** inference.

## 1. What the live backend can and cannot serve [V]

Checked live on 2026-12-26 through `scripts/bmg_client.py`, and by downloading
and opening engine packages:

- `GET /game/api/v2/games/app-engine/check-update`,
  `GET /game/api/v2/games/pc-engine/check-update`,
  `GET /game/api/v1/games/engine4/check-update`, and
  `GET /game/api/v2/games/preview/common/check-update` return URLs for
  `ENGINE_COMMON_V1/V2/V3/V4` packages and per-game `GAME` zips. They do not
  return source archives.
- Inspected common packages: engine `10114` (7,056,470 bytes, 1,386 entries)
  and engine `10115` (971,106 bytes, 19 entries). Both contain `Media/` assets,
  shaders, JSON configs, `Media/Scripts/ScriptSetting.csv`, and packed script
  containers `Media/Scripts/Engine/sandboxol` and `res.pack`. No `.cpp` or `.h`
  engine source was present. The `sandboxol` and `res.pack` files are binary
  containers, not plain-text Lua.
- `GET /game/api/v1/games/engine` returns HTTP 200 with API code `2002`
  `game not exist` (with `gameId=g1046` and engine params). The 3.36.1 Retrofit
  table only defines `PUT /game/api/v1/games/engine` (`countUploadVersion`, a
  telemetry call with `engineVersion`, `newEngineVersion`, `thirdEngineVersion`).
  It is not a source or engine download.
- `/config/files/` serves named JSON config files. `blockmods-config-v1`
  returns app settings; `game_resource_config` returns code `6`
  `AUTH FAILED, EMPTY PARAM`.
- Version config endpoints return APK URLs, not source:
  - `/config/files/blockymods-check-version` -> MTP APK v2.24.1 with
    `engine1-10090-engine2-20074-engine3-30038`.
  - `/config/files/blockymods-official-check-version` -> 3.36.1 APK with
    `engine1-10114-engine2-20084-engine4-40040`.
  - `/config/files/game/pkg/check-version?gameId=g1046` -> old version data
    with a dead KS3 APK URL.
- `http://bstaticgs.sandboxol.com/files/upload/` returns HTTP 200 with
  `Content-Type: application/x-directory` and an empty body. Listing parameters
  (`?list-type=2`, prefixes) also returned empty bodies. No open source bucket
  was found.

**Conclusion:** backend extraction gives engine resource packages, old APKs,
and compiled `libBlockMan*.so` binaries, plus (for older APKs) plain-text Lua
game scripts. It does **not** give Lord C++ engine source. Engine source comes
from public source repositories and archives. Use
`scripts/extract_apk_engine.py` for APK engine resources/libraries and the
collector `engines` source for `ENGINE_COMMON_*` packages.

## 2. Android-compatible Engine Code

### 2.1 Engine 10039 — Android client and Android server [V]

- `https://github.com/Disable-OP/Blockman-GO-engine-10039` (primary)
- Fork with extra workflows: `https://github.com/Winshell-User/Blockman-GO-engine-10039`
  (`android-build.yml`, `android-test-redroid.yml` present).

Contents: complete extracted tree under `engine-main/` (`client/`, `logic/`,
`engine/`, `libraries/`, `clothes/`, `server/`) plus `engine-res-main/`.

Android support:
- Android client `libBlockMan.so`: NDK + GLES2; Gradle shell at
  `engine-main/client/Shells/Android/Blockmango`.
- Android game server `libGameServer.so`: runs in-process on the phone via JNI
  and listens on `127.0.0.1:19130`; Android server CMake target and JNI entry
  are present.
- NDK build files: `engine-main/client/ApkBuild/jni/Android.mk` and
  `Application.mk`.
- Current ABI is `armeabi-v7a` with `gnustl_static`; `arm64-v8a` is planned
  after the `c++_shared` migration. Its own roadmap says arm64 is not done.

Other targets: Win32 client shell and Linux game server. Caveats: the repo says
M1 is in progress and its `ARCHITECTURE.md` describes target state; the CI is
manual-dispatch and expects missing prebuilt deps to fail; the extracted code
has no resolved licence and is marked private/non-distributable.

Related Android fork (not cloned here): `LucasiSetenforce/Blockman-GO-engine-10039`.
Search results say it adds renderer/chunk fixes, Android startup crash fixes,
standalone API scaffolding, and workflow updates. Its own note says arm64
compatibility is not proven unless the native libraries are built and verified.
Treat as **[R]**.

### 2.2 Engine 10068 — Android client, no Android server target [V]

The engine-10068 tree contains an Android client shell and Gradle/NDK build
files. The server target is Linux/Windows only: no Android.mk, Application.mk,
or Gradle project exists under `dev/server`.

Copies of the same tree:

- **Volkr-Learn `Project Archive Part1`**
  `https://github.com/Axl-Is-Coding/Volkr-Learn` (also
  `project_archive_part1.tar.xz.aa/.ab/.ac` in the repo root):
  contains `Project Archive Part1/dev/client/Shells/Android/Blockmango/build.gradle`,
  `.../linuxBuild`, `.../dev/client/ApkBuild/jni/Android.mk`, and
  `.../dev/server/CMakeLists.txt`. `linuxBuild` accepts `armeabi-v7a`,
  `arm64-v8a`, and other ABI options.
- **`christiancombine/Blockmango-2020-src`**
  `https://github.com/christiancombine/Blockmango-2020-src`:
  same tree with `engine-10068/`, `client/`, and `engine-map/`. Android shell
  has `buildAndroid`, `buildAndroid.bat`, `linuxBuild`, `build.gradle`, and
  `pullcore.sh`. Its README recommends VS2022/CMake for Windows, but the
  Android files are present. No licence file.
- **`Winshell-User/Blockman-GO-engine-10068`**
  `https://github.com/Winshell-User/Blockman-GO-engine-10068`:
  15,034 files with `dev/`, `engine-core/`, `minecraft-1.6.2/`. Adds
  `.github/workflows/android.yml` (manual NDK r16b build of modules),
  `apk.yml`, and `build.yml`. No licence file. Build success was not checked.
- **`combinelarp/engine-10068-reloadedlabs`**
  `https://github.com/combinelarp/engine-10068-reloadedlabs`:
  modified 10068 fork (21,473 files, 28 commits, Oct 2026; the repo description
  is "slop asf modified engine-10068 src"). Checked against
  `Winshell-User/Blockman-GO-engine-10068`: `dev/server` differs only in
  `WinServer.sln`, a behaviac debug define, and `bettergs.ico`. There is no
  Android server build file. The Android instructions and
  `dev/client/Shells/Android/buildAndroid.bat` build only the client (NDK
  r15c/r16b, `armeabi-v7a`, `gnustl_static`). The readme's "ForkProtocol"
  claim is not visible in the server source; the changed client files adapt
  C++14 template code to an older compiler. Use the Volkr tree below instead;
  no licence file.

Note: earlier `SERVER_COMMUNICATION.md` wording "builds Linux, not Android"
applies to the **server**; the same source tree does include an Android client
shell. Engine 10068 has no public Android server build.

## 3. Non-Android or partial Engine Code, and related server code

### 3.1 Engine 10096 — partial Win32-only reconstruction [V]

- `https://github.com/combinelarp/Engine-10096`
- 1,167 files: `client/`, `engine/`, `libraries/`, `logic/`.
- `client/` has only `client/Shells/Win32/WinShell/` (two files); there is no
  `Shells/Android`, Gradle project, or `Android.mk` (apart from a LuaJIT
  prebuilt `libraries/src/luajit/prebuilt/android/Android.mk`). There is no
  server directory.
- README says it is a source reconstruction of engine 10096 from a decompiled
  Winshell, using headless IDA and AI, and that source was not fully recovered.
- `LICENSE` is BSD-3-Clause text naming christiancombine (2026). The underlying
  engine code is proprietary and the reconstruction is incomplete. Treat as
  reference only, not Android-compatible.

### 3.2 Engine 10021 — Rust mobile game server, not Lord engine source [V]

- `https://github.com/Disable-OP/engine-10021-GameServer`
  (by christiancombine).
- Contains `ReloadedMods-GameServer-master/rust` (crate `bgserver`), vendored
  RakNet shim, Lua 5.1 via `mlua`, and SQLite via `rusqlite`.
- README describes a mobile game server for BlockyMods engine 10021:
  login, roles, positions, chat, teams, money, inventory, shop, merchants,
  vehicles, doors, blocks, chests, disconnect cleanup.
- Build: `cd rust && cargo build --release`.
- No Android build config was found. It is cross-platform Rust, so Termux or
  NDK cross-compilation may be possible, but this is unverified **[I]**. It is
  not the Lord C++ engine source.

### 3.3 Other related projects

- `ZNFDev/BlockmanGO-Android-GameServer` — custom Android game server
  implementation for BlockmanGO. Early stage: login/handshake
  "implemented/improving", gameplay sync "partial", one commit (per
  `docs/SOURCES.md`). Apache-2.0. Android game server, not Lord engine source.
- `MrMahinshhdjd/Build-GameServer-68` — Linux GitHub Actions build entrypoint
  for the engine-10068 GameServer from `christiancombine/Blockmango-2020-src`.
  Not Android.
- `AnikuHere/blockmanvercel` — API/server infrastructure only; explicitly does
  not provide the engine or client. Not Engine Code.
- `AnikuHere/masterblockman` — package of "BlockmanEngine V1/V2" files, maps,
  API and server files. The current repo has only 444 files and its README says
  files are missing and points to an external RAR. It is not verified engine
  source.
- `VortexDev1/BlockmanGo-LordCore-Tools` — compiled LordCore tools such as
  ActorEditor and EffectEditor. Not engine source.

## 4. Versions with no public source found (Dec 2026)

No public engine source repository was found for `10038`, `10082`, `10093`,
`10098`, or engine 4 ("UnityBed" / engine4). A YouTube video description by
Bluuxy lists having "Engine 10096", "Engine 10068", "Engine 10038",
"UnityBed (said to be the engine 4 src)", and "Client 10093", but gives no
public source link. `10082`, `10093`, and `10098` are currently available only
as APK binaries/resources through `scripts/extract_apk_engine.py`:

- `10082` in Blockman GO 2.11.2
- `10093` in 2.26.3 and 2.33.1
- `10096` in 2.38.2 (source reconstruction above, Win32 only)
- `10098` in 2.42.1 and 2.43.3

## 5. Quick reference

| Engine | Source | Android client | Android server | Notes |
|---|---|---|---|---|
| 10039 | `Disable-OP/Blockman-GO-engine-10039`, `Winshell-User/Blockman-GO-engine-10039` | Yes (Gradle/NDK, `armeabi-v7a`) | Yes (`libGameServer.so`, JNI) | Best Android-compatible source; licence TBD; M1 in progress |
| 10068 | Volkr-Learn `Project Archive Part1`, `christiancombine/Blockmango-2020-src`, `Winshell-User/Blockman-GO-engine-10068`, `combinelarp/engine-10068-reloadedlabs` | Yes (Gradle/NDK shell) | No (Linux/Windows server only) | Volkr-Learn's archive; Winshell adds Android workflow |
| 10096 | `combinelarp/Engine-10096` | No (Win32 shell only) | No | Incomplete AI/IDA reconstruction from Winshell |
| 10021 | `Disable-OP/engine-10021-GameServer` | No build config | Rust server (cross-compile possible) | Game server only, not Lord engine |
| 10038 / 10082 / 10093 / 10098 / engine4 | none found | n/a | n/a | APK binaries/resources only for 10082/10093/10098 |
