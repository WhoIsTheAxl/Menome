# Resources and assets

Dedicated notes on Blockman Go's resources, because the brief calls them out specifically and because
the Game Version System, the Modding System and the asset-hosting plan all depend on this layer.

Grades as in `RESEARCH.md`. **Map packs are [V]** — a real pack was downloaded and its internals
inspected. **The APK's own resource tree is now [V] too** — the retail-era 1.24.4 APK was triaged
read-only; see [`APK.md`](APK.md). Both layers below are measured, not reported.

## 1. Two different resource layers

This distinction matters and was previously blurred:

| Layer | What it is | Status |
|---|---|---|
| **Map / game packs** | per-game data: Anvil terrain, `config.yml`, item/skill CSVs, lang files | **[V]** verified, see [`MAPPACK.md`](MAPPACK.md) |
| **APK resource tree** | `assets/resources/`: `resource.cfg`, `Media/`, `recipe/`, `res.version` (−v2, −v3) | **[V]** verified, see [`APK.md`](APK.md) §5 |
| **Dress / skin packs** | avatar decoration, 1,165-skin catalog, `decorate_merged_*.zip` | **[R]** |
| **Icons** | per-game icons `game-icons/g####.png`, streamed by URL | **[V]** in the map pack |

A map pack is what a *game* needs. The APK tree is what the *engine* needs. Menome's Game Version
System lives entirely in the first layer.

## 2. What is inside a map pack — verified

`m1008_1.zip` (Bed Wars: Classic 1), 11 entries:

```
AppProps.csv            438 B     purchasable props / potions
checksums.md5           434 B     MD5 for every file in the archive
config.yml           49,171 B     the mode's rules: teams, stores, upgrades, kits
EnchantmentNpc.csv      257 B     enchantment NPC offers
KeepItem.csv            205 B     paid item retention between rounds
lang/en_map.lang      1,895 B     English strings
lang/zh_map.lang      1,925 B     Chinese strings
r.3.-1.mca        4,235,264 B     Anvil region file, region (3, -1)
r.3.-2.mca        5,066,752 B     Anvil region file, region (3, -2)
SkillConfig.csv         523 B     skill projectiles
```

So: **a map is standard Anvil terrain plus declarative rules, item tables, localisation and a
self-verifying checksum manifest.** Behaviour is YAML/CSV, not code. This is the single most important
resource fact for Menome, because it means a game version is a *folder of data*.

`config.yml` keys observed in Bedwars: `teams` (`id`, `name`, `initPos`, `ironPos`, `goldPos`,
`storePos`, `bedPos`), `publicMoney` (`upgradeId`, `id`, `x`, `y`, `z`), `sppItems`, `clzItems`
(per-class kits 0–10), `storeInfo.goods` (team → level → type → `{desc, price}`), plus `sppItems` /
`clzItems` comments ("supper player item", "classes items"). Bed positions are **pairs of blocks** —
a two-block bed — which is why Bedwars maps are an excellent first port target.

CSV schemas: `AppProps.csv` = `id, type, isRepeat, itemId, itemMeta, itemNum, enchants, effects,
extraHp` (type 1 item / 2 potion / 3 custom). `KeepItem.csv` = `id, CoinId, Price, Times, TipTime`
with escalating prices 8/15/20/25/35/40. `SkillConfig.csv` = projectile config with atlas, icon,
speeds, distance, cooldown, size, duration, damage. `EnchantmentNpc.csv` exists; its schema was not read.

## 3. `map_index.json` — the map registry

71 rows, 1:1 with the 71 map archives. Keys:

```
mapId  mapName  mapIcon  mapZipUrl  mapSpawnPos
```

```json
{"mapId":"m1008_1","mapIcon":"https://static.resquared.studio/game-icons/g1008.png",
 "mapName":"Bed Wars: Classic 1",
 "mapZipUrl":"https://static.resquared.studio/maps/m1008_1.zip",
 "mapSpawnPos":"1762 82 -547"}
```

`mapSpawnPos` matches `teams[0].initPos` in `config.yml` to the half block — the index and the pack
agree, which is good evidence the index is authoritative. The host (`static.resquared.studio`) belongs
to the offline fork, so treat the URL as a mirror pattern, not an official CDN.

## 4. Map id naming = the version model

`m<gameId>_<variant>`, e.g. `m1008_2`, `m1018_1`, `m1046`. Variants observed:

- `m1008_1..4` — "Bed Wars: Classic 1–4"
- `m1008_1n..4n` — "Bed Wars 1–4" (an `_n` family; presumably the newer set, **[I]**)
- `m1018_1..4` — "Egg War 1–4"
- `m1014` / `m1014_old` — "Jail Break" / "Jail Break (Old)"
- `m1025` / `m1025o`, `m1020`, `m1029_1..2`, `m1030_1..3`, `m1036_1..2`, `m2001`/`m2002`
  ("Superflat 1/2" — dev/test maps)

Therefore the Game Version System's data model is already proven: **a version is a map archive
variant, referenced by `mapId`, selected by name, and shipped with its own checksums.** What is not
proven is the retail *selection flow* — whether a player may pick any variant at match start.

`m1014_old` is the clearest precedent: an older map version kept and loadable next to the current one.

## 5. Checksums and tamper detection

`checksums.md5` lists every file, including both `.mca` region files. Volkr-Learn's docs say the engine
verifies each map zip against its own manifest. Consequence for Menome: **any edited map must be
re-signed**, and any asset host must serve byte-identical files or the client rejects them. That favours
content-addressed hosting (hash in the manifest, hash verified after download) — exactly what the
offline fork already does for its own packs.

## 6. The APK resource layer — verified

It is `assets/resources/`, and the extracted tree's description was accurate: **[V]**

```
assets/resources/
├── resource.cfg        master search-path manifest ("FileSystem = Media/", "FileSystem = Media/Actor", …)
├── Media/              7,024 files, 210.7 MB — the engine's resource root
│   Scripts 2,730 · Skins 1,767 · Textures 819 · Actor 611 · GUI 534 · Effects 310
│   Sound 106 · LordCore 67 · Setting 33 · Decorate 26 · Lang 17
├── recipe/             471 crafting recipes
├── res.version         {"version":"4.770.0.0","filelistmd5":"f9bd…","fileCount":7500}
├── game.ini            the resource updater: httpServer, versionFile, fileListName
├── game_res_version.json  {"g1046": 41238531}
└── version.json        {"version":1}
```

- `resource.cfg` **is** the master manifest, as claimed: a list of `FileSystem = …` search paths, so
  overriding a resource is a manifest-and-name operation, not a binary patch. That is the whole basis of
  Menome's overlay plan, and it is now data rather than inference. **[V]**
- There are **no `res_archive_part*` archives in the APK.** The split `.tar.xz` dumps are a third party's
  publication of this tree. Ambiguity resolved. **[V]**
- **Three generations ship at once:** `assets/resources` (`engineVersion` **10068**, 7,500 files),
  `assets/resourcesv2` (**20042**, 26,114), `assets/resourcesv3` (**30001**, 23,585). The `v2`/`v3` trees
  are overlays that mount `../app_resources/Media/…` for de-duplication, per their own `resource.cfg`
  comment. **This is the client's own version mechanism** — see [`APK.md`](APK.md) §5. **[V]**
- `game.ini` is the updater: an `httpServer` patch root plus `versionFile = res.version` and
  `fileListName = filelist.list`. That is how resources are refreshed out of band. **[V]** for the keys,
  **[I]** for the live behaviour — and the inspected file's host is a private LAN address, which is one
  reason [`APK.md`](APK.md) §1 carries a caveat.
- `Media/Scripts/GameSetting/…/BedWar/plugins/block_plugin/blocks/<id>/texture.{json,png}` confirms
  **name-addressed per-block textures inside the pack**, which is the model for visual mods. **[V]**
- `game_res_version.json` keys a *single* game (`g1046`) to a build number (41238531) — the only
  per-game resource pinning found. **[V]**
- A community `.ktx → PNG` tool confirms a KTX texture container somewhere in the pipeline. **[R]**

## 7. Dress / skin packs

- Volkr-Learn serves a merged dress pack described as the union of **613 indexed dress-resource
  packs** (2020-03 … 2021-06), newest-wins per path. That date range is exactly the 1.24.4 era. **[R]**
- Icons are **not** shipped inside the APK in that build: a 1,165-skin catalog is seeded, icon bytes
  come from a release asset, and the client's `iconUrl` is rewritten to a loopback streaming route. **[R]**
- The client is described as overlay-copying `resources/Media` over each engine resource root, which is
  how skins from different generations coexist. **[R]**

For Menome this is the model to copy: **base resources + overlay packs, ordered by manifest.**

## 8. Asset hosting plan

Required: GitHub Releases primary, mirrors as backup. Constraints now concrete:

- The verified pack is **149.46 MiB for 71 maps** — about 2.1 MiB per map, with the largest single
  map files around 8 MB. Splitting is needed for parity with existing dumps but per-file size limits are
  not the blocker at this scale; per-release total size is.
- Release assets are effectively immutable-by-convention, so manifests should carry **sha256/md5 per
  pack** and mirrors must serve identical bytes.
- The offline fork already publishes `maps.tar.gz` (sha256-pinned, **707 files**), `skins.tar.gz/.xz`
  and a merged dress zip as release assets. That is a working precedent for the hosting design. **[R]**
- Do not commit binary asset packs into git; do not republish extracted assets verbatim (see below).

## 9. Licensing and redistribution risk

Not optional paperwork; it changes the architecture.

- Menome is MIT. That covers original code only — never Blockman Go's code, protocol, maps or assets.
- The Blockman GO terms (effective 2026-04-01) prohibit copying, reverse-engineering, modifying or
  distributing the service's materials without permission, and describe cheat detection that may scan
  device processes and memory. The Blockman Editor terms separately restrict copying, redistribution and
  derivative works. **[R]**
- Redistributing extracted maps, textures or audio publicly is very likely to conflict with those terms.
- Options, to be decided explicitly:
  - **(a)** Ship no original assets; require the user's own copy. Safest; hosting then covers Menome's
    own assets only.
  - **(b)** Ship original Menome assets plus an optional local import from the user's own copy.
  - **(c)** Publish extracted assets. Highest risk; not recommended.

Until this is chosen, no asset pack should be published — including the map pack inspected here.

## 10. Verification checklist

- [x] Map pack internal layout — done (`m1008_1`, 11 files).
- [x] Map registry schema and 1:1 map↔index relationship — done (71/71).
- [x] Old map versions ship — done (`m1014_old`).
- [x] Per-map checksum manifest — done (`checksums.md5`).
- [x] Unpack a retail 1.24.4 APK; list `assets/`, `res/`, `lib/<abi>/`, and look for
      `ScriptSetting.csv`, a map index, `resource.cfg`, `Media/` — done, see [`APK.md`](APK.md).
- [x] Establish whether it ships maps or downloads them at runtime — done: table yes, index and maps no,
      with an `httpServer`/`res.version` fetch path in `game.ini`.
- [ ] Re-check `game.ini` and the engine versions on a second build (the `arm-v7a` APK), because the
      inspected file is re-signed by bundletool and its updater host is a private LAN address.
- [ ] Diff the three `resource.cfg` trees (`resources`, `resourcesv2`, `resourcesv3`) to learn the overlay
      order across engine generations 10068 / 20042 / 30001.
- [ ] Open one of each APK resource type (`.mesh`, `.skin`, `.anim`, `.actor`, `.effect`, texture, mp3)
      and identify the container.
- [ ] Test whether `data/texture_replacements/<page>/<texture>.png` overrides a texture.
- [ ] Read `EnchantmentNpc.csv` and both `lang/` files in full.
- [ ] Diff Eggwars/Jailbreak/SkyBlock `config.yml` against Bedwars.
- [ ] Confirm whether asset changes require a client restart.
