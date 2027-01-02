package com.localapi;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Runtime control over the Blockman GO view tree.
 *
 * <p>Provides helpers to find, hide, show, remove and click views by id, plus
 * a small command runner used by the developer console. All methods are
 * best-effort and never throw.
 */
public final class UiControl {

    private UiControl() {}

    private static String runOnMainThread(final Activity activity, final String cmd) {
        final java.util.concurrent.atomic.AtomicReference<String> ref =
                new java.util.concurrent.atomic.AtomicReference<String>("dispatched");
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        try {
            new android.os.Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try { ref.set(UiControl.run(activity, cmd)); }
                    catch (Throwable t) { ref.set("error: " + t); }
                    finally { latch.countDown(); }
                }
            });
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable t) {
            return "dispatch failed: " + t;
        }
        String r = ref.get();
        return r == null ? "dispatched" : r;
    }

    public static int parseId(String s) {
        if (s == null) return View.NO_ID;
        s = s.trim();
        try {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return Integer.parseInt(s.substring(2), 16);
            }
            // Allow bare hex like 7f0901c1
            if (s.matches("[0-9a-fA-F]+") && s.length() > 6) {
                return Integer.parseInt(s, 16);
            }
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return View.NO_ID;
        }
    }

    public static View find(Activity activity, String idStr) {
        if (activity == null) return null;
        int id = parseId(idStr);
        if (id == View.NO_ID) return null;
        try { return activity.findViewById(id); } catch (Throwable ignored) { return null; }
    }

    public static View find(Activity activity, int id) {
        if (activity == null || id == View.NO_ID) return null;
        try { return activity.findViewById(id); } catch (Throwable ignored) { return null; }
    }

    public static String hide(Activity activity, String idStr) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try { v.setVisibility(View.GONE); return "hidden " + idStr; }
        catch (Throwable t) { return "hide failed: " + t; }
    }

    public static String show(Activity activity, String idStr) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try { v.setVisibility(View.VISIBLE); return "shown " + idStr; }
        catch (Throwable t) { return "show failed: " + t; }
    }

    public static String toggle(Activity activity, String idStr) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try {
            int nv = (v.getVisibility() == View.VISIBLE) ? View.GONE : View.VISIBLE;
            v.setVisibility(nv);
            return (nv == View.VISIBLE ? "shown " : "hidden ") + idStr;
        } catch (Throwable t) { return "toggle failed: " + t; }
    }

    public static String remove(Activity activity, String idStr) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try {
            ViewGroup parent = (ViewGroup) v.getParent();
            if (parent == null) return "no parent: " + idStr;
            parent.removeView(v);
            return "removed " + idStr;
        } catch (Throwable t) { return "remove failed: " + t; }
    }

    public static String click(Activity activity, String idStr) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try { v.performClick(); return "clicked " + idStr; }
        catch (Throwable t) { return "click failed: " + t; }
    }

    public static String text(Activity activity, String idStr, String newText) {
        View v = find(activity, idStr);
        if (v == null) return "view not found: " + idStr;
        try {
            if (v instanceof TextView) {
                ((TextView) v).setText(newText);
                return "text set on " + idStr;
            }
            return "not a TextView: " + idStr;
        } catch (Throwable t) { return "text failed: " + t; }
    }

    private static void dumpSubtree(View v, String indent, StringBuilder sb) {
        if (v == null) return;
        try {
            sb.append(indent).append(v.getClass().getSimpleName())
                    .append(" id=0x").append(Integer.toHexString(v.getId()))
                    .append(" vis=").append(v.getVisibility());
            if (v instanceof TextView) {
                try {
                    CharSequence t = ((TextView) v).getText();
                    if (t != null) sb.append(" text=\"").append(t).append("\"");
                } catch (Throwable ignored) {}
            }
            sb.append("\n");
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    dumpSubtree(g.getChildAt(i), indent + "  ", sb);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static volatile String sPending = null;

    /** Run a single command string and return a result message.
     *  Destructive commands (hide/remove/click) require confirmation. */
    public static String run(Activity activity, String cmd) {
        if (cmd == null) return "no command";
        cmd = cmd.trim();
        if (cmd.isEmpty()) return "no command";

        // Ensure execution on the main thread.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return runOnMainThread(activity, cmd);
        }

        String[] parts = cmd.split("\\s+", 3);
        String op = parts[0].toLowerCase();

        if (op.equals("yes")) {
            String p = sPending;
            sPending = null;
            if (p == null) return "nothing pending";
            return execute(activity, p);
        }
        if (op.equals("no")) {
            sPending = null;
            return "cancelled";
        }

        boolean destructive = op.equals("hide") || op.equals("remove")
                || op.equals("click");
        if (destructive) {
            sPending = cmd;
            return "Confirm '" + cmd + "'? Type 'yes' to run, 'no' to cancel.";
        }

        return execute(activity, cmd);
    }

    /** Execute a command without confirmation (internal). */
    private static String execute(Activity activity, String cmd) {
        if (cmd == null) return "no command";
        cmd = cmd.trim();
        if (cmd.isEmpty()) return "no command";
        String[] parts = cmd.split("\\s+", 3);
        String op = parts[0].toLowerCase();
        try {
            if (op.equals("help")) {
                return "commands: help, views, subtree <id>, log [n], clear, info, counters, " +
                        "toast <text>, find <id>, hide <id>, show <id>, toggle <id>, " +
                        "remove <id>, click <id>, text <id> <text>";
            }
            if (op.equals("views")) {
                DeveloperConsole.dumpViewTree(activity);
                return "view tree logged";
            }
            if (op.equals("log")) {
                int n = 50;
                if (parts.length > 1) {
                    try { n = Integer.parseInt(parts[1]); } catch (Throwable ignored) {}
                }
                return L.dumpRecent(n);
            }
            if (op.equals("clear")) {
                L.clearRing();
                return "ring cleared";
            }
            if (parts.length < 2) return "missing id (try 'help')";
            String idStr = parts[1];
            if (op.equals("hide")) return hide(activity, idStr);
            if (op.equals("show")) return show(activity, idStr);
            if (op.equals("toggle")) return toggle(activity, idStr);
            if (op.equals("remove")) return remove(activity, idStr);
            if (op.equals("click")) return click(activity, idStr);
            if (op.equals("text")) {
                String newText = (parts.length > 2) ? parts[2] : "";
                return text(activity, idStr, newText);
            }
            if (op.equals("info")) {
                StringBuilder sb = new StringBuilder();
                try { sb.append("package=").append(activity.getPackageName()).append("\n"); } catch (Throwable ignored) {}
                try { sb.append("sdk=").append(android.os.Build.VERSION.SDK_INT).append("\n"); } catch (Throwable ignored) {}
                try { sb.append("model=").append(android.os.Build.MODEL).append("\n"); } catch (Throwable ignored) {}
                try {
                    java.io.File d = L.getLogDir();
                    sb.append("logDir=").append(d == null ? "null" : d.getAbsolutePath()).append("\n");
                } catch (Throwable ignored) {}
                try { sb.append("freeMemMB=").append(Runtime.getRuntime().freeMemory() / (1024*1024)).append("\n"); } catch (Throwable ignored) {}
                try { sb.append("ringSize=").append(L.ringSize()).append("\n"); } catch (Throwable ignored) {}
                return sb.toString();
            }
            if (op.equals("counters")) {
                return L.countersSnapshot().toString();
            }
            if (op.equals("toast")) {
                String msg = (parts.length > 1) ? cmd.substring(op.length()).trim() : "";
                if (msg.isEmpty()) return "missing text";
                BmUI.toast(activity, msg, false);
                return "toasted";
            }
            if (op.equals("find")) {
                View v = find(activity, idStr);
                if (v == null) return "view not found: " + idStr;
                StringBuilder sb = new StringBuilder();
                sb.append(v.getClass().getName()).append("\n");
                sb.append("id=0x").append(Integer.toHexString(v.getId())).append("\n");
                sb.append("visibility=").append(v.getVisibility()).append("\n");
                sb.append("parent=").append(v.getParent() == null ? "null" : v.getParent().getClass().getName()).append("\n");
                if (v instanceof TextView) {
                    try { sb.append("text=").append(((TextView) v).getText()).append("\n"); } catch (Throwable ignored) {}
                }
                return sb.toString();
            }
            if (op.equals("subtree")) {
                View v = find(activity, idStr);
                if (v == null) return "view not found: " + idStr;
                StringBuilder sb = new StringBuilder();
                dumpSubtree(v, "", sb);
                String out = sb.toString();
                L.i("devconsole: subtree " + idStr + ":\n" + out);
                return out;
            }
            return "unknown command: " + op + " (try 'help')";
        } catch (Throwable t) {
            return "error: " + t;
        }
    }
}