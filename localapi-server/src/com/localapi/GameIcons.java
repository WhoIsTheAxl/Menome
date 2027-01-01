package com.localapi;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Per-game icon serving for the local API.
 *
 * The icon bytes ship inside the APK under assets/localapi/game_icons/ and are
 * copied into <files>/localapi/game_icons/ on first boot (see LocalServer).
 * Each file is named "<scriptId>...". When an id has no own file, an alias
 * (duplicate/sub-game ids) is tried, then placeholder.png — so no game in the
 * catalog can ever end up without an icon.
 */
final class GameIcons {

    /** Script ids with no distinct cover of their own -> a matching family icon. */
    private static final Map<String, String> ALIASES = new HashMap<String, String>();
    static {
        ALIASES.put("g1003", "g1001"); // Team Hungry Game -> Hungry Game
        ALIASES.put("g1012", "g1011"); // Snow Battle -> Snowball Battle
        ALIASES.put("g3042", "g1042"); // old Pixel Gun hall family
        ALIASES.put("g3043", "g1042");
        ALIASES.put("g3044", "g1042");
        ALIASES.put("g3045", "g1042");
        ALIASES.put("g1008", "bedwars_icon"); // BedWars gameplay icon
        ALIASES.put("g1046", "bedwars_icon"); // BedWars hall icon
    }

    private static File dir;

    private GameIcons() {}

    /** Point at the on-device icon dir (idempotent). */
    static void ensure(StateStore store) {
        File d = new File(store.baseDir(), "game_icons");
        if (dir != null && dir.equals(d)) return; // already pointed here
        dir = d;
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

    /** True when a real or placeholder icon can be served for the script type. */
    static boolean has(String scriptType) {
        return fileFor(scriptType) != null;
    }

    /** Resolve the icon file for a script type (alias + placeholder fallback). */
    static File fileFor(String scriptType) {
        if (scriptType == null || scriptType.isEmpty()) return placeholder();
        // Strip a trailing extension so cached/extended URLs still resolve to
        // the right family icon (and so aliases apply regardless of suffix).
        String key = scriptType;
        int dot = key.lastIndexOf('.');
        if (dot > 0 && dot > key.lastIndexOf('/')) {
            key = key.substring(0, dot);
        }
        // Aliases take priority so a dedicated icon (e.g. bedwars_icon.png)
        // overrides any stale per-id file that ships in the pack.
        String alias = ALIASES.get(key);
        if (alias != null) {
            File af = find(alias);
            if (af != null) return af;
        }
        File f = find(key);
        if (f != null) return f;
        return placeholder();
    }

    private static File find(String scriptType) {
        File d = dir();
        if (d == null || !d.exists()) return null;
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

    private static File placeholder() {
        File p = find("placeholder");
        if (p != null) return p;
        File d = dir();
        if (d == null || !d.exists()) return null;
        File[] files = d.listFiles();
        return (files == null || files.length == 0) ? null : files[0];
    }

    /** Loopback icon URL for a script type, or null when no icon dir exists. */
    static String iconUrl(String scriptType) {
        if (scriptType == null || scriptType.isEmpty()) return null;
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
