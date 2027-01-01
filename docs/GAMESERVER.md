# The game server (engine 10068) — source, build and config

`localapi-server`'s `GameServerManager` was the client-side half only: it stages a runtime bundle
and fetches `libgameserver-arm64.so`, but the server itself was missing. It is not missing any
more — the engine-10068 server **source is available in full**, in two independent copies, and this
document records where it is, that the two copies agree, how it builds, and what is still needed to
get an arm64 binary.

## 1. The two copies are the same tree

| Copy | Where | Server source |
|---|---|---|
| Volkr-Learn's `Project Archive Part1` | `project_archive_part1.tar.xz.aa/.ab/.ac` in the Volkr-Learn repo root (43,719,140 bytes, xz-valid, 5,218 entries) | `dev/server/src/`, 142 files |
| `christiancombine/Blockmango-2020-src` | top-level `engine-10068/` (53,121 tree entries, 695 MiB repo) | `engine-10068/dev/server/src/`, 142 files |

Both copies were read directly, and `dev/server/src/**` was compared **file by file by git blob
SHA**: 141 of 142 files are identical to the GitHub blob after `CRLF → LF` normalisation and the
remaining one is identical byte-for-byte as stored (different line endings only), so **0 files
actually differ and 0 are missing on either side**. **[V]**

The scope is real: `Server.cpp` (26 KB), `Network/ClientPeer.cpp` (80 KB), `RoomClient.cpp` (30 KB,
the monitor protocol), `ManorRequest.cpp` (40 KB), five `ServerPacketSender*.cpp` files (167 KB of
packet senders), `Script/GameServerEvents.h` (26 KB), `Setting/CustomItemSetting.cpp` (20 KB),
`Network/C2SPacketHandles*`, `LuaRegister/Server*` and the generated Behaviac agents. **[V]**

Two things Volkr's archive adds on top: `engine-core/` (the engine the server links, 17 MiB) and
Volkr's own `dev/deploy/` scripts. Christian's copy adds `minecraft-1.6.2/` (the Java-side
reference), a prebuilt **Windows** `client/game.exe` with its full `Media/`, `engine-map/`, and
`res/server/resource.cfg`. **[V]**

## 2. How the server builds (from Volkr's own scripts)

- **The server is Linux/Windows, not Android; the client tree does have an Android shell.**
  `dev/client/Shells/Android/Blockmango` (Gradle, `linuxBuild`) and
  `dev/client/ApkBuild/jni/Android.mk` are present in the Volkr-Learn archive and the
  christiancombine/Winshell copies; only `dev/server` lacks an Android target.
  `dev/deploy/build_server.sh` runs CMake three
  times — `engine-core/dev/engine`, `dev/logic`, `dev/server` — with `-DCMAKE_BUILD_TYPE=Debug`,
  then copies `server/Bin/Debug/GameServer_d` to `res/client/`. The container is
  `dev/deploy/Dockerfile`: Ubuntu 14.04, **gcc-6/g++-6**, CMake 3.16 built from source, ccache,
  entrypoint `build_server.sh`. **[V]**
- **The Linux branch is explicit.** `dev/server/CMakeLists.txt`: `elseif(UNIX)` sets
  `LORD_PLATFORM_LINUX` and a static build, `-std=c++11`; Windows gets `/MD /O2`; there is a
  `LORD_PLATFORM_ANDROID` branch that only changes `CLIENT_URL_PATH` to `../curl/Android`. **[V]**
- **Dependencies that ship:** `dev/server/dependencies/linux` contains behaviac headers, mysql
  `cppconn` headers + `libmysqlcppconn.so.7.1.1.9`, and hiredis headers; the Win32 equivalents are
  also there. `engine-core/dev/engine/Dependencies` carries FreeImage, FreeType, Lua, luajit, g3log,
  Zlib, rapidjson, fmod, nedmalloc, pfs, opengl es2. **[V]**
- **Not reproducible in this workspace as-is:** gcc 13 is present but `cmake` is not, and the
  behaviac/redis libs next to those headers were not verified present. The build recipe is Volkr's
  Docker image, not ours. **[V]**
- **Behaviac rebuild:** the stock `libbehaviac_gcc_release.a` ships GCC <10 LTO bytecode that GCC 13
  cannot consume, so it is rebuilt from source with LTO disabled. Source, build script and exact flags
  live at `volkr-src/dev/server/dependencies/behaviac/` (`build_behaviac.sh`, `REBUILD.md`); rebuilt
  archives are in `volkr-src/dev/server/dependencies/linux/behaviac/lib/`. **[V]**

So the source is real and buildable in Volkr's environment; what produced the **arm64
`libgameserver.so`** that rides in the APK is *not* in either copy — there is no `Android.mk` under
`dev/server`, and the Android branch in its CMake only adjusts a curl path. Another Android build
path existed and is unverified. **[I]**

## 3. How the server is configured — and the bug this exposed

`dev/server/src/main.cpp` has **two** config paths:

- **`argc == 1`:** opens `serverConfig.json` in the CWD and requires the **capitalised production
  schema** — `gameId`, `gameIp`, `serverPort`, `monitorAddr`, `maxPlayers`, `mapID`, `userConfig`,
  `propAddr`, `rankAddr`, `rewardAddr`, `secret`, `isDebug`, `isChina`, `blockymodsUrl`, `dbconfig`,
  `redisConfig`, … (`engine-10068/serverConfig.json` is a working example). `GetString()` on a
  missing member aborts.
- **`argc > 1`:** parses **`argv[1]` itself as JSON** in the lowercase schema —
  `ip`, `port`, `logdir`, `scriptdir`, `mapdir`, `id`, `mapid`, `name`, `monitoraddr`, `maxplayer`,
  `gtype`, `userConf`, `dbconfig`, `redisConfig`, … Every field except `isGameParty`/`dbconfig` is
  optional, with defaults.

On non-Windows, `Server.cpp` takes `mapdir` from that lowercase config — `#if LORD_PLATFORM ==
WINDOWS` derives it from `rootPath + \map\ + gameName`, `#else` uses `m_config.mapDir` verbatim, and
`scriptdir`/`logdir` likewise come only from the lowercase path. So on Linux/Android the **argv[1]
form is the only one that can work**. **[V]**

`GameServerManager` already writes exactly that lowercase schema — but launched the binary with
**no argument**, which sends the engine down the `argc == 1` path, where its own file is missing
`gameId` and would abort. That is fixed: `startIfPossible` now passes the JSON text as `argv[1]`,
keeping `serverConfig.json` on disk for diagnostics. **This is verified against the source, not
against a running binary.** **[V] for the source paths, [I] for the runtime outcome**

Two further source facts matter for the bundle:

- `Server.cpp` sets `resCfgFile = "./resource.cfg"` and `Root::initialize(cfg)` loads it from the
  CWD; `res/server/resource.cfg` points every `FileSystem` entry at **`../client/`**. The bundle
  `GameServerManager` describes puts `Media/` at its own root, so either the bundle needs a
  `client/Media` layout or `resource.cfg` needs rewriting for that layout. **[V]**
- The engine loads its game scripts from `scriptdir` and the map from `mapdir`, and the map's
  `id_mappings.ini` plus `config.yml`/`setting/` live inside `mapdir` — which is the same
  `maps/g1008/m1008_2/` tree the map pack carries. **[V]**

## 4. Where the runtime bundle comes from

`dev/deploy/build_and_deploy.sh` copies the runtime set: `GameServer_d`, `resource.cfg`,
`Media/engineVersion.json`, `Media/Scripts/ScriptSetting.csv`, `Media/Setting/*.csv`,
`Media/Scripts/GameSetting`, `Media/Setting/GameTip`, `recipe/` and `bt/`. Those are exactly the
files `GameServerManager`'s bundle comment lists, plus `scripts/BedWar` and `maps/g1008/m1008_2`.
The archived tree has `client/Media/...` with those resources, so a bundle can be cut from
`engine-10068/client` without the Windows binaries. **[V]** for the set, **[I]** for trimming.

## 5. What is still needed

1. **An arm64 build of this source** — via the NDK (the CMake branches already compile for
   `LORD_PLATFORM_ANDROID` in logic/client builds) or by taking the binary from a build that has
   one. Without it, `GameServerManager` can only run nothing on-device.
2. **A Linux build first, as the cheap proof** — gcc 13 is here but cmake is not; Volkr's Dockerfile
   is the documented recipe. A successful `GameServer_d` on x86_64 proves the tree is complete
   before chasing the Android toolchain.
3. **The runtime bundle** (`gameserver-runtime-g1008.tar.gz`) cut from `engine-10068/client` with a
   `resource.cfg` that matches its own layout, plus the map tree.
4. **Then the monitor handshake**: the engine connects to `monitorAddr` (`RoomClient.cpp`), and
   `MonitorServer` already answers `R2G_CONNECT_REPLY` and `R2G_USER_ATTR`.
5. Upload all of it to the (currently empty) `menome-assets` release so the client half can fetch it.

## 7. Community search: no prebuilt arm64 binary exists anywhere **[V]**

A comprehensive search across GitHub, GitLab, Reddit, YouTube, Telegram, archive.org and the
broader web (December 2026) found **no prebuilt `GameServer_d`, `libgameserver-arm64.so`, or
arm64 GameServer binary of any kind** for engine 10068. Specific findings:

| Source | What it has | arm64 GameServer? |
|---|---|---|
| Disable-OP/Blockman-GO-engine-10039 | Complete on-device server, builds `libGameServer.so` for Android (armeabi-v7a, gnustl_static). Its BUILD.md lists `arm64-v8a` as a client ABI and its devlog "M2" (custom worldgen) is done, but the **server** (`libGameServer.so`) is still 32-bit; the gnustl→c++_shared migration (ROADMAP M2, build system) is not done, so no arm64 GameServer exists from this fork. | **No** — `libGameServer.so` is armeabi-v7a only; client (`libBlockMan.so`) builds arm64-v8a |
| ZNFDev/BlockmanGO-Android-GameServer | Research skeleton, C2S/S2C packets, one commit | **No** — no game logic, no binary |
| christiancombine/Blockmango-2020-src | engine-10068 source + `res/server` resources | **No** — resources only, no compiled binary |
| BolderDev/api3 ("Blockman Forge") | API dispatcher/room server for v1.9.17 | **No** — API server, not game engine |
| AnikuHere/blockmanvercel | Vercel-hosted API infrastructure | **No** — excludes minigame engine and client |
| Vasu's YouTube ("How to make BlockMan Go 2020 BedWars Private Server \| Engine 10068") | Compile tutorial, links to mega.nz engine-10068 (765 MB) + engine-map (87 MB) | **No** — tutorial only; channel being deleted |
| Bluuxy mirror (youtube.com/watch?v=94qFFf7Z9jA) | Same links as Vasu | **No** |
| Lapysh videos (_LDlOBg9hJ4, DmHIsc-LDVI) | Android + Windows compile tutorials, mediafire zips (engine 10039) | **No** — engine 10039, not 10068 |
| BoldDev (bolddev.tech) | "working on blockman go private engines 10039 and 10068" | **Unknown** — no published binary or repo found |
| Reddit r/BlockmanGo | Discussions, no server binaries | **No** |
| Telegram (official_blockman_go, etc.) | Official game channel, no server binaries | **No** |
| archive.org | Lapysh's Windows compile video (engine 10039) | **No** |

**Conclusion:** The only way to get a GameServer for arm64 is to build it. The two viable paths are:

1. **Option 1 (NDK):** Build `libGameServer.so` for arm64-v8a from the engine-10068 source. Blocked on
   the missing `engine-core/Src/` (private GitLab repo `gitlab001.sandboxol.cn`) and the
   `gnustl → c++_shared` migration (ROADMAP M2 in Disable-OP's fork — build-system unification,
   not the devlog's "M2" custom-worldgen milestone, which is done). Note: 10039's own client
   already builds arm64-v8a (BUILD.md), but its server stays armeabi-v7a until that migration lands.
2. **Option 3 (box64):** Build `GameServer_d` for x86_64 Linux (proven recipe: Volkr's Dockerfile,
   Ubuntu 14.04, gcc-6, CMake 3.16), then run it under box64 on arm64. Blocked on the same
   missing engine-core source. A successful x86_64 build is the cheap proof that the tree is complete.

**Vasu's channel is being deleted** ("Before deleting the channel I would like to post one final
video"), so the mega.nz links for engine-10068 and engine-map may become unavailable. The
christiancombine/Blockmango-2020-src mirror and Volkr-Learn's Project Archive Part1 remain as
backups.

## 8. Box64 integration (decision: ship GameServer with the APK)

The GameServer is an x86_64 ELF and no arm64 build exists. Rather than chase an
arm64 build, the Menome APK now ships an Android-native box64 translator and
runs the x86_64 GameServer through it, started and managed by `GameServerManager`
(no external hosts, no Termux).

- `GameServerManager.findBox64()` locates `libbox64.so` (nativeLibraryDir, shipped
  as an arm64 native lib) or a bundle copy; `startIfPossible()` prepends it to
  the command line when present, otherwise execs the binary directly.
- The x86_64 binary is shipped both as an APK asset (`assets/gameserver/GameServer`,
  extracted on first run) and via the runtime bundle; box64 is version-pinned to
  the APK as `lib/arm64-v8a/libbox64.so`.
- Build script: `scripts/build_signed_apk.sh` fetches `libbox64-arm64.so` and
  `GameServer-x86_64` from the `menome-assets` release.
- Rebuildable from the workspace:
  - box64 source + `build_box64.sh` + exact NDK flags:
    `volkr-src/dev/server/dependencies/box64/` (output `libbox64-arm64.so`).
  - GameServer x86_64 binary: `volkr-src/dev/server/Bin/Release/GameServer`
    (stripped, 47 MB); rebuild via the documented CMake recipe.
- Behaviac rebuild location unchanged: `volkr-src/dev/server/dependencies/behaviac/`.
  - **Box64 patches shipped in the rebuilt `libbox64-arm64.so`** (22,419,120 bytes,
    release asset id 949289272):
  - box64's eager `R_X86_64_JUMP_SLOT` relocation (`RelocateElfRELA` in
    `elfloader.c`) now evaluates `STT_GNU_IFUNC` symbols like `PltResolver64`
    does for lazy binding: it calls the resolver (via `EmuCall`) and stores the
    result in the GOT slot, instead of storing the resolver address itself.
    GameServer is forced to Bind Now (`DF_BIND_NOW`), so its GOT had the libc
    IFUNC resolvers (strlen, memcpy, memset, ...). A call to `strlen@plt` then
    returned the resolved function pointer (`0x3f0318bac0`) in RAX as the
    "length" instead of the string length; GameServer's LORD string ctor
    computed a ~1 GB allocation size and `MallocBinned::Malloc` SIGSEGV'd at
    `GameServer+0x1c561d6` (`MallocBinned::Malloc+0x1e6`, writing `%ax` at
    `0x2(%rdi)`, `RDI=0x3f03189750` inside libc text). Errors during the
    resolver run are not caught; the resolver returns to box64's exit stub.
    **[V] for trace vs. host glibc 2.39 disassembly; [I] for real-device run.**
  - box64's eager `R_X86_64_JUMP_SLOT` relocation (`RelocateElfRELA` in
    `elfloader.c`) now ignores `r_addend`. The x86-64 ABI defines JUMP_SLOT as
    `S`; lld/mold set `r_addend` to the PLT stub offset. Adding it made libc's
    GOT slot for `__tunable_get_val@GLIBC_PRIVATE` point to
    `ld-linux __tunable_get_val + 0x28724` = `0x...0403e324`, an unmapped
    address, so the first `malloc` in GameServer SIGSEGV'd at offset 0x3e324
    in ld-linux. `PltResolver64` already wrote `offs` without the addend; the
    eager bind-now path now matches it. **[V] for the address math against
    the device log; [I] for real-device run of this build.**
  - `BOX64_SKIP_CNTFRQ=1`: `readFreq()` returns 0 so box64 skips `mrs CNTFRQ_EL0`
    (SIGILL on Redroid's native bridge).
  - `CheckExec` is a no-op in `emit_signals_linux.c`: libstdc++.so.6 executes from
    pages box64's protection tracking marks non-executable (glibcxx `.eh_pool`),
    which used to emit a fatal SIGSEGV (code 0xecec).
  - box64 is patched to report `AT_SECURE=0` so emulated glibc's `secure_getenv`
    works and reads `GLIBCXX_TUNABLES`.
  - box64 forces `AT_UID==AT_EUID` and `AT_GID==AT_EGID` in auxv, so emulated
    glibc's `__libc_enable_secure` stays 0 on devices where real uid !=
    effective uid (which otherwise made `secure_getenv` return NULL and ignored
    `GLIBCXX_TUNABLES`).
  - box64's ld-linux wrapper forces the host's `__libc_enable_secure` to 0 at
    startup (`stSetup`), because on Android host ld-linux reports AT_SECURE=1
    and emulated glibc reads that host variable (libc.so.6 is emulated but
    ld-linux is wrapped), which otherwise kept secure mode on and made
    `secure_getenv` return NULL.
  - box64 redirects emulated libc's `__libc_enable_secure` symbol (EmuLib_GetGlobal)
    to a box64-owned global forced to 0, so emulated glibc's `secure_getenv`
    returns `getenv` (honors `GLIBCXX_TUNABLES`) and emulated glibc's malloc
    avoids its secure-mode path (which executed ld-linux data at 0x...0403e324
    and SIGSEGV'd). Emulated ld-linux's own `__libc_enable_secure` is left
    untouched.
  - box64 also forces emulated `__libc_enable_secure` to 0 immediately after
    init (`FinalizeLibrary`), for every emulated lib that defines it (ld-linux
    and libc, which imports it from ld-linux), so even when the redirect above
    is not taken, the value is 0 and both `secure_getenv` and malloc's
    secure-mode check see 0 (belt-and-suspenders for the real-device crash at
    0x...0403e324). The store is guarded by `mprotect` (the RELRO page may
    already be read-only after `RelocateElf`), using the real page size and
    checking `mprotect`'s return value; an unguarded store SIGSEGV'd at
    `libbox64.so+0x82e5ac` (x64pc=0x0) on the previous build. Lookup tries the
    versioned symbol first, then the unversioned one.
  - box64 patches ld-linux's `_dl_addr` in place during `FinalizeLibrary` to
    `xor eax,eax; ret` (return 0), because older glibc's ptmalloc_init (first
    malloc) called `_dl_addr(ptmalloc_init, &di, &l, NULL)` to check libc's
    namespace; the emulated `_dl_addr` dereferenced uninitialized ld-linux data
    and SIGSEGV'd at offset 0x3e324 in ld-linux. The earlier EmuLib_GetGlobal
    redirect proved unreliable on real devices, so the in-place patch is used.
  - box64 patches ld-linux's `__tunable_get_val`, `__tunable_is_initialized`
    and `__tunable_get_default` in place during `FinalizeLibrary` to no-ops
    (mov dword [rsi],0; ret / mov eax,1; ret), because the earlier
    EmuLib_GetGlobal redirect proved unreliable on real devices (the bridge was
    never invoked). glibc 2.39's malloc init (tcache_key_initialize) and
    TUNABLE_GET callers invoked `__tunable_get_val` in ld-linux, which
    dereferenced ld-linux's uninitialized tunable list. box64 never runs
    ld-linux's tunable init; tunables are not honored under box64. The store is
    4 bytes, not 8: glibc callers pass an `int` local (`lea -0x2c(%rbp),%rsi`)
    right below the stack canary at `-0x28(%rbp)`; an 8-byte store overwrote
    the low 4 bytes of the canary and made every caller abort in
    `__stack_chk_fail` (see §8.1).
  - **Diagnostic:** emulated libc's `__stack_chk_fail` is patched in place
    during `FinalizeLibrary` (16 bytes: `mov rsi,[rsp]; mov rdx,rax; mov
    eax,39; syscall; ud2`). A canary failure then makes a `getpid` syscall that
    `box64.log` logs with all arguments, so the next `Calling syscall 0x27 (39)`
    line gives `<rsi>` = caller return address and `<rdx>` = saved canary -
    `%fs:0x28`. Needed because the `EmuLib_GetGlobal` bridge redirect proved
    unreliable on device: the Dec 27 run with asset 947827696 logged no `Stack
    is corrupted`: the failing check is a direct `call __stack_chk_fail` inside
    emulated libc (GOT redirect is bypassed). **[V] build exit 0; [V] trap fired
    on device (see §8.1).**
  - `PltResolver64` now saves and restores the full argument register set
    (RDI, RSI, RDX, RCX, R8–R11 and all 16 YMM/XMM slots) across an IFUNC
    resolver call. The resolver runs in the same emu as the simulated call, and
    `RunFunction` only restored RDI/RSI; RDX was clobbered. On the Dec 27 run
    `memcpy(dst,"DEBUG",5)` entered libc's AVX non-temporal path with a garbage
    RDX (~0x17da80) and SIGSEGV'd at libc+0x189397 (`vmovntdq %ymm14,0x3040(%rdi)`
    writing past the 1 MB heap arena). All 16 entries are saved because in
    split mode (`ymm256` overlays separate `xmm[16]+ymm[16]`) saving only 0–7
    restores just the low halves. **[V] for the crash trace and register state;
    [V] for the fix working on device (next crash is the Bind-Now IFUNC bug
    above, see §8.4).**
  - `my___libc_start_main` (and the 32-bit variant) is compiled on Android too,
    so box64 runs the elf init array + main directly instead of emulated
    glibc's `__libc_start_main`.
  - box64's emulated-libc `__libc_start_main` resolution is redirected to box64's
    own `my___libc_start_main` wrapper (EmuLib_GetGlobal), so the main ELF's
    bind-now `__libc_start_main` relocation resolves to the wrapper. Emulated
    glibc's `__libc_start_main` assumed a real ld-linux set up the link map
    (`_ns_loaded`) and crashed at `__libc_start_main+0x95` (accessing 0xa0,
    RDI=0) on real devices; the wrapper runs the elf init array and main
    directly.
  - `GameServerManager` forces `GLIBCXX_TUNABLES="glibcxx.eh_pool.obj_count=0"`
    so libstdc++.so.6 disables the emergency EH pool (plain malloc path), which
    avoids the SIGSEGV in pool init on real devices.
  - Dynarec enabled (`BOX64_DYNAREC=1`): the AT_SECURE/EH-pool/TCB patches make
    JIT compilation of the emulated GameServer safe; interpreter mode was too
    slow to answer the client's login within its 15 s timeout.
  - Dynarec is not guaranteed to match the interpreter for every program. Three
    known risk classes: self-modifying code (SMC), instruction-implementation
    differences, and programs with JIT/special memory protection (NaCl,
    obfuscated code). Prepare for them as follows:
    - On-device override: create `box64.env` in the log dir
      (`/storage/emulated/0/SandBoxOL/BlockMan/config/box64.env`) with lines
      `BOX64_DYNAREC=0` (interpreter fallback), `BOX64_NODYNAREC=0x..-0x..`
      (disable JIT for one address range) or `BOX64_DYNAREC_TEST=1`
      (compare interpreter and JIT per instruction, very slow). Missing file
      keeps the defaults (dynarec on).
    - Auto-fallback: if a Dynarec launch crashes (SIGILL/SIGSEGV/SIGABRT/
      SIGBUS/SIGFPE) within the first 120 s and no `box64.env` forced a mode,
      the app relaunches once in interpreter mode and records
      `dynarecFallbackUsed=true` (see diagnostics `gameServer`).
    - Diagnostics: `/localapi/diagnostics/metrics` and `.../gs` report
      `box64Dynarec`, `box64NodynaRec`, `box64DynarecTest` and
      `dynarecFallbackUsed`.
  - `GameServerManager.isAlive()` returns false after box64 "dying with the signal";
    the pump marks the process dead and destroys it.
- Verified in CI (run 51932131719, commit f464a30): `gs.json` shows
  `alive=true`, `gameAddr=127.0.0.1:31108`, `hasExited=false`,
  `exitReason=running`, `runtimeMs=178739`. A SIGSEGV is still logged at
  `0x7fff0403e324` but is now non-fatal (process survives). **[V] for the CI
  smoke; [I] for monitor handshake / BedWars match start from the client.**

## 8.1 Real-device run of asset 947514877 (HUAWEI ART-L28, Dec 27 2026)

- **JUMP_SLOT addend fix holds.** `box64.log` has no `SIGSEGV`; the process no
  longer crashes at ld-linux `0x...0403e324`. **[V]**
- **Diagnostic build asset 947827696 did not log the caller.** Its `box64.log`
  (`built on Dec 26 2026 17:53:28`) has no `Stack is corrupted` line: the
  EmuLib_GetGlobal `__stack_chk_fail` bridge redirect was never invoked. Static
  analysis of glibc 2.39 shows the check is a direct `call __stack_chk_fail`
  inside libc (`ptmalloc_init` at libc+0xaa01c, reached during the first
  `malloc`; syscall trace: `getrandom(8)` → `mmap(1MB)` → `writev(44)` →
  `abort`). Build asset 948046437 (22,417,072 B) patches
  `__stack_chk_fail` in place to log the caller via a `getpid` syscall. **[V]
  for the syscall trace against local glibc 2.39 offsets; [I] for the device
  run.**
- **New GameServer exit: `SIGABRT` with stack-smash message.** The log ends at
  `SIGABRT @0x729fdb4b00` (`x64pc=libc.so.6/pthread_kill+0x11c`) right after
  `Calling Init[1] for GameServer @0x10102d960` (the log-level static
  constructor: it builds `std::string("DEBUG"/"INFO"/...)`, first `malloc`, then
  calls `RakNet::SystemAddress`/`behaviac::GenerationManager`). Just before the
  abort, libc makes `writev(2, iov, 3)` returning 44 bytes; 44 is exactly the
  length of glibc's `__libc_message` stack-smash line
  (`*** stack smashing detected ***: terminated\n`, 4+23+17), so
  `__stack_chk_fail` fired. Which function's canary failed is not yet known: the
  GameServer's own stdout/stderr is pumped by `GameServerManager` into
  `L.gs` (`files/log/game.log`, ring buffer); get it with
  `GET /localapi/diagnostics/logs?n=8192` on the phone or
  `adb logcat -d -s GS:I LocalAPI:I`. The same binary runs natively on x86_64
  (it reaches `main` and logs; tested in the workspace with an empty CWD), so
  the failure is box64-side. **[V] for the log sequence, message length and
  native run; [I] for the culprit.**
- **"Failed to load map resources" root cause found (client/localapi, not
  GameServer).** `client.log` shows
  `initGame: ... ip[], port[0], mapId[]` and
  `onDownloadMapFailure ... m_mapId[], m_mapUrl[], m_mapNameReal[]`: the engine
  never received a map. `LoadGameMapTask` asks `GET /v1/game-map` for
  `MiniGameMap {mapName, downloadUrl}`, but `Handlers` routed that route to
  `miniGameToken`, which returns a token object with `downloadUrl=""` and
  `mapName` echoing the (empty) query. Fixed: new `Handlers.miniGameMap`
  returns `mapName = entry.mapId` and `downloadUrl = MapAssets.durlFor(entry)`
  from the same map index as dispatch (`g1046` serves the hall map `m1046_2`,
  `g1008` serves the match map `m1008_2`; the single GameServer switches its
  mapdir/id/gtype before a dispatch via `GameServerManager.prepareForGame`);
  logs `MAP_GAME_MAP`. **[V] for the code path and empty values in the
  log; [I] for device run of the fix.**
- `mapExistsAndValid root dir is missing : /storage/emulated/0/SandBoxOL/BlockMan/map/`
  is expected on first run (no map downloaded yet); the download creates the
  directory. **[I]**

## 8.2 Real-device run of asset 948046437 (HUAWEI ART-L28, Dec 27 2026)

- **Diagnostic trap fired and found the canary culprit.** `box64.log` has
  `Emit Signal 4 at IP=.../libc.so.6/__stack_chk_fail + 0xe`,
  `Calling syscall 0x27 (39) 0x12 0x3f0312aa25 0xffffffff6eceb800`,
  `FSBASE=0x78fa5ae540`. Caller `libc+0x12aa25` is the return after the canary
  check in libc's `set_vma_name` (prologue stores `%fs:0x28` at `-0x28(%rbp)`,
  TUNABLE_GET passes `lea -0x2c(%rbp)` as `valp`). `<rdx>` is
  `-(canary & 0xffffffff)` with canary low 32 bits `0x91314800`: the 8-byte
  tunable no-op store `mov qword [rsi],0` zeroed the low 4 bytes of the
  canary. The same store also explained the earlier `ptmalloc_init` abort.
  Fixed: the tunable patch now stores 4 bytes (`C7 06 00 00 00 00 C3`), and
  the `my__tunable_get_val` fallback also writes 4 bytes. **[V] for the trap
  output and disassembly against host glibc 2.39; [I] for device run of the
  fix.**
- **GameServer exit 132 (`triggered SIGILL`) is the diagnostic trap, as
  designed.** The process got past the first `malloc`.
- **"Failed to load map resources" returned: HEAD was not routed.** `client.log`
  shows `mapExistsAndValid ... mapRootPath:/storage/emulated/0/SandboxOL/BlockMan/map/`,
  then `MapManager::afterSavedToStorage, checksums.md5 error` (`checksum failed:
  file does not exist: config.yml`) and `CGame::onDownloadMapFailure`. Local API
  log shows `UNMAPPED HEAD /sandbox/games/maps/m1008_2.1700000000000.zip ->
  generic ok` (35-byte JSON), then
  `HttpDownloader, support range, downloadByRange, m_contentLength:35`,
  `start thread[0], 0-34`: the engine probes HEAD for Content-Length, got 35
  from the generic envelope, and downloaded only 35 bytes. `LocalHttpd` now
  routes HEAD for `/sandbox/...` assets to `serveAsset`, returns
  `Accept-Ranges: bytes` and supports ranged GET (`206` + `Content-Range`), and
  serves the full size on HEAD. **[V] for the log sequence; [I] for device run.**

## 8.3 Real-device run of asset 948212754 (HUAWEI ART-L28, Dec 27 2026)

- **Map download and load now work.** `client.log` shows `onDownloadMapSuccess`
  and `initGame` with the map path filled; no `Failed to load map resources`.
  The only client error left is the expected offline connect failure
  (`_ClientNetwork_handleConnectEvent_emConnectFailed`, `loadUserInfo` from
  `mods.sandboxol.com`), because the GameServer is not up yet. **[V]**
- **Stack-smash abort is gone.** GameServer gets through libstdc++ init and the
  main ELF init array and reaches `Init[1]` (static log-level strings). **[V]**
- **New crash: SIGSEGV in libc `memcpy` (IFUNC resolver clobber).** `box64.log`
  ends at `SIGSEGV` at `libc.so.6+0x189397` (`vmovntdq %ymm14,0x3040(%rdi)`),
  accessing `0x796c900000` (unmapped). Call stack: `std::string("DEBUG")` →
  `_S_construct` → `memcpy(dst=0x796c7802b8, src="DEBUG", len=5)`; PLT resolver
  ran the IFUNC resolver (`memcpy` → `__memmove_avx_unaligned_erms`) and left
  `RDI/RSI/RBX/...` intact but `RDX` huge; the copy ran into libc's
  non-temporal loop and overran the 1 MB `malloc` arena.
  Fixed in `PltResolver64`: save/restore RDX, RCX, R8–R11 and YMM0–7 around
  `RunFunction`. Rebuilt box64 = asset 948321280. **[V] for trace vs. host
  glibc 2.39 disassembly; [V] for device run of the fix (§8.4).**

## 8.4 Real-device run of asset 948321280 (HUAWEI ART-L28, Dec 27 2026)

- **Map load still works and the memcpy IFUNC crash is gone.** `client.log`
  shows `onDownloadMapSuccess`; no map error. GameServer no longer crashes at
  libc+0x189397. **[V]**
- **New crash: SIGSEGV in `MallocBinned::Malloc` from a Bind-Now IFUNC GOT
  slot.** `box64.log` ends at `SIGSEGV` at `GameServer+0x1c561d6`
  (`_ZN4LORD12MallocBinned6MallocEmj+0x1e6`, `mov %ax,0x2(%rdi)`), accessing
  `0x3f03189752` (libc text, write). Registers: `RBP=0x7c07800480` (valid
  `MallocBinned` object, `0x88(%rbp)=0x8002` set by `CreateBinnedMalloc`),
  `R13=0x3f0318bfe0` (allocation size), `RDI=0x3f03189750`, `RAX=0x8002`.
  Sequence: GameServer's `Init[1]` builds LORD strings (`std::string` with
  `LORD::SA` allocator); its ctor calls `strlen@plt`, then
  `MallocBinnedMgr::Malloc(strlen+0x19, 0)`. Because GameServer is forced to
  Bind Now, box64's eager relocation wrote the **IFUNC resolver** address
  (`libc+0xb4da0`) into GameServer's GOT slot for `strlen` instead of
  evaluating it. `strlen@plt` therefore ran the resolver, which returned the
  resolved `strlen` implementation pointer `0x3f0318bac0` in RAX. The ctor
  treated it as the length: `0x3f0318bac0 + 0x1000 - 0xaf9 = 0x3f0318bfc7`,
  plus `0x19` = `0x3f0318bfe0`, the size seen in `MallocBinned::Malloc`. The
  earlier failed `mmap(0, 0x3f0318e000)` / `0x3f031ae000` lines are glibc
  `malloc` refusing that huge request from `memalign`.
  Fixed in `RelocateElfRELA`: eager `R_X86_64_JUMP_SLOT` for `STT_GNU_IFUNC`
  now calls the resolver with `EmuCall` and stores `R_RAX`. **[V] for trace
  vs. host glibc 2.39 and GameServer disassembly.**
- **Stale-asset bug in the first rebuild.** Asset `948495812` was uploaded from
  the old `libbox64-arm64.so` (22,417,264 bytes, built 19:51) because the new
  `build/box64` (built 20:33) had not been re-stripped into that path. The
  Dec 27 device log and the ReDroid smoke run both showed the old header
  `built on Dec 26 2026 19:51:46` and the same crash. Fixed: stripped the new
  build to `libbox64-arm64.so` (22,417,328 bytes, md5 `851a622d3cc69c4f...`)
  and uploaded it as asset `948574472`. The build script now falls back to
  `build/libbox64_patched.so` only when that stale file exists in the repo
  (it is untracked), so CI fetched the old release asset as intended.
  **[V]**
- **ReDroid reproduces this crash.** The x64 ReDroid smoke job (arm64 box64
  through the native bridge) reaches the same trace: `Apply ... strlen ...`,
  `memcpy` resolver, huge `mmap` ENOMEMs, then the SIGSEGV — but slowly
  (~3 min to reach it, so the old fixed 180 s sleep was not enough).
  `.github/workflows/redroid-test.yml` now polls up to 20 min for TCP
  listen on 31108, fails on box64 crash markers or huge-mmap ENOMEM, pulls
  `client.log` / `box64.log`, checks for map/match markers (`onDownloadMapSuccess`,
  `begin to connect to game server`), and adds a native arm64 job
  (`ubuntu-24.04-arm` + redroid arm64 image) for fast box64 runs. **[V]**

## 8.5 ReDroid run of asset 948574472 (native arm64 runner, Dec 26 2026)

- **The Bind-Now IFUNC fix works.** With the freshly stripped build the
  GameServer no longer crashes in `MallocBinned::Malloc`. It runs all 527
  `Init[]` entries for GameServer and reaches its first `std::thread`
  (`_ZNSt6thread15_M_start_thread...` -> `pthread_create`). **[V]**
- **New crash: SIGFPE (signal 8, exit 136) at libc `pthread_create+0xcc`.**
  `box64.log` ends with `Emit Divide by 0 at IP=.../libc.so.6/pthread_create
  + 0xcc`. Host glibc 2.39 disassembly at +0xcc is `div %r14` where
  `r14 = _rtld_global_ro->_dl_tls_static_align` (offset 0x2d0) and `rsi =
  _rtld_global_ro->_dl_tls_static_size` (0x2c8). Box64 never runs ld-linux's
  startup, so `_rtld_global_ro`'s runtime-initialized fields stay 0 and the
  division faults. **[V]**
- **Fixes in asset 949289272** (22,419,120 bytes, md5 `d7d5e8b6...`):
  - `FinalizeLibrary` now initializes `_rtld_global_ro` in emulated ld-linux
    (`_dl_pagesize` = host page size, `_dl_tls_static_size` = 1024,
    `_dl_tls_static_align` = 64, `_dl_tls_static_surplus` = 0), guarded by
    `mprotect` because the struct is RELRO. **[V]** The first attempt left
    `_dl_tls_static_size` = 0; glibc then aborted with `allocatestack.c:333
    (allocate_stack): assertion failed: size != 0` (exit 134, SIGABRT in
    main's `pthread_kill`), so the size must be nonzero. **[V]**
  - **The assert still fired with size = 1024** because the per-thread stack
    size comes from `__default_pthread_attr.internal.stacksize`, initialized
    only by ld-linux's startup (`__pthread_initialize_minimal_internal`),
    which box64 never runs; GLIBC then read 0 and aborted in `pthread_create`
    (the `Fatal glibc error: allocatestack.c:333` line in `logs.json`).
    `FinalizeLibrary` now calls emulated libc's exported
    `pthread_setattr_default_np()` once with a zeroed 64-byte internal attr
    whose stacksize (offset 0x20) is 8 MiB, restoring the default. **[V] build
    exit 0; [V]** `pthread_setattr_default_np` returned 0 in ReDroid run
    52013028822, the assert was gone, and `pthread_create` reached its stack
    list walk.
  - **Next crash:** SIGSEGV at libc `pthread_create+0x208` (`mov 0x10(%rax),%r8d`
    with RAX=0).     `_rtld_global`'s stack lists (`_dl_stack_used` 0x10d8,
    `_dl_stack_user` 0x10c8, `_dl_stack_cache` 0x10b8 in glibc 2.39's layout)
    were zero, not self-linked, because ld-linux startup never ran. Fix: in
    `FinalizeLibrary` for ld-linux, link all three empty lists to themselves and
    clear `_dl_stack_cache_lock` (0x10f8). **[V] build exit 0; [V]** ReDroid run
    52014087237 passed the list walk and allocated a stack.
  - **Next crash:** SIGSEGV at ld-linux `_dl_allocate_tls` because its
    allocator function pointers at 0x37a08..0x37a20 (`realloc`/`calloc`/
    `free`/`malloc`) were NULL — ld.so's startup that sets them (0x1d1e0/
    0x1d540) never ran. Fix: in `FinalizeLibrary` for ld-linux, point all four
    at ld-linux's built-in minimal allocator (0xc1b0/0xc1f0/0xc060/0xc230).
    **[V] build exit 0; [I] for run.**
  - The clone syscall child (`clone_fn_syscall`) now gets its own box64 TLS
    block via `refreshTLSData` instead of pointing FS at glibc's TCB; the
    glibc TCB `self` pointer (fs:0x10) and stack/pointer guards (0x28/0x30)
    are copied into the block so glibc's `THREAD_SELF` and canary checks still
    see the real pthread descriptor. Emulated modules' TLS lives at box64's
    positive FS offsets and needs the box64 block. **[V] build exit 0; [I]
    for run.**

## 8.6 ReDroid run of asset 956982098 (Dec 28 2026)

- The Redroid container boot now works on the `ubuntu-24.04-arm` runner.
  The workflow bind-mounts the real binderfs device nodes (`binder`,
  `hwbinder`, `vndbinder`) into the container. Docker `--device` creates new
  nodes by major and minor, and those copies cannot be opened for binderfs.
  Before this fix every Android service aborted with
  `Binder driver could not be opened`.
- The new box64 asset (id `956982098`, sha256
  `cea184a7197c4e852a9c0feb27f32c37b4054e275f34e6817d8b4091384c8d84`)
  sets `_dl_tls_static_size` = 0x1080 instead of 1024. With 1024 glibc
  put the new thread stack top inside the pthread TCB, so the new thread
  stack overwrote the TCB and rseq area; a new thread crashed at libc
  `clock_nanosleep` (IP +0xc8). With 0x1080 the new thread stack starts
  below the TCB.
- The latest smoke run (52249895187) still fails the GameServer listen
  step (`wait_result` `RESULT=exited`). Android boots, the client installs
  and launches, GameServer starts (wrapper main reached, LordLog init
  lines, client connects to the local API at 127.0.0.1:18080), but
  GameServer later exits with a guest SIGSEGV inside GameServer's own
  x86 code (`_ZN4LORD12MallocBinned4FreeEPv` in the box64 trace). The
  GameServer smoke is not passed yet.
- The clone syscall child still gets its own box64 TLS block with the
  glibc TCB self pointer and guards copied (see 8.5).

## 9. Runtime bundle (gameserver-runtime-g1008.tar.gz)

Uploaded to the `menome-assets` release as `gameserver-runtime-g1008.tar.gz`
(3.5 MB). `GameServerManager.ensure()` downloads it into `filesDir/gameserver-bundle/`
and untars it. Contents (assembled from the retail client APK + a BedWars map):

- `resource.cfg` — engine resource group (root, CWD of the GameServer)
- `ScriptSetting.csv` — game-type lookup (BedWars / g1008)
-   `scripts/BedWar/` — server-side Lua scripts (flattened from client
  `Media/Scripts/BaseGame/g1001_g1030/BedWar/main/`), plus
  `base/BaseMain.lua` (from client `Common/base/BaseMain.lua`).
  `ScriptMain.lua` (387 B, sha 45240c20...) is now IN the bundle, sourced from
  the verified plain-text copy in christiancombine/Blockmango-2020-src
  `client/Media/Scripts/ServerGame/g1001_g1030/BedWar/main/ScriptMain.lua`
  (git blob sha 4b7c77505b770bf736e49978fd36f0c3fc1aa096), together with its
  dependencies `game/BedWarServer.lua` (3196 B) and `hall/BedWarServer.lua`
  (1996 B). Map-pack copies remain encrypted (magic 09 ac 0a d5...) and were
  not used. `STAGE_VERSION` bumped to "g1008-b9" to force a restage (host-run clean).
- `GameSetting/g1001_g1030/BedWar/` — item/building/house templates
- `maps/g1008/m1008_2/` — BedWars map data (from `mega_engine_map_x`)

Not included (optional / not available in plain form): `Media/` tree, `Setting/`
(engine setting, unused on Linux), `recipe/`, `bt/` (behaviac trees, optional
for AI). The GameServer tolerates their absence.

Bundle staging is version-gated by `STAGE_VERSION` ("g1008-b9") in
`GameServerManager`; bumped to force a restage after integrating the BedWars
scripts, the box64 CheckExec fix and the GLIBCXX_TUNABLES fix.

## 10. `combinelarp/engine-10068-reloadedlabs` check (Dec 2026) [V]

The fork is not a new GameServer base and has no Android server support.

- **Server source is stock.** Compared by git blob SHA against
  `Winshell-User/Blockman-GO-engine-10068`: under `dev/server`, only
  `WinServer.sln`, `behaviac/common/config.h` (`_DEBUG` switched on), and the
  new `bettergs.ico` differ. `dev/server/src` has the same 142 files.
- **No Android server target.** `dev/server/CMakeLists.txt` only changes a curl
  path for `LORD_PLATFORM_ANDROID`; the only server build files are
  `WinServer.sln` and `dev/BuildBetterGS.bat` (MSBuild, Debug Win32). There is
  no `Android.mk`, `Application.mk`, or Gradle project for the server.
- **Its Android support is client-only and older.** The readme's Android steps,
  `dev/client/Shells/Android/buildAndroid.bat`, and
  `.github/workflows/blank.yml` build the client native libraries and APK with
  NDK r15c/r16b, `armeabi-v7a`, and `gnustl_static`. Our Volkr-based tree
  already has `c++_shared` and arm64 options.
- **"Fully implemented ForkProtocol" is not in the server.** The changed
  client files (`S2CPacketDispatch.h`, S2C handler registration,
  `Serializer.h`) rewrite C++14 template code for an older compiler. No
  server protocol change was found. The repo describes itself as a modified
  engine-10068 source and carries no licence file.

Decision: keep the engine-10068 tree in `volkr-src/` for the x86_64 GameServer
and keep the box64 route in §8. A native arm64 server still needs a new NDK
port, not a source swap.

## 6. Grading

- **[V]** the two server-source copies are identical; both exist in full; the build scripts,
  CMake branches, config keys and resource layout were read directly.
- **[R]** `christiancombine/Blockmango-2020-src`'s README calls the tree a Blockman Go
  client/engine/source set requiring VS2022/CMake; it is not a project this repository relies on for
  rights.
- **[I]** the arm64 binary's build path, and whether the engine accepts the runtime bundle as cut.

## 9. Latest diagnosis (device run, 2026-12-27)

- GameServer previously exited with code 159 (SIGSYS) about 2.6 s after launch.
- `box64.log` showed one unsupported syscall: `clone3` (0x1B3 / 435). A direct
  translation to `clone` crashed the child thread, so box64 now returns
  `-ENOSYS` for `clone3`; glibc then falls back to `clone`, which box64 handles.
- ReDroid arm64 smoke now passes (run 52028806751) with no crash markers.
- Because the process is dead, `GameServerManager.gameAddr()` returns null and
  the dispatch handler falls back to `127.0.0.1:18080`. The client then tries
  RakNet against the HTTP API and reports "Connection to the server failed".
- The client log also shows the map download succeeds, so the failure is only
  in the gameplay-server step.

## 10. Device follow-up: a second SIGSYS (set_robust_list)

- The device GameServer still exited with code 159 (SIGSYS) 2.6 s after launch.
  `app.log` recorded `gs: process exited code=159 reason=exit_159 runtimeMs=2618`,
  and `error.log` confirmed the abnormal exit. `box64.log` ended at the
  `set_robust_list` syscall (273) in the first worker thread, with no result
  line and no crash marker — i.e. the host kernel sent SIGSYS for that syscall
  (Android seccomp on this device), killing the process before the result was
  logged.
- `set_robust_list` (273) and `get_robust_list` (274) were in box64's syscall
  table, so box64 called the real host syscall. They are now removed from the
  table and handled in `x64Syscall_linux` / `my_syscall` by returning
  `-ENOSYS`; glibc's pthread code tolerates `ENOSYS` and continues without
  robust mutexes (which are not used under box64 anyway).
- Rebuilt `libbox64-arm64.so` (22,419,120 bytes) with the change; uploaded to
  the `menome-assets` release as asset id `949458728` (updated 2026-12-27).

## 11. HarmonyOS seccomp allowlist: block all known blocked syscalls

- Huawei HarmonyOS uses an allowlist with SIGSYS-on-block (not ENOSYS), so any
  blocked syscall kills the process with no fallback. Research confirms the
  blocked set: rseq, clone3, close_range, get_mempolicy, openat2, inotify_init1,
  sethostname, plus namespace-related clone flags and NUMA/policy syscalls.
- box64 now also returns -ENOSYS for: mbind (237), set_mempolicy (238),
  get_mempolicy (239), unshare (272), inotify_init1 (294), perf_event_open (298),
  and close_range (436). rseq, openat2 and sethostname are not in box64's
  syscall table, so they already fall through to -ENOSYS.
- Rebuilt `libbox64-arm64.so` (22,419,120 bytes); uploaded as asset id
  `949479233` (updated 2026-12-27).

## 12. Further HarmonyOS quirks: setreuid/setregid and epoll_pwait2

- setreuid (113) and setregid (114): on HarmonyOS these are unimplemented and
  their SIGSYS does not trigger any C-level handler, so the process is killed
  outright. They now return -ENOSYS in box64.
- epoll_pwait2 (441): HarmonyOS blocks it (Rust mio hits SIGSYS). box64 now
  returns -ENOSYS so callers fall back to epoll_pwait.
- Rebuilt `libbox64-arm64.so` (22,419,056 bytes); uploaded as asset id
  `949521119` (updated 2026-12-27).

## 13. Namespace flags in clone (HarmonyOS)

- HarmonyOS blocks clone carrying CLONE_NEW* namespace flags. box64 now masks
  these flags in both clone paths so the host clone never receives them.
- Rebuilt `libbox64-arm64.so` (22,419,056 bytes); uploaded as asset id
  `950411129` (updated 2026-12-27).

## 14a. New-thread `multiple_threads` flag (Dec 30 2026)

- `clone_fn_syscall` now copies the guest TCB header fields `multiple_threads`
  (0x18) and `gscope_flag` (0x1c) into each new thread's box64 TLS block, next
  to self (0x10), stack guard (0x28) and pointer guard (0x30).
- Before this, every new thread read `%fs:0x18 == 0`, so glibc's
  `SINGLE_THREAD_P` was true for it. Malloc's arena/fastbin atomic helpers then
  skipped the LOCK prefix of their cmpxchg and raced with the main thread. On the
  phone this corrupted the emulated heap: `gs-stdout.log` showed
  `malloc(): unaligned fastbin chunk detected`, followed by SIGABRT/SIGSEGV and
  `gs-exit.log` `code=139 reason=sigsegv ... mode=interpreter`.
- Rebuilt `libbox64-arm64.so` (23,149,384 bytes, sha256
  `818e776f7c4cd34378afcc11099331008b61bc40bafe1d8824adb39e256ffca9`) and
  replaced it in the `menome-assets` release.

## 14. SIGSYS safety net (HarmonyOS seccomp)

- HarmonyOS seccomp blocks syscalls with `SIGSYS` (`SECCOMP_RET_TRAP`), not
  `ENOSYS`. box64 now installs a host-level `SIGSYS` handler
  (`my_box64sigsys_handler`) that detects seccomp traps (`si_code == SYS_SECCOMP`)
  and converts them to `-ENOSYS` by setting the return-value register in the
  signal context, so the blocked syscall appears to fail with `ENOSYS` and
  callers fall back instead of dying.
- The handler is reinstalled by a background thread every 50 ms, and guest
  `sigaction`/`signal` for `SIGSYS` no longer touches the host handler, so
  runtimes cannot overwrite the safety net.
- `setreuid` (113) and `setregid` (114) are uncatchable (their SIGSYS does not
  invoke handlers); they keep their source-level `-ENOSYS` handling in the
  syscall table.
- Rebuilt `libbox64-arm64.so` (asset id `950633343`, 22,419,952 bytes) with the SIGSYS safety net (now converts any SIGSYS to -ENOSYS and logs to sigsys.log).

## 15. UDP port choice on the phone (Dec 30 2026)

- Device log of v0.0.4: the Java bind probe failed with `EADDRINUSE` on every
  port 31108..31157, including ports nothing held (`/proc/net/udp` was
  unreadable, so `holders: none`). The old fallback then picked 31108, which an
  orphan GameServer still held; the server died on bind and the retry on 31109
  crashed in clone/futex.
- The probe now tries the wildcard address when the `127.0.0.1` bind fails, and
  logs both errors and an unreadable `/proc/net/udp` instead of reporting
  "none". A failed probe no longer means "busy".
- When the probe fails on all 50 ports, `chooseGamePort()` picks a random port
  in 40000..59999 instead of 31108. Nothing else on a phone binds there, and an
  earlier run used a different random port, so an orphan cannot conflict.
- A bind-failure retry now waits 2.5 s after the kill and is skipped if the old
  GameServer is still alive in `/proc`.
