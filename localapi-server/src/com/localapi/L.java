package com.localapi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Powerful diagnostics logging facade for the embedded local API server.
 *
 * <p>Features:
 * <ul>
 *   <li>Levels: TRACE, DEBUG, INFO, WARN, ERROR, FATAL, GAME (each with a
 *       numeric severity for threshold filtering).</li>
 *   <li>Tags/categories (default {@code "app"}) so subsystems are filterable.</li>
 *   <li>Structured entries: ISO timestamp, level, tag, thread name, caller
 *       (class.method:line) for verbose levels, message, throwable stack.</li>
 *   <li>In-memory ring buffer (capacity {@value #RING_CAPACITY}) of the most
 *       recent entries — queryable by level/tag/time for on-device diagnostics.</li>
 *   <li>Persistent, size-rotated files: app.log (all), error.log (WARN+),
 *       game.log (GAME + game-tagged), network.log, crash.log, trace.log.</li>
 *   <li>Global threshold (default INFO) adjustable at runtime.</li>
 *   <li>Crash capture: {@link #installCrashHandler()} wires an uncaught
 *       exception handler that dumps the stack + ring-buffer tail to crash.log.</li>
 *   <li>Timing helpers and named counters for performance/health metrics.</li>
 *   <li>Throttled logging to keep noisy hot paths from flooding files.</li>
 *   <li>Export: {@link #dumpRecent(int)} / {@link #dumpAll()} / {@link #recentEntries}.</li>
 * </ul>
 *
 * <p>Every public method is best-effort: diagnostics must never crash or block
 * normal app behavior. Backward-compatible single-arg helpers ({@link #i(String)},
 * {@link #e(String)}, {@link #gs(String)}) are retained.
 */
public final class L {

    // ---------------------------------------------------------------- levels

    public static final int TRACE = 0;
    public static final int DEBUG = 1;
    public static final int INFO = 2;
    public static final int WARN = 3;
    public static final int ERROR = 4;
    public static final int FATAL = 5;
    public static final int GAME = 6; // separate channel, always logged to game.log

    private static final String[] LEVEL_NAMES = {
            "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL", "GAME"};

    // ---------------------------------------------------------------- config

    private static volatile boolean host;
    private static final Object FILE_LOCK = new Object();
    private static volatile File logDir;
    private static volatile int threshold = INFO;
    private static volatile boolean callerInfoEnabled = true;
    private static volatile boolean verboseConsole = true;
    private static final long MAX_LOG_BYTES = 2L * 1024L * 1024L;
    private static final int RING_CAPACITY = 8192;
    private static final int THROTTLE_DEFAULT_MS = 1000;

    // ---------------------------------------------------------------- ring

    public static final class Entry {
        public final long ts;
        public final int level;
        public final String tag;
        public final String thread;
        public final String caller;
        public final String message;
        public final String throwable;

        public Entry(long ts, int level, String tag, String thread, String caller,
                    String message, String throwable) {
            this.ts = ts;
            this.level = level;
            this.tag = tag;
            this.thread = thread;
            this.caller = caller;
            this.message = message;
            this.throwable = throwable;
        }

        public String levelName() {
            return (level >= 0 && level < LEVEL_NAMES.length)
                    ? LEVEL_NAMES[level] : "L" + level;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(128);
            try {
                sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                        .format(new Date(ts)));
            } catch (Throwable ignored) {
                sb.append(ts);
            }
            sb.append(" [").append(levelName()).append("] ");
            if (tag != null && !tag.isEmpty() && !"app".equals(tag)) {
                sb.append(tag).append(" ");
            }
            if (thread != null) sb.append("(").append(thread).append(") ");
            if (caller != null && !caller.isEmpty()) sb.append(caller).append(" ");
            sb.append(message == null ? "" : message);
            if (throwable != null && !throwable.isEmpty()) {
                sb.append("\n").append(throwable);
            }
            return sb.toString();
        }
    }

    private static final Object RING_LOCK = new Object();
    private static final ArrayList<Entry> RING = new ArrayList<Entry>(256);

    // ---------------------------------------------------------------- metrics

    private static final ConcurrentHashMap<String, Long> COUNTERS =
            new ConcurrentHashMap<String, Long>();
    private static final ConcurrentHashMap<String, Long> TIMERS =
            new ConcurrentHashMap<String, Long>();

    // ---------------------------------------------------------------- throttle

    private static final ConcurrentHashMap<String, Long> THROTTLE_LAST =
            new ConcurrentHashMap<String, Long>();

    static {
        try {
            Class.forName("android.util.Log");
        } catch (Throwable t) {
            host = true;
        }
    }

    private L() {}

    // --------------------------------------------------------------- config

    /** Configure persistent diagnostics under the app-specific files dir. */
    public static void configure(File filesRoot) {
        if (filesRoot == null) return;
        File dir = new File(filesRoot, "log");
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) {
            System.err.println("[LocalAPI] unable to create log directory: " + dir);
            return;
        }
        logDir = dir;
        i("diagnostics", "persistent logs enabled at " + dir.getAbsolutePath());
    }

    /** Set the global minimum level (entries below it are dropped). */
    public static void setThreshold(int level) {
        threshold = level;
    }

    public static int getThreshold() {
        return threshold;
    }

    /** Public accessor for the configured log directory (may be null). */
    public static File getLogDir() {
        return logDir;
    }

    /** Enable/disable caller (class.method:line) capture. */
    public static void setCallerInfoEnabled(boolean enabled) {
        callerInfoEnabled = enabled;
    }

    /** Enable/disable console (stdout/stderr or android.util.Log) echo. */
    public static void setVerboseConsole(boolean enabled) {
        verboseConsole = enabled;
    }

    /** Install an uncaught-exception handler that dumps to crash.log + ring. */
    public static void installCrashHandler() {
        try {
            final Thread.UncaughtExceptionHandler prev =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(
                    new Thread.UncaughtExceptionHandler() {
                        @Override
                        public void uncaughtException(Thread t, Throwable e) {
                            try {
                                record(FATAL, "crash",
                                        "UNCAUGHT EXCEPTION in thread " + (t == null ? "?" : t.getName()),
                                        e);
                                // dump ring tail to crash.log
                                File dir = logDir;
                                if (dir != null) {
                                    StringBuilder sb = new StringBuilder();
                                    sb.append("===== UNCAUGHT EXCEPTION =====\n");
                                    sb.append(stackTrace(e)).append("\n");
                                    sb.append("===== RECENT LOG (tail) =====\n");
                                    List<Entry> tail = recentEntries(256, TRACE, null);
                                    for (Entry en : tail) sb.append(en).append("\n");
                                    byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
                                    synchronized (FILE_LOCK) {
                                        try {
                                            append(new File(dir, "crash.log"), bytes);
                                        } catch (Throwable ignored) {}
                                    }
                                }
                            } catch (Throwable ignored) {}
                            if (prev != null) {
                                try { prev.uncaughtException(t, e); } catch (Throwable ignored) {}
                            }
                        }
                    });
        } catch (Throwable ignored) {}
    }

    // --------------------------------------------------------------- logging

    public static void t(String msg) { log(TRACE, "app", msg, null); }
    public static void t(String tag, String msg) { log(TRACE, tag, msg, null); }
    public static void t(String tag, String msg, Throwable thr) { log(TRACE, tag, msg, thr); }

    public static void d(String msg) { log(DEBUG, "app", msg, null); }
    public static void d(String tag, String msg) { log(DEBUG, tag, msg, null); }
    public static void d(String tag, String msg, Throwable thr) { log(DEBUG, tag, msg, thr); }

    public static void i(String msg) { log(INFO, "app", msg, null); }
    public static void i(String tag, String msg) { log(INFO, tag, msg, null); }
    public static void i(String tag, String msg, Throwable thr) { log(INFO, tag, msg, thr); }

    public static void w(String msg) { log(WARN, "app", msg, null); }
    public static void w(String tag, String msg) { log(WARN, tag, msg, null); }
    public static void w(String tag, String msg, Throwable thr) { log(WARN, tag, msg, thr); }

    public static void e(String msg) { log(ERROR, "app", msg, null); }
    public static void e(String tag, String msg) { log(ERROR, tag, msg, null); }
    public static void e(String tag, String msg, Throwable thr) { log(ERROR, tag, msg, thr); }

    public static void f(String msg) { log(FATAL, "app", msg, null); }
    public static void f(String tag, String msg) { log(FATAL, tag, msg, null); }
    public static void f(String tag, String msg, Throwable thr) { log(FATAL, tag, msg, thr); }

    /** GameServer stdout/stderr pump — tagged separately so it is filterable. */
    public static void gs(String msg) { log(GAME, "game", msg, null); }
    public static void gs(String tag, String msg) { log(GAME, tag, msg, null); }

    /** Back-compat alias used by older call sites. */
    public static void game(String msg) { gs(msg); }

    private static void log(int level, String tag, String msg, Throwable thr) {
        if (tag == null || tag.isEmpty()) tag = "app";
        // GAME and FATAL always pass the threshold filter.
        if (level != GAME && level != FATAL && level < threshold) return;
        record(level, tag, msg, thr);
    }

    private static void record(int level, String tag, String msg, Throwable thr) {
        long now = System.currentTimeMillis();
        String threadName;
        try { threadName = Thread.currentThread().getName(); }
        catch (Throwable t) { threadName = "?"; }
        String caller = callerInfoEnabled ? caller() : "";
        String thrStr = thr == null ? null : stackTrace(thr);
        Entry entry = new Entry(now, level, tag, threadName, caller, msg, thrStr);

        // ring buffer
        synchronized (RING_LOCK) {
            if (RING.size() >= RING_CAPACITY) {
                RING.remove(0);
            }
            RING.add(entry);
        }

        // file write
        writeFile(entry);

        // console echo
        if (verboseConsole) {
            String line = "[" + (host ? "LocalAPI" : "LocalAPI") + "] " + entry.toString();
            if (level >= ERROR) {
                if (host) System.err.println(line);
                else {
                    try { android.util.Log.e("LocalAPI", entry.toString()); }
                    catch (Throwable ignore) { System.err.println(line); }
                }
            } else if (level == GAME) {
                if (host) System.out.println("[GS] " + msg);
                else {
                    try { android.util.Log.i("GS", msg); }
                    catch (Throwable ignore) { System.out.println("[GS] " + msg); }
                }
            } else {
                if (host) System.out.println(line);
                else {
                    try { android.util.Log.i("LocalAPI", entry.toString()); }
                    catch (Throwable ignore) { System.out.println(line); }
                }
            }
        }
    }

    // --------------------------------------------------------------- throttle

    /** Log at most once per {@code key} per {@code intervalMs}. */
    public static void throttled(int level, String tag, String key, long intervalMs,
                                String msg) {
        if (key == null) key = msg;
        long now = System.currentTimeMillis();
        Long last = THROTTLE_LAST.get(key);
        if (last != null && (now - last.longValue()) < intervalMs) return;
        THROTTLE_LAST.put(key, now);
        log(level, tag, msg, null);
    }

    public static void throttled(String key, long intervalMs, String msg) {
        throttled(INFO, "app", key, intervalMs, msg);
    }

    // --------------------------------------------------------------- timing

    public static long timeStart(String key) {
        long now = System.nanoTime();
        if (key != null) TIMERS.put(key, now);
        return now;
    }

    /** Returns elapsed ms since {@code startNanos}. */
    public static long timeEnd(String key, long startNanos, String msg) {
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        if (key != null) TIMERS.put(key, System.nanoTime());
        if (msg != null) {
            i("perf", msg + " took " + elapsedMs + "ms");
        }
        return elapsedMs;
    }

    public static Long timerLast(String key) {
        return TIMERS.get(key);
    }

    // --------------------------------------------------------------- counters

    public static void counterInc(String name) {
        counterAdd(name, 1);
    }

    public static void counterAdd(String name, long delta) {
        if (name == null) return;
        while (true) {
            Long cur = COUNTERS.get(name);
            long next = (cur == null ? 0L : cur.longValue()) + delta;
            if (COUNTERS.putIfAbsent(name, next) == null) break;
            if (COUNTERS.replace(name, cur, next)) break;
        }
    }

    public static long counterGet(String name) {
        Long v = COUNTERS.get(name);
        return v == null ? 0L : v.longValue();
    }

    public static Map<String, Long> countersSnapshot() {
        return new LinkedHashMap<String, Long>(COUNTERS);
    }

    public static void countersReset() {
        COUNTERS.clear();
    }

    // --------------------------------------------------------------- ring query

    public static List<Entry> recentEntries(int n, int minLevel, String tagFilter) {
        List<Entry> out = new ArrayList<Entry>();
        if (n <= 0) return out;
        synchronized (RING_LOCK) {
            int size = RING.size();
            int start = Math.max(0, size - n);
            for (int i = start; i < size; i++) {
                Entry e = RING.get(i);
                if (e.level < minLevel && e.level != GAME) {
                    // GAME channel is not subject to numeric threshold of others
                    if (minLevel != GAME) {
                        // allow level filter to apply to non-GAME; GAME passes if minLevel<=GAME
                    }
                }
                if (tagFilter != null && !tagFilter.isEmpty()
                        && !tagFilter.equals(e.tag)) continue;
                // numeric level filter (GAME has its own channel; treat as always-ish)
                if (minLevel >= 0 && minLevel <= FATAL && e.level != GAME
                        && e.level < minLevel) continue;
                out.add(e);
            }
        }
        return out;
    }

    public static List<Entry> recentEntries(int n) {
        return recentEntries(n, TRACE, null);
    }

    /** Export the last {@code n} entries as a single string. */
    public static String dumpRecent(int n) {
        StringBuilder sb = new StringBuilder();
        List<Entry> list = recentEntries(n, TRACE, null);
        for (Entry e : list) sb.append(e).append("\n");
        return sb.toString();
    }

    public static String dumpAll() {
        return dumpRecent(RING_CAPACITY);
    }

    public static int ringSize() {
        synchronized (RING_LOCK) { return RING.size(); }
    }

    public static void clearRing() {
        synchronized (RING_LOCK) { RING.clear(); }
    }

    // --------------------------------------------------------------- file io

    private static void writeFile(Entry entry) {
        File dir = logDir;
        if (dir == null) return;
        String stamp;
        try {
            stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(new Date(entry.ts));
        } catch (Throwable ignored) {
            stamp = String.valueOf(entry.ts);
        }
        StringBuilder line = new StringBuilder(stamp);
        line.append(" [").append(entry.levelName()).append("]");
        if (entry.tag != null && !entry.tag.isEmpty() && !"app".equals(entry.tag)) {
            line.append(" ").append(entry.tag);
        }
        line.append(" (").append(entry.thread == null ? "?" : entry.thread).append(")");
        if (entry.caller != null && !entry.caller.isEmpty()) {
            line.append(" ").append(entry.caller);
        }
        line.append(" ").append(entry.message == null ? "" : entry.message);
        if (entry.throwable != null && !entry.throwable.isEmpty()) {
            line.append("\n").append(entry.throwable);
        }
        line.append("\n");
        byte[] bytes = line.toString().getBytes(StandardCharsets.UTF_8);

        synchronized (FILE_LOCK) {
            try {
                append(new File(dir, "app.log"), bytes);
                if (entry.level >= WARN && entry.level != GAME) {
                    append(new File(dir, "error.log"), bytes);
                }
                if (entry.level == GAME || "game".equals(entry.tag)) {
                    append(new File(dir, "game.log"), bytes);
                }
                String m = entry.message == null ? "" : entry.message;
                if (m.startsWith("REQ ") || m.startsWith("RES ")
                        || m.startsWith("ASSET ") || m.startsWith("SKINICON ")
                        || m.startsWith("FILE ")) {
                    append(new File(dir, "network.log"), bytes);
                }
                if (m.startsWith("maps:") || m.startsWith("MAP_")
                        || m.startsWith("game-res ") || m.startsWith("dispatch ")
                        || m.startsWith("ASSET ") || m.startsWith("gs:")
                        || m.startsWith("monitor:")) {
                    append(new File(dir, "game.log"), bytes);
                }
                if (entry.level == TRACE || entry.level == DEBUG) {
                    append(new File(dir, "trace.log"), bytes);
                }
            } catch (Throwable ignored) {
                // Diagnostics must never crash or block normal app behavior.
            }
        }
    }

    private static void append(File file, byte[] bytes) throws Exception {
        if (file.exists() && file.length() + bytes.length > MAX_LOG_BYTES) {
            rotate(file);
        }
        boolean fresh = !file.exists() || file.length() == 0;
        FileOutputStream out = new FileOutputStream(file, true);
        try {
            if (fresh) {
                // Version header: each log file shows the build version and
                // whether it is the latest published build.
                out.write(Version.headerLine().getBytes(StandardCharsets.UTF_8));
            }
            out.write(bytes);
            out.flush();
        } finally {
            out.close();
        }
    }

    private static void rotate(File file) {
        try {
            File p1 = new File(file.getParentFile(), file.getName() + ".1");
            if (p1.exists()) p1.delete();
            if (file.exists()) file.renameTo(p1);
        } catch (Throwable ignored) {}
    }

    // --------------------------------------------------------------- helpers

    static String stackTrace(Throwable t) {
        if (t == null) return "null";
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    private static String caller() {
        try {
            StackTraceElement[] st = Thread.currentThread().getStackTrace();
            // 0 getStackTrace, 1 caller(), 2 record(), 3 log(), 4 public method (t/i/e/...), 5 actual caller
            if (st != null && st.length > 5) {
                StackTraceElement e = st[5];
                String cls = e.getClassName();
                int idx = cls.lastIndexOf('.');
                if (idx >= 0) cls = cls.substring(idx + 1);
                return cls + "." + e.getMethodName() + ":" + e.getLineNumber();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    // --------------------------------------------------------------- level names

    public static String levelName(int level) {
        return (level >= 0 && level < LEVEL_NAMES.length) ? LEVEL_NAMES[level] : "L" + level;
    }
}