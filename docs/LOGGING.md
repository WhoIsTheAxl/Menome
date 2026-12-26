# Logging & diagnostics system

Menome ships a powerful, structured logging system across the embedded local API
server (`localapi-server`), the on-device GameServer (x86_64 via Box64) and its
Lua script layer. Everything is observable on-device without external hosts.

## Java facade: `com.localapi.L`

Levels (numeric severity, low→high): `TRACE(0)`, `DEBUG(1)`, `INFO(2)`,
`WARN(3)`, `ERROR(4)`, `FATAL(5)`, plus `GAME(6)` (separate channel, always
written to `game.log`).

API:
- `L.t/d/i/w/e/f(tag, msg)` and single-arg `L.i(msg)` (default tag `app`).
- `L.gs(msg)` / `L.gs(tag, msg)` — GameServer stdout/stderr pump.
- `L.throttled(key, intervalMs, msg)` — rate-limited logging for hot paths.
- `L.timeStart(key)` / `L.timeEnd(key, startNanos, msg)` — timing helpers.
- `L.counterInc(name)` / `counterAdd` / `counterGet` / `countersSnapshot()` —
  named metrics.
- `L.installCrashHandler()` — wires an uncaught-exception handler that dumps
  the stack + ring-buffer tail to `crash.log`.
- `L.configure(filesRoot)` — enables persistent files under `<filesRoot>/log/`.
- `L.recentEntries(n, minLevel, tagFilter)` / `dumpRecent(n)` / `dumpAll()`.
- `L.setThreshold(level)` — runtime verbosity control.

Each entry carries ISO timestamp, level, tag, thread name, caller
(`Class.method:line`), message and (when present) throwable stack.

## Persistent files (rotated at 2 MB, single backup)

| File | Contents |
|---|---|
| `app.log` | every entry |
| `error.log` | WARN and above |
| `game.log` | GAME level + game-tagged + `maps:`/`gs:`/`monitor:` prefixed |
| `network.log` | REQ/RES/ASSET/SKINICON/FILE prefixed |
| `trace.log` | TRACE/DEBUG |
| `crash.log` | uncaught exceptions + ring tail |

## In-memory ring buffer

Capacity 8192 entries, queryable by level/tag. Survives for the process lifetime
and is dumped into `crash.log` on an uncaught exception.

## HTTP diagnostics endpoints (loopback, `127.0.0.1:18080`)

- `GET /localapi/diagnostics/logs?n=&level=&tag=` — recent ring entries as JSON.
- `GET /localapi/diagnostics/metrics` — counters + game-server status.
- `GET /localapi/diagnostics/crash` — tail of `crash.log`.
- `GET /localapi/diagnostics/gs` — GameServer alive/addr, Box64 mode, exit code/reason, runtime.
- `GET /localapi/diagnostics/level?set=DEBUG` — change verbosity at runtime.
- `GET /localapi/diagnostics/maps` — map pack diagnostics.

## GameServer (x86_64 via Box64)

`GameServerManager` pumps the binary's stdout/stderr through `L.gs(...)` (tagged
`game`) into `game.log` and the ring buffer. It logs the full command line (cfg
truncated), cwd, launch/exit codes, and counts launches/exits as metrics. The
process monitor thread captures the exit code and flags abnormal exits.

## Lua script layer

The BedWars entry points (`ScriptMain.lua`, `game/BedWarServer.lua`,
`hall/BedWarServer.lua`) now log every init step through `HostApi:log(msg, level)`
and wrap each `init()` / `onGameInit` step in `pcall`, so a failing module prints
a `level=2` (ERROR) line with the Lua traceback instead of silently aborting.
All `DbUtil`/`DBManager` access is guarded.

## Crash capture

`L.installCrashHandler()` is called during `LocalServer.startIfNeeded` (before
any request can fire). Uncaught exceptions are written to `crash.log` together
with the last 256 ring entries, so post-mortem diagnosis is possible even when
the process is killed.