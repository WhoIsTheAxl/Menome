package com.localapi;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

import org.json.JSONObject;

/**
 * Per-game icon serving for the local API.
 *
 * The icon bytes ship inside the APK under assets/localapi/game_icons/ and are
 * copied into <files>/localapi/game_icons/ on first boot (see LocalServer).
 * Each file is named "<scriptId>..." (e.g. g1008.png, g1001-1234.webp) so it
 * can be resolved from a game's scriptType. When no icon file exists for a
 * game, callers fall back to the shared DEFAULT_COVER_URL.
 */
final class GameIcons {

    private static File dir;

    private GameIcons() {}

    /** Point at the on-device icon dir (idempotent). */
    static void ensure(StateStore store) {
        dir = new File(new File(store.baseDir(), "localapi"), "game_icons");
        if (dir.exists() && dir.isDirectory()) {
            String[] fs = dir.list();
            L.i("game icons: " + (fs == null ? 0 : fs.length) + " files in "
                    + dir.getAbsolutePath());
        } else {
            L.i("game icons: dir missing (" + dir.getAbsolutePath() + ")");
        }
    }

    private static File dir() {
        return dir;
    }

    /** True when an icon file exists for the given script type. */
    static boolean has(String scriptType) {
        return fileFor(scriptType) != null;
    }

    /** Resolve the icon file for a script type, or null when none exists. */
    static File fileFor(String scriptType) {
        File d = dir();
        if (d == null || !d.exists() || scriptType == null || scriptType.isEmpty()) {
            return null;
        }
        File[] files = d.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String name = f.getName();
            if (!name.startsWith(scriptType)) continue;
            if (name.length() == scriptType.length()) return f;
            char next = name.charAt(scriptType.length());
            if (next == '.' || next == '-' || next == '_') return f;
        }
        return null;
    }

    /** Loopback icon URL for a script type, or null when no icon exists. */
    static String iconUrl(String scriptType) {
        if (fileFor(scriptType) == null) return null;
        return Handlers.LOCAL_BASE_URL + "/localapi/game_icons/" + scriptType;
    }

    /** Read the icon bytes for a script type, or null. */
    static byte[] iconBytes(String scriptType) {
        File f = fileFor(scriptType);
        if (f == null || !f.exists() || f.length() == 0) return null;
        try {
            byte[] data = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            in.close();
            if (off < data.length) return null;
            return data;
        } catch (Throwable t) {
            L.e("game icons: read failed " + scriptType + ": " + t);
            return null;
        }
    }

    /** Content-type sniffing (delegates to Skins). */
    static String sniffMime(byte[] d) {
        return Skins.sniffMime(d);
    }
}