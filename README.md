# Menome

An unofficial, independently developed version of Blockman Go, built around the 1.24.4 client.

Alongside the game itself, Menome carries **ReMenome**: a long-running effort to reverse-engineer,
understand and document Blockman Go 1.24.4 — its engine, its network protocol, its HTTP API surface and
its resource/asset pipeline — so that the features below can be built on facts rather than guesses.

## What Menome adds over the original

| Feature | Summary |
|---|---|
| **LAN gameplay** | Players on the same network play together in any minigame that supports it. |
| **Game Creation System** | Developers build their own minigames through a first-class toolchain. |
| **Modding System** | Mods that change behaviour *and* visuals, aiming for powerful + simple. |
| **More minigames** | New minigames that do not exist in the original game. |
| **Game Version System** | Any available version of a minigame is playable. |
| **Assets** | Game assets hosted on GitHub Releases, with mirrors as backup. |
| **Performance** | Optimisations and fixes to parts of Blockman Go's own systems. |

## Status

**Research phase, with the first code landed.** The ReMenome documentation set is still the main
deliverable, but the repository now carries Volkr-Learn's embedded local API server
(`localapi-server/`, 24 Java files) and the patch pipeline that injects it into the client
(`scripts/`, `.github/workflows/`) — the same server and patches, with its asset links re-pointed at
Menome's own releases. See [`docs/IMPLEMENTATION.md`](docs/IMPLEMENTATION.md). The local API server, the patch
pipeline and the engine-10068 game server (Box64 + BedWars) are committed and
buildable; the signed APK lands in `builds/` (see [`scripts/build_signed_apk.sh`](scripts/build_signed_apk.sh)).

The first hard evidence has arrived, including **the app itself**. Three artifacts were downloaded
and opened directly — the 1.24.4 APK, its own game table (`ScriptSetting.csv`) and a 149 MiB map pack —
so the roster, the map format, the APK's resource tree and the versioning model are now measured
rather than guessed. The rules of all four slate games are now read — Bedwars end to end, plus Eggwars' 30 exchange
nodes, SkyBlock's five-key `luaconfig` and Jailbreak's 13 mode YAMLs, compared in
[`docs/MAPPACK.md`](docs/MAPPACK.md) §12 — and the packet enum is readable from the library's own
symbols. The engine's behaviour and the wire format are still second-hand.

The APK is [documented in full](docs/APK.md), including one caveat that applies to everything built on
it: the file is **re-signed by bundletool**, not the publisher, so it describes "this build" rather than
provably pristine retail.

The first game slate is **Bedwars, Eggwars, Skyblock and Jailbreak**, kept as close to the 1.24.4 era
as possible.

Start here:

1. [`docs/APK.md`](docs/APK.md) — what the 1.24.4 APK actually contains (start here).
2. [`docs/MAPPACK.md`](docs/MAPPACK.md) — the verified game table and map-pack format.
3. [`docs/BEDWARS.md`](docs/BEDWARS.md) — the actual Bedwars match rules, read from the APK's Lua.
4. [`docs/PROTOCOL.md`](docs/PROTOCOL.md) — the packet ids and payload types, read from the engine's symbols.
5. [`docs/RESEARCH.md`](docs/RESEARCH.md) — the main findings, weighted towards resources.
6. [`docs/RESOURCES.md`](docs/RESOURCES.md) — asset packing, engine resource roots, hosting.
7. [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — client/server split, packets, HTTP API.
8. [`docs/MINIGAMES.md`](docs/MINIGAMES.md) — the 59-game inventory to port and extend.
9. [`docs/PLAN.md`](docs/PLAN.md) — how each Menome feature maps onto the findings, and open questions.
10. [`docs/IMPLEMENTATION.md`](docs/IMPLEMENTATION.md) — the embedded server, the patch
    pipeline, and which parts are verified.
11. [`docs/SOURCES.md`](docs/SOURCES.md) — every source used, with URLs and reliability notes.
12. [`docs/SCANNER.md`](docs/SCANNER.md) — the 2020 map scanner: what it proves for a late-December
    2020 sweep, and why it is not a source of 1.24.4 maps.
13. [`docs/GAMESERVER.md`](docs/GAMESERVER.md) — the engine-10068 game-server source: the two
    identical copies, how it builds, its two config paths, and what is still needed for arm64.
14. [`docs/ENGINE_CODE.md`](docs/ENGINE_CODE.md) — Engine Code catalog: source trees for
    10039, 10068, 10096, and 10021, Android build support, and what the live backend cannot serve.

## Evidence grading

Every claim in `docs/` carries one of these, because the source material is almost entirely
third-party reverse-engineering work rather than official documentation:

- **[V] Verified** — confirmed by inspecting a real 1.24.4 client or an artifact of it.
- **[R] Reported** — stated in a third-party project's documentation; not independently reproduced here.
- **[C] Community** — from wiki, forum or social posts; plausible but weak.
- **[I] Inference** — a conclusion drawn from other findings; explicitly not yet checked.

**[V]** now exists for the data layer *and* for the APK's own resource tree — the game table, a map
pack and the 1.24.4 APK were all inspected here. What remains a hypothesis is the engine's *behaviour*
and the game protocol: no packet has been captured, and nothing has been executed.

## Building the patched APK

Prerequisites: Java 17+, Python 3, a base `1.24.4` APK placed at
`/tmp/bmgo-1.24.4.apk` (or `BASE_APK=...`).

```sh
export PATH=/tmp/jdk/bin:$PATH   # if java is not on PATH
BASE_APK=/tmp/bmgo-1.24.4.apk OUT_DIR=./builds bash scripts/build_signed_apk.sh
```

The script decompiles, applies the patches, builds the embedded server dex,
injects Box64 + the GameServer asset, and signs with the debug keystore.
Production signing needs `KEYSTORE`/`KS_PASS`/`KS_ALIAS`.

## Licensing

This project is MIT-licensed. That covers original code written here — it cannot grant rights over
Blockman Go's own code, protocol or assets, which remain the property of their owners. Reverse-engineering
and redistributing those may conflict with the original game's terms of service. See
[`docs/PLAN.md`](docs/PLAN.md#licensing-and-legal-risk) before publishing anything asset-related.
