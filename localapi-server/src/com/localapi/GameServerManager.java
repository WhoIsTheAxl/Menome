package com.localapi;

import android.content.Context;
import android.os.Environment;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.zip.GZIPInputStream;

import org.json.JSONObject;

/**
 * Stages and runs the on-device GameServer (arm64 C++ binary, engine 10068).
 *
 * Layout on the device:
 *   filesDir/gameserver-bundle/          — runtime bundle (tar.gz from the
 *                                          localapi-assets release): resource.cfg,
 *                                          engineVersion.json, ScriptSetting.csv,
 *                                          GameSetting/, Setting/, recipe/, bt/,
 *                                          scripts/BedWar/ (merged plugin tree),
 *                                          maps/g1008/m1008_2/
 *   nativeLibraryDir/libbox64.so        — box64 translator, packaged as jniLibs
 *                                          so it lands in an executable app dir
 *   filesDir/gameserver-bundle/GameServer — x86_64 GameServer binary (from APK
 *                                          asset and/or runtime bundle)
 *   /storage/emulated/<runtime-id>/SandBoxOL/BlockMan/config/  — the client's own
 *                                          config dir (client.log lives here);
 *                                          the GameServer's logdir is set there
 *                                          too, so the engine writes server.log
 *                                          right next to it. The storage id is
 *                                          resolved at RUNTIME (never hardcoded).
 *
 * The server reads its RoomGameConfig from ./serverConfig.json in its CWD
 * (dev/server/src/main.cpp: argc==1 -> getTestRGConfig("serverConfig.json")).
 */
public final class GameServerManager {
    /** RakNet listen port the engine will be pointed at via Dispatch.gaddr. */
    public static final int GAME_PORT = 31108;

    private static final String BUNDLE_DIR = "gameserver-bundle";
    /** Native-library (arm64) name box64 is shipped under so PackageManager
     *  extracts it into nativeLibraryDir (an executable app dir). */
    private static final String BOX64_NATIVE_NAME = "libbox64.so";
    /** arm64 wrapper executable (dlopen's libbox64.so and calls box64_main).
     *  Shipped as a native lib so PackageManager extracts it into
     *  nativeLibraryDir (an executable app dir). */
    private static final String WRAPPER_NATIVE_NAME = "libwrapper.so";
    /** x86_64 GameServer binary names we accept (in bundle dir or nativeLibraryDir). */
    private static final String[] GS_BINARY_NAMES = new String[]{
            "libgameserver.so", "GameServer", "gameserver", "GameServer-x86_64"};
    /** x86_64 glibc/runtime libs the GameServer ELF needs, shipped as APK
     *  assets under assets/gameserver/lib/ and extracted into the bundle dir
     *  so box64 can resolve them via BOX64_LD_LIBRARY_PATH. */
    private static final String[] GS_LIB_NAMES = new String[]{
            "libc.so.6", "libm.so.6", "libgcc_s.so.1", "libstdc++.so.6",
            "ld-linux-x86-64.so.2", "libnoatexit.so"};
    private static final String STAGE_VERSION_FILE = "stage-version";
    private static final String STAGE_VERSION = "g1008-b14"; // real ServerGame scripts + official m1046_2/m1008_2 maps with terrain (Loader.lua terrain path fix)
    private static final String ASSET_VERSION_FILE = "asset-version";

    private static final Object LOCK = new Object();
    private static Process sProcess;
    /** Script game the single GameServer is currently configured for:
     *  "g1046" (BedWars Hall, default) or "g1008" (BedWars match). */
    private static volatile String sTargetGame = "g1046";
    private static File sBundleDir;
    private static File sLogDir;
    private static boolean sAttempted;
    private static volatile Context sContext;
    // Dynarec is enabled (BOX64_DYNAREC=1). The box64 patches (AT_SECURE=0,
    // EH pool disabled via GLIBCXX_TUNABLES, TCB/multiple_threads copies,
    // socket syscall numbers, glibc TCB size) make the emulated GameServer's
    // C++ exception handling safe to JIT-compile. Interpreter mode was too
    // slow to answer the client's login within its 15 s timeout.
    private static volatile long sLaunchTimeMs;
    private static volatile long sExitTimeMs;
    private static volatile int sExitCode = 0;
    private static volatile boolean sExited = false;
    private static volatile boolean sDyingWithSignal = false;
    private static volatile String sExitReason = "not_started";
    private static volatile String sBox64Mode = "unknown"; // interpreter | dynarec | native
    // Box64 execution knobs. Read from an optional box64.env file (see
    // loadBox64Config) so they can be changed on the device without rebuilding.
    // BOX64_DYNAREC: "1" = JIT (fast, default), "0" = interpreter (slow but
    //   compatible fallback for SMC/JIT-heavy programs).
    private static volatile String sBox64Dynarec = "1";
    // BOX64_NODYNAREC: address range to keep in interpreter mode, e.g.
    //   "0x7f000000-0x7f100000". Empty = none.
    // Default excludes pthread_condattr_setpshared (and its internal helper at
    // +0x300) in the emulated libc: Box64's dynarec segfaults (SIGBUS) while
    // JIT-compiling the TLS canary load in that block. The user can override
    // this via box64.env.
    private static volatile String sBox64NodynaRec = "0x3f0409c4e0-0x3f0409cc80";
    // BOX64_DYNAREC_TEST: "1" compares interpreter and Dynarec results
    //   instruction by instruction (very slow, debugging only).
    private static volatile String sBox64DynarecTest = "0";
    // True if the config file explicitly set BOX64_DYNAREC (user choice);
    // in that case auto-fallback is disabled so the choice is respected.
    private static volatile boolean sDynarecUserForced = false;
    // True once we have fallen back from Dynarec to interpreter after a crash.
    private static volatile boolean sDynarecFallbackUsed = false;
    // True while a deliberate stop (target switch / bind retry) is in progress;
    // suppresses the automatic relaunch after an exit.
    private static volatile boolean sStopping = false;
    // True while an automatic relaunch is already scheduled.
    private static volatile boolean sRestartScheduled = false;
    // True once the GameServer's RakNet UDP socket is bound on 127.0.0.1:31108.
    // Under Box64 this can take 25 s or more (longer on slow phones), while
    // the client only retries a game connection for ~20 s.
    private static volatile boolean sListening = false;
    private static volatile long sListeningMs = 0;
    // Port the GameServer was launched on. 31108 is the default, but if it
    // is already in use by another process on the phone, the next free UDP
    // port is used instead; dispatch and the readiness checks follow it.
    private static volatile int sGamePort = GAME_PORT;
    private static volatile boolean sPortChosen = false;
    // Set when the monitor connection reports G2R_CONNECT (server runtime is
    // up and listening). Mirrored to the gs-ready file so sibling app
    // processes see it too.
    private static volatile int sMonitorPort = 0;
    private static volatile File sGsStdout;
    private static volatile int sBindRetries = 0;
    // Ports where the GameServer's own bind failed (EADDRINUSE). Retries skip
    // them instead of picking the same busy port again.
    private static final java.util.Set<Integer> sBusyPorts =
            java.util.Collections.synchronizedSet(new java.util.HashSet<Integer>());
    private static final java.util.Random sRandom = new java.util.Random();
    private static int sProbeLogs = 0;
    private static volatile boolean sProcUdpLogged = false;

    private GameServerManager() {}

    /** Release base — same release the map/dress packs ride. */
    private static final String RELEASE_BASE = AssetHosts.RELEASE_BASE;

    private static String releaseBase() {
        return RELEASE_BASE;
    }

    private static String bundleUrl() {
        return releaseBase() + "/gameserver-runtime-g1008.tar.gz";
    }

    /**
     * Stage the runtime bundle + fetch the server binary into the bundle dir.
     * Best effort: any failure leaves the previous stage intact and only means
     * "no gameplay server this boot" — the map-phase behavior is untouched.
     */
    public static void ensure(Context context) {
        // Never do network I/O on the main thread (Android throws
        // NetworkOnMainThreadException). Callers on the main thread must
        // defer to the background staging thread.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            L.i("gs: ensure skipped on main thread");
            return;
        }
        synchronized (LOCK) {
            if (sAttempted) return;
            sAttempted = true;
            try {
                File files = context.getFilesDir();
                sBundleDir = new File(files, BUNDLE_DIR);
                sBundleDir.mkdirs();
                // If the APK ships the x86_64 GameServer binary as an asset,
                // extract it into the bundle dir on first run so it is available
                // even before the runtime bundle download completes.
                extractAssetBinary(context);
                // Ship the x86_64 glibc libs the GameServer needs so box64 can
                // resolve them on Android (no system glibc there).
                extractAssetLibs(context);
                File marker = new File(sBundleDir, STAGE_VERSION_FILE);
                String expectedStage = STAGE_VERSION + "|" + appVersionTag(context);
                boolean needStage = !marker.exists()
                        || !expectedStage.equals(readText(marker));
                if (needStage) {
                    L.i("gs: staging runtime bundle ...");
                    File tar = download(bundleUrl(), "gameserver-runtime.tar.gz",
                            64 * 1024 * 1024);
                    untarGz(tar, sBundleDir);
                    writeText(marker, expectedStage);
                        L.i("gs: bundle staged at " + sBundleDir);
                }
            } catch (Throwable t) {
                sAttempted = false; // allow retry on a later (non-main) call
                L.e("gs: ensure failed: " + t);
            }
        }
    }

    /**
     * Point the single GameServer at the requested BedWars script game.
     * The hall (g1046) is the default at boot; a match dispatch asks for
     * g1008, which needs the server restarted with the match map config.
     */
    public static void prepareForGame(String scriptType) {
        String target = "g1008";
        String st = scriptType == null ? "" : scriptType.trim();
        if ("g1046".equals(st) || "1046".equals(st) || "Bedwars".equalsIgnoreCase(st)) {
            target = "g1046";
        }
        synchronized (LOCK) {
            boolean same = target.equals(sTargetGame);
            // Only a live GameServer counts as ready. A stale monitor socket
            // (the Java process stayed up after the server crashed) must not
            // block a relaunch, or every retry gets no server address.
            if (same && isAlive()) return;
            if (!same && isAlive()) {
                L.i("gs: switching server target " + sTargetGame + " -> " + target);
                sStopping = true;
                Process p = sProcess;
                try {
                    int op = (int) pid();
                    if (op > 0) android.os.Process.sendSignal(op, 9);
                } catch (Throwable ignored) {}
                try { if (p != null && p.isAlive()) p.destroy(); } catch (Throwable ignored) {}
                long until = System.currentTimeMillis() + 3000;
                try {
                    while (p != null && p.isAlive() && System.currentTimeMillis() < until) {
                        Thread.sleep(100);
                    }
                } catch (InterruptedException ignored) {}
                try { Thread.sleep(700); } catch (InterruptedException ignored) {}
                sStopping = false;
            }
            sTargetGame = target;
            if (sContext != null) startIfPossible(sContext);
        }
    }

    /** Launch the GameServer if the bundle + binary are ready. */
    public static void startIfPossible(Context context) {
        if (context != null) sContext = context;
        synchronized (LOCK) {
            try {
                sStopping = false;
                sRestartScheduled = false;
                if (isAlive()) return;
                File bin = findBinary(context);
                File box64 = findBox64(context);
                if (bin != null) chmod(bin);
                if (sBundleDir == null) {
                    sBundleDir = new File(context.getFilesDir(), BUNDLE_DIR);
                    sBundleDir.mkdirs();
                }
                try { extractAssetLibs(context); } catch (Throwable ignored) {}
                File cfg = new File(sBundleDir, "serverConfig.json");
                if (bin == null) {
                    L.i("gs: not started (binary=false)");
                    return;
                }
                // If another app process already owns the monitor/GameServer,
                // stand by instead of launching a duplicate. (Our own listener
                // makes probe() true too, so check ownership.)
                if (MonitorServer.probe() && !MonitorServer.isOwned()) {
                    L.i("gs: monitor already serving (sibling owns GameServer) — standing by");
                    return;
                }
                if (isAlive()) {
                    L.i("gs: GameServer already alive — standing by");
                    return;
                }
                // Both processes can pass the probe above before either binds
                // the monitor. Only the process that actually owns the monitor
                // may launch a GameServer; otherwise two GameServers race for
                // the same UDP port and one fails bind with EADDRINUSE.
                if (!MonitorServer.start()) {
                    L.i("gs: monitor owned by sibling process — standing by");
                    return;
                }
                sLogDir = resolveLogDir();
                if (sLogDir != null) sLogDir.mkdirs();
                GameServerHealth.init(sLogDir != null ? sLogDir : (context != null ? context.getFilesDir() : null));
                // Read optional on-device Box64 knobs (box64.env) before launch.
                loadBox64Config();
                // Old GameServer processes from an earlier run (app killed or
                // updated) can still hold the UDP port. Kill them before we
                // pick a port so the new GameServer can bind.
                killOrphanGameServers();
                sGamePort = chooseGamePort();
                sPortChosen = true;
                sMonitorPort = 0;
                writeText(new File(sBundleDir, "game-port"), String.valueOf(sGamePort));
                deleteQuietly(new File(sBundleDir, "gs-ready"));
                L.i("gs: selected UDP port " + sGamePort);
                writeServerConfig(cfg);
                // The runtime bundle has no engineVersion.json, so the server
                // uses its 10000 default and the client (engine 10068) rejects
                // the version check. Write the matching engine version.
                writeText(new File(sBundleDir, "engineVersion.json"),
                        "{\"engineVersion\":10068,\"useCmd\":\"false\",\"logLevel\":\"fatal\"}");
                // dev/server/src/main.cpp has two config paths: argc==1 opens
                // serverConfig.json and reads the capitalised production schema
                // (gameId/gameIp/serverPort/monitorAddr/mapID/...), while argc>1
                // parses argv[1] as JSON in the lowercase schema written above
                // (ip/port/logdir/scriptdir/mapdir/id/mapid/name/monitoraddr) —
                // and only that path carries mapdir/logdir on non-Windows, where
                // Server.cpp has no fallback. So pass the JSON itself as argv[1].
                String cfgJson = readText(cfg);
                if (cfgJson.isEmpty()) {
                    L.e("gs: serverConfig.json unreadable — not starting");
                    return;
                }
                // The GameServer is an x86_64 ELF. On arm64 devices it cannot
                // run directly, so we launch it through the bundled box64
                // translator when present. On an x86_64 host (or if a native
                // arm64 binary is shipped) box64 is absent and we exec the
                // binary directly.
                File wrapper = findWrapper(context);
                java.util.List<String> cmd = new java.util.ArrayList<String>();
                if (wrapper != null && box64 != null) {
                    cmd.add(wrapper.getAbsolutePath());
                    cmd.add(box64.getAbsolutePath());
                    L.i("gs: using wrapper " + wrapper.getAbsolutePath() + " -> box64 " + box64.getAbsolutePath());
                } else if (box64 != null) {
                    cmd.add(box64.getAbsolutePath());
                    L.i("gs: using box64 translator " + box64.getAbsolutePath());
                }
                cmd.add(bin.getAbsolutePath());
                cmd.add(cfgJson);
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(sBundleDir);          // CWD: resource.cfg lives here
                pb.redirectErrorStream(true);
                // Point box64 at the bundled x86_64 glibc libs (extracted from
                // the APK) so it can resolve the GameServer's NEEDED libs on
                // Android, where no system glibc exists.
                if (sBundleDir != null) {
                    String lp = sBundleDir.getAbsolutePath();
                    // Only box64's guest loader should search the bundle dir.
                    // The app process inherits LD_LIBRARY_PATH with the bundle
                    // dir, which contains x86_64 GameServer libs; bionic would
                    // then resolve arm64 box64 dependencies against those files
                    // and crash before main(). Override it with system paths.
                    pb.environment().put("BOX64_LD_LIBRARY_PATH", lp);
                    pb.environment().put("LD_LIBRARY_PATH", "/system/lib64:/vendor/lib64");
                    String unbufPath = null;
                    try {
                        java.io.File uf = new java.io.File(context.getApplicationInfo().nativeLibraryDir, "libunbuf.so");
                        L.i("gs: nativeLibraryDir=" + context.getApplicationInfo().nativeLibraryDir);
                        L.i("gs: libunbuf.so exists=" + uf.exists() + " path=" + uf.getAbsolutePath() + " size=" + (uf.exists() ? uf.length() : -1));
                        if (uf.exists()) unbufPath = uf.getAbsolutePath();
                    } catch (Throwable t) { L.e("gs: unbuf probe failed: " + t); }
                    pb.environment().put("LD_PRELOAD", unbufPath == null ? "" : unbufPath);
                    L.i("gs: LD_PRELOAD=" + (unbufPath == null ? "" : unbufPath));
                    // Preload a no-op __cxa_thread_atexit_impl so the emulated
                    // glibc's thread-local destructors do not recurse inside
                    // box64 and crash with SIGSEGV. Use BOX64_LD_PRELOAD (not
                    // host LD_PRELOAD) so box64 preloads it into the GUEST.
                    java.io.File noatexit = new java.io.File(sBundleDir, "libnoatexit.so");
                    if (noatexit.exists()) {
                        pb.environment().put("BOX64_LD_PRELOAD", noatexit.getAbsolutePath());
                    }
                }
                // The box64 build here is Android-native (bionic) and by
                // default WRAPS glibc libs onto the Android (bionic) native
                // ones, which lack glibc internals (__libc_start_main,
                // __ctype_b_loc, ...) and crash the glibc GameServer. Force
                // the bundled x86_64 glibc libs to be EMULATED instead.
                pb.environment().put("BOX64_EMULATED_LIBS",
                        "libc.so.6:libm.so.6:libgcc_s.so.1:libstdc++.so.6:ld-linux-x86-64.so.2");
                pb.environment().put("BOX64_LOG", "0");
                pb.environment().put("BOX64_ROLLING_LOG", "16");
                pb.environment().put("BOX64_HOST_SYSCALL_LOG",
                        (sLogDir == null ? "" : sLogDir.getAbsolutePath()) + "/host-syscall.log");
                pb.environment().put("BOX64_SHOWSEGV", "1");
                pb.environment().put("BOX64_SHOWBT", "1");
                pb.environment().put("BOX64_NOSIGSEGV", "1");
                pb.environment().put("BOX64_NOBANNER", "0");
                pb.environment().put("BOX64_DLSYM_ERROR", "1");
                // Prevent any system box64 rc file from overriding our env (e.g.
                // BOX64_TRACE_FILE) on Redroid.
                pb.environment().put("BOX64_ENVFILE", "/dev/null");
                // Dynarec mode: the box64 patches (AT_SECURE=0, EH pool
                // disabled, TCB/multiple_threads copies, socket syscall
                // numbers) make the emulated GameServer's C++ exception
                // handling safe to JIT-compile. Interpreter mode was too slow
                // to answer the client's login within its 15 s timeout, so run
                // with the dynarec enabled. libstdc++.so.6's emergency EH pool
                // stays disabled (plain malloc path) via the tunable below.
                pb.environment().put("GLIBCXX_TUNABLES", "glibcxx.eh_pool.obj_count=0");
                // glibc 2.34+ registers the rseq (restartable sequences) syscall
                // at startup/thread creation. Android 10's (EMUI 10.1) seccomp
                // filter does not allow rseq and kills the process with SIGSYS
                // (exit 159). Disable rseq registration so glibc never calls it.
                pb.environment().put("GLIBC_TUNABLES", "glibc.pthread.rseq=0");
                // Box64 execution mode knobs (configurable via box64.env or
                // auto-fallback after a Dynarec crash).
                pb.environment().put("BOX64_DYNAREC", sBox64Dynarec);
                if (!sBox64NodynaRec.isEmpty()) {
                    pb.environment().put("BOX64_NODYNAREC", sBox64NodynaRec);
                }
                if ("1".equals(sBox64DynarecTest)) {
                    pb.environment().put("BOX64_DYNAREC_TEST", "1");
                }
                pb.environment().put("BOX64_SHOWSEGV", "1");
                pb.environment().put("BOX64_SHOWBT", "1");
                pb.environment().put("BOX64_NOSIGSEGV", "1");
                // box64 reads CNTFRQ_EL0 at startup. ARM translators without
                // that register (Redroid's x86_64 native bridge) raise SIGILL
                // on it; the patched box64 then uses its software timer.
                pb.environment().put("BOX64_SKIP_CNTFRQ", "1");
                // Redroid's /proc/cpuinfo may lack the fields box64 parses for
                // the CPU name (NULL cpuname -> strstr(NULL) SIGSEGV before any
                // log is written). Feed cached sysinfo to skip that parsing.
                pb.environment().put("BOX64_SYSINFO_CACHED", "1");
                pb.environment().put("BOX64_SYSINFO_NCPU", "1");
                pb.environment().put("BOX64_SYSINFO_CPUNAME", "Unknown CPU");
                pb.environment().put("BOX64_SYSINFO_FREQUENCY", "1000000000");
                // Reset per-launch lifecycle state.
                sExited = false;
                sDyingWithSignal = false;
                sExitCode = 0;
                sExitReason = "running";
                sExitTimeMs = 0;
                sListening = false;
                sListeningMs = 0;
                sBox64Mode = (box64 != null)
                        ? ("1".equals(sBox64Dynarec) ? "dynarec" : "interpreter")
                        : "native";
                sLaunchTimeMs = System.currentTimeMillis();
                GameServerHealth.onLaunch();
                // Capture the child's stdout/stderr directly into gs-stdout.log.
                // Java opens the file (it has permission to external storage),
                // and the OS redirects the child's fd 1/2 to that file, so
                // box64's raw write() trace survives even when a pipe would
                // not carry it. redirectErrorStream merges stderr into it.
                if (sLogDir != null) {
                    try { sLogDir.mkdirs(); } catch (Throwable ignored) {}
                    File outFile = new File(sLogDir, "gs-stdout.log");
                    sGsStdout = outFile;
                    // Truncate and write the version header first, then append
                    // the child output so the header stays at the top.
                    writeText(outFile, Version.headerLine());
                    pb.redirectOutput(java.lang.ProcessBuilder.Redirect.appendTo(outFile));
                } else {
                    sGsStdout = null;
                }
                pb.redirectErrorStream(true);
                sProcess = pb.start();
                final Process p = sProcess;
                // Process lifecycle monitor: capture exit code + tail for diagnostics.
                final Process proc = sProcess;
                Thread mon = new Thread(() -> {
                    try {
                        int code = proc.waitFor();
                        long now = System.currentTimeMillis();
                        sExitCode = code;
                        sExitTimeMs = now;
                        sExited = true;
                        long runtimeMs = (sLaunchTimeMs > 0) ? (now - sLaunchTimeMs) : 0;
                        // Classify the exit by signal. Timing (early vs late) is
                        // already exposed via runtimeMs, so no separate suffix
                        // is needed.
                        String reason;
                        if (code == 0) {
                            reason = "normal";
                        } else if (code == 159) {
                            reason = "sigsys";
                        } else if (code == 139) {
                            reason = "sigsegv";
                        } else if (code == 134) {
                            reason = "sigabrt";
                        } else if (code == 137) {
                            reason = "sigkill";
                        } else if (code == 135) {
                            reason = "sigbus";
                        } else {
                            reason = "exit_" + code;
                        }
                        sExitReason = reason;
                        try { GameServerHealth.onExit(code, reason, runtimeMs); } catch (Throwable ignored) {}
                        boolean willFallback = false;
                        // Auto-fallback: if a Dynarec launch crashes early, retry
                        // once in interpreter mode (BOX64_DYNAREC=0). This is the
                        // compatibility fallback the Box64 docs recommend when a
                        // Dynarec-only bug (SMC, instruction discrepancy, JIT
                        // program) is suspected. Skipped when the user explicitly
                        // chose a mode via box64.env, or after one fallback.
                        try {
                            // Signal exits: 128+4 SIGILL, 128+6 SIGABRT,
                            // 128+7 SIGBUS, 128+8 SIGFPE, 128+11 SIGSEGV.
                            boolean crashExit = (code == 132 || code == 134 || code == 135
                                    || code == 136 || code == 139);
                            if (crashExit && runtimeMs < 120000L
                                    && "dynarec".equals(sBox64Mode)
                                    && !sDynarecUserForced
                                    && !sDynarecFallbackUsed) {
                                willFallback = true;
                                sDynarecFallbackUsed = true;
                                sBox64Dynarec = "0";
                                L.e("gs", "gs: Dynarec crashed (code=" + code
                                        + " runtimeMs=" + runtimeMs
                                        + ") — falling back to interpreter mode once");
                                final Context ctx = sContext;
                                if (ctx != null) {
                                    Thread fb = new Thread(() -> {
                                        try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
                                        if (isAlive()) return;
                                        // Do not launch a duplicate GameServer if another one is
                                        // already serving the monitor (e.g. a sibling process).
                                        boolean monitorServing = MonitorServer.isOwned()
                                                ? MonitorServer.gameConnected()
                                                : MonitorServer.probe();
                                        if (monitorServing) {
                                            L.e("gs: interpreter fallback skipped — monitor already serving");
                                            return;
                                        }
                                        try { startIfPossible(ctx); } catch (Throwable t) {
                                            L.e("gs: interpreter fallback launch failed: " + t);
                                        }
                                    }, "LocalApiGsFallback");
                                    fb.setDaemon(true);
                                    fb.start();
                                }
                            }
                        } catch (Throwable ignored) {}
                        // Any other exit (interpreter crash, normal stop not
                        // requested by us) relaunches the server automatically
                        // so the next join does not hit a dead GameServer.
                        if (!willFallback) scheduleRestart();
                        // Copy the exit facts next to the other logs the user
                        // can reach without adb, so a failure on a phone is
                        // visible from the config folder.
                        try {
                            if (sLogDir != null) {
                                writeText(new File(sLogDir, "gs-exit.log"),
                                        Version.headerLine()
                                        + "version=" + Version.current() + "\n"
                                        + "code=" + code + " reason=" + reason
                                        + " runtimeMs=" + runtimeMs
                                        + " listening=" + sListening
                                        + " listeningMs=" + sListeningMs
                                        + " mode=" + sBox64Mode + "\n");
                            }
                        } catch (Throwable ignored) {}
                        L.gs("gs: process exited code=" + code
                                + " reason=" + reason
                                + " runtimeMs=" + runtimeMs
                                + " mode=" + sBox64Mode
                                + " (pid=" + pid() + ")");
                        L.counterInc("gs.exits");
                        sMonitorPort = 0;
                        if (sBundleDir != null) {
                            deleteQuietly(new File(sBundleDir, "gs-ready"));
                        }
                        if (code != 0) {
                            L.e("gs", "gs: abnormal exit code=" + code
                                    + " reason=" + reason);
                        }
                    } catch (Throwable t) {
                        sExitReason = "monitor_error";
                        sExited = true;
                        L.e("gs", "gs: process monitor failed: " + t);
                    }
                }, "LocalApiGsMonitor");
                mon.setDaemon(true);
                mon.start();
                startReadinessWatcher(sLaunchTimeMs);
                L.i("gs: launched pid=" + pid() + " logdir=" + sLogDir
                        + " port=" + sGamePort + " cmd=" + safeCmd(cmd)
                        + " cwd=" + (sBundleDir == null ? "?" : sBundleDir.getAbsolutePath()));
                L.counterInc("gs.launches");
            } catch (Throwable t) {
                L.e("gs: start failed: " + t);
            }
        }
    }

    public static boolean isAlive() {
        Process p = sProcess;
        if (p == null || !p.isAlive()) return false;
        if (sDyingWithSignal || sExited) return false;
        return true;
    }

    /** Box64 execution mode for the most recent launch: "interpreter",
     *  "dynarec", or "native" (no translator). */
    public static String box64Mode() {
        String m = sBox64Mode;
        return (m == null || m.isEmpty()) ? "unknown" : m;
    }

    /** Effective BOX64_DYNAREC value for the most recent launch ("1"/"0"). */
    public static String box64Dynarec() { return sBox64Dynarec; }
    /** Effective BOX64_NODYNAREC value (address range) or empty. */
    public static String box64NodynaRec() { return sBox64NodynaRec; }
    /** Effective BOX64_DYNAREC_TEST value ("1"/"0"). */
    public static String box64DynarecTest() { return sBox64DynarecTest; }
    /** Directory where gs-stdout.log / gs-exit.log / server.log live (may be null). */
    public static File logDir() { return sLogDir; }
    /** True if an auto-fallback from Dynarec to interpreter has happened. */
    public static boolean dynarecFallbackUsed() { return sDynarecFallbackUsed; }

    /** True once the GameServer process has exited. */
    public static boolean hasExited() {
        return sExited || sDyingWithSignal;
    }

    /** Exit code of the most recent GameServer run (0 while running/not started). */
    public static int exitCode() {
        return sExitCode;
    }

    /** Classified exit reason: "running", "normal", "sigsegv",
     *  "sigabrt", "sigkill", "sigbus", "exit_<code>", or
     *  "not_started"/"monitor_error". (Timing is in runtimeMs.) */
    public static String exitReason() {
        String r = sExitReason;
        return (r == null || r.isEmpty()) ? "unknown" : r;
    }

    public static long launchTimeMs() { return sLaunchTimeMs; }
    public static long exitTimeMs() { return sExitTimeMs; }
    public static long runtimeMs() {
        if (sLaunchTimeMs <= 0) return 0;
        long end = sExited ? sExitTimeMs : System.currentTimeMillis();
        return Math.max(0, end - sLaunchTimeMs);
    }

    /** Dispatch.gaddr target while the gameplay server runs. */
    public static String gameAddr() {
        int rp = readyPort();
        if (rp > 0) return "127.0.0.1:" + rp;
        if (isAlive()) return "127.0.0.1:" + activePort();
        // (isListening() alone does not prove our app owns the socket if the
        // process exited, so the alive/probe checks stay authoritative.)
        // Another app process may own the monitor and GameServer (this one
        // stood by in startIfPossible). The game port is the same loopback
        // address, so dispatch must not fall back to the HTTP API port.
        if (MonitorServer.probe()) return "127.0.0.1:" + activePort();
        return null;
    }

    /** Called by the monitor when G2R_CONNECT arrives: the runtime is up and
     *  its RakNet listener is ready on this port. The GameServer sends this
     *  frame during init(), BEFORE ServerNetwork::host() binds the RakNet UDP
     *  socket, so we must not trust it as "listening" until the port is
     *  actually bound (verified via /proc/net/udp + a bind probe). Otherwise
     *  dispatch returns an address whose UDP socket is not open yet and the
     *  client's RakNet connection attempt fails.
     */
    public static void onMonitorReady(int port) {
        if (port <= 1024 || port >= 65536) return;
        // Already verified for this port: nothing to do.
        if (sListening && sMonitorPort == port) return;
        sMonitorPort = port;
        sGamePort = port;
        sPortChosen = true;
        File bd = bundleDir();
        if (bd != null) {
            try {
                writeText(new File(bd, "game-port"), String.valueOf(port));
            } catch (Throwable ignored) {}
        }
        // Verify the RakNet UDP socket is actually bound before advertising
        // readiness. Poll in a background thread so we do not block the
        // monitor read loop.
        final int fPort = port;
        final long launchMs = sLaunchTimeMs;
        Thread v = new Thread(() -> {
            long deadline = System.currentTimeMillis() + 30000L;
            while (System.currentTimeMillis() < deadline) {
                // G2R_CONNECT is sent during Server::init(), before the
                // RakNet UDP socket is bound. Treat the port as bound only
                // when Box64 reports a successful bind ("bind done result=0")
                // or the kernel bind probe fails (port actually in use).
                if (bindStateFromStdout() == 1) break;
                if (udpPortInUse(fPort) || !probePortFree(fPort)) break;
                try { Thread.sleep(250); } catch (InterruptedException ie) { return; }
            }
            // Mark ready (best effort even if verification timed out, so a
            // phone where /proc is unreadable still gets a chance to play).
            if (sMonitorPort != fPort) return; // superseded by a newer port
            sListening = true;
            if (sListeningMs <= 0 && launchMs > 0) {
                sListeningMs = Math.max(1, System.currentTimeMillis() - launchMs);
            }
            File bdir = bundleDir();
            if (bdir != null) {
                try { writeText(new File(bdir, "gs-ready"), String.valueOf(fPort)); } catch (Throwable ignored) {}
            }
            L.gs("gs: verified listening on 127.0.0.1:" + fPort
                    + " (verified after " + sListeningMs + " ms)");
            L.counterInc("gs.listening");
            showReadyToast();
        }, "LocalApiGsPortVerify");
        v.setDaemon(true);
        v.start();
    }

    public static void onMonitorClosed() {
        sMonitorPort = 0;
        sListening = false;
        File bd = bundleDir();
        if (bd != null) deleteQuietly(new File(bd, "gs-ready"));
    }

    private static File bundleDir() {
        if (sBundleDir != null) return sBundleDir;
        if (sContext != null) {
            sBundleDir = new File(sContext.getFilesDir(), BUNDLE_DIR);
            return sBundleDir;
        }
        return null;
    }

    /** Port from the gs-ready marker, or -1 if the server is not ready. */
    private static int readyPort() {
        // Only trust the monitor port once the RakNet UDP socket has been
        // verified as bound (see onMonitorReady). Otherwise dispatch would
        // return an address before the listener exists.
        if (sListening && sMonitorPort > 0) return sMonitorPort;
        File bd = bundleDir();
        if (bd == null) return -1;
        File f = new File(bd, "gs-ready");
        if (!f.exists()) return -1;
        try {
            int p = Integer.parseInt(readText(f).trim());
            if (p > 1024 && p < 65536) return p;
        } catch (Throwable ignored) {}
        return -1;
    }

    private static void deleteQuietly(File f) {
        try { if (f != null && f.exists()) f.delete(); } catch (Throwable ignored) {}
    }

    /** Pick the first free loopback UDP port at or above GAME_PORT. */
    private static int chooseGamePort() {
        for (int p = GAME_PORT; p < GAME_PORT + 50; p++) {
            if (sBusyPorts.contains(p)) {
                L.i("gs: port " + p + " skipped (previous bind failed)");
                continue;
            }
            // Authoritative check: the kernel's own UDP socket table.
            if (udpPortInUse(p)) {
                L.i("gs: port " + p + " skipped (kernel UDP table: "
                        + udpHolderInfo(p) + ")");
                continue;
            }
            if (probePortFree(p)) return p;
        }
        // The bind probe fails for every port on some phones (EADDRINUSE even
        // on a port nothing holds), so it cannot prove a port busy. Do not
        // fall back to 31108: an orphan GameServer from an earlier run can
        // still hold it and the new server then dies with a bind error. A
        // random high port is safe — no other app binds in that range, and an
        // earlier run used a different random port.
        int p = randomHighPort();
        L.e("gs", "gs: UDP port probe failed on all " + 50
                + " ports — using random high port " + p);
        return p;
    }

    /** True when a throw-away socket can bind port p. Some phones reject the
     *  explicit 127.0.0.1 bind with EADDRINUSE even for a free port, so the
     *  wildcard address is tried before the port is called busy. */
    private static boolean probePortFree(int p) {
        String loop = bindProbeError(p, "127.0.0.1");
        if (loop == null) return true;
        String any = bindProbeError(p, null);
        if (any == null) return true;
        if (sProbeLogs < 3) {
            sProbeLogs++;
            L.i("gs: port " + p + " probe failed: loopback " + loop
                    + "; wildcard " + any);
        }
        return false;
    }

    /** Bind a temporary UDP socket without SO_REUSEADDR (Android defaults it
     *  on, which makes a busy port look free). Null means the bind worked. */
    private static String bindProbeError(int p, String host) {
        java.net.DatagramSocket ds = null;
        try {
            ds = new java.net.DatagramSocket(null);
            ds.setReuseAddress(false);
            java.net.InetSocketAddress addr = (host == null)
                    ? new java.net.InetSocketAddress(p)
                    : new java.net.InetSocketAddress(
                            java.net.InetAddress.getByName(host), p);
            ds.bind(addr);
            return null;
        } catch (Throwable t) {
            return String.valueOf(t);
        } finally {
            if (ds != null) try { ds.close(); } catch (Throwable ignored) {}
        }
    }

    /** Random UDP port in 40000..59999 that is not known busy. */
    private static int randomHighPort() {
        for (int i = 0; i < 32; i++) {
            int p = 40000 + sRandom.nextInt(20000);
            if (sBusyPorts.contains(p) || udpPortInUse(p)) continue;
            return p;
        }
        for (int p = 40000; p < 60000; p++) {
            if (!sBusyPorts.contains(p) && !udpPortInUse(p)) return p;
        }
        return 40000 + sRandom.nextInt(20000);
    }

    /** Kill GameServer / wrapper / box64 processes that this app does not own.
     *  Only called when no sibling monitor owns the GameServer, so any match is
     *  a leftover from an earlier run holding the old UDP port. */
    private static void killOrphanGameServers() {
        int self;
        try { self = android.os.Process.myPid(); } catch (Throwable t) { return; }
        File proc = new File("/proc");
        File[] entries = proc.listFiles();
        if (entries == null) return;
        int killed = 0;
        for (File e : entries) {
            String name = e.getName();
            if (!isDigits(name)) continue;
            int pid;
            try { pid = Integer.parseInt(name); } catch (Throwable t) { continue; }
            if (pid == self) continue;
            String cmd = readProcCmdline(pid);
            String comm = readProcComm(pid);
            // box64 forks a child process after it loads the guest, so a live
            // GameServer's /proc cmdline is "GameServer {json}" with no
            // bundle path in it. Match that form too, or an orphan holding
            // the UDP port is never found. /proc/<pid>/comm keeps the name
            // set by box64 (prctl PR_SET_NAME).
            boolean match = "GameServer".equals(comm)
                    || cmd.contains("gameserver-bundle/GameServer")
                    || (cmd.contains("libbox64.so") && cmd.contains("gameserver-bundle"))
                    || (cmd.contains("GameServer") && cmd.contains("\"monitoraddr\""));
            if (!match) continue;
            L.i("gs: killing orphan GameServer pid=" + pid);
            try {
                android.os.Process.sendSignal(pid, android.os.Process.SIGNAL_KILL);
                killed++;
            } catch (Throwable t) {
                try {
                    Runtime.getRuntime().exec(new String[]{"kill", "-9", String.valueOf(pid)}).waitFor();
                    killed++;
                } catch (Throwable ignored) {}
            }
        }
        if (killed > 0) {
            try { Thread.sleep(400); } catch (InterruptedException ignored) {}
            L.i("gs: killed " + killed + " orphan GameServer process(es)");
        }
    }

    private static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /** True while /proc/<pid> still exists. */
    private static boolean processAlive(long pid) {
        return pid > 0 && new File("/proc/" + pid).exists();
    }

    private static String readProcComm(int pid) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream("/proc/" + pid + "/comm");
            byte[] buf = new byte[64];
            int n = in.read(buf);
            if (n <= 0) return "";
            return new String(buf, 0, n, "UTF-8").trim();
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    /** Raw /proc/net/udp line(s) that hold this port, or "none". */
    private static String udpHolderInfo(int port) {
        String a = procUdpLine("/proc/net/udp", port);
        String b = procUdpLine("/proc/net/udp6", port);
        if (a == null && b == null) return "none";
        return (a == null ? "" : a) + (b == null ? "" : (a == null ? "" : " | ") + b);
    }

    private static String procUdpLine(String path, int port) {
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.FileReader(path));
            if (r.readLine() == null) return null;
            String hex = String.format("%04X", port);
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 2) continue;
                int idx = p[1].lastIndexOf(':');
                if (idx > 0 && p[1].substring(idx + 1).equalsIgnoreCase(hex)) {
                    return line.trim();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static String readProcCmdline(int pid) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream("/proc/" + pid + "/cmdline");
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            if (n <= 0) return "";
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++) {
                char c = (char) (buf[i] & 0xff);
                sb.append(c == 0 ? ' ' : c);
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    /** True if any kernel UDP socket (IPv4 or IPv6) is bound to this port. */
    private static boolean udpPortInUse(int port) {
        return procUdpHasPort("/proc/net/udp", port)
                || procUdpHasPort("/proc/net/udp6", port);
    }

    private static boolean procUdpHasPort(String path, int port) {
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.FileReader(path));
            if (r.readLine() == null) return false; // header
            String hex = String.format("%04X", port);
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 2) continue;
                int idx = p[1].lastIndexOf(':');
                if (idx > 0 && p[1].substring(idx + 1).equalsIgnoreCase(hex)) return true;
            }
        } catch (Throwable t) {
            // /proc/net/udp unavailable: fall back to the bind probe. Say so
            // once — "holders: none" otherwise hides a read error.
            if (!sProcUdpLogged) {
                sProcUdpLogged = true;
                L.i("gs: " + path + " unreadable (" + t + ") — bind probe only");
            }
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) {}
        }
        return false;
    }

    /** Bind result reported by box64's debug log in gs-stdout.log:
     *  1 = bound, -1 = failed, 0 = not seen yet. */
    private static int bindStateFromStdout() {
        File f = sGsStdout;
        if (f == null || !f.exists()) return 0;
        try {
            long len = Math.min(f.length(), 262144L);
            byte[] b = new byte[(int) len];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = 0;
            try {
                int r;
                while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            } finally { in.close(); }
            String s = new String(b, 0, n, "UTF-8");
            if (s.contains("bind done result=0")) return 1;
            if (s.contains("bind done result=-1")) return -1;
        } catch (Throwable ignored) {}
        return 0;
    }

    /** The port the GameServer listens on (shared across app processes via
     *  the game-port file in the bundle dir). */
    private static int activePort() {
        // Always trust the shared game-port file: a sibling app process may
        // have restarted the GameServer on a new port, and this process's
        // cached sGamePort would then point at the dead old port.
        try {
            File bd = bundleDir();
            if (bd != null) {
                File f = new File(bd, "game-port");
                if (f.exists()) {
                    int p = Integer.parseInt(readText(f).trim());
                    if (p > 1024 && p < 65536) {
                        sGamePort = p;
                        sPortChosen = true;
                        return p;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return sPortChosen ? sGamePort : GAME_PORT;
    }

    /**
     * True once the GameServer owns its loopback UDP port (the RakNet
     * listener on 127.0.0.1:31108). A live process is not enough: during the
     * slow Box64 interpreter start the client would only fail its ~20 s
     * connection retry window.
     */
    public static boolean isListening() {
        if (sListening) return true;
        if (readyPort() > 0) return true;
        // The GameServer's own bind result is authoritative. The old bind
        // probe gave a false "ready" when another process held the port.
        int bs = bindStateFromStdout();
        if (bs == 1) return true;
        if (bs == -1) return false;
        if (!"native".equals(sBox64Mode)) return false;
        // Native (no box64 debug log) fallback: bind probe.
        java.net.DatagramSocket ds = null;
        try {
            ds = new java.net.DatagramSocket(null);
            ds.setReuseAddress(false);
            ds.bind(new java.net.InetSocketAddress(
                    java.net.InetAddress.getByName("127.0.0.1"), activePort()));
            return false;
        } catch (java.net.BindException be) {
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (ds != null) try { ds.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Read optional Box64 knobs from a small config file on the device so the
     * execution mode can be changed (Dynarec vs interpreter, NODYNAREC range,
     * DYNAREC_TEST) without rebuilding the APK. The file is searched in the
     * log dir (user-reachable) and the bundle dir; the first one found wins.
     * Format: one KEY=VALUE per line; blank lines and lines starting with '#'
     * are ignored. Recognised keys: BOX64_DYNAREC, BOX64_NODYNAREC,
     * BOX64_DYNAREC_TEST. A missing file leaves the built-in defaults.
     */
    private static void loadBox64Config() {
        java.io.File[] candidates = new java.io.File[]{
                (sLogDir == null) ? null : new java.io.File(sLogDir, "box64.env"),
                (sBundleDir == null) ? null : new java.io.File(sBundleDir, "box64.env")};
        for (java.io.File f : candidates) {
            if (f == null || !f.exists() || !f.canRead()) continue;
            try {
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.FileReader(f));
                String line;
                boolean touchedDynarec = false;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    String key = line.substring(0, eq).trim();
                    String val = line.substring(eq + 1).trim();
                    if ("BOX64_DYNAREC".equals(key)) {
                        if ("0".equals(val) || "1".equals(val)) {
                            sBox64Dynarec = val;
                            touchedDynarec = true;
                        }
                    } else if ("BOX64_NODYNAREC".equals(key)) {
                        sBox64NodynaRec = val;
                    } else if ("BOX64_DYNAREC_TEST".equals(key)) {
                        if ("0".equals(val) || "1".equals(val)) sBox64DynarecTest = val;
                    }
                }
                r.close();
                sDynarecUserForced = touchedDynarec;
                L.i("gs: loaded box64 config from " + f.getAbsolutePath()
                        + " dynarec=" + sBox64Dynarec
                        + " nodynaRec=" + (sBox64NodynaRec.isEmpty() ? "(none)" : sBox64NodynaRec)
                        + " test=" + sBox64DynarecTest
                        + " userForced=" + sDynarecUserForced);
                return;
            } catch (Throwable t) {
                L.e("gs: box64 config read failed: " + t);
            }
        }
        // No config file: defaults (dynarec on), not user-forced.
        sDynarecUserForced = false;
    }

    private static void startReadinessWatcher(final long launchMs) {
        Thread t = new Thread(() -> {
            while (!sExited && isAlive()) {
                if (bindStateFromStdout() == -1) {
                    final int busy = activePort();
                    sBusyPorts.add(busy);
                    L.e("gs", "gs: bind failed on UDP " + busy
                            + " (port busy) — killing GameServer; holders: "
                            + udpHolderInfo(busy));
                    Process p = sProcess;
                    if (p != null) {
                        try {
                            int op = (int) pid();
                            if (op > 0) android.os.Process.sendSignal(op, 9);
                        } catch (Throwable ignored) {}
                        try { if (p.isAlive()) p.destroy(); } catch (Throwable ignored) {}
                        long until = System.currentTimeMillis() + 2000;
                        while (p.isAlive() && System.currentTimeMillis() < until) {
                            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
                        }
                    }
                    if (sBindRetries < 3) {
                        sBindRetries++;
                        // Let box64 finish tearing down its guest threads. A
                        // launch during the teardown crashed in clone/futex
                        // ("The futex facility returned an unexpected error
                        // code") on a phone, so wait longer and skip the retry
                        // if the old process is still there.
                        try { Thread.sleep(2500); } catch (InterruptedException e) { return; }
                        if (isAlive() || pid() > 0 && processAlive(pid())) {
                            L.e("gs", "gs: retry skipped — previous GameServer still alive");
                            return;
                        }
                        final Context ctx = sContext;
                        if (ctx != null) {
                            L.i("gs: retry " + sBindRetries + "/3 after bind failure");
                            Thread r = new Thread(() -> { sStopping = false; startIfPossible(ctx); }, "LocalApiGsRetry");
                            r.setDaemon(true);
                            r.start();
                        }
                    }
                    return;
                }
                if (isListening() && isAlive()) {
                    long dt = System.currentTimeMillis() - launchMs;
                    if (!sListening) {
                        sListening = true;
                        sListeningMs = dt;
                        sBindRetries = 0;
                        sBusyPorts.clear();
                        L.gs("gs: listening on 127.0.0.1:" + activePort()
                                + " after " + dt + " ms");
                        L.counterInc("gs.listening");
                        showReadyToast();
                    }
                    return;
                }
                try { Thread.sleep(500); } catch (InterruptedException e) { return; }
            }
        }, "LocalApiGsReady");
        t.setDaemon(true);
        t.start();
    }

    private static void showReadyToast() {
        final Context ctx = sContext;
        if (ctx == null) return;
        try {
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.post(() -> {
                try {
                    BmToast.positive(ctx, "Game server ready. Tap the game to play.");
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    /** Time from launch to port listening (0 until the port is bound). */
    public static long listeningMs() { return sListeningMs; }

    /** Wait up to timeoutMs for the gameplay server to exist, then return
     *  its address (or null if it still is not started). The game client
     *  only retries a short time, so a dispatch that arrives during the
     *  bundle staging or Box64 startup must not get the HTTP port. When the
     *  process is alive, prefer the address only once the RakNet port is
     *  actually bound; if the wait ends first, fall back to the process
     *  address as before. */
    public static String awaitGameAddr(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        // Make sure a dead server is relaunched before we wait for its port.
        if (!isAlive() && sContext != null) {
            try { startIfPossible(sContext); } catch (Throwable ignored) {}
        }
        while (true) {
            int rp = readyPort();
            if (rp > 0) {
                sListening = true;
                return "127.0.0.1:" + rp;
            }
            if (isListening() && isAlive()) {
                sListening = true;
                return "127.0.0.1:" + activePort();
            }
            if (System.currentTimeMillis() >= deadline) {
                // Prefer the process address once launched (the client keeps
                // retrying RakNet for a while), never the HTTP API port.
                if (isAlive() || MonitorServer.probe()) {
                    return "127.0.0.1:" + activePort();
                }
                return gameAddr();
            }
            try { Thread.sleep(250); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return gameAddr();
            }
        }
    }

    /** Address to hand to the client even when the server is still booting.
     *  Uses the selected game UDP port (never the HTTP API port). */
    public static String dispatchGameAddr() {
        String a = gameAddr();
        if (a != null) return a;
        return "127.0.0.1:" + activePort();
    }

    /** Relaunch the GameServer after an unexpected exit (throttled). */
    private static void scheduleRestart() {
        if (sStopping || sRestartScheduled) return;
        final Context ctx = sContext;
        if (ctx == null) return;
        sRestartScheduled = true;
        Thread t = new Thread(() -> {
            try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            sRestartScheduled = false;
            if (sStopping || isAlive()) return;
            try {
                L.i("gs: restarting GameServer after exit");
                startIfPossible(ctx);
            } catch (Throwable e) {
                L.e("gs: auto-restart failed: " + e);
            }
        }, "LocalApiGsRestart");
        t.setDaemon(true);
        t.start();
    }

    /** Push this user's room attributes after a dispatch was served. */
    public static void notifyDispatch(long uid, String requestId, int sex,
                                      String name, int vip, String country) {
        // Always push (or queue) the user attributes. Queueing covers the case
        // where the monitor connection is not up yet (e.g. right after a
        // Dynarec->interpreter fallback); the monitor flushes the queue when
        // the GameServer (re)connects, and retries in the background. Do not
        // gate on isAlive(): the process reference can be stale after a
        // fallback, which previously dropped the attr and broke login.
        L.i("gs: notifyDispatch uid=" + uid + " reqId=" + requestId
                + " alive=" + isAlive());
        MonitorServer.pushUserAttr(uid, requestId, sex, name, vip, country);
    }

    // ------------------------------------------------------------------

    /**
     * The client writes client.log into SandBoxOL/BlockMan/config on the
     * FIRST emulated storage root. The <id> differs per device/profile, so it
     * is resolved from the OS at runtime — never hardcoded.
     */
    private static File resolveLogDir() {
        try {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null) {
                File dir = new File(new File(new File(ext, "SandBoxOL"), "BlockMan"), "config");
                if (dir.mkdirs() || dir.isDirectory()) {
                    if (dir.canWrite()) return dir;
                }
            }
        } catch (Throwable t) {
            L.e("gs: external storage resolve failed: " + t);
        }
        // Fallback: the app's own external files dir (same filesystem family,
        // still beside nothing — but keeps the server runnable on locked-down
        // storage). The user-visible placement rule prefers the SandBoxOL path
        // above and only lands here on permission failures.
        try {
            File[] outs = ContextCompatExternalFiles();
            if (outs != null) {
                for (File o : outs) {
                    if (o == null) continue;
                    File dir = new File(new File(o, "SandBoxOL"), "config");
                    if (dir.mkdirs() || dir.isDirectory()) return dir;
                }
            }
        } catch (Throwable ignored) {}
        File d = new File(String.valueOf(sBundleDir), "logs");
        d.mkdirs();
        return d;
    }

    private static File[] ContextCompatExternalFiles() {
        // no androidx dependency here: query through the environment
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null) {
            File alt = new File(ext, "Android/data/com.sandboxol.blockmango/files");
            File dir = new File(new File(alt, "SandBoxOL"), "config");
            if (dir.mkdirs() || dir.isDirectory()) return new File[]{alt};
        }
        return null;
    }

    /**
     * RoomGameConfig JSON — keys exactly as getRGConfigFromCmdline/getTestRGConfig
     * reads them (dev/server/src/main.cpp).
     */
    private static void writeServerConfig(File cfg) throws Exception {
        JSONObject o = new JSONObject();
        o.put("ip", "127.0.0.1");
        o.put("port", activePort());
        o.put("logdir", sLogDir.getAbsolutePath() + "/");
        o.put("scriptdir", new File(new File(sBundleDir, "scripts"), "BedWar")
                .getAbsolutePath());
        String target = sTargetGame;
        boolean hall = "g1046".equals(target);
        String mapId = hall ? "m1046_2" : "m1008_2";
        o.put("mapdir", new File(new File(new File(sBundleDir, "maps"), target),
                mapId).getAbsolutePath() + "/");
        o.put("id", target);
        o.put("mapid", mapId);
        o.put("name", "BedWar");
        o.put("gtype", target);
        o.put("monitoraddr", "127.0.0.1:" + MonitorServer.PORT);
        o.put("maxplayer", 8);
        o.put("isDebug", false);
        o.put("secret", "pq0194mxoqfh48L362G6R09T737E273X");
        o.put("isChina", false);
        o.put("heartbeatInterval", 5);
        // ServerGame Lua calls WebService:GetUserAttr at login; it GETs
        // ServerHttpHost (/user/api/v1/inner/user/details). Without a host
        // the request uses a relative URL and fails, which sends
        // emErrGetUserAttrFail to the client.
        String apiBase = Handlers.LOCAL_BASE_URL;
        o.put("userConf", "");
        o.put("propAddr", apiBase);
        o.put("rankAddr", apiBase);
        o.put("rewardAddr", apiBase);
        o.put("blockymodsUrl", apiBase);
        o.put("blockymodsRewardAddr", apiBase);
        o.put("blockmanUrl", apiBase);
        o.put("gameRankParams", "");
        o.put("isGameParty", false);
        o.put("private", false);
        o.put("maxWatch", 0);
        JSONObject db = new JSONObject();
        db.put("addr", ""); db.put("user", ""); db.put("password", "");
        db.put("dbname", "");
        o.put("dbconfig", db);
        JSONObject redis = new JSONObject();
        redis.put("ip", ""); redis.put("password", ""); redis.put("port", 0);
        o.put("redisConfig", redis);
        // DBManager loads player data through these hosts at login.
        o.put("gameDataServiceAddr", apiBase);
        o.put("gameDataServiceSecondAddr", apiBase);
        FileOutputStream out = new FileOutputStream(cfg);
        out.write(o.toString().getBytes("UTF-8"));
        out.close();
        L.i("gs: config written -> " + cfg);
    }

    /** Returns a cheap version token for the running APK (its versionCode) so
     *  the stage/asset markers invalidate when a new APK (with a new asset
     *  binary) is installed, without reading the 47 MB asset. */
    private static String appVersionTag(Context context) {
        try {
            android.content.pm.PackageInfo pi =
                    context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return "v" + pi.versionCode;
        } catch (Throwable t) {
            return "v0";
        }
    }

    private static void extractAssetBinary(Context context) {
        File dst = new File(sBundleDir, "GameServer");
        File marker = new File(sBundleDir, ASSET_VERSION_FILE);
        String tag = appVersionTag(context);
        // Skip reading the 47 MB asset entirely when the APK version (and thus
        // the asset) hasn't changed and the binary is already on disk.
        if (dst.exists() && dst.length() > 0 && marker.exists()
                && tag.equals(readText(marker))) {
            return;
        }
        File tmp = new File(sBundleDir, "GameServer.tmp");
        try {
            java.io.InputStream in = context.getAssets().open("gameserver/GameServer");
            java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close(); in.close();
            if (!dst.exists() || dst.length() != tmp.length()) {
                if (dst.exists()) dst.delete();
                tmp.renameTo(dst);
                chmod(dst);
                L.i("gs: extracted GameServer asset (" + dst.length() + " bytes)");
            } else {
                tmp.delete();
            }
            writeText(marker, tag);
                    } catch (Throwable t) {
            // Asset not shipped (older APK) — bundle download path still applies.
            try { tmp.delete(); } catch (Throwable ignored) {}
            L.i("gs: no GameServer asset to extract (" + t + ")");
        }
    }

    /** Extract the x86_64 glibc libs shipped under assets/gameserver/lib/ into
     *  the bundle dir so box64 can resolve them. Best-effort; missing libs
     *  only mean "GameServer won't start this boot". */
    private static void extractAssetLibs(Context context) {
        if (sBundleDir == null) return;
        sBundleDir.mkdirs();
        for (String name : GS_LIB_NAMES) {
            File dst = new File(sBundleDir, name);
            if (dst.exists() && dst.length() > 0) continue;
            File tmp = new File(sBundleDir, name + ".tmp");
            try {
                java.io.InputStream in = context.getAssets().open("gameserver/lib/" + name);
                java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close(); in.close();
                if (dst.exists()) dst.delete();
                tmp.renameTo(dst);
                chmod(dst);
                L.i("gs: extracted lib asset " + name + " (" + dst.length() + " bytes)");
            } catch (Throwable t) {
                try { tmp.delete(); } catch (Throwable ignored) {}
                L.i("gs: no lib asset " + name + " (" + t + ")");
            }
        }
    }

    private static File findBinary(Context context) {
        // 1) nativeLibraryDir (arm64 direct binary or any shipped name)
        try {
            String nd = context.getApplicationInfo().nativeLibraryDir;
            if (nd != null) {
                for (String name : GS_BINARY_NAMES) {
                    File f = new File(nd, name);
                    if (f.exists()) return f;
                }
            }
        } catch (Throwable t) {
            L.e("gs: nativeLibraryDir probe failed: " + t);
        }
        // 2) bundle dir
        if (sBundleDir != null) {
            for (String name : GS_BINARY_NAMES) {
                File f = new File(sBundleDir, name);
                if (f.exists()) return f;
            }
        }
        return null;
    }

    private static File findBox64(Context context) {
        // 1) nativeLibraryDir (shipped as libbox64.so)
        try {
            String nd = context.getApplicationInfo().nativeLibraryDir;
            if (nd != null) {
                File f = new File(nd, BOX64_NATIVE_NAME);
                if (f.exists()) {
                    try { chmod(f); } catch (Throwable ignored) {}
                    return f;
                }
            }
        } catch (Throwable t) {
            L.e("gs: box64 nativeLibraryDir probe failed: " + t);
        }
        // 2) bundle dir
        if (sBundleDir != null) {
            for (String name : new String[]{"box64", "libbox64.so", BOX64_NATIVE_NAME}) {
                File f = new File(sBundleDir, name);
                if (f.exists()) {
                    try { chmod(f); } catch (Throwable ignored) {}
                    return f;
                }
            }
        }
        return null;
    }

    private static File findWrapper(Context context) {
        try {
            String nd = context.getApplicationInfo().nativeLibraryDir;
            if (nd != null) {
                File f = new File(nd, WRAPPER_NATIVE_NAME);
                if (f.exists()) {
                    try { chmod(f); } catch (Throwable ignored) {}
                    return f;
                }
            }
        } catch (Throwable t) {
            L.e("gs: wrapper nativeLibraryDir probe failed: " + t);
        }
        if (sBundleDir != null) {
            File f = new File(sBundleDir, WRAPPER_NATIVE_NAME);
            if (f.exists()) {
                try { chmod(f); } catch (Throwable ignored) {}
                return f;
            }
        }
        return null;
    }

    private static void chmod(File f) {
        try {
            Runtime.getRuntime().exec(
                    new String[]{"chmod", "755", f.getAbsolutePath()})
                    .waitFor();
        } catch (Throwable ignored) {}
    }

    private static File download(String url, String name, long maxBytes) throws Exception {
        File dst = new File(String.valueOf(sBundleDir), name);
        File tmp = new File(String.valueOf(sBundleDir), name + ".tmp");
        sBundleDir.mkdirs();
        L.i("gs: downloading " + url);
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        InputStream in = new BufferedInputStream(c.getInputStream());
        OutputStream out = new FileOutputStream(tmp);
        long total = 0;
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) throw new Exception("download too large: " + url);
            out.write(buf, 0, n);
        }
        out.close();
        in.close();
        if (tmp.exists()) {
            if (!tmp.renameTo(dst)) {
                if (tmp.exists()) {
                    copy(tmp, dst);
                    tmp.delete();
                }
            }
        }
        L.i("gs: downloaded " + dst.getName() + " (" + dst.length() + " bytes)");
        return dst;
    }

    /**
     * Minimal ustar reader (same approach as MapAssets.extractPack): extracts
     * regular files + dirs, skips pax/long-link metadata headers. The bundle
     * is a sha-pinned release asset so this is sufficient.
     */
    private static void untarGz(File tarGz, File dstDir) throws Exception {
        dstDir.mkdirs();
        GZIPInputStream in = new GZIPInputStream(new BufferedInputStream(
                new FileInputStream(tarGz)), 65536);
        byte[] hdr = new byte[512];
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
                new File(dstDir, name).mkdirs();
                skipFully(in, size);
            } else if (type == '0' || type == 0) { // regular file
                File out = new File(dstDir, name);
                if (!out.getCanonicalPath().startsWith(dstDir.getCanonicalPath())) {
                    skipFully(in, ((size + 511) / 512) * 512);
                    continue; // tar path traversal guard
                }
                if (out.getParentFile() != null) out.getParentFile().mkdirs();
                FileOutputStream fos = new FileOutputStream(out);
                long left = size;
                byte[] buf = new byte[65536];
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new java.io.EOFException("truncated tar");
                    fos.write(buf, 0, n);
                    left -= n;
                }
                fos.close();
                long pad = (512 - (size % 512)) % 512;
                skipFully(in, pad);
            } else {
                skipFully(in, ((size + 511) / 512) * 512);
            }
        }
        in.close();
    }

    private static boolean readFully(InputStream in, byte[] b) throws Exception {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) return off > 0;
            off += n;
        }
        return true;
    }

    private static void skipFully(InputStream in, long n) throws Exception {
        while (n > 0) {
            long skipped = in.skip(n);
            if (skipped <= 0) {
                if (in.read() < 0) return;
                skipped = 1;
            }
            n -= skipped;
        }
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && end < b.length && b[end] != 0) end++;
        return new String(b, off, end - off).trim();
    }

    private static long octal(byte[] b, int off, int len) {
        long v = 0;
        boolean started = false;
        for (int i = off; i < off + len && i < b.length; i++) {
            byte c = b[i];
            if (c == ' ' || c == 0) {
                if (started) break;
                continue;
            }
            started = true;
            if (c >= '0' && c <= '7') v = (v << 3) + (c - '0');
            else break;
        }
        return v;
    }

    private static void copy(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.close();
        in.close();
    }

    private static String readText(File f) {
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 4096)];
            FileInputStream in = new FileInputStream(f);
            int n = in.read(b);
            in.close();
            return new String(b, 0, Math.max(0, n), "UTF-8").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeText(File f, String s) {
        try {
            f.getParentFile().mkdirs();
            FileOutputStream out = new FileOutputStream(f);
            out.write(s.getBytes("UTF-8"));
            out.close();
        } catch (Exception ignored) {}
    }

    /**
     * The BedWars bundle ships no PlayerLoginEvent handler, so the C++
     * GameServer never sends S2CPacketLoginResult (emSucc) and the client's
     * 15 s "checking user data" timer never resets. Inject a minimal handler
     * that sends the success result (and keeps the normal spawn flow).
     */
    private static void patchScriptMain() {
        // The runtime bundle now carries the real ServerGame scripts, whose
        // BaseListener handles PlayerLoginEvent (including the login result).
        // Appending a second handler would override it and break player spawn.
    }

    private static String safeCmd(java.util.List<String> cmd) {
        if (cmd == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cmd.size(); i++) {
            if (i > 0) sb.append(" ");
            String c = cmd.get(i);
            if (c == null) continue;
            if (c.length() > 80) c = c.substring(0, 80) + "...(" + (cmd.get(i).length()) + "b)";
            sb.append(c);
        }
        return sb.toString();
    }

    private static long pid() {
        try {
            java.lang.reflect.Field f = Process.class.getDeclaredField("pid");
            f.setAccessible(true);
            return f.getInt(sProcess);
        } catch (Throwable t) {
            return -1;
        }
    }
}
