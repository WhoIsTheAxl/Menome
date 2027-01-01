# Game data and map packs — measured, not guessed

This is the first ReMenome document backed by artifacts inspected **directly**, not read about.
It records what was downloaded and opened in this workspace:

1. **`ScriptSetting.csv`** — the 1.24.4 client's own game table, from the Volkr-Learn repository
   (raw file at `github.com/Axl-Is-Coding/Volkr-Learn`, branch `main`).
2. **`maps.zip`** — a 149.46 MiB map pack, uploaded to MediaFire on 2026-12-01, containing a
   `ugo-offline-master/` tree: 105 entries, 71 map archives, 27 game icons, `map_index.json`.
3. **The 1.24.4 APK itself** — which turns out to ship that same table, byte for byte. See
   [`APK.md`](APK.md).

Grade **[V]** means the file was opened here and the quoted bytes are what it contains. Grade **[I]**
still marks any conclusion drawn *from* those bytes, including whether the retail client uses the same
format. The packaging tool (`ugo-offline`, a fork of the app's offline mode) is third-party, so its
distribution host and default values are not necessarily the retail ones.

## 1. The game table

`ScriptSetting.csv` has 9 columns, 2 header rows and **62 data rows**. Three of those rows are
infrastructure (`g1000` Sample, `g9999` GameTool, `g9998` Template), leaving **59 real games** — which
matches the "59 real games" figure Volkr-Learn's own docs report. **[V]**

| Column | Meaning |
|---|---|
| `GameType` | `g####` game id — the key everything else references |
| `GroupDirectory` | resource group, e.g. `g1001_g1030`, `g1031_g1060` |
| `Name` | the **script/plugin class** driving the mode (`BedWar`, `EggWar`, `SkyBlock`, …) |
| `Enable` | 0/1 flag; header says a value above 1 means enabled, with higher = higher priority |
| `MapName` | default map path, e.g. `maps/g1008/m1008_2` |
| `ServerIP` | game-server host — `127.0.0.1` in this local build |
| `ServerPort` | game-server port — `19130` by default, `19131` for two rows |
| `EngineVersion` | `90900` everywhere except `g1008`, which is `90007` |
| `Remark` | name in Chinese, e.g. `起床战争` |

Two verified facts matter immediately: **the client learns its game-server address and port from this
table, per game**, and **each game is bound to one script/plugin class**, i.e. a mode is data plus a
named script, not a separate binary.

And the table is no longer owed to a fork: **the 1.24.4 APK ships `assets/resources/Media/Scripts/
ScriptSetting.csv`, byte-identical** (`md5 f1e9c87d661cbf7905190e0cb111379a`). So this roster is the
client's, not a patch's. The one caveat is that it is the *same bytes* as Volkr-Learn's copy — one
source, not two — and the APK itself is re-signed by bundletool (see [`APK.md`](APK.md) §1).

## 2. Full table (as shipped in this build)

`EngineVersion` omitted where it is `90900`. Chinese remark kept, with an English gloss.

| ID | Plugin | Default map | Engine | Name |
|---|---|---|---|---|
| g1000 | `Sample` | `maps/sample` | 90900 | template sample |
| g1001 | `HungryGame` | `maps/g1001/m1001_1` | | Survival Games (饥饿游戏) |
| g1002 | `SkyWar` | `maps/g1002/m1002_1` | | Sky Wars (空岛战争) |
| g1003 | `TeamHungryGame` | `maps/g1003/m301` | | Survival Games, team |
| g1007 | `BowSpleef` | `maps/g1007/m701` | | Bow Spleef (掘一死战) |
| **g1008** | **`BedWar`** | **`maps/g1008/m1008_2`** | **90007** | **Bed Wars (起床战争)** |
| g1009 | `MurderMystery` | `maps/g1009/m901` | | Murder Mystery |
| g1010 | `TNTRun` | `maps/g1010/m1001` | | TNT Run |
| g1011 | `SnowballBattle` | `maps/g1011/m1101` | | Snowball Battle |
| g1012 | `SnowBattle` | `maps/g1012/m1201_1` | | Snowball Battle, 100-player |
| g1013 | `ZombieInfecting` | `maps/g1013/m1301` | | Zombie Infection |
| **g1014** | **`JailBreak`** | **`maps/g1014/m1401`** | | **Jail Break (警匪大战)** |
| g1015 | `SandDigger` | `maps/g1015/m1501_1` | | Treasure Hunter |
| g1016 | `Chicken` | `maps/g1016/m1601` | | Borderline (刺激战场) |
| g1017 | `HideAndSeek` | `maps/g1017/m1701` | | Hide and Seek |
| **g1018** | **`EggWar`** | **`maps/g1018/m1018_1`** | | **Egg Wars (龙蛋战争)** |
| g1019 | `CreepyAliens` | `maps/g1019/m1019_1` | | Aliens Attack |
| g1020 | `TinyTown` | `maps/g1020/m1020_1` | | Mini Town |
| g1021 | `Parkour` | `maps/g1021/m1021_1` | | Rainbow Parkour |
| g1022 | `FlagWar` | `maps/g1022/m1022_1` | | Capture the Flag |
| g1023 | `BuildBattle` | `maps/g1023/m1023_1` | | Build Battle |
| g1024 | `JewelKnight` | `maps/g1024/m1024_1` | | Gem Knight |
| g1025 | `Tycoon` | `maps/g1025/m1025_1` | | Tycoon (我的大亨) |
| g1026 | `ThrowPot` | `maps/g1026/m1026_1` | | Throw Pot (丢锅大战) |
| g1027 | `SkyRoyale` | `maps/g1027/m1027_1` | | Sky Royale |
| g1028 | `Budokai` | `maps/g1028/m1028_2` | | Budokai (比武大会) |
| g1029 | `SuperWall` | `maps/g1029/m1029_1` | | Mega Walls |
| g1030 | `SnowmanBattle` | `maps/g1030/m1030_1` | | Snowman Defender |
| g1031 | `Ranchers` | `maps/g1031/m1031_1` | | Ranchers (大农场主) |
| g1032 | `GunBattleHall` | `maps/g1032/m1032_1` | | Gun Battle Hall (枪战大厅) |
| g1033 | `GBStrike` | `maps/g1033/m1033_2` | | Blockman Strike (Strike枪战) |
| g1036 | `WatchCar` | `maps/g1036/m1036_1` | | WatchCar (守望推车) |
| g1037 | `HASHall` | `maps/g1037/m1037_1` | | Hide and Seek hall |
| g1038 | `HASHidden` | `maps/g1038/m1038_1` | | Hide and Seek, hidden mode |
| g1039 | `HASChase` | `maps/g1039/m1039_1` | | Hide and Seek, chase mode |
| g1041 | `BirdSimulator` | `maps/g1041/m1041_2` | | Bird Simulator |
| g1042 | `PixelGunHall` | `maps/g1042/m1042_1` | | Pixel Gun hall (`Enable` = 1) |
| g1043 | `PixelGunGame` | `maps/g1043/m1043_1` | | Pixel Gun, team |
| g1044 | `PixelGunGame` | `maps/g1044/m1044_1` | | Pixel Gun, solo |
| g1045 | `PixelGunGame` | `maps/g1045/m1045_1` | | Pixel Gun, 1v1 |
| **g1046** | **`BedWar`** | **`maps/g1046/m1046_2`** | | **Bed Wars Hall (起床大厅), port 19131** |
| g1047 | `BlockCity` | `maps/g1047/m1047_1` | | Block City (家园) |
| **g1048** | **`SkyBlock`** | **`maps/g1048/m1048_1`** | | **SkyBlock main island (空岛生存主岛)** |
| **g1049** | **`SkyBlockMiningArea`** | **`maps/g1049/m1049_2`** | | **SkyBlock mining area (矿洞)** |
| **g1050** | **`SkyBlockProduct`** | **`maps/g1050/m1050_1`** | | **SkyBlock production pit (自动化坑)** |
| g1051 | `WalkingDead` | `maps/g1051/m1051_1` | | The Walking Dead |
| g1052 | `BlockFort` | `maps/g1052/m1052_2` | | BlockFort |
| g1053 | `PixelGunGame` | `maps/g1053/m1053_1` | | Pixel Gun battle royale |
| g1054 | `SkyWarLuckyBlock` | `maps/g1054/m1054_1` | | Lucky Block Sky Wars |
| g1055 | `LiftingSimulator` | `maps/g1055/m1055_1` | | Lifting Simulator |
| g1056 | `TowerDefense` | `maps/g1056/m1056_1` | | Tower Defense, port 19131 |
| g1057 | `TowerDefenseHall` | `maps/g1057/m1057_1` | | Tower Defense hall |
| g1058 | `SkyWarLuckyBlockHall` | `maps/g1058/m1058_1` | | Lucky Block Sky Wars hall |
| g1060 | `LSChampionShip` | `maps/g1060/m1060_1` | | Lifting Simulator championship |
| **g1061** | **`BedWar`** | **`maps/g1061/m1061_1`** | | **Bed Wars solo (起床solo)** |
| **g1062** | **`BedWar`** | **`maps/g1062/m1062_1`** | | **Bed Wars duo (起床双人)** |
| g3042 | `PixelGunHall` | `maps/g3042/` | | alternate Pixel Gun hall |
| g3043 | `PixelGunGame` | `maps/g3043/` | | alternate Pixel Gun, team |
| g3044 | `PixelGunGame` | `maps/g3044/` | | alternate Pixel Gun, solo |
| g3045 | `PixelGunGame` | `maps/g3045/` | | alternate Pixel Gun, 1v1 |
| g9999 | `GameTool` | `maps/template` | | tool template |
| g9998 | `Template` | `maps/template` | | game template |

All 62 rows use `127.0.0.1` as `ServerIP` in this local build and `19130` as `ServerPort`, except
`g1046` and `g1056`, which use `19131`. **[V]**

## 3. The four target games

Menome's first game slate is **Bedwars, Eggwars, Skyblock, Jailbreak**. All four exist in the 1.24.4
table with several variants each:

| Game | Game ids | Maps in the map index |
|---|---|---|
| **Bedwars** | `g1008` (base, engine `90007`), `g1046` (Hall, port `19131`), `g1061` (solo), `g1062` (duo) | `m1008_1..4` "Bed Wars: Classic 1–4"; `m1008_1n..4n` "Bed Wars 1–4"; `m1046` "Bed Wars Hall" |
| **Eggwars** | `g1018` | `m1018_1..4` "Egg War 1–4" |
| **Skyblock** | `g1048` (main island), `g1049` (mining area), `g1050` (production pit) | `m1049` "Sky Block: Mining Area"; `m1050` "Sky Block: Produce Area"; **no `m1048` row** |
| **Jailbreak** | `g1014` | `m1014` "Jail Break"; `m1014_old` "Jail Break (Old)" |

Notable, verified consequences:

- **Bedwars ships as four separate game entries, not one mode with settings.** Solo and duo are their
  own `GameType` rows (`g1061`, `g1062`), and there is a separate hall (`g1046`) on a different port.
  Any Menome roster has to model "Bedwars" as a family, not a single game id.
- **Two Bedwars map families coexist** — `m1008_N` ("Classic") and `m1008_Nn` ("Bed Wars N"). The
  default map in the table is `m1008_2`, which is a *Classic* map, so the `_n` family is not simply
  "the newer default". **[V]** for coexistence, **[I]** for which is newer.
- **`m1014_old` is an explicit older version of a map, shipped alongside the current one.** This is
  the clearest precedent for the Game Version System: an old map version is kept and remains loadable.
- **SkyBlock's main island has no entry in the map index.** It is in `ScriptSetting.csv` but not in
  the pack's index, while its mining and production areas are. The most likely reading is that the
  home island is per-player state rather than a shipped fixed map. **[I]** — worth confirming.

## 4. What is inside a map archive

`m1008_1.zip` contains 11 entries, all tiny except the region files:

| File | Size | Role |
|---|---|---|
| `r.3.-1.mca` | 4,235,264 B | Anvil region file, region (3, −1) |
| `r.3.-2.mca` | 5,066,752 B | Anvil region file, region (3, −2) |
| `config.yml` | 49,171 B | **the mode's rules** — teams, stores, upgrades |
| `AppProps.csv` | 438 B | purchasable props / potions |
| `KeepItem.csv` | 205 B | paid item-retention between rounds |
| `SkillConfig.csv` | 523 B | skill projectiles (pearl, napalm, platform) |
| `EnchantmentNpc.csv` | 257 B | enchantment NPC offers (schema not read) |
| `lang/en_map.lang` | 1,895 B | English strings |
| `lang/zh_map.lang` | 1,925 B | Chinese strings |
| `checksums.md5` | 434 B | per-file MD5 for **every entry above** |

So a "map" is not a world save. It is **Anvil terrain + a declarative rule set + item/skill tables +
localisation + a self-verifying checksum manifest**. The world data is standard `r.X.Z.mca`; the
behaviour is YAML and CSV.

### Two Bedwars builds — and what `_n` means

`m1008_1n` is **not** a rule variant. It ships **no `config.yml` and no CSVs**; it carries 4 Anvil
regions, `lang/`, `GameTip/g1008.csv`, `dynamic/bedwaritem.json/.png`, and **20 `.schematic` files**:
three bed structures (`mapxiandai_wenquan_*`, `mapxiaowu_wenquan_*`, `mapzhongshi_wenquan_*`), walls
(`qiang_*`) and towers (`ta_*`), each in blue/green/red/yellow. So `_n` is an **alternate build that
inherits the base rules and adds per-team bed-defence structures plus dynamic shop art**. That answers
§10's "what does `_n` mean" without guessing. **[V]**

### The other modes' packs

| Pack | Rule files | Terrain |
|---|---|---|
| `m1008_1` Bedwars | `config.yml` 49,171 B + 4 CSVs + 2 lang | 2 regions |
| `m1008_1n` Bedwars (alt) | none — `GameTip/g1008.csv` + `dynamic/` + 20 schematics | 4 regions |
| `m1018_1` Eggwars | `config.yml` 51,766 B + 4 CSVs + 2 lang | 3 regions |
| `m1014` Jailbreak | `config.yml` 3,466 B + **12 mode YAMLs** + 1 lang | 8 regions |
| `m1014_old` Jailbreak (old) | `config.yml` 2,169 B + 11 YAMLs | 13 regions |
| `m1049` SkyBlock mining | **none at root** — rules as 18 CSVs under `setting/` | 1 region |
| `m1050` SkyBlock pit | **none at root** — rules as 17 CSVs under `setting/` | 1 region |

So the rule tables the APK's Lua loads (`setting/*.csv`) travel **with the map pack**, not with the
app — for SkyBlock they sit in the pack's own `setting/` directory, which is why SkyBlock has no
`BaseGame` tree in the APK. That closes the loop opened in [`APK.md`](APK.md) §6. **[V]**

`checksums.md5` lists all nine files, including both region files. This confirms, from the pack itself,
Volkr-Learn's statement that the engine verifies each map zip against its own manifest: **editing a map
means re-signing its checksums, or the client rejects it.** **[V]** for the manifest; **[I]** for the
engine enforcing it.

## 5. `config.yml` — the rule schema

Observed top-level keys in `m1008_1`:

- **`teams`** — list of `{id, name, initPos, ironPos, goldPos, storePos, bedPos}`. Positions are
  `[x, y, z]` floats to the half-block; `storePos` carries two extra values (facing yaw + pitch, e.g.
  `[1754.5, 82.0, -554.5, 0.0, 74]`); `bedPos` is a **pair of block positions**, i.e. a two-block bed.
  `initPos` is the spawn. In `m1008_1` the four teams are Red (1), Yellow (4), Blue (2), Green (3), and
  Red's `initPos` `[1762.5, 82.0, -547.5]` matches `mapSpawnPos` `1762 82 -547` in `map_index.json`.
- **`publicMoney`** — list of `{upgradeId, id, x, y, z}`. `id` is `264` or `388` (a block/item id), so
  these are placed generator/upgrade objects; `upgradeId` values 39–42 and 70.
- **`sppItems`** — "# supper player item"; a map of item id → count, e.g. `{314:1, 315:1, …}`.
- **`clzItems`** — "# classes items"; keys `0`–`10` (per-class kits), each a map of item id → count.
  Class 4 is `{261:1, 262:15}`, class 10 is `{262:15}`.
- **`storeInfo.goods`** — nested `teamId → level → type → list of {desc, price}`. `desc` is a locale
  key (`item.pickaxeWood.name`), `price` is five integers such as `[270, 0, 1, 1, 5]`. Level 0 holds
  tools, level 1 holds armour tiers; **[I]** on the exact meaning of the five price fields.

That is enough to state the important structural fact: **a Bedwars game is defined entirely in data** —
team spawns, bed blocks, generator blocks, starting kits, per-class kits and shop prices — with no code
per map.

### The schema family — four modes opened

| Pack | Top-level `config.yml` keys | Shape |
|---|---|---|
| Bedwars `m1008_1` | **30** | match: teams, generators, shop, timers, enchantment NPCs |
| Eggwars `m1018_1` | **31** | the same match frame — **26 keys shared with Bedwars** |
| Jailbreak `m1014` | **6** | open world: `initPos`, `shop`, `weapon`, `score`, plus timers |
| Jailbreak `m1014_old` | **4** | older schema — no `gameTipShowTime` / `rankUpdateTime` |
| SkyBlock `m1049`/`m1050` | **0** | zone packs; rules are `setting/*.csv` |

The differences are small and meaningful. Bedwars alone carries `publicMoney`, `storeUpgradeId`,
`ironUpgradeId` and `goldUpgradeId`; Eggwars alone carries `block`, `shopTruck` and
`updateSuccess`/`updateFailed`/`updateSound`. **Only `shop` is present in all three.** Jailbreak is not
a match mode at all: its rules are a `score` table (`ticket 1, captureCriminal 3, killPolice 5,
criminalIncident 1`), a `weapon` table with damage / bulletId / magazine / knockback per gun, and 13
side YAMLs (`police`, `criminal`, `merchant`, `vehicle`, `transferGate`, `strongbox`, …). So the slate
has **two rule shapes**, not four: match maps and open-world maps, both declarative. **[V]**

### A version can change the schema, not only the terrain

`m1014_old` against `m1014` is a real cross-version diff of the same game:

- **Two keys added:** `gameTipShowTime`, `rankUpdateTime`.
- **Weapon table rewritten:** the old guns have no `knockback` field, the new ones do; the old sniper
  does 18 damage with a 30-round magazine, the new one has a 64-round magazine and several new guns.
- **Prices changed:** the 5,000-cash tab costs 15 / 150 in the old pack and 15 / 300 today.
- **Different spawn:** `[-24, 19, 202]` old vs `[148.5, 116, 319.5]` current; and `vehicle.yml` is an
  empty 8-byte file in the old pack.

So a **map version is also a rules version**. Any Game Version System has to record the schema with
the pack, not only the map id, or an old version will be loaded with new rules. **[V]**

## 6. The CSVs

- **`AppProps.csv`**: `id, type, isRepeat, itemId, itemMeta, itemNum, enchants, effects, extraHp`.
  `type` is 1 = item, 2 = potion buff, 3 = custom prop. Rows are named `game.props.NN`, e.g.
  `game.props.21` is type 3 with `extraHp` 10 and `isRepeat` 1.
- **`KeepItem.csv`**: `id, CoinId, Price, Times, TipTime` — buying the right to keep items after death.
  Prices escalate: 8, 15, 20, 25, 35, then 40 for rounds 6–10, all on coin id 1.
- **`SkillConfig.csv`**: `ID, ItemId, AtlasName, IconName, MoveSpeed, DropSpeed, Distance, FreeCd,
  Length, Width, Height, Duration, Damage, Remark`. Three skills: 1 = ender pearl (item 368, atlas
  `items.json`), 2 = napalm/fireball (506, `throwable.json`, drop speed 3, damage 2), 3 = rescue
  platform (507, 30 s duration). **Skills are configured projectiles, not scripts.**

## 7. `map_index.json` — the map registry

71 rows, 1:1 with the 71 map zips in the pack, with keys `mapId`, `mapIcon`, `mapName`, `mapZipUrl`,
`mapSpawnPos`. Example:

```json
{
  "mapId": "m1008_1",
  "mapIcon": "https://static.resquared.studio/game-icons/g1008.png",
  "mapName": "Bed Wars: Classic 1",
  "mapZipUrl": "https://static.resquared.studio/maps/m1008_1.zip",
  "mapSpawnPos": "1762 82 -547"
}
```

`mapZipUrl` points at `static.resquared.studio`, the fork's own host — **not** an official CDN. The
schema, however, is what the client consumes: a list of maps, each with an id, name, icon and URL.
This is the manifest shape Menome's Game Version System and asset hosting both want, already proven.

## 8. The Game Version System, now concrete

Previously an inference; now there are three verified mechanisms:

1. **Map ids carry a variant suffix.** `m1008_1` … `m1008_4` and `m1008_1n` … `m1008_4n` are distinct
   maps of the same game. Selecting a version is selecting a `mapId`. **[V]**
2. **Old map versions are explicitly retained.** `m1014_old` ships beside `m1014`, named "Jail Break
   (Old)". **[V]**
3. **The game table selects the default map per game** (`MapName`), so the default is configuration,
   not code. **[V]**

What is still unknown: whether a player can pick any map version for a game at match start in the
retail client, and how the server validates that choice. The data supports it; the UI/flow is unverified.

## 9. LAN, now much closer

`ScriptSetting.csv` contains `ServerIP` and `ServerPort` per game, and the local build sets
`127.0.0.1`. That means **the client's game-server endpoint is per-game configuration**, not a constant
compiled into the client. Two consequences:

- A LAN listen server should be reachable by changing where that table points, at least for a build that
  reads it from disk — no packet rewriting required to *address* the server.
- Volkr-Learn's own dispatch bridge already returns a loopback `gaddr` (`host:port`, split on `:` by the
  client) for the join flow, so the address can also come from the HTTP dispatch response. Both paths
  are visible in its docs; neither is verified here.

The protocol on top of that connection is still unknown — this only establishes **where** the client
connects, not **what** it says.

## 10. What this does not establish

- Whether a **pristine** retail 1.24.4 ships this same table and layout, or whether these were
  normalised by the offline fork — partially answered: the table is in the APK, but that APK is
  re-signed (see [`APK.md`](APK.md)).
- Why the APK ships **no map index and no map zips**, only nine loose Bedwars `.mca` regions under
  `GameSetting/…/BedWar/map/`. The table ships; the packs do not.
- Whether a shipped game pack and a loose `Media/Scripts/GameSetting/…/map/` directory are the same
  format with a different wrapper. `mapSpawnPos` silently assumes a zip today.
- ~~What `_n` means~~ **Answered:** an alternate build that inherits the base rules and adds
  per-team bed-defence schematics — see §4.
- How the engine chooses among several maps for a game, and whether `MapName` is the only default.
- What `EngineVersion` 90007 vs 90900 changes, and how either relates to "Engine 10068" in the
  protocol work.
- Whether `EnchantmentNpc.csv` and the `lang/` keys are complete or map-specific overrides.
- ~~Whether `config.yml` supports anything the Bedwars file does not use~~ **Answered:** Eggwars and
  Jailbreak were opened; there are **two rule shapes** across four modes — see §5.
- ~~What the unread Eggwars `money` block (896 lines) and the SkyBlock `setting/luaconfig.yml` contain~~
  **Answered in §12:** `money` means three different things across the slate, and SkyBlock's economy is
  a coin purchase, not a generator table.

## 11. Next measurements

- [x] Inspect a map pack's internal layout — done (`m1008_1.zip`, 11 files).
- [x] Record the game table — done (62 rows / 59 games).
- [x] Establish that old map versions ship — done (`m1014_old`).
- [x] Open `m1018_1` (Egg Wars), `m1014` (Jailbreak) and `m1049`/`m1050` (SkyBlock) and diff their
      schemas — done: match vs open world, 30 / 31 / 6 / 4 / 0 keys, and a real `m1014`-vs-`m1014_old`
      version diff. See §4–§5.
- [x] Read the SkyBlock zone `setting/luaconfig.yml` — done: five keys, coins bought at 60 for
      100,000 (§12.2). Its 14-locale `lang/` set is still unread.
- [x] Read the Eggwars `money` block in full (896 lines) and compare its tiers with Bedwars' —
      done: 30 dinosaur exchange nodes, not generators (§12.1).
- [x] Read all 13 non-empty Jailbreak mode YAMLs — done (§12.3).
- [ ] Read `EnchantmentNpc.csv` and both `lang/` files in full.
- [ ] Compare the archive.org collection's `g1018 Egg War.zip` with this pack's `m1018_1` — different
      build, possibly different format.
- [ ] Confirm whether `m1048` (SkyBlock main island) is generated locally.
- [x] Compare against a retail 1.24.4 APK: does `assets/` contain `ScriptSetting.csv` and a map index?
      — done: the CSV **yes, identical**; the index **no**.
- [x] Read one Bedwars rules file in the APK (`Media/Scripts/BaseGame/g1001_g1030/BedWar/main/game/
      config/`) — done: `TeamConfig.lua` in full, plus the client listeners and generator simulation,
      written down in [`BEDWARS.md`](BEDWARS.md). The `setting/*` tables those files load are fetched.
- [ ] Diff `Media/Scripts/GameSetting/…/BedWar/` against `m1008_1.zip` to see what a pack adds on top
      of what ships.

## 12. Per-mode differences — the last three rule files, read

This pass opened the last three data files owed by §11: the Eggwars `money` block, all 13 non-empty
Jailbreak mode YAMLs (14 files minus a 0-byte `vehicle.yml`), and both SkyBlock `setting/luaconfig.yml`
copies, which are the same five keys. Grade **[V]** for the values; **[I]** wherever a field name does
not settle what the value *means*.

### 12.1 Eggwars `money` — 30 dinosaur exchange nodes, not placed generators

`m1018_1/config.yml` lines 795–1690 (896 lines, **30 records**, ids 1–30) hold a `money:` list that is
a different object from Bedwars' generator `money`:

| Field | Value |
|---|---|
| `id` | 1–30, one node each |
| `position`, `npcPosition` | world position; the second adds yaw |
| `actorName` | `dinosaurR/G/B/Y.actor` — 26 of the 30 records |
| `name` | always `""` |
| `mineral` | the real table: three to four tiers per node |

The four records with no `actorName` are exactly the four whose first tier is `level: 0`.

Per-resource tiers, counted across all 30 nodes:

| Resource | `itemId` | `itemName` | Tier prices | Tier records |
|---|---|---|---|---|
| iron | 265 | 10004 | `[265,20]`, `[265,30]`, `[265,40]` | 36 |
| gold | 266 | 10005 | `[266,7]`, `[266,10]`, `[266,15]` | 25 |
| diamond | 264 | 10006 | `[264,4]`, `[264,5]`, `[264,7]`, `[264,10]` | 25 |

Each tier is `{itemId, level, life, time, num, itemName, price}` with `level` 0–3. Node id 5 (a diamond
node) in full: `level 0 → life 0, time 0, num 0, price [264,5]`; `1 → 48 / 12 / 1 / [264,7]`;
`2 → 45 / 9 / 1 / [264,10]`; `3 → 60 / 12 / 2 / [264,4]`.

Three readings follow from the bytes, one stays open:

- **`level: 0` is a zero record.** In every family it has `life 0, time 0, num 0` and only a price, so it
  is a baseline/disabled tier, not a timer. **[I]**
- **The second `price` value is not monotonic in level** — diamond L2 is 10 and L3 is 4 while iron rises
  20 → 40 — so it is data, not a formula. Whether it is a cost per tier or a yield per tier is **not
  settled**; the only safe description is "the tier's currency amount". **[I]**
- **Eggwars earns its diamonds from these nodes, not from a Bedwars-style team generator.** **[V]**

Related but outside the block: `enchantmentQuickMoney: 15` next to `enchantmentConsume: 388`
(emerald) — the quick-enchant price is in the same emerald the `coinMapping` uses.

### 12.2 SkyBlock `setting/luaconfig.yml` — five keys, coins for a premium cost

`m1049` (279 B) and `m1050` (280 B) carry the same file:

| Key | Value | Reading |
|---|---|---|
| `onceBuyMoneyCost` | 60 | premium cost per purchase |
| `maxBuyMoneyCost` | 600 | cap per purchase |
| `onceMoneyNum` | 100000 | the amount granted per purchase |
| `christmasFinishTime` | 4102470000 | timestamp ≈ 2100, so the event is effectively off |
| `isShowChristmasTime` | 0 | hide the countdown |

So **SkyBlock's economy is a coin purchase** — 60 units, capped at 600, for 100,000 — with no
diamond/generator table like the match modes. **[V]** for the keys; **[I]** for calling the unit a coin.

The only `setting/` difference between the two packs: `m1050` also ships `DiedDropSetting.csv` and
`PrivilegeShopTabSetting.csv`; the other 16 CSVs are shared. **[V]**

### 12.3 Jailbreak — 13 mode YAMLs for an open world

Fourteen YAMLs exist; `vehicle.yml` is a 0-byte file. `m1014` adds `rankNpc.yml`, `strongbox.yml` and
`transferGate.yml` over `m1014_old`.

| File | Defines | Values worth keeping |
|---|---|---|
| `config.yml` | spawn, shop, weapons, score | old spawn `[-24,19,202]`; new `[148.5,116,319.5]` plus `gameTipShowTime: 10`, `rankUpdateTime: 30` |
| `criminal.yml` | 6 wanted levels | threat 0/10/50/100/200/500; `threatMultiple: 10` (bounty = threat × 10); `killPoliceThreat: 50` |
| `police.yml` | 6 ranks + kit | merit 0/150/320/400/570/930; wage 100 → 200, `wageTime: 10`; `meritValue: 10`, `meritMultiple: 0.05`, `subMeritValue: 20`, `subMeritMultiple: 2` |
| `damage.yml` | melee damage | only two rows: 451 → 3, 267 → 3 |
| `door.yml` | breakable doors | 17 blocks, ids 241/242, each `threat: 1` |
| `location.yml` | 18 named zones | `id`: 0 neutral, 1 police station, 2 jail (jianyu) |
| `merchant.yml` | coins + two stores | `coinMapping`: 2 → 266 gold, 5 → 264 diamond, 6 → 388 emerald; coin ids 1/3/4 abandoned |
| `block.yml` | sand regen + build | 22 `autoChange` columns, `change: [20,50]`, `reset: [5,6]`; `breakBlock` id 12 only with tool 256 |
| `chest.yml` | 13 chests + 6 loot tables | `type: [1..6]` selects the loot table; weighted items incl. guns 427/428/430/425 |
| `produce.yml` | 41 spawners | 40 × id 340 (`life 5`, `interval [5,7]`), 1 × id 452 key |
| `vehicle.yml` | — | empty (0 bytes): no vehicle data in this map |
| `rankNpc.yml` | 3 rank vendors | church, police HQ, black market |
| `strongbox.yml` | 5 strongboxes | `itemId: 220` each, yaw 0/90 |
| `transferGate.yml` | 6 teleport gates | one gate fans out to **15** destinations |

`m1014_old` → `m1014`, exhaustively: two new keys and a moved spawn; every cash-bundle price halves
(50 → 100, 150 → 300, 270 → 540, 550 → 1100); the key shop becomes a bullet shop (441/442/443/446 at
20/30/45/10); guns go **4 → 9** (426, 427, 431, 428, 430, 432, 434, 433) with `knockback` on every new
one; magazines 30 → 64 across four bullet ids; `block.yml` keeps the sand-regen idea but moves the timer
(`[20,50]/[5,6]` → `[50,60]/[120,180]`) and the column positions.

### 12.4 The spread, in one table

| Axis | Bedwars | Eggwars | Jailbreak | SkyBlock |
|---|---|---|---|---|
| unit | teams, beds, generators | 30 dinosaur nodes | 6 wanted + 6 police levels, 18 zones | per-player island |
| `money` | team generator rows (`id,time,num,life`) | NPC node tiers (`itemId,level,life,time,num,itemName,price`) | shop cash bundles + coin spawners (340) | `luaconfig` coin purchase |
| currency | 264/265/266 + 388 | 265/266/264 + 388 for enchants | coin 340, diamond, gold, cash item 10000 | coins, 100,000 per buy |
| progress | five team gains `1001`–`1005` | same frame, no upgrade-id keys | merit/wage ranks, threat/bounty | `setting/*.csv` |
| zones | team areas only | team areas only | 18 named rects, id 0/1/2 | none |
| shape | match map | match map | open world | zone pack |

The key counts, re-checked: Bedwars 30 keys, Eggwars 31 with **26 shared**; Bedwars alone has
`publicMoney` and the three upgrade ids; Eggwars alone has `updateSuccess`/`updateFailed`/`updateSound`
(GUI strings and sound 9), `block` and `shopTruck` (four trucks). Both carry the same four-entry
`coinMapping` (1 → 265, 2 → 266, 3 → 264, 4 → 388) and the same enchantment keys.

So **`money` means three different things across the slate** — a placed team generator (Bedwars), an
NPC-based resource exchange (Eggwars), a premium→coin purchase (SkyBlock) — and Jailbreak has no `money`
key at all, earning coins from spawners and shop bundles. Any shared parser must key on the mode, never
on the key name. **[V]** for the files, **[I]** for the shared-format reading.

## 13. The primary maps — `engine-map/` is the default set

`christiancombine/Blockmango-2020-src/engine-map` carries exactly **one map per game for eight
games** — `client/map/maps/<game>/<mapId>/` (2,103 entries) and `server/map/maps/<game>/<mapId>/`
(1,052 entries), 3,159 entries and 221 MB in the tree listing. These are the maps this project
treats as the **primary versions**: one per game, no variants, no version selection yet. **[V]**

Every one of the eight matches the `MapName` column of the APK's own `ScriptSetting.csv` exactly —
the default map the client is configured to launch:

| Game | `ScriptSetting.csv` `MapName` | `engine-map` id | Client | Server | Loose `.mca` (client) |
|---|---|---|---|---|---|
| `g1001` | `maps/g1001/m1001_1` | `m1001_1` | 24.15 MiB | 10.46 MiB | 8 |
| `g1008` | `maps/g1008/m1008_2` | `m1008_2` | 5.70 MiB | 2.48 MiB | 0 |
| `g1014` | `maps/g1014/m1401` | `m1401` | 32.02 MiB | 14.09 MiB | 12 |
| `g1046` | `maps/g1046/m1046_2` | `m1046_2` | 4.49 MiB | 2.05 MiB | 0 |
| `g1048` | `maps/g1048/m1048_1` | `m1048_1` | 53.20 MiB | 22.09 MiB | 12 |
| `g1049` | `maps/g1049/m1049_2` | `m1049_2` | 8.34 MiB | 3.51 MiB | 2 |
| `g1061` | `maps/g1061/m1061_1` | `m1061_1` | 9.83 MiB | 4.29 MiB | 0 |
| `g1062` | `maps/g1062/m1062_1` | `m1062_1` | 9.83 MiB | 4.29 MiB | 0 |

Totals: **client 147.56 MiB, server 63.26 MiB**. All eight are `MATCH` — no renames, no
substitutions — so this is the authoritative default map set, and it includes the four slate games
plus the Bedwars lobby (`g1046`) and the two Bedwars team modes (`g1061`, `g1062`). Note
`g1014`'s primary is **`m1401`**, not `m1014`: a map id is not named after its game. **[V]**

The layout is exactly the shape the rest of the pipeline already expects: the table above *is* the
`maps/<game>/<mapId>` tree that `ScriptSetting.csv` names, that `GameServerManager`'s `mapdir`
points at (`maps/g1008/m1008_2`), and that the game server's `Server.cpp` loads. So the primaries
can ship as an unpacked directory tree, with no zip, no `map_index.json` and no version selection.

Map shape is the same format as the verified pack: `config.yml`, `map.yml`, `setting/` (up to 91
CSVs on `m1061_1`), `lang/` (16 locales here — `de/en/es/fr/in/it/ja/ko/pl/pt/ru/th/tr/vi/zh`, two
more than the pack's 14), `dynamic/*.schematic`, `GameTip/<game>.csv`, `common/` and a
`checksums.md5` using md5sum binary mode (`<md5> *<name>`). `m1008_2` also carries AI tables
(`AIConfig.csv`, `AiItemConfig.csv`, `AiPlayerConfig.csv`, `AITeamConfig.csv`, …) and 71
`dynamic/*.schematic` files. **[V]**

### 13.1 The four terrainless primaries — measured, not inferred

> **Correction (v0.0.26):** the official maps pack now carries `m1008_2.1625226508247.zip`
> and `m1046_2.1625226493856.zip`, each with its own terrain in the pack
> (`m1008_2` 4 `.mca`, `m1046_2` 2 `.mca`). The runtime bundle ships both official
> map dirs with that terrain, and Menome serves `g1046` the Hall map `m1046_2`
> (spawn `initPos: [97.5, 96, 59.5, 180]`) and `g1008` the match map `m1008_2`
> (`map.yml` mapId 1, `waitPos: [446, 52, 52]`). The earlier claim that `m1046_2`
> has no terrain and must be routed to `g1008` was wrong and caused the hall
> void spawn and missing hall NPCs. The notes below describe the older
> engine-map copy.

**They are not generated from `dynamic/*.schematic`, and it is not a stray missing file: their
`.mca` terrain is genuinely absent, and their own checksums say so.** Six independent lines of
evidence, all **[V]**:

1. **The engine loads terrain only from `.mca`.** `Server.cpp` calls
   `ServerWorld::createWorld(gameName)`; that calls `createChunkService`, which attaches
   `ChunkReadableStorageFileServer(this, Root::Instance()->getMapPath())`, and
   `AnvilManager::loadAllAnvilsInDirectory()` enumerates the map directory and parses every
   `r.%d.%d.mca`, logging "region directory is not found" / "anvil file does not exists" when there
   are none. The alternative generation call (`pServerWorld->generate()`) is commented out in
   `createWorld`. No other world source is wired.
2. **`dynamic/*.schematic` is runtime placement, not terrain.** `SchematicTaskQueue` and
   `WorldClient::processSchematic` load `dynamic/<name>` only when a create/destroy-schematic event
   arrives, deserialise it as NBT through `SchematicModel`, and place its blocks. The files are
   ~4.7 KB each (the 71 on `m1008_2` are beds, walls, towers: `fangyu*`, `qiang_*`, `ta_*`), which
   cannot be a 4–5 MB multi-region world. They are decorations placed *into* the terrain.
3. **The verified pack's own `m1008_2` has the terrain, and its checksums list it.** Unzipping the
   pack's `m1008_2.zip` gives ten files, including `r.3.-1.mca` (4,235,264 B) and `r.3.-2.mca`
   (5,066,752 B), and both are named in its 9-line `checksums.md5`. The engine-map copy is a
   **different, newer build of the same map id** (361 entries, 16 locales, `setting/`, AI tables),
   and its `checksums.md5` (172 lines) lists **zero `.mca`** — so the absence is consistent with
   its own manifest: it is a self-consistent **rules-only** build, not a copy with files dropped.
4. **The lobby agrees, and the APK itself carries the mode's terrain.** The pack's nearest lobby is
   `m1046` ("Bed Wars Hall"), which carries `r.0.0.mca` (73,728 B) and `r.3.-2.mca` (135,168 B),
   both in its checksums; engine-map's `m1046_2` carries none. And the APK ships **nine loose
   `Media/Scripts/GameSetting/g1001_g1030/BedWar/map/*.mca` regions** (143,360–2,039,808 B), so the
   Bedwars family's terrain has always been Anvil, never schematics.
5. **A second community distribution was checked, and it agrees.** A YouTube compile tutorial for
   "Engine 10068" (Vasu's channel, now private; mirrored by Bluuxy at
   `youtube.com/watch?v=94qFFf7Z9jA`) credits Vasu and links a mega.nz `engine-map.zip` (87 MB) plus
   the engine itself (765 MB). The engine-map pack carries `.mca` terrain for `g1001`, `g1014`,
   `g1048` and `g1049` (8/12/12/2 client regions), but **zero `.mca` for `g1008`, `g1046`, `g1061`
   or `g1062`** — the same four rules-only maps as the git tree. The engine-10068 download itself ships
   only the nine classic BedWar regions (`g1001_g1030/BedWar/map/`) and nothing for the primaries.
   So the absence is not a property of one checkout: it is consistent across the git tree, the verified
   pack, the archive.org `g1061`/`g1062`/`g1063` zips and this community pack.
6. **A third community distribution was checked, and it agrees.** Two compile tutorials by TAreLKA089
   (@Lapysh) — "Compile Blockman Go For Android" (`youtube.com/watch?v=_LDlOBg9hJ4`) and "Blockman Go
   Compile For Windows [+ GameServer base set-up]" (`youtube.com/watch?v=DmHIsc-LDVI`) — were inspected.
   Both point at the same mediafire `engine-main_(1).zip` / `engine-resources.zip` / `engine-dependencies.zip`
   set used by the Windows tutorial above (engine 10039). Downloaded and extracted both zips
   (27 MB + 45 MB): `engine-main` is the C++ source tree and `engine-resources` is the client `Media/`
   asset set — **zero `.mca` in either**, no `map/` directory and no references to `m1008_2`/`m1061_1`/
   `m1062_1`. So the Lapysh tutorials add no terrain either: they are build-environment guides, and the
   engine source they ship carries no map data.

What the comparison gives, map by map:

| Map | Verified copy available | Its `.mca` | Engine-map `.mca` | Verdict |
|---|---|---|---|---|
| `m1008_2` | **same id in the pack** | 2, listed in checksums | 0, none in checksums | terrain missing from this build |
| `m1046_2` | same id in the pack (`m1046_2.zip` + 2 `.mca`) | 2, listed in checksums | 0, none in checksums | terrain now shipped from the pack |
| `m1061_1` | none in the pack; archive.org `g1061` checked | 0 (archive copy is a different, 10-arena classic `g1008` map, also 0 `.mca`) | 0, none in checksums | terrain missing — no source ships it |
| `m1062_1` | none in the pack; archive.org `g1062` checked | 0 (same archive copy as `g1061`, also 0 `.mca`) | 0, none in checksums | terrain missing — no source ships it |

`m1061_1` and `m1062_1` are distinct builds (their `checksums.md5` differs: 230 lines each,
md5 `7c165b66…` vs `fe215f6b…`), so they are not duplicates of each other or of `m1008_2`. And
`map-debug.zip` does not help: it is the same rules set re-zipped (174 / 77 / 231 entries, 0
`.mca` inside).

**So the answer to "schematics or missing regions": missing regions.** The engine cannot build
terrain from these schematics; without `.mca` the four maps load an empty world and the `map.yml`
arena coordinates (e.g. `waitPos: [446, 52, 52]` on `m1008_2`) point at nothing. The other four
primaries (`m1001_1`, `m1401`, `m1048_1`, `m1049_2`) carry 8/12/12/2 client regions (half that on
the server side) and are complete.

**What that means for the primary set:** pair each rules-only directory with terrain from a build
that has it — `m1008_2` from the pack's own `m1008_2.zip` (`r.3.-1` + `r.3.-2`), `m1046_2` from the
pack's `m1046` region pair — and treat `m1061_1`/`m1062_1` as **blocked**: the verified pack has no entry for them; the archive.org
`g1061`/`g1062`/`g1063` zips were downloaded and inspected — none contains a single `.mca` (the
`g1061` zip is actually a 10-arena classic `g1008` build with a different `map.yml`, md5 `d7f06c24…`
vs the engine's `c1237471…`); and the community `engine-map.zip` linked from the Engine 10068
compile tutorial (point 5 above) is also empty for them, as are the `engine-main`/`engine-resources`
zips linked from the two Lapysh compile tutorials (point 6 above). The only remaining sources are a
device dump or a re-export from a client that still has the map. Adding schematics or copying `md5` entries into
`checksums.md5` would not fix it.

What this means for the versioning plan: the primaries are the default set, and the 71-map pack in
§7 stays the variant catalogue (`m1008_1..4`, `m1008_1n..4n`, `m1014_old`, …). Versioning is not
added yet; when it is, it is a second index over these directories, not a replacement for them.
