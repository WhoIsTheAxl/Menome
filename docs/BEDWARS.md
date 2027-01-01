# Bedwars — the actual match rules, read from the APK

The first ReMenome document that records a game's *rules* instead of its roster. The 1.24.4 APK
ships Bedwars' base-game logic as plain-text Lua 5.1: **40 files / 132 KB** under
`assets/resources/Media/Scripts/BaseGame/g1001_g1030/BedWar/main/`, plus 1,795 client files under
`ClientGame/…/BedWar/main/`. All 40 base files were extracted and read; `game/config/TeamConfig.lua`
(13,093 B) was read end to end, with `ResourcePointConfig`, `ResourceTypeConfig`, `GainsConfig`,
`ExpConfig`, `BlockConfig`, `KillBroadCastConfig`, `Area` and `Define` read beside it, and the client
`GameListener`, `BlockListener`, `GamePacketHandler` and `ClientTeamResource` read for behaviour.

Grade **[V]** wherever the quoted behaviour is in Lua here. Grade **[I]** wherever a server-side rule
is inferred from what the client does. Nothing was executed.

**One caveat up front, and it shapes the whole document.** The *code* ships; the *rule tables* do not.
Every `setting/*.csv` these files load (`TeamConfig.csv`, `ResourcePoint.csv`, `ResourceType.csv`,
`KillBroadCast.csv`, `BlockSetting.csv`, `ExpConfig.csv`, `ClientConfig.yml`, `TeamGainSetting.yml`)
is absent from the APK — verified by listing every `setting/` entry in the archive. So the schema and
the flow are readable; the numbers (how many teams, what a price is, how long a round lasts) are
either in the fetched map pack or on the server. This is why the document states rule *shapes*, and
only blends in values that a pack (see [`MAPPACK.md`](MAPPACK.md) §5) or the shipped Lua actually
carries.

## 1. What a match is

Bedwars is a team match on a map pack. The code makes the match shape explicit:

- **Teams are configuration, not code.** `TeamConfig.lua` builds `Teams[id]` from `TeamConfig.csv`
  filtered by `GameConfig.mapId`: each team gets `id`, `name`, `initPos` (spawn), `resourcePointId`,
  a two-block `bedPos` pair plus `bedYaw`, an optional schematic group, `clothBlockId` (default
  `35`, i.e. wool), a rectangular `cannotPlaceBlock` area and a rectangular `homeArea`. Missing ids
  fall back to team `1`. **[V]** for the fields, **[I]** for values.
- **The colour palette is eight, fixed in code.** `TeamColor` is red, blue, green, yellow, cyan,
  white, pink, gray — and the client UI carries a full asset set per colour, including an
  eight-player result screen (`GUIResult8P`). The map pack's `m1008_1` defines four teams
  (Red 1, Yellow 4, Blue 2, Green 3); eight-team modes therefore use the same machinery with more
  rows. **[V]** for code, **[I]** for how many teams a given mode uses.
- **Beds are two blocks.** `bedPos` is two `Vector3` positions, not one; the client writes both into
  a per-team `BlockID.BED` block entity indexed `id - 1`, and the block textures ship per cloth
  colour (`red_cloth`, `blue_cloth`, … with a `_0`…`_4` variant set) under
  `GameSetting/g1001_g1030/BedWar/plugins/block_plugin/blocks/`. **[V]** The alternate build
  `m1008_1n` ships 20 `.schematic` bed-defence, wall and tower pieces in four colours, so the
  defences are structures, not blocks — see [`MAPPACK.md`](MAPPACK.md) §4.
- **The Bedwars family is four ids** — `g1008` base (engine `90007`), `g1046` hall (port `19131`),
  `g1061` solo, `g1062` duo. Solo and duo differ by *team size*, not by a different rule file.
  `TeamConfig:getTeamCount()` returns `#Teams`, so mode == map == team table. **[V]**
- **Spawns come from the map files, not the server default.** Hall `m1046_2/config.yml` has
  `initPos: [97.5, 96, 59.5, 180]`; match `m1008_2/map.yml` mapId 1 has
  `waitPos: [446, 52, 52]`. The runtime bundle carries the real ServerGame scripts
  (`Common/base` + `BedWar/main`) and the official map dirs with their `.mca` terrain, so
  `GameConfig` reads these values and `GameServer:setInitPos` overrides the C++ default
  `(4, 60, -17)`. Hall NPCs come from the official `m1046_2` map content
  (`setting/FuncNpc.csv`, `StoreNpc.csv`). **[V]** for the config files; **[I]** for device
  rendering — verify on a phone.
- **The spawn/home rectangle is gated on PvP.** `TeamConfig:onPlayerMove` only maintains the
  `inHome` flag while `GameMatch.allowPvp` is true, so "in home" is a PvP-phase concept, not
  geometry. **[V]** for the gate, **[I]** for what the server does with it.
- **There is no round timer or life count in readable Lua.** Whatever starts and ends a round is
  server-driven (see §2). **[V]** for absence.

## 2. Bed, death, respawn and victory

This is the part everyone asks about, and the readable code is precise about the *offers*, not the
outcome.

- **Destroying a bed is a per-team state change.** The client has no destroy logic; the developer
  panel exposes `destroyBed <team 1–8>`, `destroyAllBed`, and per-team "team bed" GM entries. So the
  bed's alive/dead flag is server state, addressed by team id. **[V]** for the mechanism,
  **[I]** for the rule "dead bed = no respawn for that team".
- **Death produces a timed purchase dialog, not an automatic respawn.** The server sends `BuyRespawn`
  with two parameters, `time` and `price`; the client opens a countdown dialog and either sends
  `sendBuyRespawn(true)` or, on cancel/timeout, `sendBuyRespawn(false)`. The price is shown in
  **diamonds** (`Define.Money.DIAMOND`). **[V]** for the protocol shape, **[I]** for whether a
  respawn is free while the bed lives — the client cannot tell those two cases apart.
- **The same pattern keeps your items.** `BuyKeepItem` carries `time` and `price`, and the client
  shows the keep-or-lose dialog. `KeepItem.csv` (pack data) prices the right on an escalating table —
  8, 15, 20, 25, 35 diamonds, then 40 for rounds 6–10, all on coin id 1. **[V]** for the dialog and
  schema, **[V]** for the values from the pack.
- **A privilege can replace the payment.** Privilege id `105` turns the pay button into
  "keep item and revive"; the client just changes the dialog text and still sends the same packet.
  **[V]**
- **Victory is not computed in readable Lua.** Match end arrives as `GameActionTriggerEvent` type
  `20` or `21`; the client then hides the share buttons and shows the result UI
  (`GUIResult`, `GUIResult8P`, `GUISettlementSingle`) with back-to-hall, watch, play-again and exit.
  **Last team standing — all other beds destroyed and all other players eliminated — is the
  standard rule and fits this UI, but it is an inference, not a read line. **[I]**

### The numbers, from the shipped pack

The map pack carries the match timers as top-level `config.yml` keys, in seconds:

| Key | Bedwars `m1008_1` | Eggwars `m1018_1` |
|---|---|---|
| `waitingPlayerTime` | 120 | 120 |
| `prepareTime` | 20 | 0 |
| `gameTime` | 1200 | 3600 |
| `gameOverTime` | 20 | 20 |
| `gameHintTime` | 300 | 300 |
| `standTime` | 60 | 60 |
| `maxLevel` | 2 | 3 |

So a Bedwars round is **2 min lobby, 20 s preparation, up to 20 min match, 5 min hint phase, 20 s
end screen, 60 s stand/spectate**; Eggwars is the same frame with no preparation and a **60 min**
match cap. `gameTime` is the round cap, not a round extension.

The revive offer is a **three-tier table**, identical in both packs:

```yaml
respawn:
    - { time: 10, price: [1, 5, 100],  times: 3 }
    - { time: 10, price: [1, 10, 200], times: 2 }
    - { time: 10, price: [1, 30, 600], times: 1 }
```

That reads as **three offers at 5, two at 10, then one at 30**, each dialog held **10 seconds** and
priced on coin id `1` — six paid revives per player, capped. The third number in each triplet scales
exactly 20× the price (100 / 200 / 600), so it is a cap or a second price, not the count; **[I]** on
which. Either way, this settles the open question in §2: **the pack prices revives and caps them, so
they are not free past the first deaths** — whether the very first one is free during `gameTime`
remains server-side.

## 3. Generators

Two kinds, named in `Define.ResourcePointType`: **Public = 1** (a single position) and
**Team = 2** (a rectangular range between two positions). A point lists one or more resource types;
each type is a level table with `itemId`, `output`, `interval` (ms), `life` (ms) and a `levelUp`
threshold, indexed by level (`ResourceTypeConfig`). **[V]**

- **The server owns production; the client simulates the visible drop.** `ClientTeamResource` schedules
  a Lua timer per resource type at `interval[level] * 1000`, spawns item entities with
  `output[level]` and `life[level]`, merges them into one pile with a floating count, and expires
  drops after their life. Walking into the range vacuums the drops to the player. **[V]**
- **There are two spawn modes, toggled by a GM entry.** `TeamResourceMode` 1 clusters drops around
  the centre of the point on one of nine sub-positions (avoiding overlap), while mode 2 scatters them
  randomly inside the range. That is a presentation switch, not a rules switch. **[V]**
- **Upgrade is a packet, not local state.** The server sends `ResourceUpgrade(pointId)`; the client
  increments *every* resource type level on that point and restarts the timers. Public points also
  show an NPC head and a rising tip as each level thresholds (`newPublicResourceTip`). **[V]**

### Generator config in the pack

`coinMapping` and `money` in `m1008_1` make the generator rules concrete:

- `coinMapping` maps coin id → item id: **1 → 265 (iron), 2 → 266 (gold), 3 → 264, 4 → 388
  (emerald)**. The four generator tiers are item ids, not currency enums.
- `money` is keyed by generator and gives each produced item `id`, `time`, `num` and `life` — e.g.
  `{id: 265, time: 2, num: 2, life: 10}` is **2 iron every 2 s with a 10 s despawn**. That is the exact
  shape behind the client simulation above.
- `teleport` is per team: item ids 462/463 bound to destination positions, i.e. fixed teleports.
- `bridge` is `{id: 467, len: 35, blockId: 80}` — the bridge builder lays **35 blocks of block 80**.
- `shop` goods carry a 7-number `price`; the keep-item ball (`425`) is `[425, 0, 1, 1, 6, 60, -1]` —
  **6 diamonds for 60 s**, with `-1` meaning no fixed lifetime.

Eggwars drops `publicMoney` and the three upgrade ids (`storeUpgradeId`, `ironUpgradeId`,
`goldUpgradeId`) and adds `block` (id 49, hardness 5), `shopTruck` (four merchant positions with yaw)
and the GUI keys `updateSuccess`/`updateFailed`/`updateSound`. It **keeps** a `money` key, but with a
different shape: 30 dinosaur-NPC exchange nodes with `itemId`/`itemName`/`level`/`price` tiers, not
generator rows — see [`MAPPACK.md`](MAPPACK.md) §12. Same framework, **different economy surface**.

## 4. Team upgrades — five tracks

`GainsConfig` defines exactly five team gain tracks, each a class on the server side
(`game/gain/team/`) and a per-team initial level set at match start:

| Gain | Id | What it upgrades |
|---|---|---|
| `IronForge` | `1001` | generator output tier |
| `ToolItem` | `1002` | tool tier |
| `ArmorItem` | `1003` | armour tier |
| `SwordItem` | `1004` | sword tier |
| `AddHP` | `1005` | max health |

**[V]** for the five tracks and the flow (`initLv` per team at `onGameStart`, then upgrades change
`team.info` values). The levels, prices and caps are in `setting/TeamGainSetting` YAML, which is
fetched, not shipped. **[I]** for values.

## 5. Building rules — obsidian, protection areas and cloth

- **Obsidian is the one special block.** Breaking obsidian is allowed only with a diamond pickaxe;
  any other tool gets tip `1008021` and the break is refused (`BlockListener.checkBreakBlock`). A gold
  pickaxe *can* harvest obsidian at the engine's fast default, while other pickaxes are slow
  (`onBlockCanHarvest`). So "gold = fast, diamond = the only one that removes it" is real, readable
  logic. **[V]**
- **Two protection rectangles per team.** `cannotPlaceBlock` blocks item ids `2417`/`2418` and shows
  the "can't place here" tip (`1008002`); `homeArea` only maintains the `inHome` flag. They are
  separate areas in `TeamConfig.lua`. **[V]**
- **Per-block break tools are data.** `BlockConfig` reads `BlockSetting.csv` as
  `blockId → allowed tool ids`: no row means breakable by anything, an empty list means any tool.
  **[V]** for the schema.

## 6. Economy, shop and meta

- **Currencies are typed ids** (`Define.Money`): diamond 1, chip 4, key 5, horn 6, ticket 7. The
  in-match purchases in §2 are priced in diamonds; the hall's economy is a different surface. **[V]**
- **The shop is tabbed data.** `BlockShopConfig` builds tabs → goods with type (skin/wall), price,
  weight and order from `BlockShopTabs.csv` / `BlockShopGoods.csv` / `BlockShopMap.csv`. A separate
  `CustomShop` lists skins, cloth, pets, effects and footprints, and `StoreConfig` covers the hall
  store. **[V]** for the schema, **[I]** for prices.
- **Kits are per-class item lists.** The pack's `config.yml` carries `clzItems` keys `0`–`10`
  (11 kits, class 4 = `{261:1, 262:15}`), `sppItems` for every player, and level 0 tools/armour.
  **[V]**
- **Skills are configured projectiles, not scripts.** `SkillConfig.csv` has three rows — ender pearl,
  napalm/fireball, rescue platform — with speed, damage, duration. **[V]**
- **Kill broadcasts are table-driven.** `KillBroadCast.csv` rows carry one-to-five-kill messages, a
  price and a background image; `KillBroadCastConfig` just loads them. **[V]**
- **XP is meta progression.** `ExpConfig` is a level table (`exp_lv`, `exp_max`) whose rewards are
  keys, dresses, runes and chests. It is the hall's progression, not match balance. **[V]**

## 7. What the readable rules do not decide

- The **win check** (server-side); the round cap itself is now the pack's `gameTime` (§2).
- Whether a respawn is **free while the bed lives** — the pack prices six revives, so it is not free
  past the first deaths; the first one is still server-side.
- Team counts per mode, player caps and PvP/grace timings.
- Generator upgrade levels — fetched; the per-mode generator rows are now **read**: Eggwars' `money`
  is 30 NPC exchange nodes, not generator rows ([`MAPPACK.md`](MAPPACK.md) §12).
- Forge/tool/armour/sword/HP upgrade prices and caps — fetched YAML.
- Kits, kill-broadcast strings and the rest of the shop rows — fetched CSVs; one row is now read
  (§3).
- How the client chooses among the three engine generations for a given game id.

## 8. What this settles for Menome

1. **Bedwars is data-driven end to end** — teams, beds, generators, kits and shop are tables, so a
   reimplementation is a data format plus a server, not a per-map mode.
2. **The server owns the match**, and the readable client already names the five packets Menome's LAN
   layer must carry: team assignment, bed state, resource level/pickup, death/revive purchase and
   match end. That is a concrete starting contract even before packet capture, and the engine's own
   symbols add the id space behind it — see [`PROTOCOL.md`](PROTOCOL.md).
3. **Versioning is per minigame, not per game id** — solo, duo, base and hall are the same rules
   over different maps and team sizes, which is exactly what the Game Version System should select
   between (see [`PLAN.md`](PLAN.md) §5).
4. **The first port should be Bedwars**, with a generated 4-team map and its tables filled from the
   inspected pack; nothing in the rules needs reverse-engineered code.
