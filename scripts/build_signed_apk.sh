#!/usr/bin/env bash
# build_signed_apk.sh — decompile (if needed), patch URLs, rebuild, zipalign+sign.
# Usage: BASE_APK=path/to/base.apk [OUT_DIR=dist] ./scripts/build_signed_apk.sh
# Ported from Volkr-Learn; only the output name and the bootstrap target changed.
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASE_APK="${BASE_APK:?set BASE_APK=/path/to/blockman-custom-1.24.4.apk}"
OUT_DIR="${OUT_DIR:-$REPO/dist}"
BUILD="$REPO/build"
TOOLS="$BUILD/tools"
mkdir -p "$OUT_DIR" "$TOOLS"

# --- toolchain (downloaded once) ---
AUTH=(); [ -n "${GH_TOKEN:-}" ] && AUTH=(-H "Authorization: Bearer $GH_TOKEN")

# fetch_tool_jar <repo> <dest> — resolve the latest release jar URL and
# download it. Transient GitHub API hiccups (rate-limit/5xx payloads without
# 'assets') previously killed whole release builds; retry with backoff.
fetch_tool_jar() {
  local repo="$1" dest="$2" tries=0 url
  if [ -s "$dest" ]; then return 0; fi
  while :; do
    url=$(curl -s "${AUTH[@]}" "https://api.github.com/repos/$repo/releases/latest" \
      | python3 -c "import sys,json;d=json.load(sys.stdin);print([a['browser_download_url'] for a in d.get('assets',[]) if a['name'].endswith('.jar')][0]) if d.get('assets') else sys.exit(3)" ) \
      && break
    tries=$((tries + 1))
    if [ "$tries" -ge 5 ]; then
      echo "FATAL: could not resolve latest-release jar for $repo after $tries attempts" >&2
      return 1
    fi
    echo "toolchain resolve attempt $tries for $repo failed; retrying in $((tries * 15))s" >&2
    sleep $((tries * 15))
  done
  echo "downloading $dest"
  curl -sL --retry 3 -o "$dest" "$url"
}

if [ ! -f "$TOOLS/apktool.jar" ]; then
  fetch_tool_jar iBotPeaches/Apktool "$TOOLS/apktool.jar"
fi
if [ ! -f "$TOOLS/uber-apk-signer.jar" ]; then
  fetch_tool_jar patrickfav/uber-apk-signer "$TOOLS/uber-apk-signer.jar"
fi

# --- decompile ---
if [ ! -d "$BUILD/apktool_out" ]; then
  echo "== apktool d =="
  java -jar "$TOOLS/apktool.jar" d "$BASE_APK" -o "$BUILD/apktool_out" -f
fi

# --- patch ---
echo "== patch_urls.py =="
python3 "$REPO/scripts/patch_urls.py"

echo "== patch_bootstrap.py (LocalServer hook) =="
python3 "$REPO/scripts/patch_bootstrap.py"

echo "== patch_killlog.py (kill-site stack logs) =="
python3 "$REPO/scripts/patch_killlog.py"

echo "== patch_tribeguide.py (one-time clan guide overlay off) =="
python3 "$REPO/scripts/patch_tribeguide.py"

echo "== patch_rsa_key.py (local RSA login keypair — Wave 11) =="
python3 "$REPO/scripts/patch_rsa_key.py" "$BUILD/apktool_out"

echo "== patch_enterminigame.py (drop stale EnterMiniGameTask gameType override) =="
python3 "$REPO/scripts/patch_enterminigame.py" "$BUILD/apktool_out"

echo "== patch_gender.py (allow gender modification) =="
python3 "$REPO/scripts/patch_gender.py" "$BUILD/apktool_out"

echo "== patch_version.py (build version in APK + logs) =="
python3 "$REPO/scripts/patch_version.py" "$BUILD/apktool_out"

echo "== patch_localpay.py (local free purchases on devices without Google Play) =="
python3 "$REPO/scripts/patch_localpay.py"

echo "== patch_documents_provider.py (MT data files provider) =="
python3 "$REPO/scripts/patch_documents_provider.py"

echo "== patch_debuggable.py (enable Android debugging) =="
python3 "$REPO/scripts/patch_debuggable.py"


# --- embedded server dex ---
echo "== build_server_dex.sh =="
bash "$REPO/scripts/build_server_dex.sh"
SERVER_DEX="$REPO/localapi-server/build/classes6.dex"

# --- seed assets (data-only, never icon bytes) ---
# localapi/skins.json       — real skin catalog capture (1.6 MB)
# localapi/ScriptSetting.csv — the client's own game list w/ real ids (4 KB)
# The server copies them into its files dir at boot; icons are streamed
# from the downloaded pack, NOT shipped here.
echo "== seed assets =="
SEEDS="$BUILD/apktool_out/assets/localapi"
mkdir -p "$SEEDS"
for pair in "skin.json:skins.json" "ScriptSetting.csv:ScriptSetting.csv" "game_icon.jpg:game_icon.jpg"; do
  src="${pair%%:*}"; dst="${pair##*:}"
  if [ -f "$REPO/$src" ]; then
    cp -f "$REPO/$src" "$SEEDS/$dst"
  else
    echo "WARNING: seed $REPO/$src missing — ${dst} not shipped" >&2
  fi
done
# per-game icons (data-only seed dir)
if [ -d "$REPO/game_icons" ]; then
  mkdir -p "$SEEDS/game_icons"
  cp -f "$REPO"/game_icons/* "$SEEDS/game_icons/"
  echo "seed: game_icons ($(ls "$REPO/game_icons" | wc -l) files)"
fi
# decorate/skin resource pack (11 MB: make all avatar items render)
DRESS_PACK="10-19_decorate.1607431823179.zip"
mkdir -p "$SEEDS/dress"
# Prefer a locally modified pack (ships g1008_boy.actor fix) over the CDN copy.
if [ -s "$REPO/$DRESS_PACK" ]; then
  cp -f "$REPO/$DRESS_PACK" "$BUILD/$DRESS_PACK"
  echo "seed: using local dress pack $DRESS_PACK"
fi
if [ ! -s "$BUILD/$DRESS_PACK" ]; then
  echo "fetching dress pack $DRESS_PACK"
  curl -fsSL --retry 3 --max-time 180 \
    -o "$BUILD/$DRESS_PACK" \
    "https://staticgs.sandboxol.com/sandbox/dresses/dress-resources/$DRESS_PACK" || true
fi
if [ -s "$BUILD/$DRESS_PACK" ]; then
  cp -f "$BUILD/$DRESS_PACK" "$SEEDS/dress/$DRESS_PACK"
  echo "seed: dress pack ($(stat -c%s "$SEEDS/dress/$DRESS_PACK") bytes)"
else
  echo "WARNING: dress pack missing - skins stay on the download path" >&2
fi

# --- rebuild ---
echo "== apktool b =="
java -jar "$TOOLS/apktool.jar" b "$BUILD/apktool_out" -o "$BUILD/patched-unsigned.apk"

# --- inject classes6.dex (server + nanohttpd) into the APK ---
echo "== inject classes6.dex =="
zip -q -j "$BUILD/patched-unsigned.apk" "$SERVER_DEX"
unzip -l "$BUILD/patched-unsigned.apk" | grep classes6.dex > /dev/null || { echo "FATAL: classes6.dex missing"; exit 1; }

# --- box64 translator (arm64) into nativeLibraryDir ---
# The GameServer is an x86_64 ELF, so on arm64 devices it runs through the
# bundled box64 translator. box64 is a native arm64 binary, packaged as
# lib*.so so PackageManager extracts it into nativeLibraryDir (one of the few
# app-writable dirs an exec() is allowed from). The x86_64 GameServer binary
# itself rides the runtime bundle (gameserver-runtime-g1008.tar.gz) so it can
# be updated without an APK rebuild; box64 is version-pinned to the APK.
echo "== inject libbox64.so (arm64) =="
BOX64="$BUILD/libbox64.so"
BOX64_SRC=""
if [ -s "$REPO/build/libbox64_patched.so" ]; then
  BOX64_SRC="$REPO/build/libbox64_patched.so"
  echo "using patched libbox64 (brk catchup disabled)"
elif python3 "$REPO/scripts/fetch_release_asset.py" libbox64-arm64.so "$BOX64"; then
  BOX64_SRC="$BOX64"
fi
if [ -n "$BOX64_SRC" ]; then
  mkdir -p "$BUILD/libtmp/lib/arm64-v8a"
  cp -f "$BOX64_SRC" "$BUILD/libtmp/lib/arm64-v8a/libbox64.so"
  ( cd "$BUILD/libtmp" && zip -q "$BUILD/patched-unsigned.apk" lib/arm64-v8a/libbox64.so )
  unzip -l "$BUILD/patched-unsigned.apk" | grep 'libbox64.so' > /dev/null \
    || { echo "FATAL: libbox64.so missing from APK"; exit 1; }
  echo "libbox64.so injected ($(stat -c%s "$BOX64_SRC") bytes)"
else
  echo "WARNING: libbox64-arm64.so unavailable on releases — GameServer will only run on x86_64 hosts" >&2
fi

# --- unbuffer preload (arm64) into nativeLibraryDir ---
echo "== inject libunbuf.so (arm64) =="
UNBUF="$BUILD/libunbuf.so"
if python3 "$REPO/scripts/fetch_release_asset.py" libunbuf.so "$UNBUF"; then
  mkdir -p "$BUILD/libtmp2/lib/arm64-v8a"
  cp -f "$UNBUF" "$BUILD/libtmp2/lib/arm64-v8a/libunbuf.so"
  ( cd "$BUILD/libtmp2" && zip -q "$BUILD/patched-unsigned.apk" lib/arm64-v8a/libunbuf.so )
  echo "libunbuf.so injected ($(stat -c%s "$UNBUF") bytes)"
fi

# --- wrapper (arm64) into nativeLibraryDir ---
# box64 is shipped as a shared object (no ELF entry point) and cannot be
# exec'd directly, so ship a tiny arm64 wrapper that dlopen's it and calls
# box64_main. Extracted into nativeLibraryDir as libwrapper.so.
echo "== inject libwrapper.so (arm64) =="
WRAPPER="$REPO/scripts/wrapper-arm64"
if [ -s "$WRAPPER" ]; then
  mkdir -p "$BUILD/libtmp3/lib/arm64-v8a"
  cp -f "$WRAPPER" "$BUILD/libtmp3/lib/arm64-v8a/libwrapper.so"
  ( cd "$BUILD/libtmp3" && zip -q "$BUILD/patched-unsigned.apk" lib/arm64-v8a/libwrapper.so )
  unzip -l "$BUILD/patched-unsigned.apk" | grep 'libwrapper.so' > /dev/null \
    || { echo "FATAL: libwrapper.so missing from APK"; exit 1; }
  echo "libwrapper.so injected ($(stat -c%s "$WRAPPER") bytes)"
else
  echo "WARNING: scripts/wrapper-arm64 missing — GameServer will not start on arm64" >&2
fi

# --- optional: ship the x86_64 GameServer binary as an asset too ---
# Keeps a first-boot copy on the device even before the bundle download.
echo "== inject GameServer (x86_64) asset =="
GSSO="$BUILD/GameServer-x86_64"
if python3 "$REPO/scripts/fetch_release_asset.py" GameServer-x86_64 "$GSSO"; then
  mkdir -p "$BUILD/gstmp/assets/gameserver"
  cp -f "$GSSO" "$BUILD/gstmp/assets/gameserver/GameServer"
  ( cd "$BUILD/gstmp" && zip -q "$BUILD/patched-unsigned.apk" assets/gameserver/GameServer )
  echo "GameServer (x86_64) asset injected ($(stat -c%s "$GSSO") bytes)"
else
  echo "WARNING: GameServer-x86_64 unavailable on releases — relying on bundle download" >&2
fi

# --- x86_64 glibc libs for box64 (Android has no system glibc) ---
echo "== inject x86_64 glibc libs (for box64) =="
LIBS_DIR="$BUILD/gstmp/assets/gameserver/lib"
mkdir -p "$LIBS_DIR"
for lname in libc.so.6 libm.so.6 libgcc_s.so.1 libstdc++.so.6 ld-linux-x86-64.so.2; do
  src=""
  for cand in "/usr/lib/x86_64-linux-gnu/$lname" "/lib/x86_64-linux-gnu/$lname" "/lib64/$lname"; do
    if [ -f "$cand" ]; then src="$cand"; break; fi
  done
  if [ -n "$src" ]; then
    cp -L "$src" "$LIBS_DIR/$lname"
    echo "  $lname <- $src ($(stat -c%s "$LIBS_DIR/$lname") bytes)"
  else
    echo "WARNING: $lname not found on build host — GameServer may fail under box64" >&2
  fi
done
# Build and ship the no-op __cxa_thread_atexit_impl preload so the emulated
# glibc's thread-local destructors do not recurse inside box64.
if command -v gcc >/dev/null 2>&1; then
  if gcc -shared -fPIC -o "$BUILD/libnoatexit.so" "$REPO/scripts/noatexit.c"; then
    cp -f "$BUILD/libnoatexit.so" "$LIBS_DIR/libnoatexit.so"
    echo "  libnoatexit.so <- built ($(stat -c%s "$LIBS_DIR/libnoatexit.so") bytes)"
  else
    echo "WARNING: failed to build libnoatexit.so" >&2
  fi
fi
if ls "$LIBS_DIR"/*.so* >/dev/null 2>&1; then
  ( cd "$BUILD/gstmp" && zip -q -r "$BUILD/patched-unsigned.apk" assets/gameserver/lib )
  echo "x86_64 libs injected"
fi

# --- zipalign + sign (uber-apk-signer does both; debug keystore by default) ---
# Align with a working zipalign if the built-in one cannot run in this env.
ZIPALIGN_BIN=""
if [ -x "/tmp/buildtools/android-13/zipalign" ]; then
  ZIPALIGN_BIN="/tmp/buildtools/android-13/zipalign"
elif command -v zipalign >/dev/null 2>&1; then
  ZIPALIGN_BIN="$(command -v zipalign)"
fi
if [ -n "$ZIPALIGN_BIN" ]; then
  echo "== zipalign (external: $ZIPALIGN_BIN) =="
  "$ZIPALIGN_BIN" -f 4 "$BUILD/patched-unsigned.apk" "$BUILD/patched-aligned.apk"
  mv -f "$BUILD/patched-aligned.apk" "$BUILD/patched-unsigned.apk"
fi

echo "== sign =="
SKIP_ALIGN=""
if [ -n "$ZIPALIGN_BIN" ]; then
  SKIP_ALIGN="--skipZipAlign"
fi
java -jar "$TOOLS/uber-apk-signer.jar" \
  --apks "$BUILD/patched-unsigned.apk" \
  --out "$OUT_DIR" $SKIP_ALIGN ${KEYSTORE:+--ks "$KEYSTORE"} ${KS_PASS:+--ks-pass "$KS_PASS"} ${KS_ALIAS:+--ks-key-alias "$KS_ALIAS"}

# uber-apk-signer renames "<in>-unsigned.apk" to "<base>-aligned-debugSigned.apk"
APK_PATH=$(ls "$OUT_DIR"/patched-*igned*.apk 2>/dev/null | head -1 || true)
if [ -z "$APK_PATH" ]; then
  APK_PATH=$(ls "$OUT_DIR"/*igned*.apk 2>/dev/null | rg -v '\.idsig' | head -1 || true)
fi
if [ -z "$APK_PATH" ]; then
  APK_PATH=$(ls "$OUT_DIR"/patched-unsigned.apk 2>/dev/null | head -1 || true)
fi
if [ -n "$APK_PATH" ]; then
  if [ "$(readlink -f "$APK_PATH" || true)" != "$(readlink -f "$OUT_DIR/Menome-localapi.apk" || true)" ]; then
    mv -f "$APK_PATH" "$OUT_DIR/Menome-localapi.apk" || true
  fi
else
  echo "FATAL: no signed APK found in $OUT_DIR" >&2
  ls -la "$OUT_DIR" >&2 || true
  exit 1
fi
echo "SIGNED APK: $OUT_DIR/Menome-localapi.apk"
[ -f "$OUT_DIR/Menome-localapi.apk" ]
