package com.localapi;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import org.json.JSONObject;

/**
 * Crash telemetry / health monitor for the on-device GameServer.
 *
 * Tracks launch (restart) count, last launch/exit timestamps, last uptime,
 * last exit code/reason, and consecutive crash count. Persisted to a small
 * JSON file so intermittent Box64 failures survive app restarts.
 */
public final class GameServerHealth {

    private static final String FILE_NAME = "gs-health.json";

    private static volatile File sDir;
    private static final Object LOCK = new Object();

    private static volatile int sLaunchCount = 0;
    private static volatile long sLastLaunchMs = 0;
    private static volatile long sLastExitMs = 0;
    private static volatile long sLastUptimeMs = 0;
    private static volatile int sLastExitCode = 0;
    private static volatile String sLastExitReason = "not_started";
    private static volatile int sConsecutiveCrashes = 0;
    private static volatile long sTotalUptimeMs = 0;

    private GameServerHealth() {}

    /** Point the monitor at a directory (log dir preferred). Loads prior state. */
    public static void init(File dir) {
        if (dir == null) return;
        try { dir.mkdirs(); } catch (Throwable ignored) {}
        synchronized (LOCK) {
            sDir = dir;
            load();
        }
    }

    /** Record a new GameServer launch. */
    public static void onLaunch() {
        synchronized (LOCK) {
            sLaunchCount++;
            sLastLaunchMs = System.currentTimeMillis();
            sLastExitReason = "running";
            persist();
        }
        L.i("health: launch #" + sLaunchCount);
    }

    /** Record a GameServer exit. */
    public static void onExit(int code, String reason, long runtimeMs) {
        boolean crash = (code != 0);
        synchronized (LOCK) {
            sLastExitMs = System.currentTimeMillis();
            sLastUptimeMs = runtimeMs;
            sLastExitCode = code;
            sLastExitReason = (reason == null || reason.isEmpty()) ? ("exit_" + code) : reason;
            if (crash) {
                sConsecutiveCrashes++;
            } else {
                sConsecutiveCrashes = 0;
            }
            sTotalUptimeMs += Math.max(0, runtimeMs);
            persist();
        }
        L.i("health: exit code=" + code + " reason=" + sLastExitReason
                + " runtimeMs=" + runtimeMs + " launches=" + sLaunchCount
                + " consecutiveCrashes=" + sConsecutiveCrashes);
    }

    /** Current health as JSON. */
    public static JSONObject toJson() {
        JSONObject o = new JSONObject();
        synchronized (LOCK) {
            o.put("launchCount", sLaunchCount);
            o.put("lastLaunchMs", sLastLaunchMs);
            o.put("lastExitMs", sLastExitMs);
            o.put("lastUptimeMs", sLastUptimeMs);
            o.put("lastExitCode", sLastExitCode);
            o.put("lastExitReason", sLastExitReason);
            o.put("consecutiveCrashes", sConsecutiveCrashes);
            o.put("totalUptimeMs", sTotalUptimeMs);
            if (sLastLaunchMs > 0 && sLastExitMs == 0) {
                o.put("currentUptimeMs", Math.max(0, System.currentTimeMillis() - sLastLaunchMs));
            } else {
                o.put("currentUptimeMs", 0);
            }
        }
        return o;
    }

    public static int launchCount() {
        synchronized (LOCK) { return sLaunchCount; }
    }

    public static String lastExitReason() {
        synchronized (LOCK) { return sLastExitReason; }
    }

    private static void load() {
        File f = file();
        if (f == null || !f.exists()) return;
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
            in.close();
            JSONObject o = new JSONObject(new String(buf, "UTF-8"));
            sLaunchCount = o.optInt("launchCount", 0);
            sLastLaunchMs = o.optLong("lastLaunchMs", 0);
            sLastExitMs = o.optLong("lastExitMs", 0);
            sLastUptimeMs = o.optLong("lastUptimeMs", 0);
            sLastExitCode = o.optInt("lastExitCode", 0);
            sLastExitReason = o.optString("lastExitReason", "not_started");
            sConsecutiveCrashes = o.optInt("consecutiveCrashes", 0);
            sTotalUptimeMs = o.optLong("totalUptimeMs", 0);
        } catch (Throwable t) {
            L.w("health: load failed: " + t);
        }
    }

    private static void persist() {
        File f = file();
        if (f == null) return;
        try {
            FileOutputStream out = new FileOutputStream(f);
            out.write(toJson().toString().getBytes("UTF-8"));
            out.flush();
            out.close();
        } catch (Throwable t) {
            L.w("health: persist failed: " + t);
        }
    }

    private static File file() {
        if (sDir == null) return null;
        return new File(sDir, FILE_NAME);
    }
}
