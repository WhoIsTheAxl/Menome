# Plan — how Menome's features map onto the findings

Each Menome feature, what the research says, what is missing, and what to decide. Grades as in
`RESEARCH.md`. This revision takes the verified game table and map-pack format into account —
see [`MAPPACK.md`](MAPPACK.md).

## 0. Scope decision that now shapes everything

**Menome targets the 1.24.4 era and its roster.** The four first games are **Bedwars, Eggwars,
Skyblock and Jailbreak**, with versions kept as close to 1.24.4 as possible. That is now a grounded
choice rather than a guess: the 59-game 1.24.4 table exists, and 1.24.4's own changelog ("New game: Mist
Escape") sits in a clearly dated 2020 line. Later community-list entries (Grow With Me, Hero Tycoon 2,
Vice City, Anime All Star, Ninja: Skyrim, Maze PVP, Wool Wars, 1v1) are **not** in that table and are
out of scope for the first slate.

## 1. LAN gameplay (multiplayer)

**What is known.** The game is server-authoritative; the client never generates the world. The client's
own `ScriptSetting.csv` carries `ServerIP` and `ServerPort` **per game** (`127.0.0.1`, `19130`, with
`19131` for two rows in the local build). The HTTP dispatch response can also hand out `gaddr` as
`host:port`, which the client splits and connects to. There is no LAN or listen server in the original;
the engine fork lists LAN co-op as backlog and excludes peer-to-peer. **[V]** for addressability,
**[R]** for the rest.

**What is missing.** The packet contract — **ids and payload types are now readable from the
library's RTTI** ([`PROTOCOL.md`](PROTOCOL.md): 155 client→server and 321 server→client ids with
their payload shapes), so what remains is field order, framing and which ids are live. Addressability
is solved; authority and wire format are not.

**Shapes, re-ranked by the new evidence:**

- **A. Host the real server on the LAN and point the client at it.** Now the *lead* option, because the
  endpoint is per-game configuration plus a dispatch response, not a compiled constant. Two sub-options:
  (a1) edit the table on a build that reads it from disk; (a2) answer the dispatch endpoint so the
  client receives a LAN `gaddr`. Neither requires rewriting a single game packet to *reach* the server.
- **B. A Menome-native LAN protocol.** New transport and new client build. Full control, no interop
  with unpatched clients, and the natural base for the creation system.

The critical path is unchanged: the protocol must be understood before a session can complete. What
changed is that connecting is no longer the risky part.

**Decisions needed:** A vs B; a1 vs a2; whether unpatched official clients must ever join (they
cannot without patching); whether LAN play needs a fixed host device or discovery.

## 2. Game Creation System

**What is known.** A game is **data**: Anvil terrain + `config.yml` rules + item/skill CSVs + two lang
files + a checksum manifest. No code per map. The official editor exists and is gated behind a Discord
request on PC. **[V]/[R]**

**What is missing.** The editor's export format. The pack shape itself is now verified four ways —
match maps (Bedwars, Eggwars), open-world maps (Jailbreak), two schema versions of one game, and
SkyBlock zones that keep their rules inside the pack's own `setting/` directory. See
[`MAPPACK.md`](MAPPACK.md) §4–§5.

**Approach that follows.** Define Menome's created game as a pack with the verified shape — terrain,
rules file, item/skill tables, localisation, checksums — and a viewer/editor that edits those. That
unifies creation, versioning and hosting into one artifact type. Copying the format exactly is a
compatibility choice, not a legal one; the licence question in §7 applies to shipping original maps.

**Decisions needed:** own format (inspired by the verified shape) vs the official editor's format;
in-client vs desktop tooling, or both; sharing/distribution model.

## 3. Modding System

**What is known.** Two surfaces: dex injection + hardcoded native offsets (powerful, brittle,
version-locked, anti-cheat-sensitive, currently targets 2.117.1), and data — rules, item tables,
skills, localisation, name-addressed textures (`data/texture_replacements/<page>/<texture>.png`, **[C]**).
Lua scripting exists in the engine on both sides. **[R]**

**Assessment against "flexible, powerful, simple":** offsets fail "simple". Data packs plus Lua hit all
three for most mods, and the verified pack format means *most* gameplay mods (team counts, shop prices,
kits, generators, skills, names) need no code at all. The honest gap is rendering changes, new block
types with new meshes, and deep engine behaviour.

**Decisions needed:** data-pack-and-Lua first (recommended by the findings) vs offset/graphics hooks;
client-side vs server-side vs both; public anti-cheat/ToS position.

## 4. More minigames

Three routes: original games on Menome's tooling; community games imported from the official editor;
reimplementations of existing modes. **Decisions needed:** which route leads, whether the Gcubes economy
is joined or bypassed.

The 1.24.4-era constraint narrows this: "more" should mean *new original modes in the same data-pack
shape*, not modern Blockman Go additions, which would contradict the era requirement.

## 5. Game Version System

**Now concrete, and the client already does a version of it.** Verified mechanisms: a version is a map
archive variant (`m1008_1` vs `m1008_1n`); old versions ship beside current ones (`m1014_old`); the
default map per game is configuration (`MapName`); each pack self-verifies via `checksums.md5`. So a
version is a pack selected by `mapId`. It is also stronger than that: `m1014_old` and `m1014` differ
in **schema** — two keys, a rewritten weapon table, different prices — and `m1008_1n` is a different
*build* with its own schematics. So a version is terrain + rules + schema, and the picker must carry
the latter with the pack.

**The APK adds the bigger version axis.** The shipped client carries **three engine generations at
once** — `assets/resources` (engine 10068), `resourcesv2` (20042), `resourcesv3` (30001) — two of them
as overlays that mount the base tree for de-duplication. So "the game's own version system" is already a
resource-root-plus-overlay mechanism in the real app; Menome should copy that shape rather than invent
one. See [`APK.md`](APK.md) §5.

**It is not "game versions" — it is a version picker per minigame.** The feature is a two-step
choice: the player selects a **minigame**, then picks one of that minigame's available versions from
**one dropdown**. Solo, duo, base and hall are not separate games for this purpose — they are the same
Bedwars over different maps and team sizes, so they are *versions of one roster entry*.

**The picker.** One dropdown per minigame, listing every available version of it. A version can be
labelled four ways, generated from the identifiers the pack actually carries:

| Label kind | Format | Example |
|---|---|---|
| By year | `<year> <game>` | `2020 Bedwars` |
| By year + exact version | `<year> <game> <version>` | `2020 Bedwars 1.24.4` |
| By exact version | `<version>` | `1.24.4` |
| By known name | `<name>` (`*` = wildcard) | `Old bedwars*` |

- **Identity and de-duplication.** A version's identity is its game family plus the pack id and its
  `checksums.md5`. A version reachable by more than one label must appear **once** — duplicates are
  filtered into a single option, not a list of aliases.
- **Label precedence, most specific wins:** a known name if it maps to exactly one version → the
  exact version → year + exact version → year alone. `2020 Bedwars` is therefore the *bucket* used
  only while a pack has no exact version yet.
- **Wildcard names are group headers, not options.** `Old bedwars*` matches several versions, so it
  heads a group and each member still appears once under its own most specific label — a known-name
  pattern never hides an exact version.
- **Where the labels come from:** year and exact version from the pack's release metadata (verified:
  1.24.4 = version code `4003`, 2020-12-12); known names from community naming (`m1014_old` is
  "Jail Break (Old)"); map ids from the manifest (`m1008_1..4`, `m1008_1n..4n`). **[V]** for those
  identifiers, **[I]** for the UI itself.

**What is still missing.** Whether the server accepts any chosen version at match start, how a game id
maps to an engine generation, and how the overlay order resolves. One thing is settled — **packs are
fetched, not bundled.** The APK ships the table (byte-identical to the one we had) but **no map index
and no map zips**, and `game.ini` names a `res.version` / `filelist.list` update root. So the model is
"local table + downloaded pack", and there is no install-time bundle to swap.

**Design that follows:** ship each version as a pack, index it in a map manifest (the verified
`map_index.json` shape), select at match start rather than install time, verify checksums, and keep the
previous version's pack for replay. Root-plus-overlay per engine generation is the structure to mirror.
That satisfies "play any available version" without a reinstall.

**Decisions needed:** on-demand download vs bundled packs; how many versions to keep per game;
whether a version may be pinned for a server.

## 6. Asset hosting

GitHub Releases primary, mirrors backup. The verified pack is 149.46 MiB for 71 maps, and the offline
fork ships `maps.tar.gz` (sha256, 707 files), `skins.tar.gz/.xz` and a merged dress zip as release
assets — a working precedent. Needs content-addressed manifests, identical bytes on mirrors, and no
asset packs in git.

**Decision needed:** asset route (a/b/c in §7 and `RESOURCES.md`).

## 7. Licensing and legal risk

- Menome is MIT and covers original code only; it cannot license Blockman Go's code, protocol, maps or
  assets.
- The 2026-04-01 Blockman GO terms restrict copying, reverse-engineering, modification and
  distribution, and describe cheat detection that may inspect device memory. The Editor terms add
  restrictions on derivative works. **[R]**
- Reimplementing *rules* is a different proposition from copying *assets*; the asset side is the risky
  one. A standalone Menome build that never connects to official servers is a materially different
  posture from an injected client.
- Options: **(a)** original assets only, user supplies their own copy; **(b)** original assets plus
  opt-in local import; **(c)** publish extracted assets (high risk, not recommended).
- The inspected map pack must not be republished by Menome under any option until (a)/(b)/(c) is chosen.

## 8. Performance work

Still cannot be planned meaningfully: there is no Menome build to measure. Legitimate levers from the
research are chunk streaming/cache policy, render batching in the GLES2 path, and the arm64 /
`c++_shared` migration (a prerequisite for a modern build, not an optimisation). No speedup claim
without a measurement.

## 9. Open questions, ranked

1. ~~Does a 1.24.4 APK ship `ScriptSetting.csv`, a map index and maps, or fetch them at runtime?~~
   **Answered by the triage:** the table ships (byte-identical), the index and map zips do **not**, and
   `game.ini` describes a `res.version`/`filelist.list` fetch root. Version selection is "local table +
   downloaded pack". Remaining doubt: the inspected APK is bundletool-re-signed — see [`APK.md`](APK.md).
2. ~~What is the 1.24.4 packet contract?~~ **Partly answered.** The library's RTTI gives **155
   client→server and 321 server→client packet ids with payload types**
   ([`PROTOCOL.md`](PROTOCOL.md)), and [`BEDWARS.md`](BEDWARS.md) §2 names the five operations a LAN
   server must carry. Still open: field order, framing and which ids are live — a capture remains
   the only way to settle those.
3. ~~How does `EngineVersion` 90007 relate to "Engine 10068"?~~ **Partly answered:** 10068 / 20042 /
   30001 are engine builds, each with its own resource tree and native library; 90007 / 90900 are a
   separate per-game script scale. Still open: what the 9xxxx scale means, and why only `g1008` differs.
4. Is Bedwars' four-id family (`g1008`/`g1046`/`g1061`/`g1062`) replicated per mode, i.e. does
   Eggwars also have solo/duo ids in a later build but not this one?
5. Is SkyBlock's main island generated per player rather than shipped (no `m1048` in the index)?
6. Can the client be pointed at a LAN endpoint without patching, via the table or the dispatch response?
7. Is the official editor's format the same pack shape (diff an exported game against `m1008_1`)?
8. Which asset route (a/b/c)?
9. Is a public Menome release intended, or a private/self-hosted project?
10. Windows/desktop target: the brief doesn't say; the engine has a legacy Win32 shell.

## 10. Suggested sequencing

- **Phase 0 (done):** research docs written; the 1.24.4 APK obtained, hashed and **triaged
  read-only** — see [`APK.md`](APK.md).
- **Phase 0.5 (done):** the Bedwars rules were read in full and written down in
  [`BEDWARS.md`](BEDWARS.md) — teams, two-block beds, revive/keep purchases, public and team
  generators, the five team upgrade tracks, build rules and the match-end signal. The other three
  slate games' rule tables are read as well — Eggwars' `money` nodes, SkyBlock's `luaconfig`, and
  Jailbreak's 13 mode YAMLs ([`MAPPACK.md`](MAPPACK.md) §12). Still owed from that phase: re-check
  `game.ini` on the `arm-v7a` APK.
- **Phase 1:** load and render one verified map pack (`m1008_1`) — terrain + rules parsing, no
  networking — and mirror the client's own root-plus-overlay resource model. This is the smallest
  end-to-end slice the evidence supports.
- **Phase 2:** protocol — ids and payload types are derived ([`PROTOCOL.md`](PROTOCOL.md)); next is
  framing and a local server able to accept a client, which needs a capture.
- **Phase 3:** LAN — connect a second device to the local server in Bedwars.
- **Phase 4:** Game Version System on the pack model (map variants, manifest, selection).
- **Phase 5:** the remaining three games (Eggwars, Skyblock, Jailbreak), then Game Creation System,
  then Modding, then new minigames; performance last, with measurements.

Deliberately no dates: each phase is gated on the previous one's verification, and Phases 1–2 depend on
access to a real client.
