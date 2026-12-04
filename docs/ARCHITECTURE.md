# Known architecture

What is currently understood about Blockman Go 1.24.4's runtime structure, entirely from third-party
reverse-engineering work. Grades as in `RESEARCH.md`.

## 1. Topology (as documented by the extracted engine fork)

```
 Android client (phone)                      Game server
 ─────────────────────                       ──────────────────────────
 GLES2 renderer ("Lord")     RakNet UDP      RakNet listener (:19130)
 scene graph + audio          ◀────────▶      RoomManager (one room / world)
 input / touch / camera                      ChunkProviderGenerate
 chunk cache (LRU)                           AnvilManagerServer (persistence)
 C2S packet sender                          entity tick loop
 S2C packet handler                         Lua scripting
 no world generation                        MySQL / Redis (players, rooms)
 no block authority                         HTTP API (login, props, ranks)
```

Shared module linked into both sides: block definitions, chunk, world, world generator, entities,
NBT, items/inventories, tile entities, AI, triggers, and the network protocol. **[R]**

The rule to preserve in any design: **the client never decides what a block is.** Placement is a C2S
request; the server validates, applies, and broadcasts the result. **[R]**

## 2. Modules (from the extracted source tree)

| Module | Role | Notes |
|---|---|---|
| `engine` | "Lord" core: actor/anim/audio/effects/math/memory/model/navigation/object/render/resource/scene/stream/tessellator/log | No game logic — does not know what a block is |
| `GLES2Render` | framebuffer, GPU buffer, render target/state | thin backend under Core's render abstraction |
| `logic` | blocks, chunks, world, worldgen, entities, NBT, items, network/protocol, Lua glue | **must** build into both client and server |
| `client` | `game.cpp` entry, shell interface, client world, network, settings | Android native lib + Gradle APK shell |
| `server` | entry, network dispatcher, RoomManager, AnvilManagerServer, DB, Lua registration | Linux (and per-fork, in-process Android) |
| `clothes` | avatar / cosmetic / skin mesh building | used by client render and server data |
| `libraries` | cross-module static helpers | Android-only currently |
| `engine-res-main` | `Media/`, `recipe/`, `resource.cfg` | see `RESOURCES.md` |

Third-party dependencies shipped prebuilt: FreeImage, FreeType, Lua/LuaJIT, RapidXML, RapidJSON, zlib,
g3log, libxl, nedmalloc, opengles_v2, pfs, dirent. **[R]**

Notable for Menome's rebuild plan, and now corrected by inspecting the APK: the **extracted tree** is
32-bit `armeabi-v7a` only, pinned to NDK r17c because it depends on the legacy `gnustl_static` STL
(removed in NDK r22). But the **shipped 1.24.4 client is `arm64-v8a` and links `libc++_shared.so`**, so
that migration has already happened in the real app — the fork is simply behind. The rebuild constraint
applies to the fork, not to retail. **[V]** for the APK's libraries, **[R]** for the fork's.

The same inspection found **three** engine libraries, `libBlockMan.so` (38.8 MB), `libBlockManv2.so`
(10.5 MB) and `libBlockManv3.so` (14.1 MB), matching three resource trees at `engineVersion` 10068 /
20042 / 30001. `libBlockMan.so` contains the strings `Lua 5.1` and `LORD::`, confirming the engine name
and the scripting level (Lua 5.1, not a newer language level). See [`APK.md`](APK.md) §5–7.

## 3. World generation

Server-authoritative: the server runs the full `WorldGenerator` pipeline (Perlin/octaves noise, biome
layers, biome decorator, structure pieces) and streams chunks on demand; the client only caches and
renders. Chunk providers exist for Generate/Flat/Hell(Nether)/End. Persistence is Anvil region files,
chunk save format is NBT. **[R]**

Consequence: "performance optimisations" in Menome cannot simply move worldgen to the client without
breaking authority. Chunk streaming, LOD and cache policy are the legitimate levers. **[I]**

## 4. Network protocol

- RakNet over **UDP**, server listening on **19130** in the documented server build. **[R]**
- Packets: id + payload struct per message, in `C2SPackets.h` / `S2CPackets.h`; `DataPacket`,
  `NetDataStream`, `Serializer` define the wire format; handler registration is auto-generated. **[R]**
- World-relevant messages: `C2SRequestChunk`, `C2SRequestChunkBulk`, `S2CChunkData`,
  `S2CBlockChange`, `S2CMultiBlockChange`, `S2CWorldInfo`. **[R]**
- There is also a chat protocol module and a separate non-HTTP chat transport (RongCloud) in the retail
  app. **[R]**
- **Not established:** whether 1.24.4's live protocol matches these header names and payloads. The forks
  extracted them from a related build; the packet ids and structs must be re-derived from a 1.24.4 binary. **[I]**

### Where the client connects — verified

The client's own `ScriptSetting.csv` carries `ServerIP` and `ServerPort` **per game** (`127.0.0.1`,
`19130`, `19131` for two rows in a local build). The join flow can also receive the address from the
HTTP dispatch response as `gaddr`, which the client splits on `:` into host and port. So the endpoint
is configuration and API data, not a compiled constant — see [`MAPPACK.md`](MAPPACK.md) §9. **[V]**

Two things the 1.24.4 APK adds to this (see [`APK.md`](APK.md)):

- `usesCleartextTraffic` is present in the manifest, so plain `http://` is permitted app-wide — a
  loopback or LAN replacement HTTP layer needs no TLS interception. **[V]**
- `assets/resources/game.ini` describes the **resource updater**: an `httpServer` patch root plus
  `versionFile = res.version` and `fileListName = filelist.list`. So *content* is refreshed out of band
  from a base URL, which is a second addressable endpoint besides the game server. In the inspected
  build that host is a private LAN address, so treat the mechanism as verified and the value as
  unverified. **[V]** / **[I]**
- Real first-party hosts in the dex: `static.sandboxol.com`, `mods.sandboxol.com`, `www.blockmango.net`. **[V]**

## 5. HTTP API layer

Separate from the gameplay protocol, and much better mapped: **[R]**

- **18 Retrofit interfaces, 213 annotated endpoints**: auth (visitor, register, login ×3, token renew,
  logout), economy, shop, dress/skins, scrap, clan, friends, group chat, pay/wallet/VIP, events, video,
  platform.
- Auth requires an **`X-Sign`** header — the change that broke every older wrapper.
- A replacement local server is feasible: one project ships NanoHTTPD on `127.0.0.1:18080` serving **334
  routes**, all backed by persistent state, with client URLs rewired to loopback. It reports the app working
  fully offline, including watchdog resurrection after the app is killed.
- That project's own claims: 588 host-tier checks, 334/334 route assertions on an Android 12 arm64 Redroid
  emulator. Not reproduced here.

Significance: the HTTP layer is **replaceable**, which is what makes LAN-only and offline modes realistic
without touching the game protocol at all — the game server on the LAN would take over the gameplay protocol,
while a local HTTP layer satisfies login/economy/social.

## 6. Injection and modding precedent

Proven practical injection model (from a public executor, target 2.117.1): **[R]**

- Extra `classesNN.dex` appended to the APK, plus a per-ABI native lib under `assets/`.
- `BlockManEchoesActivity.onCreate()` patched in smali to call the injected entry point.
- `READ/WRITE/MANAGE_EXTERNAL_STORAGE` + `SYSTEM_ALERT_WINDOW` added to the manifest.
- Behaviour driven by **hardcoded offsets** into native code, located with IDA Pro / Ghidra and re-found per
  game version. The project is unmaintained and withholds its anti-cheat bypass.

Assessment for Menome: this is powerful but brittle and version-locked, and it collides with anti-cheat. The
engine's own **Lua scripting** is the stable, cross-version surface and should be the primary mod API. The
menu-overlay + dex injection path is the fallback for things Lua cannot reach.

## 7. Build reality check

The extracted engine builds with CMake (no root `CMakeLists.txt`; a driver script builds modules in
dependency order), the Android client via Gradle + NDK, and the server natively for Linux. CI in the extracted
repo is manual-dispatch only, uses NDK r17c, and its first run is expected to fail because prebuilt
dependencies are not checked in. **[R]**

Meaning: reproducing a buildable client from these sources is itself significant work, and should not be
assumed to be a weekend task.
