package com.localapi;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Collects the key diagnostic logs (gs-stdout.log, gs-exit.log, app.log,
 * server.log) into a single zip archive for easy sharing/debugging.
 */
public final class DiagnosticBundle {

    private static final String BUNDLE_NAME = "diagnostic-bundle.zip";

    private DiagnosticBundle() {}

    /** Create (or refresh) the bundle zip and return it. Returns null on failure. */
    public static File create() {
        File outDir = chooseDir();
        if (outDir == null) return null;
        try { outDir.mkdirs(); } catch (Throwable ignored) {}
        File out = new File(outDir, BUNDLE_NAME);
        List<File> sources = gather();
        try {
            FileOutputStream fos = new FileOutputStream(out);
            ZipOutputStream zos = new ZipOutputStream(fos);
            for (File src : sources) {
                if (src == null || !src.exists() || !src.isFile()) continue;
                try {
                    ZipEntry e = new ZipEntry(src.getName());
                    zos.putNextEntry(e);
                    FileInputStream in = new FileInputStream(src);
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                    in.close();
                    zos.closeEntry();
                } catch (Throwable t) {
                    L.w("bundle: skip " + src.getName() + ": " + t);
                }
            }
            zos.close();
            fos.close();
            L.i("bundle: created " + out.getAbsolutePath() + " (" + out.length() + " bytes)");
            return out;
        } catch (Throwable t) {
            L.e("bundle: create failed: " + t);
            return null;
        }
    }

    /** List the source files that would be included. */
    public static List<File> gather() {
        List<File> out = new ArrayList<File>();
        File gsDir = GameServerManager.logDir();
        if (gsDir != null) {
            out.add(new File(gsDir, "gs-stdout.log"));
            out.add(new File(gsDir, "gs-exit.log"));
            out.add(new File(gsDir, "server.log"));
        }
        File logDir = L.getLogDir();
        if (logDir != null) {
            out.add(new File(logDir, "app.log"));
        }
        return out;
    }

    /** JSON summary of the bundle (creates it if missing). */
    public static JSONObject info() {
        File f = create();
        JSONObject o = new JSONObject();
        o.put("code", f != null ? 1 : 0);
        if (f != null) {
            o.put("path", f.getAbsolutePath());
            o.put("size", f.length());
            JSONArray arr = new JSONArray();
            for (File src : gather()) {
                if (src.exists() && src.isFile()) arr.put(src.getName());
            }
            o.put("files", arr);
        } else {
            o.put("message", "bundle creation failed");
        }
        return o;
    }

    private static File chooseDir() {
        File d = L.getLogDir();
        if (d != null) return d.getParentFile();
        File gs = GameServerManager.logDir();
        if (gs != null) return gs;
        return null;
    }
}
