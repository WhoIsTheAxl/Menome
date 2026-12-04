# The 2020 map scanner — and whether it can hunt late-December 2020 maps

Source: `https://github.com/Disable-OP/Scaning-for-2020-Sept-Nov-maps-BG` (branch `main`, one commit
`a667130` in the shallow clone read here). It is an **archival existence search**: it probes the live
CDN for map ZIPs that were uploaded in narrow 2020 windows, and records hits only after verifying the
bytes. It is not a map extractor, and it does not touch the client.

This document answers three questions: what the repo does **[V]** (its own code was read), what it found
**[R]** (its committed results, not reproduced here), and whether pointing it at late December 2020 is
worth doing.

## 1. How it works

- **Host and path.** `scan/spec_v1.json`: `https://staticgs.sandboxol.com` +
  `/sandbox/games/maps/{map_id}.{ts_ms}.zip`. That is **the same object-key shape this project's map
  pack mirrors** (`sandbox/games/maps/<mapid>.<unix_ms>.<file>`, see
  [`MAPPACK.md`](MAPPACK.md) §1 and `MapAssets.java`), so a hit would drop straight into the local
  store with no conversion. **[V]**
- **Probe and verification.** `HEAD` first; HTTP 200 triggers a direct `GET`, then `zipcheck.py` checks
  the PK magic, parses the archive, runs a **full CRC check of every member**, rejects HTML/error
  bodies and records SHA-256. A 503 or timeout is `UNDETERMINED`, never a 404. **[V]**
- **Universe.** The candidate stream is a pure function of the spec: **millisecond-exact** (all 1000 ms
  per second, never sampled), 18,000,252 unique candidates in 901 chunks of 20,000, ordered by tier.
  Tiers are built around four anchors — **2020-09-17 04:43:42Z** and **2020-11-18 02:04:00Z**, each with
  a second sentinel a few seconds later — with sentinel map ids `m1014_1` and `m1008_2`. **[V]**
- **Execution.** GitHub Actions workers claim chunks, probe with AIMD pacing, commit state to a
  `scan-state` branch; claims, coverage and results are their own committed files, so a crash resumes.
  Its README discloses the honesty rules, and they are enforced in `zipcheck.py` (`verify_zip_bytes`)
  and `verify_map.py`. **[V] for the code, [R] for the field numbers it reports.**
- **Output format.** Standalone map ZIPs with their own `checksums.md5` inside — the same shape the
  verified `m1008_1` pack member has. **[V]**

## 2. What it found

From `results/final/unique_accounting.json` (read here, values are the repo's own) **[R]**:

| Metric | Value |
|---|---|
| unique candidates probed | **18,000,252** (coverage 1.0) |
| verified archives | **0** |
| confirmed HTTP 404 | **18,000,252** |
| undetermined after bounded retries | **0** |
| peak workers / average throughput | 99 / ~950 rps (≈7,800 rps instantaneous) |
| 403 / 429 / proxies | 0 / 0 / none |

Its own conclusion is that, within that frozen universe, **no 2020 map archive exists on the live CDN as
of 2026-10-05**. Note what this does and does not say: it is a complete negative result for the tier
windows it built around the two deploy clusters, not for every millisecond of 2020. **[R]**

## 3. Cross-check against the real 1.24.4 APK

The owner's Dropbox link was used to download the target APK again, read-only, outside the repository:
**163,103,923 bytes, sha256 `e58ceb78a55e5bc0ad006a6b8c44ac2c1c16c41834fb57e7048a8179f93b1e48`**,
byte-identical to the file [`SOURCES.md`](SOURCES.md) already recorded. Then every entry — five dexes,
the native libraries, the resources — was scanned for the scanner's own strings. **[V]**

- **No map-list literal.** None of `map_index`, `mapZipUrl`, `mapSpawnPos` or `sandbox/games/maps`
  appears anywhere in the APK. `map_index` occurs once in each of `libBlockManv2.so` and
  `libBlockManv3.so` (engine generations 2 and 3), not in this client's generation-1
  `libBlockMan.so`, and not as a URL. So the archived pack's `map_index.json` is an **offline**
  artifact, not a file this client requests by name. **[V]**
- **No `staticgs` host.** The dex hosts are `static.sandboxol.com` (classes 1–3),
  `static.sandboxol.cn` (classes2), `mods.sandboxol.com` (classes 1–2), `www.blockmango.net`, and two
  CloudFront hosts (`d32gv25kv9q34j…` in classes 1/3, `depz1z6xv9td2…` in classes3). The scanner
  probes `staticgs.sandboxol.com`; this client never names it. **[V]**
- **The map URL arrives from the server.** The dexes carry `durl` (17× in `classes.dex`) and
  `downurl` (8× in `classes3.dex`), which is exactly the dispatch / `game-res` flow
  `MapAssets.java` implements. So in 1.24.4 the bundle address is **configuration data**, not a
  compiled constant. **[V]** for the literals, **[I]** for the exact JSON field read.
- **The object keys still match.** `ScriptSetting.csv`'s map names are local paths (`maps/g1008/
  m1008_2`), the pack keys are `sandbox/games/maps/…` and engine versions are 10068 / 20042 / 30001
  — so a verified hit would still be servable through `LocalHttpd`. **[V]**

Consequence: the scanner's **host assumption is from a different layout than this client**, but its
**object-key shape is the same as this project's**. For 1.24.4 the map-list address has to be learned
from the API, not assumed from a CDN host literal.

## 4. Could it scan for late-December 2020 maps?

Mechanically, yes, and cheaply: a new spec file (anchors + map ids) plus `gen_candidates.py` is the
whole change; the worker, verifier, pacer and state code need no edits. **But it is probably not worth
running**:

- **The two 2020 deploy clusters are fully dead.** 18,000,252 of 18,000,252 returned 404, including
  both anchor neighbourhoods. A late-December window is untested, but there is no reason the CDN kept
  that month when it dropped September and November. Expected yield ≈ 0. **[R]** for the 404s,
  **[I]** for extrapolation.
- **A whole month is infeasible.** Millisecond-exact × 71 map ids, at the repo's measured ~3.5k rps
  fleet rate:

  | Window × 71 ids | Candidates | Time at 3.5k rps |
  |---|---|---|
  | 1 hour | 255,600,000 | ~0.8 days |
  | 12 hours | 3,067,200,000 | ~10 days |
  | 1 day | 6,134,400,000 | ~20 days |
  | 20 days | 122,688,000,000 | ~406 days |
  | 31 days | 190,166,400,000 | ~629 days |

  At the repo's own measured ~950 rps average, even the 1-hour window is ~3 days.
- **The map ids must be re-specified.** `spec_v1.json`'s list includes ids that are not in this
  client's pack (`m1101`, `m1201`, `m1301`, `m301`, `m901`, …) and omits others the pack has
  (`m1008_1`, `m1018_1`, `m1046_2`, …). The `m1008` family uploads in correlated bursts, so a useful
  spec would use the pack's 71 ids (`docs/MAPPACK.md` §7) and a narrow anchor from the pack's own
  name timestamps. **[V]** for the id sets, **[I]** for the burst assumption.
- **The useful thing it could still settle** is provenance: which timestamp keys the verified pack's
  zips actually came from, if the CDN still answers for recent keys. That is a **verification run**, not
  a source of new maps.

## 5. What a late-December 2020 campaign would change

1. **Anchor** on the 1.24.4 build (version code 4003, 2020-12-12) and/or the pack's own upload
   timestamps, not on 2021-09/10 (the repo's current Halloween-2021 grid) or 2020-09/11
   (`spec_v1.json`).
2. **Map ids** from the verified pack (71 ids), not `spec_v1.json`'s list.
3. **Host discovery** from the API's `durl`/`downurl` answer, because `staticgs` is not in this client.
4. **Scope** a ±1 hour window around each anchor rather than "late December", which is the only shape
   that finishes in under a day.
5. **Output plumbing**: a hit is already a per-map ZIP; add it to `sandbox/games/maps/<mapid>.<ts>.zip`
   and rebuild `_manifest/manifest.csv` + `games.csv` so `MapAssets` indexes it, or serve it directly
   from the loopback path.

## 6. Recommendation

- **Do not run it as a way to obtain 1.24.4 maps.** The 1.24.4-era maps are already in the verified
  149.46 MiB pack; the scanner's own complete 2020 sweep found nothing on the live CDN.
- **Do reuse its verification code and honesty rules** if a CDN check is ever wanted: `zipcheck.py`'s
  full-CRC rule, the 503-is-not-a-404 rule and the unique-coverage accounting are exactly the
  provenance discipline `docs/` uses.
- **Better routes for vintage assets** are the ones already in [`SOURCES.md`](SOURCES.md): the
  archive.org `blockmango` collection and the MediaFire pack — both inspected, both offline mirrors of
  the same era.
- **No code was copied into this repository.** This is an assessment only.

## 7. What was checked here

- The repository was cloned read-only into `/tmp` and its scripts/specs/results were read. **[V]**
- Two of its four test files pass unchanged: `scan/test_partition.py` (partition invariants, 100,258
  sampled candidates) and `scan/test_controller_sim.py` (1,124 simulated results). **[V]**
- `scan/test_grid.py` passes (42 tests) only in a venv with `aiohttp` installed; the host Python is
  externally managed, so it cannot be installed there. `scan/test_deep_partition.py` fails on its own
  checked-in config (`deep_config.json` has no `epoch_ladder`; the v7 grid superseded it) — a stale test,
  not a broken scanner. **[V]**
- The APK was re-downloaded, hash-checked and byte-scanned; nothing was decompiled or executed. **[V]**
