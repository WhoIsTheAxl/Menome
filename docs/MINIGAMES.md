# Minigame inventory

What Blockman Go ships, so Menome can say concretely which games it supports on LAN, which it ports to
the Game Version System, and which are genuinely new. Grades as in `RESEARCH.md`; **[V]** now exists
because the 1.24.4 client's own `ScriptSetting.csv` was read and a real map pack was opened — see
[`MAPPACK.md`](MAPPACK.md) for the full table, ids and map formats.

**Menome's first slate is Bedwars, Eggwars, Skyblock and Jailbreak, kept as close to the 1.24.4 era as
possible.** Every game below is taken from that era's table, not from the current 3.x roster.

## 1. The verified roster

The table has 62 rows; three are infrastructure (sample, tool, template), leaving **59 games**. Each
row binds a `g####` id to a script class, a default map, an engine version and a server address —
so a mode is **data plus a named script**, never a separate binary. That is the single most useful
fact in this document.

Ids, plugin names and default maps are **[V]**. Gameplay descriptions are **[C]** (community
wikis) unless noted.

### The four Menome games

| Game | Ids | What the data shows |
|---|---|---|
| **Bedwars** | `g1008` base (engine `90007`), `g1046` hall (port `19131`), `g1061` solo, `g1062` duo | Four separate game entries, four core teams (Red/Yellow/Blue/Green), two-block beds, per-team iron/gold generators, generator/upgrade blocks, per-class kits, a priced item shop and a paid item-retention table. Maps: `m1008_1..4` "Classic", `m1008_1n..4n`, `m1046` hall. `config.yml` fully decoded — see `MAPPACK.md` §5. Match rules read from the Lua **and the pack**, including timings (2 min lobby / 20 min match / 5 min hint) and the six-tier revive table — see [`BEDWARS.md`](BEDWARS.md). |
| **Eggwars** | `g1018` | Script class `EggWar`, default map `maps/g1018/m1018_1`, four maps `m1018_1..4` "Egg War 1–4". Community description: 4 teams × 4 players on separate islands, island iron/gold/diamond generators, merchants, a central island, destroy rival eggs to stop respawns. Pack opened: **31 config keys, 26 shared with Bedwars**, same revive table — see `MAPPACK.md` §5. |
| **Skyblock** | `g1048` main island, `g1049` mining area, `g1050` production pit | Script classes `SkyBlock`, `SkyBlockMiningArea`, `SkyBlockProduct` — **three separate games that behave as zones of one persistent world**. Home island, party/trading, hall (guilds, events, fishing, generator, pets), mining area, combat zone, portals, season pass. The main island has no map-index row, unlike the mining and production areas. Zone packs keep their rules as 17–18 CSVs under their own `setting/` directory, which is why SkyBlock has no `BaseGame` tree — see `MAPPACK.md` §4. |
| **Jailbreak** | `g1014` | Script class `JailBreak`, default map `maps/g1014/m1401`, plus `m1014_old` — a shipped **older** map version of the same game. Community description: police vs prisoners; prisoners collect scripts/books for keys or shovels, escape, then rob a bank, black market, hospital and shops; merchants sell guns, food and potions; police lose merit for killing prisoners. Pack opened: its **own schema** (6 keys) plus 13 mode YAMLs, and `m1014_old` differs in schema, weapons and prices — see `MAPPACK.md` §5. |

Two structural findings that change Menome's design:

- **A single "game" can span several `GameType` rows.** Bedwars is four rows, Skyblock is three. A
  roster entry is a *family*, not an id.
- **Skyblock's "world" is one of the few non-match modes** — its three zones are persistent, not a
  round. Every other mode in the list is a match with a win condition.
- **Only Bedwars ships readable rules.** Triaging the 1.24.4 APK found 861 plain-text Lua 5.1 files,
  and the per-game split is lopsided: Bedwars has **40 `BaseGame` files and 1,795 `ClientGame` files**,
  while Eggwars, Skyblock-main and Jailbreak have **no `BaseGame` directory at all** (Skyblock has 51
  client files, the rest are 2-file stubs). Their logic lives with the map pack or the server. So the
  four-game slate is **not symmetric**: Bedwars is the one mode readable end to end, which is a second,
  independent reason to port it first — see [`APK.md`](APK.md) §6.

### PvP / team combat

| Game | Plugin | Id | Notes | Grade |
|---|---|---|---|---|
| Survival Games | `HungryGame` | g1001 | Team variant `TeamHungryGame` g1003 | [V]/[C] |
| Sky Wars | `SkyWar` | g1002 | 9 maps `m1002_1..9` | [V] |
| Bow Spleef | `BowSpleef` | g1007 | | [V]/[C] |
| Murder Mystery | `MurderMystery` | g1009 | | [V]/[C] |
| TNT Run | `TNTRun` | g1010 | | [V]/[C] |
| Snowball Battle | `SnowballBattle`, `SnowBattle` | g1011, g1012 | 4 maps + 100-player variant | [V]/[C] |
| Zombie Infection | `ZombieInfecting` | g1013 | | [V]/[C] |
| Treasure Hunter | `SandDigger` | g1015 | | [V]/[C] |
| Borderline | `Chicken` | g1016 | "刺激战场" | [V]/[C] |
| Hide and Seek | `HideAndSeek`, plus hall/hidden/chase | g1017, g1037–g1039 | Hides behind three ids: a hall plus two role modes | [V] |
| Aliens Attack | `CreepyAliens` | g1019 | | [V]/[C] |
| Mini Town | `TinyTown` | g1020 | | [V]/[C] |
| Capture the Flag | `FlagWar` | g1022 | | [V]/[C] |
| Gem Knight | `JewelKnight` | g1024 | | [V]/[C] |
| Throw Pot | `ThrowPot` | g1026 | | [V]/[C] |
| Sky Royale | `SkyRoyale` | g1027 | Also ships a standalone app | [V]/[C] |
| Budokai | `Budokai` | g1028 | Archive names it "Ultimate Fighting" | [V]/[C] |
| Mega Walls | `SuperWall` | g1029 | | [V]/[C] |
| Snowman Defender | `SnowmanBattle` | g1030 | | [V]/[C] |
| Block Fort | `BlockFort` | g1052 | | [V] |
| WatchCar | `WatchCar` | g1036 | Community list calls this "Ender vs Slender"; plugin says WatchCar | [V]/[C] |
| Lucky Block Sky Wars | `SkyWarLuckyBlock` + hall | g1054, g1058 | Hall is a separate id | [V]/[C] |
| Ranchers | `Ranchers` | g1031 | | [V] |
| Gun / Strike battles | `GunBattleHall`, `GBStrike` | g1032, g1033 | | [V] |
| Pixel Gun family | `PixelGunHall` / `PixelGunGame` ×3 | g1042–g1045, g3042–g3045 | Team, solo, 1v1 and battle-royale variants; also localised as "Build and Shoot" and "我爱冲锋" | [V] |
| Tower Defense | `TowerDefense` + hall | g1056, g1057 | Hall and defence on port `19131` | [V] |

### Building / creative / social

| Game | Plugin | Id | Notes | Grade |
|---|---|---|---|---|
| Build Battle | `BuildBattle` | g1023 | Timed build contest | [V]/[C] |
| Rainbow Parkour | `Parkour` | g1021 | 4 maps | [V] |
| Tycoon | `Tycoon` | g1025 | | [V] |
| Block City | `BlockCity` | g1047 | "家园" — home city | [V] |
| The Walking Dead | `WalkingDead` | g1051 | | [V] |
| Bird Simulator | `BirdSimulator` | g1041 | | [V] |
| Lifting Simulator | `LiftingSimulator` + championship | g1055, g1060 | | [V] |

The 59-game list here supersedes the earlier community-derived table. Entries the community wikis list
that are **absent** from the 1.24.4 table (`Grow With Me`, `Hero Tycoon 2`, `Vice City`, `Anime All
Star`, `Ninja: Skyrim`, `Maze PVP`, `Wool Wars`, `1v1`) are later additions or were renamed — do not
assume them for the 1.24.4 target. **[V]** for absence in this table.

## 2. Team sizes and capacity

- The table carries no player count, but map CSVs and the CSV `teams` block in Bedwars define **four
  teams**, with community sources reporting 1–4 players each in quad mode, 8 teams of 2 in duo and
  8 teams of 1 in solo. **[C]**
- Egg Wars is consistently reported as 4 teams × 4 = 16 players, matching four maps and four teams.
  **[C]**
- The store listing says up to 50 players per game; that is a platform ceiling, not a per-mode figure.
  **[R]**

LAN has to reproduce team assignment and capacity per mode, not just "a room".

## 3. Structural facts that matter for Menome

- **Matches are server-hosted**, with the address and port per game carried in the client's table. **[V]**
- **Lobbies are separate spaces** — and in this table they are separate *game ids* with their own maps
  (`g1046` Bedwars Hall, `g1037` Hide and Seek hall, `g1043`-family halls, `g1057` Tower Defense hall).
  A LAN implementation must decide whether lobbies exist locally. **[V]**
- **Some minigames are standalone apps** (Bed Wars, Egg Wars, Sky Wars, Hero Tycoon, Jail Break,
  Survival Games, MineParty) — evidence a mode can ship independently, which supports per-game
  versioning and standalone distribution. **[R]**
- **Skills are configured projectiles** (`SkillConfig.csv`: ender pearl, napalm, rescue platform), not
  scripts — so part of "flexible" gameplay is data Menome can expose. **[V]**
- **Item retention between rounds is a paid, escalating table** (`KeepItem.csv`), and props/potions are
  typed rows (`AppProps.csv`). Both are pack data, not code. **[V]**
- **The Game Editor can already approximate existing modes**, and can build non-minigame worlds in the
  Lounge with a player limit. **[C]** So "more minigames" partly exists as user content already;
  Menome's value is the tooling and the LAN/version layer, not only the count.
- **Paid currency (Gcubes)** is used for skins and in-match items; `KeepItem.csv` uses coin id 1. Any
  minigame Menome adds must decide whether to join that economy. **[V]/[C]**

## 4. What "more minigames" should mean

Still a decision, but now better informed:

1. **Original minigames** written against Menome's own creation tooling — legally clean, most work.
   The verified pack format shows exactly what a mode needs: terrain, `config.yml` rules, item/skill
   CSVs, and localisation.
2. **Community games** built with the official editor and imported — needs the editor's export format;
   the licence question applies.
3. **Reimplementations** of the four target modes on Menome's engine — highest legal risk, most
   directly useful, and now feasible to specify because the Bedwars rules are fully decoded.

Given the 1.24.4-era constraint, option 1 plus a faithful Bedwars first is the narrowest credible path.

## 5. Verification checklist

- [x] Enumerate the minigame list and ids from a 1.24.4 client's own table — done, 59 games.
- [x] Map ids to default maps and engine versions — done.
- [ ] Record per-mode team sizes, player caps and match rules from each mode's `config.yml` — Bedwars
      only so far.
- [x] Confirm how the client learns about available minigames: the table **ships in the APK**
      (byte-identical), and `assets/game_list.json` carries a further **85 ids**, of which 47 are
      `g2…` player-created ids absent from the table. The HTTP-catalog question is still open.
- [ ] Establish what distinguishes `EngineVersion` 90007 (Bedwars base) from 90900 — now known to be a
      separate scale from engine builds 10068 / 20042 / 30001; the meaning of 9xxxx is open.
- [x] Read one Bedwars rules file from the APK (`BaseGame/g1001_g1030/BedWar/main/game/config/`) —
      done: `TeamConfig.lua` read end to end, plus the client listeners, packet handler and
      generator simulation. The rules are written down in [`BEDWARS.md`](BEDWARS.md); the `setting/*`
      tables those files load are fetched, not shipped.
- [ ] Open the Egg Wars, Jailbreak and SkyBlock map configs and diff their rule schemas against
      Bedwars.
