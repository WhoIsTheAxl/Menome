# Reverse engineering: Blockman Go 1.24.4 client settings UI

Source: decompiled `com.sandboxol.blockymods_1.24.4-4003` APK (SHA-256
`e58ceb78a55e5bc0ad006a6b8c44ac2c1c16c41834fb57e7048a8179f93b1e48`),
jadx 1.5.7. Findings are for "this build" (bundletool re-sign; see
`docs/APK.md` §1).

## 1. Entry point

Settings is not a standalone Activity. It is opened from the "Me" tab:

- `com.sandboxol.blockymods.view.fragment.more.MoreViewModel.N()` calls
  `TemplateUtils.startTemplate(context, com.sandboxol.blockymods.e.b.ia.k.class,
  context.getString(R.string.me_setting))` with event `EventConstant.MORE_SETUP`.
- Host Activity: `com.sandboxol.center.view.activity.TemplateActivity`
  (extends `BaseActivity`). It reads `NAME` (fragment class) and `TITLE`
  ("Setting") from the Intent and hosts the fragment in `R.id.flTemplateContainer`
  (`0x7f0901c1`).

So the Activity class name is `TemplateActivity`, which does **not** contain
"setting". The DevSettings detector (which matches activity class names
containing "setting") will not fire on the settings screen as currently
written. Detection must instead key on the Intent extra `TITLE == "Setting"`
or on the hosted fragment instance.

## 2. Fragment and ViewModel (obfuscated names)

| Role | Obfuscated | Original (from jadx comment) |
|---|---|---|
| Fragment | `com.sandboxol.blockymods.e.b.ia.k` | `SettingFragment.java` |
| ViewModel | `com.sandboxol.blockymods.e.b.ia.m` | `SettingViewModel.java` |
| Binding (abstract) | `com.sandboxol.blockymods.databinding.AbstractC1987sf` | `FragmentSettingBinding.java` |
| Binding (impl) | `com.sandboxol.blockymods.databinding.C1998tf` | `FragmentSettingBindingImpl.java` |

`SettingFragment` extends `TemplateFragment<m, AbstractC1987sf>`, overrides
`getLayoutId()` -> `R.layout.fragment_setting` (`0x7f0b...`), and creates
`new m(this.activity, (AbstractC1987sf) this.binding)` as the ViewModel.

## 3. Layout: `res/layout/fragment_setting.xml`

Root is a vertical `LinearLayout`. It holds 6 `ItemView` rows plus a bottom
`LinearLayout` (`@+id/ll`) containing a `Button`. Data binding tags
`binding_1`..`binding_7` wire each view to a `ReplyCommand`.

| tag | View | string | visibility | command (ViewModel method) | action |
|---|---|---|---|---|---|
| binding_1 | ItemView g | `item_view_account_safe` ("Security") | visible | `f13652f` -> `f()` | open `AccountSafeFragment` (`e.b.b.f`) |
| binding_2 | ItemView h | `item_view_reminder` ("Reminder") | visible | `g` -> `h()` | open `ReminderFragment` (`e.b.Y.f`) |
| binding_3 | ItemView i | `item_view_question` ("Feedback") | gone | `h` -> `i()` | open `QuestionFragment` (`e.b.V.a`) |
| binding_4 | ItemView j | `item_view_check_version` ("Update") | visible | `i` -> `j()` | version check dialog (`bc`) |
| binding_5 | ItemView f12609b (`@+id/vAboutBM`) | `item_view_about` ("About %s") | visible | `j` -> `k()` | open `AboutFragment` (`e.b.a.a`) |
| binding_6 | ItemView k | `app_disk_space_management` ("Storage space management") | visible | `k` -> `p()` | storage permission then open disk-space fragment (`e.b.r.k`) |
| binding_7 | Button l | `setting_change_account` ("Account Switch") | visible (login-gated) | `l` -> `u()` | `LoginManager.onSwitchAccount` |

Row click wiring is done in `C1998tf.executeBindings()` via
`ViewBindingAdapters.clickCommand(view, replyCommand, false, 0)`.

## 4. Row building block: `ItemView`

`com.sandboxol.blockymods.view.widget.ItemView` extends `FrameLayout` and
inflates `R.layout.content_item_view`. Public API used for injection:

- Constructor `ItemView(Context)` (no attrs) - calls `initView` with defaults
  (arrow shown, border shown, all texts null).
- `setLeftText(CharSequence)`, `setText/setRightText(CharSequence)`,
  `setRedPoint(boolean)`, `setLeftRedPoint(boolean)`.

Layout `content_item_view.xml` contains `tvLeftText`, `tvRightText`, `ivArrow`,
`ivPoint`, `ivLeftPoint`, `vLine` inside a horizontal row. IDs:
`tvLeftText=0x7f090724`, `tvRightText=0x7f09073b`, `ivArrow=0x7f090252`,
`ivPoint=0x7f090281`, `ivLeftPoint=0x7f090274`, `vLine=0x7f090876`,
`llItem=0x7f090355`.

Styleable `R.styleable.ItemView` indices: border=0, isShowLeftRedPoint=1,
isShowRedPoint=2, leftText=3, rightText=4, rightTextColor=5,
rightTextHint=6, showPoint=7.

## 5. Visibility / state logic

`C1998tf.executeBindings()`:
- `g` (account safe) and the change-account `Button l` visibility follow
  `AccountCenter.newInstance().login` (shown only when logged in).
- `g` shows a red point when `!AccountCenter.hasPassword`.
- `j` (check version) sets its right text to "1.24.4".
- `k` (disk space) red-point follows `SharedConstant.IS_CLICK_DISK_SPACE_MANAGE`.
- `f12609b` (about) left text is `R.string.item_view_about` formatted with
  `R.string.appName`.

## 6. Resource IDs for the settings strings

| string name | value | R.string id |
|---|---|---|
| `me_setting` | "Setting" | `0x7f110775` |
| `item_view_account_safe` | "Security" | `0x7f1106d5` |
| `item_view_reminder` | "Reminder" | `0x7f1106e6` |
| `item_view_question` | "Feedback" | `0x7f1106e5` |
| `item_view_check_version` | "Update" | `0x7f1106db` |
| `item_view_about` | "About %s" | `0x7f1106d4` |
| `app_disk_space_management` | "Storage space management" | `0x7f1100c9` |
| `setting_change_account` | "Account Switch" | `0x7f110b1a` |

Other settings-related `item_view_*` strings exist in the same table
(personal info, bind email/phone, password, safety settings, secret questions,
etc.); see `res/values/strings.xml` `item_view_*` entries. Their R.string ids
follow the same `0x7f1106xx` range.

## 7. Injection feasibility (detection + hint only today)

- The settings screen is a `Fragment` inside `TemplateActivity`; the fragment's
  root view is the `LinearLayout` from `fragment_setting.xml`. A new row can be
  added by instantiating `ItemView(context)`, `setLeftText(...)`,
  `setOnClickListener(...)`, and `addView(...)` on that root LinearLayout.
- Detection must be fixed first: match `TemplateActivity` whose Intent extra
  `TITLE` equals "Setting" (or inspect the hosted fragment), not the activity
  class name.
- `ItemView` is public with a `Context`-only constructor, so reflection is not
  needed to create rows; only the fragment root view and timing need handling.
- No UI injection is implemented yet (per scope: detection + hint only).

## 8. Files referenced

- `localapi-server/src/com/localapi/DevSettings.java` (detection + hint)
- `localapi-server/src/com/localapi/BmUI.java` (toast facade)
- `localapi-server/src/com/localapi/BmToast.java` (reflection toast bridge)

---

# Reverse engineering: Blockman Go 1.24.4 — map/terrain loading

## 9. Engine resource roots

Three engine variants (v1/v2/v3) are selected by `EngineEnv.getEngine(isNewEngine, isUgc)`:
- v1 (old engine, `Engine1Env`): suffix `""`, native lib `libBlockMan.so`.
- v2 (`Engine2Env`): suffix `"v2"`, native lib `libBlockManv2.so`.
- v3 (`Engine3Env`): suffix `"v3"`, native lib `libBlockManv3.so`.

`AbstractEngineEnv` (in `com.sandboxol.center.router.moduleInfo.game`) defines the on-disk layout:
- SDCard root: `<externalStorage>/BlockMan<suffix>/` (or app-private `BlockMan<suffix>` dir if storage not mounted).
- Map root: `<sdcard>/map/`.
- Map temp (download staging): `<sdcard>/map_temp/`.
- Config: `<sdcard>/config/`.
- Voice: `<sdcard>/voice/`.
- App-data resource root: `Context.getDir("BlockMan"+suffix, 0)` (used by `getResRootPath`).
- Engine version: read from APK asset `<assetsName><suffix>/Media/engineVersion.json` (`EchoesHandler.ASSETS_NAME` + suffix). Assets name is `app_resources` for v1? Actually `getResAssertName()` returns `EchoesHandler.ASSETS_NAME + suffix`. Game resource dir (for terrain copy) is `app_resources/Media` (v1) / `app_resourcesv2` / `app_resourcesv3` (from `EngineEnv.getGameResDir`).

`echoesHandler.ASSETS_NAME` likely "app_resources" (v1). So v1 terrain is under `app_resources/Media`.

## 10. Map download and verification (client)

`GameResManager` (in `com.sandboxol.blockmango`):
- `prepareAndCheckGameRes(mapId)`:
  1. Expects zip at `<mapTemp>/<mapId>/<mapId>.zip`.
  2. Unzips into `<mapRoot>/<mapId>/` using `ZipUtil`.
  3. Verifies every entry in `<mapRoot>/<mapId>/checksums.md5` (format `md5 *relative/path`) via `MD5Util`.
  4. On MD5 mismatch deletes both the dir and the zip.
- `getResVersion(mapId)`: reads `<mapTemp>/<mapId>/version` (int), or -1 if zip missing.
- `deleteLocalRes(mapId)`: deletes the zip and version file in map_temp.

`GameResNewUpdater` (not fully decompiled here) downloads the map zip from the URL in `GameResInfo.getDurl()` and writes it to map_temp, then calls `prepareAndCheckGameRes`.

So the client only accepts a map whose on-disk MD5 matches checksums.md5. This is why terrain must ship inside the zip (or be added and checksums updated): missing .mca entries are not fatal to unzip, but the engine then finds no anvil region and renders void.

## 11. Terrain / anvil path (Lua)

`Loader.lua` (BaseGame, BedWar) computes:
```
settingPath = ScriptSetting.getScriptPath()  // e.g. ServerGame/g1001_g1030/BedWar/...
settingPath = gsub(ServerGame -> GameSetting)
settingPath = gsub(ClientGame -> GameSetting)
mapPath = Root.Instance():getRootPath() .. "/" .. settingPath .. "/map/"
if LogicSetting.Instance():getLordPlatform() == 2:   // mobile (Android)
    mapPath = gsub(mapPath, "Media/Scripts/", "")
HostApi.putStringPrefs("MapRegionPath", mapPath)
```

So on desktop (lord platform != 2): `<root>/Media/Scripts/GameSetting/g1001_g1030/BedWar/map/*.mca`.
On mobile (lord platform == 2): `<root>/GameSetting/g1001_g1030/BedWar/map/*.mca` (Media/Scripts stripped).

`FileUtil.RootPath` is set by the engine to the app resource root (likely the SDCard `BlockMan` dir or the app data dir). `HostApi.putStringPrefs` stores the terrain region path in native prefs under key `MapRegionPath`.

This means our server copy target `app_resources/Media/Scripts/GameSetting/g1001_g1030/BedWar/map` (v1, desktop layout) matches only the desktop branch. On a real Android device (lord platform 2) the engine strips `Media/Scripts/`, so the terrain must land at `<root>/GameSetting/g1001_g1030/BedWar/map` instead. This is a likely reason hall terrain may still appear void on device. Needs on-device verification; if void persists, copy to both layouts (or to the stripped path).

Note: `ScriptSetting.getScriptPath()` returns the path from the game table; the client uses the same `ScriptSetting.csv` shipped in the APK (`assets/resources/Media/Scripts/ScriptSetting.csv`), which lists `BedWar` for g1008/g1046.

## 12. Game join / dispatch flow (client)

`EnterGameActivity` (in `com.sandboxol.blockymods.view.activity.join`) hosts `EnterGameViewModel` (`s`). Flow:
1. `getViewModel()` reads Intent extras: `ENTER_GAME_INFO` (Game), `ENTER_GAME_TARGET_ID`, `ENTER_GAME_FROM_LATELY_GAME`, `ENTER_GAME_REGION_ID`, `ENTER_GAME_REALMS_RESULT`.
2. If an inviter id (`j != 0`) is present, calls `a(j)` → `GameApi.engine2FollowGameAuth(...)`; else `f()` → `GameApi.getMiniGameToken(gameId, engineVersion, callback)`.
3. Token received → `a(miniGameToken, j)`:
   - If j != 0: `GameApi.followFriendInGameDispatch(...)`.
   - Else if a realms result exists (`f14553f != null`): build a synthetic `Dispatch` from the mini-game token and start immediately.
   - Else: `GameApi.onGetGameDispatch(miniGameToken, mapVersion, engineVersion, callback)` to get a `Dispatch`.
4. `GameApi.onGetGameResInfo(...)` fetches `GameResInfo` (resource version + download URL `durl`).
5. If server res version differs from local:
   - If server older: delete local res.
   - If not already present: download via `GameResNewUpdater` (progress reported).
   - Else unzip/verify via `GameResManager.prepareAndCheckGameRes`.
6. On success `b(miniGameToken, i, j)` builds an `EnterRealmsResult` from the `Dispatch`:
   - `gameAddr` (gAddr), `userToken` (signature), `timestamp`, `chatRoomId`, `mapName`, `mapId`, `mapUrl` (durl), `resVersion`, `gameMode`.
   - Then `StartMc.newInstance().startGame(activity, enterRealmsResult, THIRD_PART_LOGIN_GOOGLE, "http://mods.sandboxol.com")` launches the native engine.
7. Engine exit returns to `EnterGameActivity.onActivityResult` (code 10001), which either starts next game, opens recharge template, or sends sign-in token, then calls `h()` and finishes.

Key dispatch fields used: `gAddr`, `signature`, `timestamp`, `chatRoomId`, `mapName`, `mapId`. The server-side dispatch must populate these; the local API server's dispatch (in `GameServerManager`/monitor) is what the client connects to at `127.0.0.1:19130` (from ScriptSetting.csv).

## 13. Currency / recharge (client, brief)

- Recharge UI is hosted as a `TemplateActivity` fragment (`com.sandboxol.googlepay.view.fragment.recharge.k`) opened from `EnterGameActivity` when `IS_GO_PREPAID` is set, and from `MoreViewModel` (Me tab).
- Currency display and top-up credit logic live server-side (API + GameServer); client only renders. Top-up credit fixes (gcube inclusion, gcube excluded from rewardQuantity) are server-side (v0.0.39). No client change needed.
- `AccountCenter` provides login state, nickName, userId used in dispatch.

## 14. JNI / native (brief)

- Native methods are concentrated in `com.sandboxol.clothes.EchoesRenderer` / `EchoesHelper` (avatar rendering) and the engine libs (`libBlockMan*.so`). The engine itself is not decompiled here (out of scope per priority list). Packet factory and RakNet live in native code; static RE of the Java layer cannot recover field order/framing — needs live capture.

## 15. What remains

- Verify on device whether stripping `Media/Scripts/` means terrain must be copied to the stripped path; adjust `copyHallTerrainToAppResources` if void persists.
- Live packet capture for RakNet/protocol framing (not doable by static RE).
- Anti-cheat, RongCloud, X-Sign: intentionally skipped.

---

# Control surfaces for taking more control of Blockman Go

## 16. Injection mechanism we already have

Menome does not ship a pristine APK. It ships a patched APK built by `scripts/build_signed_apk.sh`:
1. `apktool d` the base APK.
2. Run `scripts/patch_*.py` (bootstrap hook, urls, version, etc.) to edit smali.
3. Add `localapi-server/build/classes6.dex` as an extra dex and native libs under `assets/`.
4. Rebuild and sign.

The bootstrap patch (`scripts/patch_bootstrap.py`) inserts into any `BaseApplication` subclass:
```
invoke-super {p0}, BaseApplication;->onCreate()V
invoke-static {p0}, Lcom/localapi/LocalServer;->startIfNeeded(Landroid/content/Context;)V
```
So our Java code runs inside the app process, on the main thread, before any activity. From there we can call any app method via reflection, observe lifecycle, inject UI, read/write prefs, and run our own HTTP server on loopback. This is the foundation for all control below.

## 17. In-process Java control (reflection)

Because we share the process, we can:
- Obtain `BaseApplication.getApp()` / `getContext()` and call any static method on app classes (`AccountCenter`, `SharedUtils`, `GameApi`, `TemplateUtils`, `AppToastUtils`, etc.).
- Read/write static final fields via reflection (`setAccessible(true)`), e.g. to redirect API base URLs or change cached values.
- Invoke `EchoesHelper` getters/setters for `Cocos2dxPrefsFile` (bool/int/float/string/double) to read or change engine prefs (including `MapRegionPath`).
- Call `TemplateUtils.startTemplate(...)` to open any fragment by class name, including ones not in the UI.
- Instantiate any app class with a public constructor (e.g. `ItemView(Context)`) and invoke its methods.

This is the most reliable control lever. It does not need native hooks.

## 18. Activity / Fragment / View control

- `Application.ActivityLifecycleCallbacks` (already used by `DevSettings`) lets us observe every activity. We can log class names, Intent extras, and view trees.
- `TemplateActivity` hosts any fragment in `R.id.flTemplateContainer` (id `0x7f0901c1`). We can find its root view and inject rows/views, as `DevSettings` now does.
- We have the full `R.id` table from `public.xml`, so we can reference any view by numeric id without importing `R`.
- `FragmentManager` observers can track fragment attach/detach; useful for logging which screen is active.
- We can replace a fragment's content by calling `getSupportFragmentManager().beginTransaction().replace(...)` via reflection, but this risks breaking the host. Prefer adding views over replacing.

UI injection feasibility notes:
- `ItemView(Context)` + `setLeftText` is enough to add rows.
- For arbitrary text, use standard Android `TextView`/`LinearLayout` (available in stubs and runtime).
- Dialogs: app uses `GameFailedDialog` and standard `AlertDialog`; we can build our own with app context and app theme.
- Toasts: `AppToastUtils` (reflection) gives the game-style check/cross toasts; fallback to Android `Toast`.

## 19. Logging and error isolation

Already in place:
- `L` facade configures log dir (externalFilesDir/log), installs an uncaught-exception handler, writes app.log/error.log/crash.log.
- `GameServerHealth` persists crash telemetry; `DiagnosticBundle` zips logs.
- `DevSettings` logs settings activity resume.

We can extend:
- Log every activity resume with class name + Intent extras (helps map navigation).
- Log view-tree dumps for a target screen (find by id) to learn layouts without guessing.
- Capture `Thread` uncaught exceptions already; native crashes need a signal handler (not implemented; would require native code).
- Add an in-app "developer console" row (done for settings) that opens a dialog listing recent log lines and endpoints.

## 20. State and preference control

`SharedUtils` / `SharedConstant` (in `com.sandboxol.center.config`) store many flags and versions. Via reflection we can read/write:
- Engine common res versions (`ENGINE_V1/V2/V3_COMMON_RES_VERSION`) to force re-download or skip.
- Map-related flags (`IS_BED_WAR_DOWNLOAD`, `IS_NO_OBB`, `IS_FIRST_CLEAR_DOWNLOAD`).
- Account info (`ACCOUNT_INFO`, `SAVE_PASSWORD`, `VISITOR_INFO`).
- Game/env cache (`NEW_GAME_ENV_CACHE`, `NEW_ENGINE_COMMON_GAME_VERSION`, `ALL_GAME_ID_INFO`).
- First-top-up flags (`IS_FIRST_TOP_UP`, `FIRST_TOP_UP_INFO`).

This lets us reset state for testing, force map re-download, or simulate first-run flows without reinstalling.

## 21. Network and HTTP control

- The client uses Retrofit + OkHttp with `BaseUrlInterceptor`, which adds `userId`, `Access-Token`, `packageName`, `appVersion`, etc. and switches server on failure.
- We cannot easily intercept all traffic, but we can:
  - Call `GameApi` methods directly with our own params (useful for testing dispatch, recharge, etc.).
  - Replace static API fields via reflection to point at our local server (loopback) for specific endpoints.
  - Add our own OkHttp client for our diagnostics endpoints.
- `usesCleartextTraffic` is set, so loopback HTTP works without TLS.
- Our local server already serves 334 routes; we can extend it to mock any endpoint for isolation.

## 22. Lua scripting control (hypothesis, high value)

The engine loads Lua from `Media/Scripts/` (assets) and uses a package path like `%s;%s/?.lua`. `Root.Instance():getRootPath()` returns the app resource root (SDCard `BlockMan` or app data dir). `Loader.lua` shows scripts reference `ScriptSetting.getScriptPath()` and build paths under `Media/Scripts/...`.

Hypothesis: if we place a modified `.lua` file at `<root>/Media/Scripts/<same relative path>`, the engine may load it before the APK copy, because the SDCard root is likely first in the search path. This would let us:
- Override game logic (BedWar rules, UI, scoring) without rebuilding the APK.
- Add logging/profiling hooks in Lua (`LogUtil`, print).
- Modify settings UI text/visibility.

Not yet verified. Test by copying one small Lua file (e.g. a debug print) to the SDCard path and checking logs. If it does not override, fall back to patching the APK assets at build time (scripts/patch_*.py pattern) which is heavier but certain.

## 23. Resource override (hypothesis)

- `resource.cfg` defines search paths (`FileSystem = Media/` etc.). The engine may search the SDCard root before APK assets.
- `EchoesHelper.init` calls `nativeSetApkPath(applicationInfo.sourceDir)` to tell native code where the APK is. We could call it with a different path (a directory or modified APK) via reflection, but native code likely expects an APK/asset manager, so this is risky.
- Safer: override specific assets by patching the APK at build time (already done for dex). For runtime, use the SDCard overlay hypothesis above.

## 24. Native code and JNI (out of scope for now)

- Native methods live in `libBlockMan*.so` (engine) and `libBlockManv2/v3.so`. Hooking them requires native code (IDA/Ghidra offsets, re-found per version). The public executor does this but is version-locked and collides with anti-cheat.
- We avoid native hooks. Java-side reflection + Lua overlay covers most control needs.

## 25. Recommended next steps for more control

1. Log every activity resume + Intent extras to learn navigation and screen names.
2. Add a "developer console" dialog reachable from the settings row, showing log tail and buttons to reset prefs / force map re-download.
3. Test the Lua SDCard override hypothesis with a tiny debug print; if it works, we get script-level control without APK rebuilds.
4. Add view-tree dumping for a target screen to get exact IDs for UI edits.
5. Keep native hooks out of scope.

## 30. App-level UI control (DeveloperConsole + UiControl)

Implemented in `localapi-server/src/com/localapi/`:

- `DeveloperConsole.show(Activity)` opens an in-app dialog with the recent log
  tail (refresh/clear), a view-tree dump button, a command input, and close.
- `UiControl.run(Activity, cmd)` runs text commands: `help`, `views`, `subtree <id>`,
  `log [n]`, `clear`, `info`, `counters`, `toast <text>`, `find <id>`, `hide`,
  `show`, `toggle`, `remove`, `click`, `text <id> <text>`.
- `DevSettings` now logs every activity resume (class name + Intent extras) and
  opens `DeveloperConsole` from the injected "Developer tools" settings row.
- `DeveloperConsole.dumpViewTree` writes the full view hierarchy (class, id,
  visibility, text) to the log.

All methods are best-effort and never throw; failures are logged.

## 26. Debug access added (MT Data Files Provider + debuggable)

- Injected `bin.mt.file.content.MTDataFilesProvider` (from L-JINBIN/MTDataFilesProvider) into the patched APK via `scripts/patch_documents_provider.py`. This exposes the app's private data dir to MT Manager and other SAF clients without root.
- Set `android:debuggable="true"` via `scripts/patch_debuggable.py` to allow debugger attach.
- Reused the prebuilt `classes.jar` from the MTDataFilesProvider AAR; merged into classes6.dex by `scripts/build_server_dex.sh` (fetches the AAR, extracts classes.jar, passes it to D8).
- Non-root Frida is not added yet. With debuggable=true, Frida gadget or objection can be added later if needed.


---

# Static reverse engineering (engine 10068 source, volkr-src): Anvil, Lua, RakNet

## 27. Anvil region format (chunk persistence)

Source: `volkr-src/dev/logic/Src/WorldGenerator/Anvil.h/.cpp`, `AnvilManager.h`.

- Region file name: `r.<anvilX>.<anvilZ>.mca` in the region dir.
- Each Anvil covers a 32x32 chunk grid (`CHUNK_COUNT_IN_LINE = 32`, `CHUNK_COUNT = 1024`).
- File layout (standard Minecraft Anvil, big-endian integers via readBinary/writeBinary):
  - Header: 1024 entries (4 bytes each) location table: `sectorOffset` (12 bits, >>8) and `sectorCount` (8 bits, &0xFF). Offset is in 4096-byte sectors from start of file. First data sector is sector 2 (offset 2*4096 = 8192), so header occupies sectors 0-1.
  - Then 1024 entries (4 bytes each) timestamp table (uint32 seconds since epoch).
  - Then chunk data: each chunk at `sectorOffset * 4096`: uint32 length (compressed size + 1), uint8 compression type, then `length-1` bytes. Only ZLIB (type 2) is supported; GZIP (type 1) is rejected.
  - `SECTOR_SIZE = 4 * 1024 = 4096` bytes per sector.
  - Empty chunks (sectorCount 0) are skipped.
  - Chunk data is NBT: `ChunkWithMeta` = compound with `DataVersion` (int) and `Level` (compound of `Chunk`). Decompressed via ZlibInputStream, deserialized via BLOCKMAN NBT serializer.
- `AnvilManager`: caches by (anvilX, anvilZ); `loadAllAnvilsInDirectory` scans region dir. `getAnvilFilePath` builds path.
- Relevance to void terrain: terrain .mca must be placed where the engine's AnvilManager reads them. The hall map terrain ships inside the map zip under `map/*.mca` (see section 11). If the engine reads region files from a different root on mobile, terrain appears void. This format confirms standard Anvil; missing .mca = no region = void.

## 28. Lua integration (cross-check of override hypothesis)

Source: `volkr-src/dev/logic/Src/LuaRegister/Template/LuaEngine.h`, `Script/Setting/ScriptSetting.cpp`.

- Lua 5.1 (`luaL_newstate`, `luaL_openlibs`), plus bitop. `print` redirected to engine log as `[Lua]`.
- `LuaEngine::addScriptDir(path)` sets `package.path = package.path .. ";" .. path .. "/?.lua"`.
- `LuaEngine::Load(path)` uses `luaL_loadfile(m_L, path)` with an absolute path, then pcall. So a script is loaded by absolute filesystem path, not via package.path search. `package.path` only affects `require`.
- ScriptSetting.csv on Android (non-Windows, non-Linux) is at `<root>/Media/Scripts/ScriptSetting.csv`. `m_scriptPath = "Media/Scripts/" + (ClientGame|ServerGame) + "/" + group + "/" + name`.
- `loadAllGameResource` loads `resource.cfg` from each script dir, so resources are registered per game.
- Override hypothesis (section 22): placing a modified .lua at `<root>/Media/Scripts/<same relative path>` could override only if the engine reads that path first AND does not prefer APK assets. The source shows `luaL_loadfile` with absolute root path, and `Root::Instance()->getRootPath()` is the app resource root (SDCard or app data). On Android, if the SDCard root is writable and the engine resolves root to it, an overlay file at the same relative path would be loaded. But there is no evidence of an asset fallback in this source; the engine likely uses the root path only. So the hypothesis is plausible but depends on whether retail sets root to SDCard and whether assets are copied to root first. Needs on-device test with a debug print. Not verified.

## 29. RakNet connection (cross-check)

Source: `volkr-src/dev/logic/Src/Network/RaknetInstance.cpp/.h`, `RaknetSession.h`.

- `ID_NORMAL_DATA = ID_USER_PACKET_ENUM + 1`. `ID_USER_PACKET_ENUM = 134` (standard RakNet), so `ID_NORMAL_DATA = 135` (0x87).
- Client: `Startup(1, ...)` then `Connect(ip, port)`. Server: `Startup(maxPlayers, ...)` then `SetMaximumIncomingConnections`.
- On `ID_CONNECTION_REQUEST_ACCEPTED`, a `RaknetSession` is created and `emConnectSuc` fired. On `ID_CONNECTION_LOST`/`ID_DISCONNECTION_NOTIFICATION`, session erased and `emConnectTimeout`/`emDisconnect` fired.
- `m_isAlive` is set false if no packet received within `recvedTimeoutThreshold`. This drives "Network is abnormal" detection.
- Port default 19130 from ScriptSetting.csv (`ServerPort` column). The client can also receive host:port via dispatch `gAddr`.

## 31. Java-side helpers and control points (new)

- `com.sandboxol.common.utils.SharedUtils` reads/writes the app `SharedPreferences` file named `data` (and others). Keys are the constants in `com.sandboxol.center.config.SharedConstant` (e.g. `IS_BED_WAR_DOWNLOAD`, `ENGINE_V1/V2/V3_COMMON_RES_VERSION`, `NEW_GAME_ENV_CACHE`). Our `Helper` wraps get/put for string/int/bool/long and exposes `prefs(name)` for other files.
- `com.sandboxol.clothes.EchoesHelper` reads/writes the engine prefs file `Cocos2dxPrefsFile` (bool/int/float/double/string) and holds the APK path (`nativeSetApkPath`). Our `Helper.echoesGet*/echoesSet*` wrap it via reflection; `MapRegionPath` and similar engine settings live there.
- `com.sandboxol.center.utils.TemplateUtils` opens any fragment by class name in `TemplateActivity` (`template.title` extra). Our `DevSettings` already uses this pattern for detection; `Helper` keeps reflection entry points for future use.
- `com.sandboxol.common.utils.AppToastUtils` provides game-style toasts; `BmToast` already tries `showLongPositiveTipToast`/`showLongNegativeTipToast`, `showShort*`, then `showTipToast(Context,String,boolean,int)`.
- `BmUI` now also covers dialogs (`dialog`, `confirm`), view-tree dumps (`viewTree`), row injection (`injectRow`), and opening the developer console.

## 32. Lua-side paths (cross-check)

- Android (non-Windows, non-Linux) `ScriptSetting.csv` is at `<root>/Media/Scripts/ScriptSetting.csv` (from `volkr-src` section 28).
- Selected script path becomes `Media/Scripts/ClientGame/<group>/<name>`; resources load from `<that>/res/resource.cfg`.
- Override hypothesis remains unverified on device: place a modified `.lua` at `<root>/Media/Scripts/<same relative path>` and check logs. `Root::Instance()->getRootPath()` is the app resource root; if it points at a writable SDCard root and no asset fallback wins, the overlay loads.

## 33. Settings UI and storage space management screen

- Settings screen is `com.sandboxol.center.view.activity.TemplateActivity` with title extra `"Setting"`.
- Its fragment is `com.sandboxol.blockymods.e.b.ia.k` (`SettingFragment`), layout `res/layout/fragment_setting.xml`.
- The layout uses `com.sandboxol.blockymods.view.widget.ItemView` rows bound to a ViewModel (`com.sandboxol.blockymods.e.b.ia.m`, `SettingViewModel`).
- Rows: account safe, reminder, question, check version, about, storage space management, plus a bottom switch-account button.
- Each row click calls a `ReplyCommand` that opens another `TemplateActivity`/`TemplateFragment` screen via `TemplateUtils.startTemplate(...)` or `TemplateNewUtils.startTemplate(...)`.
- Storage space management row runs permission request, then opens `TemplateNewActivity` with fragment `com.sandboxol.blockymods.e.b.p019r.k` (`DiskSpaceFragment`) and title `app_disk_space_management`.
- This confirms the app-level UI system: `TemplateActivity` + `TemplateFragment` + data-bound ViewModel + `ItemView` rows.
- Injected developer row reuses `ItemView` and currently opens an in-app choice list (many choices), because the injected dex cannot safely compile against the app's androidx fragment classes.
