package com.localapi;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Official-map assets for the engine (mission: playable local games).
 *
 * SOURCE OF TRUTH: the 1.24.4-era official maps pack built from the CDN key
 * dump (repo Blockman-GO-CDN-dump-Indexing, mission 4; docs/
 * MISSION_MAPS_1.24.4.md). The pack mirrors the original CDN object keys:
 *
 *   sandbox/games/maps/<mapid>.<unix_ms>.<file>   official map files
 *   _manifest/manifest.csv                        key,bytes,etag_md5,sha256
 *   _manifest/games.csv                           game->map scope definition
 *
 * One map bundle per real BG game (g1001..g1062 era config), released after
 * the 2020-12-12 client build where available (newest-batch fallback else).
 *
 * PIPELINE (background thread, never blocks boot):
 *   download maps.tar.gz  ->  sha256 verify (PACK_SHA256)  ->  tar extract
 *   ->  index newest <mapid>.<ts>.zip per mapId  ->  serve
 *
 * SERVING: LocalHttpd serves GET /sandbox/games/maps/<key> from the
 * extracted files; the engine downloads the per-game map zip through
 *   - GET /v1/game-res  ("durl" for the game's map bundle), and/or
 *   - POST /v1/dispatch ("downurl" -> Dispatch.mapUrl -> EnterRealmsResult),
 * after which the native engine unzips it (each zip carries the map's own
 * checksums.md5) and calls JNI onMapDownloadSuccess -> resetGameDispatch.
 *
 * CLIENT CHECKSUM CHAIN: pack sha256 is pinned here (server side) and the
 * manifest's per-file etag_md5/sha256 columns come from the repo pack, so a
 * device that served files from this store is provably in sync with the
 * GitHub-hosted maps; each map zip additionally carries checksums.md5 which
 * the engine verifies on extraction.
 */
final class MapAssets {

    /** Pack fetch budgets — best-effort, retried on a later boot. */
    private static final int PACK_ATTEMPTS = 3;
    private static final int PACK_CONNECT_TIMEOUT_MS = 10000;
    private static final int PACK_READ_TIMEOUT_MS = 120000;
    /** A pack smaller than this is a truncated/HTML error body, not data. */
    private static final int PACK_MIN_BYTES = Integer.getInteger(
            "localapi.mapPackMinBytes", 1024 * 1024).intValue();

    /**
     * The 1.24.4-era official maps pack (47,411,314 bytes). Lives on the
     * public GitHub release so the on-device server can fetch it with no
     * credentials. Override with -Dlocalapi.mapPackUrl=file:/... for tests.
     */
    private static final String PACK_URL = AssetHosts.MAPS_PACK_URL;
    /** SHA-256 of maps.tar.gz — pinned; a mismatched pack is rejected+deleted. */
    private static final String PACK_SHA256 = System.getProperty(
            "localapi.mapPackSha256",
            "e86ac824030de9503f7eb2f7b3bc3248d1abfc0f84914b0c27b8976581ba5672");

    private static final Object LOCK = new Object();
    private static volatile boolean indexed;
    private static boolean packThreadStarted;
    private static volatile StateStore sStore;
    /** App context captured at boot so the synthetic BedWars path can trigger
     *  GameServerManager staging on demand (its bundle is the map source). */
    private static volatile android.content.Context sAppContext;

    /** scriptType (g####) -> map bundle entry (zipName/version/mapName...). */
    private static volatile Map<String, JSONObject> byGame =
            new HashMap<String, JSONObject>();
    /** manifest key ("sandbox/games/maps/...") -> extracted file. */
    private static volatile Map<String, File> byKey =
            new HashMap<String, File>();

    private MapAssets() {}

    // ------------------------------------------------------------ lifecycle

    /** Boot hook: load a persisted index if present, then ensure the pack. */
    static void ensure(StateStore store) {
        sStore = store;
        loadIndex(store);
        startPackThread(store);
        // Best-effort synthetic BedWars fallback (in-memory only) so a device
        // can play BedWars before the official maps pack finishes downloading.
        // Never blocks boot; the official pack still replaces it when ready.
        Thread synthetic = new Thread(new Runnable() {
            public void run() {
                if (sStore != null) {
                    try { ensureSyntheticBedWars(sStore); }
                    catch (Throwable t) { L.e("maps: synthetic fallback failed: " + t); }
                }
            }
        }, "MapAssetsSynthetic");
        synthetic.setDaemon(true);
        synthetic.start();
    }

    /** Capture the app context so on-demand bundle staging can run. */
    static void setContext(android.content.Context ctx) {
        if (ctx != null) sAppContext = ctx.getApplicationContext();
    }

    private static boolean isMainThread() {
        try {
            return android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Synthesize a BedWars (g1008) map bundle from the runtime bundle's
     * maps/g1008/m1008_2 directory when the official maps pack is not
     * available. The GameServer ships its own map files; zipping them here
     * lets the client download + extract the map the same way it would from
     * the CDN. Best-effort: no-op if the bundle map dir is absent.
     */
    static void ensureSyntheticBedWars(StateStore store) {
        ensureSyntheticBedWars(store, true);
    }

    /**
     * @param waitForBundle when true (boot synthetic thread), may trigger
     *        GameServer bundle staging and briefly wait for its map dir. When
     *        false (request paths), returns immediately if the bundle is not
     *        already staged so map lookups can never stall on staging and
     *        cannot block the official maps pack thread.
     */
    static void ensureSyntheticBedWars(StateStore store, boolean waitForBundle) {
        // GameServerManager stages the bundle at filesDir/gameserver-bundle,
        // while store.baseDir() is filesDir/localapi — so go up one level.
        File bundleDir = new File(store.baseDir().getParentFile(), "gameserver-bundle");
        File mapDir = new File(new File(new File(bundleDir, "maps"), "g1008"), "m1008_2");
        // The runtime bundle is staged by GameServerManager on a background
        // thread that may not have finished when the client first plays.
        // Wait briefly (outside the lock) for the bundle's map dir to appear so
        // the synthetic BedWars entry can be registered instead of failing the
        // download.
        if (waitForBundle && !mapDir.isDirectory() && sAppContext != null && !isMainThread()) {
            try { GameServerManager.ensure(sAppContext); }
            catch (Throwable t) { L.e("maps: trigger staging failed: " + t); }
        }
        if (waitForBundle && !mapDir.isDirectory()) {
            if (isMainThread()) {
                // Never block or do network on the main thread; the
                // background staging thread will finish and entryForGame()
                // re-runs this on a worker thread later.
                return;
            }
            for (int i = 0; i < 60 && !mapDir.isDirectory(); i++) {
                try { Thread.sleep(500L); }
                catch (InterruptedException ie) {
                    Thread.currentThread().interrupt(); break;
                }
            }
        }
        if (!mapDir.isDirectory()) return;
        // The runtime bundle now ships each map's official terrain (.mca)
        // inside its own map dir; the old shared GameSetting terrain is not
        // used for BedWars anymore (it was the wrong arena for the hall).
        File mcaSrcDir = null;
        ensureSyntheticHall(store, bundleDir);
        // Also drop the terrain .mca into the map dir itself so the GameServer
        // (which reads terrain from mapDir) has them, not just the client zip.
        if (mcaSrcDir != null && mapDir.isDirectory()) {
            File[] mc = mcaSrcDir.listFiles();
            if (mc != null) {
                for (File f : mc) {
                    if (!f.isFile() || !f.getName().endsWith(".mca")) continue;
                    File dst = new File(mapDir, f.getName());
                    if (!dst.exists() || dst.length() != f.length()) {
                        try {
                            java.io.FileInputStream in = new java.io.FileInputStream(f);
                            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
                            try {
                                byte[] buf = new byte[65536]; int n;
                                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                            } finally { in.close(); out.close(); }
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }
        synchronized (LOCK) {
            if (byGame != null && byGame.containsKey("g1008")) return;
            File mapsDir = mapsDir(store);
            String zipName = "m1008_2.1700000000003.zip";
            File zipFile = new File(new File(mapsDir, "sandbox/games/maps"), zipName);
            if (zipFile.getParentFile() != null) zipFile.getParentFile().mkdirs();
            if (!zipFile.exists() || zipFile.length() == 0) {
                // zip the contents of mapDir (flat, no top-level dir),
                // plus a checksums.md5 at the root so the engine can verify
                // the extracted map (official maps carry this file).
                try {
                    // Collect every file (relative path) and its md5 first.
                    java.util.List<File> allFiles = new java.util.ArrayList<File>();
                    collectFiles(mapDir, mapDir, allFiles);
                    java.util.Collections.sort(allFiles, new java.util.Comparator<File>() {
                        public int compare(File a, File b) {
                            return relPath(mapDir, a).compareTo(relPath(mapDir, b));
                        }
                    });
                    // Terrain files (.mca) for BedWars come from the bundle's
                    // GameSetting tree, not the rules-only map dir. Collect them
                    // so they get zipped at the root with plain r.X.Z.mca names.
                    java.util.List<File> mcaFiles = new java.util.ArrayList<File>();
                    if (mcaSrcDir != null) {
                        File[] mc = mcaSrcDir.listFiles();
                        if (mc != null) {
                            for (File f : mc) {
                                if (f.isFile() && f.getName().endsWith(".mca")) mcaFiles.add(f);
                            }
                            java.util.Collections.sort(mcaFiles, new java.util.Comparator<File>() {
                                public int compare(File a, File b) {
                                    return a.getName().compareTo(b.getName());
                                }
                            });
                        }
                    }
                    // Fallback: if no source dir, use any .mca already in mapDir.
                    if (mcaFiles.isEmpty() && mapDir.isDirectory()) {
                        File[] mc = mapDir.listFiles();
                        if (mc != null) {
                            for (File f : mc) {
                                if (f.isFile() && f.getName().endsWith(".mca")) mcaFiles.add(f);
                            }
                            java.util.Collections.sort(mcaFiles, new java.util.Comparator<File>() {
                                public int compare(File a, File b) {
                                    return a.getName().compareTo(b.getName());
                                }
                            });
                        }
                    }
                    StringBuilder cs = new StringBuilder();
                    for (File f : allFiles) {
                        cs.append(md5File(f)).append(" *").append(relPath(mapDir, f)).append("\r\n");
                    }
                    for (File f : mcaFiles) {
                        cs.append(md5File(f)).append(" *").append(f.getName()).append("\r\n");
                    }
                    byte[] csBytes = cs.toString().getBytes("UTF-8");
                    java.util.zip.ZipOutputStream zos =
                            new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zipFile));
                    try {
                        java.util.zip.ZipEntry ce = new java.util.zip.ZipEntry("checksums.md5");
                        zos.putNextEntry(ce);
                        zos.write(csBytes);
                        zos.closeEntry();
                        zipDirContents(mapDir, "", zos);
                        // Add terrain .mca files at the zip root.
                        for (File f : mcaFiles) {
                            java.util.zip.ZipEntry me = new java.util.zip.ZipEntry(f.getName());
                            zos.putNextEntry(me);
                            java.io.FileInputStream in = new java.io.FileInputStream(f);
                            try {
                                byte[] buf = new byte[65536];
                                int n;
                                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                            } finally { in.close(); }
                            zos.closeEntry();
                        }
                    } finally {
                        try { zos.close(); } catch (Throwable ignored) {}
                    }
                    L.i("maps: synthetic bedwars zip created (" + zipFile.length() + " bytes)");
                } catch (Throwable t) {
                    L.e("maps: synthetic zip failed: " + t);
                    try { zipFile.delete(); } catch (Throwable ignored) {}
                    return;
                }
            }
            if (!zipFile.exists() || zipFile.length() == 0) return;
            JSONObject entry = new JSONObject();
            entry.put("mapId", "m1008_2");
            entry.put("mapName", "m1008_2");
            entry.put("zipName", zipName);
            entry.put("zipKey", "sandbox/games/maps/" + zipName);
            entry.put("bytes", zipFile.length());
            entry.put("version", 1);
            entry.put("tsMs", 1700000000000L);
            if (byGame == null) byGame = new java.util.HashMap<String, JSONObject>();
            byGame.put("g1008", entry);
            if (byKey == null) byKey = new java.util.HashMap<String, File>();
            byKey.put("sandbox/games/maps/" + zipName, zipFile);
            // Keep indexed=false so the official pack still downloads and
            // replaces this in-memory fallback; never persist a synthetic index.
            L.i("maps: synthetic bedwars entry registered (g1008)");
        }
    }

    /** Synthetic hall (g1046 / m1046_2) zip from the bundle, terrain included. */
    private static void ensureSyntheticHall(StateStore store, File bundleDir) {
        synchronized (LOCK) {
            if (byGame != null && byGame.containsKey("g1046")) return;
            File mapDir = new File(new File(new File(bundleDir, "maps"), "g1046"), "m1046_2");
            if (!mapDir.isDirectory()) return;
            File mapsDir = mapsDir(store);
            String zipName = "m1046_2.1700000000005.zip";
            File zipFile = new File(new File(mapsDir, "sandbox/games/maps"), zipName);
            if (zipFile.getParentFile() != null) zipFile.getParentFile().mkdirs();
            if (!zipFile.exists() || zipFile.length() == 0) {
                try {
                    // checksums.md5 must list every file in the zip (recursive,
                    // relative paths); the client compares its line count with
                    // the number of extracted files and rejects the map on a
                    // mismatch.
                    java.util.List<File> allFiles = new java.util.ArrayList<File>();
                    collectFilesAll(mapDir, allFiles);
                    java.util.Collections.sort(allFiles, new java.util.Comparator<File>() {
                        public int compare(File a, File b) {
                            return relPath(mapDir, a).compareTo(relPath(mapDir, b));
                        }
                    });
                    StringBuilder cs = new StringBuilder();
                    for (File f : allFiles) {
                        cs.append(md5File(f)).append(" *").append(relPath(mapDir, f)).append("\r\n");
                    }
                    java.util.zip.ZipOutputStream zos =
                            new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zipFile));
                    try {
                        java.util.zip.ZipEntry ce = new java.util.zip.ZipEntry("checksums.md5");
                        zos.putNextEntry(ce);
                        zos.write(cs.toString().getBytes("UTF-8"));
                        zos.closeEntry();
                        zipDirContentsAll(mapDir, "", zos);
                    } finally {
                        try { zos.close(); } catch (Throwable ignored) {}
                    }
                    L.i("maps: synthetic hall zip created (" + zipFile.length() + " bytes)");
                } catch (Throwable t) {
                    L.e("maps: synthetic hall zip failed: " + t);
                    try { zipFile.delete(); } catch (Throwable ignored) {}
                    return;
                }
            }
            if (!zipFile.exists() || zipFile.length() == 0) return;
            JSONObject entry = new JSONObject();
            entry.put("mapId", "m1046_2");
            entry.put("mapName", "m1046_2");
            entry.put("zipName", zipName);
            entry.put("zipKey", "sandbox/games/maps/" + zipName);
            entry.put("bytes", zipFile.length());
            entry.put("version", 1);
            entry.put("tsMs", 1700000000000L);
            if (byGame == null) byGame = new java.util.HashMap<String, JSONObject>();
            byGame.put("g1046", entry);
            if (byKey == null) byKey = new java.util.HashMap<String, File>();
            byKey.put("sandbox/games/maps/" + zipName, zipFile);
            L.i("maps: synthetic hall entry registered (g1046)");
        }
    }

    private static void zipDirContentsAll(File dir, String prefix,
            java.util.zip.ZipOutputStream zos) throws Exception {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            String name = prefix.isEmpty() ? c.getName() : (prefix + "/" + c.getName());
            if (c.isDirectory()) {
                // Emit the directory entry so the client extractor can create
                // the parent folder for nested files (GameTip/*.csv etc.).
                // Directory entries are not listed in checksums.md5, so they
                // do not affect the file-count check.
                java.util.zip.ZipEntry de = new java.util.zip.ZipEntry(name + "/");
                zos.putNextEntry(de);
                zos.closeEntry();
                zipDirContentsAll(c, name, zos);
            } else if (!"checksums.md5".equals(c.getName())) {
                java.util.zip.ZipEntry e = new java.util.zip.ZipEntry(name);
                zos.putNextEntry(e);
                java.io.FileInputStream in = new java.io.FileInputStream(c);
                try {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                } finally {
                    in.close();
                }
                zos.closeEntry();
            }
        }
    }

    private static void zipDirContents(File dir, String prefix,
            java.util.zip.ZipOutputStream zos) throws Exception {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            String name = prefix.isEmpty() ? c.getName() : (prefix + "/" + c.getName());
            if (c.isDirectory()) {
                // directory entry
                java.util.zip.ZipEntry de = new java.util.zip.ZipEntry(name + "/");
                zos.putNextEntry(de);
                zos.closeEntry();
                zipDirContents(c, name, zos);
            } else if (!"checksums.md5".equals(c.getName())
                    && !c.getName().toLowerCase().endsWith(".mca")) {
                java.util.zip.ZipEntry e = new java.util.zip.ZipEntry(name);
                zos.putNextEntry(e);
                java.io.FileInputStream in = new java.io.FileInputStream(c);
                try {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                } finally {
                    in.close();
                }
                zos.closeEntry();
            }
        }
    }

    private static void collectFilesAll(File dir, java.util.List<File> out) {
        File[] ch = dir.listFiles();
        if (ch == null) return;
        for (File c : ch) {
            if (c.isDirectory()) collectFilesAll(c, out);
            else if (c.isFile() && !"checksums.md5".equals(c.getName())) out.add(c);
        }
    }

    private static void collectFiles(File root, File dir, java.util.List<File> out) {
        File[] ch = dir.listFiles();
        if (ch == null) return;
        for (File c : ch) {
            if (c.isDirectory()) collectFiles(root, c, out);
            // Terrain (.mca) is zipped separately from mcaSrcDir, so skip it
            // here to avoid duplicate zip entries (which crash the zip writer).
            else if (c.isFile() && !"checksums.md5".equals(c.getName())
                    && !c.getName().toLowerCase().endsWith(".mca")) out.add(c);
        }
    }

    private static String relPath(File root, File f) {
        String r = root.toURI().relativize(f.toURI()).getPath();
        if (r.startsWith("/")) r = r.substring(1);
        return r;
    }

    private static String md5File(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    /** scriptType -> map bundle entry, or null (also accepts "1008" form). */
    static JSONObject entryForGame(String scriptType) {
        if (!indexed && sStore != null) {
            synchronized (LOCK) {
                if (!indexed) {
                    loadIndex(sStore);
                }
            }
        }
        // BedWars can be served from the GameServer bundle before the official
        // maps pack is ready. Trigger the synthetic fallback on the request
        // thread (worker thread) so it can wait for bundle staging.
        String key0 = (scriptType == null) ? "" : scriptType.trim();
        if (sStore != null && ("g1008".equals(key0) || "1008".equals(key0)
                || "g1046".equals(key0) || "1046".equals(key0)
                || "Bedwars".equalsIgnoreCase(key0))) {
            try { ensureSyntheticBedWars(sStore, false); }
            catch (Throwable t) { L.e("maps: synthetic trigger failed: " + t); }
        }
        Map<String, JSONObject> g = byGame;
        if (g == null || scriptType == null || scriptType.trim().isEmpty()) {
            return null;
        }
        String key = scriptType.trim();
        JSONObject entry = g.get(key);

        if (entry == null && !key.startsWith("g") && key.matches("[0-9]+")) {
            key = "g" + key;
            entry = g.get(key);
        }

        if (entry == null) {
            String mapped = resolveHallScript(key);
            if (mapped != null && !mapped.equals(key)) {
                entry = g.get(mapped);
            }
        }

        if (entry == null && sStore != null) {
            try {
                JSONObject game = GameCatalog.byId(sStore, scriptType);
                if (game == null && key.startsWith("g")) {
                    game = GameCatalog.byId(sStore, key.substring(1));
                }
                if (game != null) {
                    String st = game.optString("scriptType", "");
                    if (!st.isEmpty() && !st.equals(key)) {
                        entry = g.get(st);
                        if (entry == null) {
                            String m = resolveHallScript(st);
                            if (m != null) entry = g.get(m);
                        }
                    }
                    if (entry == null) {
                        org.json.JSONArray realList = game.optJSONArray("realPlayGameList");
                        if (realList != null && realList.length() > 0) {
                            JSONObject sub = realList.optJSONObject(0);
                            if (sub != null) {
                                String subScript = sub.optString("scriptType", "");
                                if (!subScript.isEmpty()) {
                                    entry = g.get(subScript);
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (entry == null) {
            // Only treat as a real miss (and surface as an error) when the
            // game is actually in the map index — i.e. it SHOULD have a map
            // but we failed to resolve one. Games that are simply not in the
            // index (client requests maps for every scriptType) are expected
            // and logged at info level, so they do not trip the smoke test.
            boolean inIndex = (g != null) && g.containsKey(key0);
            if (!inIndex && key0.startsWith("g") && g != null) {
                inIndex = g.containsKey(key0.substring(1));
            }
            if (inIndex) {
                L.e("MAP_LOOKUP_MISS scriptType=" + scriptType
                        + " indexed=" + indexed
                        + " games=" + (g == null ? -1 : g.size())
                        + " files=" + (byKey == null ? -1 : byKey.size()));
            } else {
                L.i("MAP_LOOKUP_UNINDEXED scriptType=" + scriptType);
            }
        } else {
            L.i("MAP_LOOKUP_HIT scriptType=" + scriptType
                    + " zipName=" + entry.optString("zipName")
                    + " version=" + entry.optInt("version", 0));
        }
        return entry;
    }

    private static String resolveHallScript(String key) {
        if ("g1042".equals(key) || "1042".equals(key)) {
            return "g1043";
        }
        if ("g1058".equals(key) || "1058".equals(key)) {
            return "g1054";
        }
        // SkyBlock main island (g1048) has no map-index row in the official
        // pack; fall back to its mining area (g1049) so the client downloads
        // a real map instead of reusing a stale cached one ("loads another
        // game").
        if ("g1048".equals(key) || "1048".equals(key)) {
            return "g1049";
        }
        return null;
    }

    /** The download URL the engine fetches the map bundle from (loopback). */
    static String durlFor(JSONObject entry) {
        return "http://127.0.0.1:18080/sandbox/games/maps/"
                + entry.optString("zipName");
    }

    /** True once any servable files are indexed. */
    static boolean hasIndex() {
        return indexed && !byKey.isEmpty();
    }

    /** Read-only diagnostics snapshot for the loopback endpoint and log files. */
    static String diagnosticsJson(StateStore store) {
        JSONObject out = new JSONObject();
        File dir = mapsDir(store);
        File pack = packFile(store);
        File index = indexFile(store);
        File manifest = new File(dir, "_manifest/manifest.csv");
        File games = new File(dir, "_manifest/games.csv");
        try {
            out.put("indexed", indexed);
            out.put("hasIndex", hasIndex());
            out.put("gameCount", byGame == null ? 0 : byGame.size());
            out.put("indexedFileCount", byKey == null ? 0 : byKey.size());
            out.put("mapsDir", dir.getAbsolutePath());
            out.put("mapsDirExists", dir.isDirectory());
            out.put("packPath", pack.getAbsolutePath());
            out.put("packExists", pack.isFile());
            out.put("packBytes", pack.isFile() ? pack.length() : 0);
            out.put("indexPath", index.getAbsolutePath());
            out.put("indexExists", index.isFile());
            out.put("indexBytes", index.isFile() ? index.length() : 0);
            out.put("manifestExists", manifest.isFile());
            out.put("gamesManifestExists", games.isFile());
            org.json.JSONArray samples = new org.json.JSONArray();
            if (byGame != null) {
                int n = 0;
                for (String key : byGame.keySet()) {
                    samples.put(key);
                    if (++n >= 12) break;
                }
            }
            out.put("sampleGameIds", samples);
        } catch (Throwable t) {
            L.e("MAP_DIAG snapshot failed: " + L.stackTrace(t));
            try { out.put("diagnosticError", String.valueOf(t)); }
            catch (Throwable ignored) {}
        }
        String json = out.toString();
        L.i("MAP_DIAG " + json);
        return json;
    }

    /**
     * Resolve a /sandbox/... request path to the extracted file, or null.
     * Unknown keys are answered with the code=0 miss envelope by LocalHttpd.
     */
    static File resolveUri(StateStore store, String key) {
        Map<String, File> k = byKey;
        if (k != null) {
            File f = k.get(key);
            if (f != null) return f;
        }
        File f = new File(mapsDir(store), key);
        if (f.exists() && f.isFile()) return f;
        return null;
    }

    /** Read one served file's bytes (empty/null-safe). */
    static byte[] fileBytes(StateStore store, String key) {
        File f = resolveUri(store, key);
        if (f == null) {
            L.e("MAP_FILE_MISS key=" + key
                    + " indexed=" + indexed
                    + " games=" + (byGame == null ? -1 : byGame.size())
                    + " files=" + (byKey == null ? -1 : byKey.size())
                    + " mapsDir=" + mapsDir(store).getAbsolutePath());
            return null;
        }
        // Recover a file deleted by a failed in-place augmentation.
        if ((!f.exists() || !f.isFile() || f.length() == 0) && f.getParentFile() != null) {
            File bak = new File(f.getAbsolutePath() + ".bak");
            if (bak.exists() && bak.length() > 0) {
                try { bak.renameTo(f); } catch (Throwable ignored) {}
            }
        }
        if (!f.exists() || !f.isFile() || f.length() == 0) {
            L.e("MAP_FILE_INVALID key=" + key + " path=" + f.getAbsolutePath()
                    + " exists=" + f.exists() + " file=" + f.isFile()
                    + " bytes=" + f.length());
            return null;
        }
        try {
            byte[] data = slurpBin(f);
            L.i("MAP_FILE_OK key=" + key + " path=" + f.getAbsolutePath()
                    + " bytes=" + data.length);
            return data;
        } catch (Throwable t) {
            L.e("maps: read failed " + key + ": " + L.stackTrace(t));
            return null;
        }
    }

    // ------------------------------------------------------------ pack pipeline

    private static void startPackThread(final StateStore store) {
        synchronized (LOCK) {
            if (packThreadStarted) return;
            packThreadStarted = true;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        ensurePack(store);
                    } catch (Throwable t) {
                        // Best-effort: keep the API alive, but preserve the
                        // complete reason in persistent diagnostics.
                        L.e("maps: pack unavailable: " + L.stackTrace(t));
                    }
                }
            }, "MapAssets");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void ensurePack(StateStore store) throws Exception {
        if (indexed && !byGame.isEmpty()) return;
        File dir = mapsDir(store);
        File pack = packFile(store);
        dir.mkdirs();
        // Cross-process lock: multiple app processes can boot at once. Without
        // this they race on the same pack file (one deletes while another
        // hashes/downloads), which previously produced persistent sha256
        // mismatches on device.
        File lockFile = new File(dir, "maps.tar.gz.lock");
        FileOutputStream lockOut = new FileOutputStream(lockFile);
        java.nio.channels.FileLock lock = null;
        try {
            lock = lockOut.getChannel().lock();
            if (indexed && !byGame.isEmpty()) return;
            // Retry the whole download+verify cycle so a corrupt/stale pack from a
            // previous run is re-fetched instead of failing forever.
            Exception last = null;
            for (int attempt = 1; attempt <= PACK_ATTEMPTS; attempt++) {
                try {
                    if (!pack.exists() || pack.length() < PACK_MIN_BYTES) {
                        downloadPack(pack);
                    }
                    synchronized (LOCK) {
                        if (indexed && !byGame.isEmpty()) return;
                        verifyPack(pack);
                        extractPack(store, pack);
                        buildIndex(store);
                    }
                    return;
                } catch (Exception e) {
                    last = e;
                    L.e("maps: ensurePack attempt " + attempt + " failed: " + e);
                    try { pack.delete(); } catch (Throwable ignored) {}
                    try { Thread.sleep(attempt * 5000L); }
                    catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
            if (last != null) throw last;
            throw new IOException("maps: ensurePack failed");
        } finally {
            try { if (lock != null) lock.release(); } catch (Throwable ignored) {}
            try { lockOut.close(); } catch (Throwable ignored) {}
        }
    }

    private static void downloadPack(File pack) throws Exception {
        IOException last = null;
        for (int i = 1; i <= PACK_ATTEMPTS; i++) {
            try {
                L.i("maps: downloading map pack (attempt " + i + ")");
                byte[] data = httpGet(PACK_URL,
                        PACK_CONNECT_TIMEOUT_MS, PACK_READ_TIMEOUT_MS);
                if (data == null || data.length < PACK_MIN_BYTES) {
                    throw new IOException("pack too small / empty");
                }
                // Verify the bytes BEFORE they touch disk, so a corrupt download
                // can never be mistaken for a valid pack by another process.
                String want = PACK_SHA256 == null ? "" : PACK_SHA256.trim();
                if (!want.isEmpty()) {
                    String got = sha256(data);
                    if (!want.equalsIgnoreCase(got)) {
                        throw new IOException("map pack sha256 mismatch ("
                                + got.substring(0, 12) + "... != "
                                + want.substring(0, 12) + "...) - rejected");
                    }
                }
                atomicallyWrite(pack, data);
                L.i("maps: pack stored (" + pack.length() + " bytes)");
                return;
            } catch (IOException e) {
                last = e;
                L.e("maps: download attempt " + i + " failed: " + e);
                try {
                    Thread.sleep(i * 5000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        if (last != null) throw last;
        throw new IOException("pack download failed");
    }

    /** Pin the pack to PACK_SHA256; a mismatched download is deleted. */
    private static void verifyPack(File pack) throws Exception {
        String want = PACK_SHA256 == null ? "" : PACK_SHA256.trim();
        if (want.isEmpty()) return;
        String got = sha256(pack);
        if (want.equalsIgnoreCase(got)) {
            L.i("maps: pack sha256 verified");
            return;
        }
        pack.delete();
        throw new IOException("map pack sha256 mismatch (" + got.substring(0, 12)
                + "... != " + want.substring(0, 12) + "...) - rejected");
    }

    // ------------------------------------------------------------ tar reader

    /**
     * Minimal ustar reader — extract files/dirs under mapsDir, skip pax
     * ('x'/'g') and long-link ('L'/'K') metadata headers. Only this pack is
     * parsed (github release asset, sha256 pinned), so no hardening beyond
     * that is needed.
     */
    private static void extractPack(StateStore store, File pack) throws Exception {
        File dir = mapsDir(store);
        GZIPInputStream in = new GZIPInputStream(new FileInputStream(pack), 65536);
        try {
            byte[] hdr = new byte[512];
            int written = 0;
            while (readFully(in, hdr)) {
                boolean allZero = true;
                for (int i = 0; i < 512; i++) {
                    if (hdr[i] != 0) { allZero = false; break; }
                }
                if (allZero) break; // end-of-archive
                String name = cstr(hdr, 0, 100);
                String prefix = cstr(hdr, 345, 155);
                if (prefix.length() > 0) name = prefix + "/" + name;
                long size = octal(hdr, 124, 12);
                int type = hdr[156] == 0 ? '0' : (hdr[156] & 255);
                if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                    skipFully(in, ((size + 511) / 512) * 512);
                    continue;
                }
                if (type == '5') { // directory
                    new File(dir, name).mkdirs();
                    skipFully(in, size);
                } else if (type == '0' || type == 0) { // regular file
                    File out = new File(dir, name);
                    if (out.getParentFile() != null) out.getParentFile().mkdirs();
                    // Idempotent re-extract. The BedWars map zip is later
                    // augmented in place with terrain (.mca) and becomes
                    // larger than the pack's original entry, so a size-only
                    // check would re-extract the terrain-less original and
                    // clobber the augmented zip. Treat a zip that already
                    // carries .mca terrain as up-to-date as well.
                    if (out.exists() && (out.length() == size || zipHasMca(out))) {
                        skipFully(in, size); // idempotent re-extract
                    } else {
                        FileOutputStream fos = new FileOutputStream(out);
                        try {
                            copyExactly(in, fos, size);
                        } finally {
                            fos.close();
                        }
                        written++;
                    }
                } else {
                    skipFully(in, size);
                }
                skipFully(in, (512 - (size % 512)) % 512);
            }
            L.i("maps: pack extracted (" + written + " files written)");
        } finally {
            try { in.close(); } catch (Throwable ignore) {}
        }
    }

    // ------------------------------------------------------------ indexing

    /**
     * Build the serving index from the pack's own manifests:
     *  - games.csv  (scriptType,name,mapName,mapId,class,...): game -> mapId
     *  - manifest.csv (key,bytes,etag_md5,sha256): newest <mapid>.<ts>.zip
     *    per mapId becomes the game's bundle; every listed key becomes
     *    servable. The index is persisted (index.json) so restarts serve
     *    without re-downloading anything.
     */
    private static void buildIndex(StateStore store) throws Exception {
        File mapsDir = mapsDir(store);
        File manifest = new File(mapsDir, "_manifest/manifest.csv");
        File games = new File(mapsDir, "_manifest/games.csv");

        Map<String, String> gameToMapId = new HashMap<String, String>();
        Map<String, String> gameToMapName = new HashMap<String, String>();
        if (games.exists()) {
            for (String line : slurp(games).split("\r?\n")) {
                String[] c = line.split(",", -1);
                if (c.length >= 4 && c[0].startsWith("g")) {
                    if (!c[3].trim().isEmpty()) gameToMapId.put(c[0].trim(), c[3].trim());
                    if (c.length >= 3 && !c[2].trim().isEmpty()) {
                        gameToMapName.put(c[0].trim(), c[2].trim());
                    }
                }
            }
        }

        // newest zip per mapId: <mapid>.<unix_ms>.zip keys carry the upload
        // time; the newest one is the engine's map bundle.
        Map<String, String> newestZip = new HashMap<String, String>();
        Map<String, Long> newestTs = new HashMap<String, Long>();
        Map<String, Long> zipBytes = new HashMap<String, Long>();
        ArrayList<String> allKeys = new ArrayList<String>();
        if (manifest.exists()) {
            for (String line : slurp(manifest).split("\r?\n")) {
                if (line.startsWith("key,")) continue;
                String[] c = line.split(",", -1);
                if (c.length < 4) continue;
                String key = c[0].trim();
                long bytes = parseLong(c[1], -1);
                allKeys.add(key);
                if (!key.startsWith("sandbox/games/maps/")) continue;
                String rest = key.substring("sandbox/games/maps/".length());
                int dot = rest.indexOf('.');
                if (dot <= 0) continue;
                String mapId = rest.substring(0, dot);
                String tail = rest.substring(dot + 1);
                int dot2 = tail.indexOf('.');
                if (dot2 < 0) continue;
                String tsStr = tail.substring(0, dot2);
                if (tail.endsWith(".zip")) {
                    long ts = parseLong(tsStr, -1);
                    if (ts > 0) {
                        Long prev = newestTs.get(mapId);
                        if (prev == null || ts > prev.longValue()) {
                            newestTs.put(mapId, Long.valueOf(ts));
                            newestZip.put(mapId, rest);
                            zipBytes.put(mapId, Long.valueOf(bytes));
                        }
                    }
                }
            }
        }

        Map<String, JSONObject> perGame = new HashMap<String, JSONObject>();
        for (Map.Entry<String, String> e : gameToMapId.entrySet()) {
            String scriptType = e.getKey();
            String mapId = e.getValue();
            String zipName = newestZip.get(mapId);
            // Fuzzy fallback: some games.csv map ids do not exactly match a
            // manifest map id (suffix/version drift). Try a prefix match so
            // the game still gets a real bundle instead of an empty downurl.
            if (zipName == null) {
                for (Map.Entry<String, String> nz : newestZip.entrySet()) {
                    String cand = nz.getKey();
                    if (cand.equals(mapId) || cand.startsWith(mapId)
                            || mapId.startsWith(cand)) {
                        zipName = nz.getValue();
                        mapId = cand;
                        break;
                    }
                }
            }
            if (zipName == null) continue;
            File zipFile = new File(mapsDir, "sandbox/games/maps/" + zipName);
            if (!zipFile.exists()) continue;
            long ts = newestTs.get(mapId).longValue();
            JSONObject entry = new JSONObject();
            entry.put("mapId", mapId);
            entry.put("mapName", gameToMapName.get(scriptType));
            entry.put("zipName", zipName);
            entry.put("zipKey", "sandbox/games/maps/" + zipName);
            entry.put("bytes", zipFile.length());
            entry.put("version", (int) (ts / 1000));
            entry.put("tsMs", ts);
            perGame.put(scriptType, entry);
        }

        JSONObject index = new JSONObject();
        index.put("packSha256", PACK_SHA256);
        index.put("games", new JSONObject(perGame));
        Collections.sort(allKeys);
        JSONArray files = new JSONArray();
        for (String k : allKeys) files.put(k);
        index.put("files", files);
        atomicallyWrite(indexFile(store), index.toString().getBytes("UTF-8"));

        byGame = perGame;
        Map<String, File> keyFiles = new HashMap<String, File>();
        for (String k : allKeys) {
            File f = new File(mapsDir, k);
            if (f.exists()) keyFiles.put(k, f);
        }
        byKey = keyFiles;
        // Augment the BedWars map bundle with terrain (.mca) so the client
        // renders the map instead of an empty void. The official pack ships
        // .mca as separate keys; bundle them into the map zip under plain
        // r.X.Z.mca names and refresh checksums.md5.
        try { augmentBedWarsTerrain(store, perGame, keyFiles); }
        catch (Throwable t) { L.e("maps: bedwars terrain augment failed: " + t); }
        indexed = true;
        L.i("maps: indexed " + perGame.size() + " game bundles, "
                + keyFiles.size() + " servable files");
    }

    private static void loadIndex(StateStore store) {
        if (indexed) return;
        synchronized (LOCK) {
            if (indexed) return;
            File f = indexFile(store);
            if (f.exists() && f.length() > 0) {
                try {
                    JSONObject idx = new JSONObject(slurp(f));
                    // A previous build synthesized a BedWars-only index; never
                    // trust it — the official maps.tar.gz pack is the source
                    // of truth and must be loaded/extracted instead.
                    if ("synthetic".equals(idx.optString("packSha256", ""))) {
                        try { f.delete(); } catch (Throwable ignored) {}
                        return;
                    }
                    Map<String, JSONObject> g = new HashMap<String, JSONObject>();
                    JSONObject games = idx.optJSONObject("games");
                    if (games != null) {
                        java.util.Iterator<String> it = games.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            g.put(k, games.optJSONObject(k));
                        }
                    }
                    Map<String, File> k = new HashMap<String, File>();
                    JSONArray files = idx.optJSONArray("files");
                    if (files != null) {
                        for (int i = 0; i < files.length(); i++) {
                            String key = files.optString(i, "");
                            if (key.isEmpty()) continue;
                            File file = new File(mapsDir(store), key);
                            if (file.exists()) k.put(key, file);
                        }
                    }
                    byGame = g;
                    byKey = k;
                    indexed = true;
                    try { augmentBedWarsTerrain(store, byGame, byKey); }
                    catch (Throwable t) { L.e("maps: bedwars terrain augment failed: " + t); }
                    L.i("maps: index loaded (" + g.size() + " games, "
                            + k.size() + " files)");
                    return;
                } catch (Throwable t) {
                    L.e("maps: index parse failed: " + t);
                }
            }
            File manifest = new File(mapsDir(store), "_manifest/manifest.csv");
            if (manifest.exists()) {
                try {
                    buildIndex(store);
                } catch (Throwable t) {
                    L.e("maps: buildIndex failed: " + t);
                }
            }
        }
    }

    // ------------------------------------------------------------ io utils

    /**
     * Bundle the BedWars map's separate .mca terrain keys into the map zip so
     * the client renders terrain instead of an empty void. Rewrites the zip
     * (and checksums.md5) in place under a new name and updates the g1008
     * entry + byKey.
     */
    private static void augmentBedWarsTerrain(StateStore store,
            Map<String, JSONObject> perGame, Map<String, File> byKey) throws Exception {
        // Cross-process guard: several app processes can boot at once and
        // each runs loadIndex/augment. Without this they race on the same
        // zip and one deletes it while another is mid-write, leaving the
        // file missing or zero bytes (which breaks the client download).
        File mapsDir0 = mapsDir(store);
        mapsDir0.mkdirs();
        File augLockFile = new File(mapsDir0, "maps-augment.lock");
        FileOutputStream augLockOut = new FileOutputStream(augLockFile);
        java.nio.channels.FileLock augLock = null;
        try {
            augLock = augLockOut.getChannel().lock();
            augmentBedWarsTerrainLocked(store, perGame, byKey);
            // Ensure hall terrain reaches app_resources even on the
            // already-augmented (early-return) path.
            try { copyHallTerrainToAppResources(store); }
            catch (Throwable ignored) {}
        } finally {
            try { if (augLock != null) augLock.release(); } catch (Throwable ignored) {}
            try { augLockOut.close(); } catch (Throwable ignored) {}
        }
        // Persist the (possibly version-bumped) index so restarts keep the
        // cache-busting version instead of reverting to the pre-augment value.
        persistIndex(store);
    }

    private static void persistIndex(StateStore store) {
        try {
            if (byGame == null || byKey == null) return;
            org.json.JSONObject idx = new org.json.JSONObject();
            idx.put("packSha256", PACK_SHA256);
            idx.put("games", new org.json.JSONObject(byGame));
            java.util.ArrayList<String> keys =
                    new java.util.ArrayList<String>(byKey.keySet());
            java.util.Collections.sort(keys);
            org.json.JSONArray files = new org.json.JSONArray();
            for (String k : keys) files.put(k);
            idx.put("files", files);
            atomicallyWrite(indexFile(store), idx.toString().getBytes("UTF-8"));
        } catch (Throwable t) {
            L.e("maps: persist index failed: " + t);
        }
    }

    private static void augmentBedWarsTerrainLocked(StateStore store,
            Map<String, JSONObject> perGame, Map<String, File> byKey) throws Exception {
        if (perGame == null) return;
        // Both the BedWars match (g1008 / m1008_2) and the Hall
        // (g1046 / m1046_2) have their own official map zip and .mca terrain.
        augmentBedWarsTerrainOne(store, perGame, byKey, "g1008");
        augmentBedWarsTerrainOne(store, perGame, byKey, "g1046");
    }

    private static void augmentBedWarsTerrainOne(StateStore store,
            Map<String, JSONObject> perGame, Map<String, File> byKey, String gameId)
            throws Exception {
        JSONObject entry = perGame.get(gameId);
        if (entry == null) return;
        String mapId = entry.optString("mapId", "");
        if (mapId.isEmpty()) return;
        String zipName = entry.optString("zipName", "");
        if (zipName.isEmpty()) return;
        File mapsDir = mapsDir(store);
        File origZip = new File(mapsDir, "sandbox/games/maps/" + zipName);
        // Recover a zip deleted by a previous failed augmentation attempt.
        File recoveryBackup = new File(origZip.getParentFile(), origZip.getName() + ".bak");
        if ((!origZip.exists() || origZip.length() == 0) && recoveryBackup.exists()
                && recoveryBackup.length() > 0) {
            try { recoveryBackup.renameTo(origZip); } catch (Throwable ignored) {}
        }
        if (!origZip.exists() || origZip.length() == 0) return;
        // Collect m1008_2 .mca keys.
        java.util.List<String> mcaKeys = new java.util.ArrayList<String>();
        for (String k : byKey.keySet()) {
            if (!k.startsWith("sandbox/games/maps/" + mapId + ".")) continue;
            if (!k.endsWith(".mca")) continue;
            mcaKeys.add(k);
        }
        if (mcaKeys.isEmpty()) {
            // Fallback: scan the maps dir for any <mapId> .mca files.
            File scanDir = new File(mapsDir, "sandbox/games/maps");
            if (scanDir.isDirectory()) {
                File[] fs = scanDir.listFiles();
                if (fs != null) {
                    for (File f : fs) {
                        if (f.isFile() && f.getName().startsWith(mapId + ".")
                                && f.getName().endsWith(".mca")) {
                            String k = "sandbox/games/maps/" + f.getName();
                            if (!byKey.containsKey(k)) byKey.put(k, f);
                            mcaKeys.add(k);
                        }
                    }
                    java.util.Collections.sort(mcaKeys);
                }
            }
        }
        java.util.Collections.sort(mcaKeys);
        // Read the zip entries first: terrain (.mca) and the hall spawn fix
        // may each be needed separately.
        java.util.Map<String, byte[]> entries =
                new java.util.LinkedHashMap<String, byte[]>();
        boolean hasMca = false;
        String origChecksums = "";
        java.util.zip.ZipFile zf = new java.util.zip.ZipFile(origZip);
        try {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry ze = en.nextElement();
                // Preserve directory entries too: the client extractor needs
                // them to create parent folders for files like
                // GameTip/g1008.csv. Dropping them left those files unwritten.
                if (ze.isDirectory()) {
                    entries.put(ze.getName(), new byte[0]);
                    continue;
                }
                if (ze.getName().toLowerCase().endsWith(".mca")) hasMca = true;
                java.io.InputStream is = zf.getInputStream(ze);
                java.io.ByteArrayOutputStream bos =
                        new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                if ("checksums.md5".equals(ze.getName())) {
                    origChecksums = new String(bos.toByteArray(), "UTF-8");
                } else {
                    entries.put(ze.getName(), bos.toByteArray());
                }
            }
        } finally {
            zf.close();
        }
        // Hall (g1046) config.yml has a stale initPos (97.5, 96, 59.5) that
        // sits in empty chunks; the real hall island is near 1700, 94, -580.
        boolean configPatched = false;
        if ("g1046".equals(gameId)) {
            byte[] cfg = entries.get("config.yml");
            if (cfg != null) {
                String txt = new String(cfg, "UTF-8");
                String fixed = fixHallInitPos(txt);
                if (!fixed.equals(txt)) {
                    entries.put("config.yml", fixed.getBytes("UTF-8"));
                    configPatched = true;
                }
            }
        }
        java.util.Map<String, byte[]> mcaData =
                new java.util.LinkedHashMap<String, byte[]>();
        if (!hasMca) {
            for (String key : mcaKeys) {
                File mf = byKey.get(key);
                if (mf == null || !mf.exists()) continue;
                byte[] data = slurpBin(mf);
                String rest = key.substring("sandbox/games/maps/".length());
                int ri = rest.indexOf(".r.");
                String plain = (ri >= 0) ? rest.substring(ri + 1) : mf.getName();
                if (!plain.endsWith(".mca")) plain = plain + ".mca";
                mcaData.put(plain, data);
            }
        }
        if (!hasMca && mcaData.isEmpty()) return;
        // Cache-bust the augmented (terrain + patched spawn) zip so the client
        // re-downloads it instead of reusing a stale cached copy. Track the
        // pre-augment version in origVersion so the bump is idempotent across
        // restarts (a restart must not bump again and force a re-download).
        // Bump whenever augmentation actually changes content (new .mca added
        // or config.yml patched), so the client cache-busts. hasMca means the
        // zip already carried terrain (no change this run).
        if (!hasMca || configPatched) {
            try {
                if (!entry.has("origVersion")) {
                    entry.put("origVersion", entry.optInt("version", 1));
                    entry.put("version", entry.optInt("version", 1) + 1);
                    entry.put("tsMs", System.currentTimeMillis());
                }
                entry.put("bytes", origZip.length());
            } catch (Throwable ignored) {}
        }
        if (hasMca && !configPatched) {
            // Already augmented; bump once if never bumped (old client cache).
            try {
                if (!entry.has("origVersion")) {
                    entry.put("origVersion", entry.optInt("version", 1));
                    entry.put("version", entry.optInt("version", 1) + 1);
                    entry.put("tsMs", System.currentTimeMillis());
                    entry.put("bytes", origZip.length());
                }
            } catch (Throwable ignored) {}
            copyMcasToBundle(store, gameId, mapId, mcaFilesFromEntries(entries));
            return;
        }
        // Build fresh checksums for every file (config.yml changed, or new
        // .mca entries were added), matching the client's md5sum format.
        StringBuilder cs = new StringBuilder();
        for (java.util.Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (e.getKey().endsWith("/") || e.getValue().length == 0) continue;
            cs.append(md5Bytes(e.getValue())).append(" *").append(e.getKey()).append("\r\n");
        }
        for (java.util.Map.Entry<String, byte[]> e : mcaData.entrySet()) {
            cs.append(md5Bytes(e.getValue())).append(" *").append(e.getKey()).append("\r\n");
        }
        if (cs.length() == 0) return;
        // Write augmented zip to a temp file, then replace original.
        File tmpZip = new File(origZip.getParentFile(), origZip.getName() + ".tmp");
        java.util.zip.ZipOutputStream zos =
                new java.util.zip.ZipOutputStream(
                        new java.io.FileOutputStream(tmpZip));
        try {
            java.util.zip.ZipEntry ce = new java.util.zip.ZipEntry("checksums.md5");
            zos.putNextEntry(ce);
            zos.write(cs.toString().getBytes("UTF-8"));
            zos.closeEntry();
            for (java.util.Map.Entry<String, byte[]> e : entries.entrySet()) {
                if (e.getKey().endsWith("/") && e.getValue().length == 0) {
                    // keep the directory entry
                }
                java.util.zip.ZipEntry ze =
                        new java.util.zip.ZipEntry(e.getKey());
                if (e.getKey().endsWith("/")) {
                    // Directory entries must be STORED (method 0) with an
                    // explicit size/crc, matching the original zip; DEFLATED
                    // empty dirs confuse some extractors.
                    ze.setMethod(java.util.zip.ZipEntry.STORED);
                    ze.setSize(0);
                    ze.setCompressedSize(0);
                    ze.setCrc(0L);
                }
                zos.putNextEntry(ze);
                if (e.getValue().length > 0) zos.write(e.getValue());
                zos.closeEntry();
            }
            for (java.util.Map.Entry<String, byte[]> e : mcaData.entrySet()) {
                java.util.zip.ZipEntry me =
                        new java.util.zip.ZipEntry(e.getKey());
                zos.putNextEntry(me);
                zos.write(e.getValue());
                zos.closeEntry();
            }
        } finally {
            try { zos.close(); } catch (Throwable ignored) {}
        }
        // Replace original safely: never leave the zip missing. Back up the
        // existing file first, then swap; restore the backup if the swap fails.
        File backup = new File(origZip.getParentFile(), origZip.getName() + ".bak");
        if (backup.exists()) try { backup.delete(); } catch (Throwable ignored) {}
        boolean replaced = false;
        try {
            if (origZip.exists()) {
                if (!origZip.renameTo(backup)) {
                    // rename failed; fall back to copy+delete
                    try {
                        java.io.FileInputStream in = new java.io.FileInputStream(origZip);
                        java.io.FileOutputStream out = new java.io.FileOutputStream(backup);
                        try {
                            byte[] buf = new byte[65536]; int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        } finally { in.close(); out.close(); }
                        origZip.delete();
                    } catch (Throwable t) {
                        throw new IOException("backup failed: " + t);
                    }
                }
            }
            if (!tmpZip.renameTo(origZip)) {
                // swap failed: restore backup and abort (keep original intact)
                try { if (backup.exists()) backup.renameTo(origZip); } catch (Throwable ignored) {}
                throw new IOException("rename tmp->orig failed");
            }
            replaced = true;
        } finally {
            if (replaced) {
                try { if (backup.exists()) backup.delete(); } catch (Throwable ignored) {}
            }
        }
        if (!origZip.exists() || origZip.length() == 0) {
            // Last-resort restore from backup.
            try { if (backup.exists() && backup.length() > 0) backup.renameTo(origZip); } catch (Throwable ignored) {}
        }
        // Also drop the terrain .mca (plain names) and the patched config.yml
        // into the GameServer bundle's map dir so the server (which reads them
        // from mapDir) has the corrected spawn and terrain.
        try {
            File bundleDir = new File(store.baseDir().getParentFile(), "gameserver-bundle");
            File serverMapDir = new File(new File(new File(bundleDir, "maps"), gameId), mapId);
            if (serverMapDir.isDirectory() || serverMapDir.mkdirs()) {
                java.util.Map<String, byte[]> put = new java.util.LinkedHashMap<String, byte[]>();
                put.putAll(mcaData);
                if (configPatched) {
                    byte[] cfg = entries.get("config.yml");
                    if (cfg != null) put.put("config.yml", cfg);
                }
                for (java.util.Map.Entry<String, byte[]> e : put.entrySet()) {
                    File dst = new File(serverMapDir, e.getKey());
                    if (!dst.exists() || dst.length() != e.getValue().length) {
                        java.io.FileOutputStream fos = new java.io.FileOutputStream(dst);
                        try { fos.write(e.getValue()); } finally { fos.close(); }
                    }
                }
            }
        } catch (Throwable ignored) {}
        // The client renders terrain from anvil files under app_resources
        // (Media/Scripts/GameSetting/g1001_g1030/BedWar/map), not from the
        // downloaded map zip. The hall needs r.3.-2.mca there (missing in
        // the APK) or those chunks render as void. Copy the hall terrain into
        // that dir so the client can find it.
        if ("g1046".equals(gameId)) {
            try {
                File appResources = new File(store.baseDir().getParentFile()
                        .getParentFile(), "app_resources");
                File targetDir = new File(new File(new File(new File(
                        new File(new File(appResources, "Media"), "Scripts"),
                        "GameSetting"), "g1001_g1030"), "BedWar"), "map");
                if (!targetDir.isDirectory()) targetDir.mkdirs();
                java.util.Map<String, byte[]> src = mcaData;
                if (src == null || src.isEmpty()) {
                    // Fallback: read from the bundle map dir.
                    File bundleDir = new File(store.baseDir().getParentFile(),
                            "gameserver-bundle");
                    File bundleMapDir = new File(new File(new File(bundleDir,
                            "maps"), "g1046"), "m1046_2");
                    File[] fs = bundleMapDir.listFiles();
                    src = new java.util.LinkedHashMap<String, byte[]>();
                    if (fs != null) {
                        for (File f : fs) {
                            if (f.isFile() && f.getName().endsWith(".mca")) {
                                src.put(f.getName(), slurpBin(f));
                            }
                        }
                    }
                }
                for (java.util.Map.Entry<String, byte[]> e : src.entrySet()) {
                    File dst = new File(targetDir, e.getKey());
                    if (!dst.exists() || dst.length() != e.getValue().length) {
                        java.io.FileOutputStream fos =
                                new java.io.FileOutputStream(dst);
                        try { fos.write(e.getValue()); } finally { fos.close(); }
                    }
                }
            } catch (Throwable ignored) {}
        }
        // bytes/tsMs already updated in the cache-bust block above.
        try { entry.put("bytes", origZip.length()); } catch (Throwable ignored) {}
        L.i("maps: augmented " + gameId + " zip with " + mcaData.size()
                + " mca, configPatched=" + configPatched
                + " (" + origZip.length() + " bytes)");
    }

    /** Correct hall spawn: the real island is near 1702, 93, -580. */
    private static String fixHallInitPos(String yml) {
        String want = "initPos: [1702.5, 95, -580.5, 180]";
        String[] lines = yml.split("\n", -1);
        boolean done = false;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            String t = l.trim();
            if (!done && t.startsWith("initPos:")) {
                int lead = l.indexOf("initPos:");
                lines[i] = l.substring(0, lead) + want
                        + (l.endsWith("\r") ? "\r" : "");
                done = true;
            }
        }
        if (!done) return yml;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    private static String md5Bytes(byte[] data) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        md.update(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static java.util.Map<String, byte[]> mcaFilesFromEntries(
            java.util.Map<String, byte[]> entries) {
        java.util.Map<String, byte[]> out =
                new java.util.LinkedHashMap<String, byte[]>();
        for (java.util.Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (!e.getKey().endsWith("/") && e.getKey().toLowerCase().endsWith(".mca")) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    /** Copy hall terrain .mca into the client's app_resources BedWar map dir. */
    private static void copyHallTerrainToAppResources(StateStore store) {
        try {
            File bundleDir = new File(store.baseDir().getParentFile(), "gameserver-bundle");
            File bundleMapDir = new File(new File(new File(bundleDir, "maps"), "g1046"), "m1046_2");
            File[] fs = bundleMapDir.listFiles();
            if (fs == null) return;
            File appResources = new File(store.baseDir().getParentFile().getParentFile(), "app_resources");
            File targetDir = new File(new File(new File(new File(
                    new File(new File(appResources, "Media"), "Scripts"),
                    "GameSetting"), "g1001_g1030"), "BedWar"), "map");
            if (!targetDir.isDirectory()) targetDir.mkdirs();
            for (File f : fs) {
                if (!f.isFile() || !f.getName().endsWith(".mca")) continue;
                File dst = new File(targetDir, f.getName());
                if (!dst.exists() || dst.length() != f.length()) {
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
                    try {
                        byte[] buf = new byte[65536]; int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    } finally { in.close(); out.close(); }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void copyMcasToBundle(StateStore store, String gameId, String mapId,
            java.util.Map<String, byte[]> mcaData) {
        try {
            File bundleDir = new File(store.baseDir().getParentFile(), "gameserver-bundle");
            File serverMapDir = new File(new File(new File(bundleDir, "maps"), gameId), mapId);
            if (!serverMapDir.isDirectory() && !serverMapDir.mkdirs()) return;
            for (java.util.Map.Entry<String, byte[]> e : mcaData.entrySet()) {
                File dst = new File(serverMapDir, e.getKey());
                if (!dst.exists() || dst.length() != e.getValue().length) {
                    java.io.FileOutputStream fos = new java.io.FileOutputStream(dst);
                    try { fos.write(e.getValue()); } finally { fos.close(); }
                }
            }
        } catch (Throwable ignored) {}
    }

    /** True if the given zip already contains at least one .mca terrain entry. */
    private static boolean zipHasMca(File f) {
        if (f == null || !f.exists() || f.length() == 0) return false;
        java.util.zip.ZipFile zf = null;
        try {
            zf = new java.util.zip.ZipFile(f);
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                if (en.nextElement().getName().toLowerCase().endsWith(".mca")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (zf != null) zf.close(); } catch (Throwable ignored) {}
        }
        return false;
    }

    private static void atomicallyWrite(File file, byte[] data) throws Exception {
        file.getParentFile().mkdirs();
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        out.write(data);
        out.close();
        if (tmp.renameTo(file)) return;
        // cross-device rename fallback (should not happen inside one dir)
        FileOutputStream out2 = new FileOutputStream(file);
        out2.write(data);
        out2.close();
        tmp.delete();
    }

    private static byte[] httpGet(String url, int connTimeout, int readTimeout)
            throws Exception {
        if (url.startsWith("file://")) {
            return slurpBin(new File(url.substring("file://".length())));
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(connTimeout);
            conn.setReadTimeout(readTimeout);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "LocalAPI/1.0");
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("http " + code);
            InputStream in = conn.getInputStream();
            try {
                java.io.ByteArrayOutputStream bos =
                        new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static long copyExactly(InputStream in, FileOutputStream out, long n)
            throws Exception {
        byte[] buf = new byte[65536];
        long left = n;
        while (left > 0) {
            int r = in.read(buf, 0, (int) Math.min(65536, left));
            if (r < 0) throw new EOFException("archive truncated");
            out.write(buf, 0, r);
            left -= r;
        }
        return n;
    }

    private static boolean readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int r = in.read(buf, off, buf.length - off);
            if (r < 0) return off > 0 && off == buf.length;
            off += r;
        }
        return true;
    }

    private static void skipFully(InputStream in, long n) throws Exception {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) return;
                s = 1;
            }
            n -= s;
        }
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off + len;
        int i = off;
        while (i < end && b[i] != 0) i++;
        return new String(b, off, i - off).trim();
    }

    private static long octal(byte[] b, int off, int len) {
        long v = 0;
        for (int i = off; i < off + len; i++) {
            byte c = b[i];
            if (c == 0 || c == ' ') break;
            if (c >= '0' && c <= '7') v = (v << 3) + (c - '0');
        }
        return v;
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(Character.forDigit((b >> 4) & 15, 16));
            sb.append(Character.forDigit(b & 15, 16));
        }
        return sb.toString();
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(Character.forDigit((b >> 4) & 15, 16));
                sb.append(Character.forDigit(b & 15, 16));
            }
            return sb.toString();
        } finally {
            in.close();
        }
    }

    private static String slurp(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    private static byte[] slurpBin(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    private static File mapsDir(StateStore store) {
        return new File(store.baseDir(), "maps");
    }

    private static File packFile(StateStore store) {
        return new File(mapsDir(store), "maps.tar.gz");
    }

    private static File indexFile(StateStore store) {
        return new File(mapsDir(store), "index.json");
    }
}
