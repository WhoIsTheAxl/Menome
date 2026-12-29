package com.localapi;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Build version marker for Menome.
 *
 * The build pipeline stamps assets/localapi/version.txt with the build version
 * (v0.0.1, v0.0.2, ...). Every log file gets a header with this version and
 * whether it is the latest published build. The latest version is read from
 * the "latest" release asset version.txt.
 */
public final class Version {
    public static final String LATEST_VERSION_URL =
            AssetHosts.ORIGIN + "/releases/download/latest/version.txt";

    private static volatile String sVersion = "0.0.0-dev";
    private static volatile String sLatest = "";
    private static volatile boolean sChecked = false;

    private Version() {}

    /** Read the version stamped into the APK assets. Safe to call once at boot. */
    public static void load(Context context) {
        try {
            InputStream in = context.getAssets().open("localapi/version.txt");
            byte[] buf = new byte[128];
            int n = in.read(buf);
            in.close();
            if (n > 0) {
                String v = normalize(new String(buf, 0, n, "UTF-8"));
                if (!v.isEmpty()) sVersion = v;
            }
        } catch (Throwable t) {
            try {
                android.content.pm.PackageInfo pi = context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0);
                if (pi.versionName != null && !pi.versionName.isEmpty()) {
                    sVersion = normalize(pi.versionName);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static String normalize(String v) {
        if (v == null) return "";
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1).trim();
        return v;
    }

    /** Version with the leading "v", for example "v0.0.1". */
    public static String current() {
        return "v" + sVersion;
    }

    public static String currentNumber() {
        return sVersion;
    }

    /** Latest published version with the leading "v", or "unknown". */
    public static String latest() {
        return sLatest.isEmpty() ? "unknown" : "v" + sLatest;
    }

    public static boolean isChecked() {
        return sChecked;
    }

    public static boolean isLatest() {
        return !sLatest.isEmpty() && compare(sVersion, sLatest) >= 0;
    }

    /** Short human-readable status line. */
    public static String statusText() {
        if (sLatest.isEmpty()) return "latest build: unknown";
        if (compare(sVersion, sLatest) >= 0) return "this is the latest build";
        return "newer build available: v" + sLatest;
    }

    /** Header line written at the top of each log file. */
    public static String headerLine() {
        return "# Menome " + current() + " (" + statusText() + ")\n";
    }

    /** Fetch the latest published version in the background and log the result. */
    public static void checkLatestAsync() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(LATEST_VERSION_URL).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setInstanceFollowRedirects(true);
                    InputStream in = c.getInputStream();
                    byte[] buf = new byte[128];
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String v = normalize(new String(buf, 0, n, "UTF-8"));
                        if (!v.isEmpty()) sLatest = v;
                    }
                } catch (Throwable ignored) {
                    // Offline or release asset missing: keep "unknown".
                }
                sChecked = true;
                L.i("version", "version " + current() + " — " + statusText()
                        + " (latest " + latest() + ")");
                writeVersionFile();
            }
        }, "LocalApiVersion");
        t.setDaemon(true);
        t.start();
    }

    private static void writeVersionFile() {
        try {
            File dir = L.getLogDir();
            if (dir == null) return;
            dir.mkdirs();
            String text = "version=" + current() + "\n"
                    + "latest=" + latest() + "\n"
                    + "status=" + statusText() + "\n";
            FileOutputStream out = new FileOutputStream(new File(dir, "menome-version.txt"));
            out.write(text.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {}
    }

    /** Compare dotted numeric versions. Missing parts count as 0. */
    static int compare(String a, String b) {
        String[] pa = a.split("[^0-9]+");
        String[] pb = b.split("[^0-9]+");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int x = i < pa.length ? parseInt(pa[i]) : 0;
            int y = i < pb.length ? parseInt(pb[i]) : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return 0; }
    }
}
