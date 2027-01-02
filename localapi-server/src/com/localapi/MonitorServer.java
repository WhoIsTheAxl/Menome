package com.localapi;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

import org.json.JSONObject;

/**
 * Loopback stand-in for the production ROOM MONITOR service.
 */
public final class MonitorServer {
    public static final int PORT = 18081;

    private static final int G2R_CONNECT = 1;
    private static final int G2R_HEARTBEAT = 4;
    private static final int G2R_GAME_STATUS = 150;
    private static final int G2R_USER_IN = 151;
    private static final int G2R_USER_OUT = 152;
    private static final int R2G_CONNECT_REPLY = 2;
    private static final int R2G_USER_ATTR = 154;

    private static final Object LOCK = new Object();
    private static ServerSocket sListener;
    // Support multiple concurrent game-server connections. Sockets are only
    // registered once they send a real frame (probes that connect and close
    // immediately never enter sOuts), so monitor pushes are not poisoned by
    // sibling-process probe() connections.
    private static final java.util.Set<Socket> sGames = new java.util.HashSet<Socket>();
    private static final java.util.List<DataOutputStream> sOuts =
            new java.util.ArrayList<DataOutputStream>();
    private static final java.util.List<String> sPendingAttrs =
            new java.util.ArrayList<String>();
    private static Thread sAcceptThread;
    // Shared directory (in the app's files dir) used to pass user-attr payloads
    // between app processes. The HTTP-serving process and the monitor-owning
    // process may be different, so attrs are written here by any process and
    // drained by the process that owns the monitor connection.
    private static volatile java.io.File sSharedDir;

    private MonitorServer() {}

    public static boolean probe() {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(
                    java.net.InetAddress.getByName("127.0.0.1"), PORT), 250);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void setSharedDir(java.io.File dir) {
        if (dir == null) return;
        try { dir.mkdirs(); } catch (Throwable ignored) {}
        sSharedDir = dir;
        L.i("monitor: shared attr dir = " + dir.getAbsolutePath());
    }

    public static boolean start() {
        synchronized (LOCK) {
            if (sListener != null && !sListener.isClosed()) return true;
            if (probe()) {
                L.i("monitor: already serving on 127.0.0.1:" + PORT + " (sibling) — standing by");
                return false;
            }
            try {
                sListener = new ServerSocket();
                sListener.bind(new InetSocketAddress(
                        InetAddress.getByName("127.0.0.1"), PORT), 2);
                L.i("monitor: listening on 127.0.0.1:" + PORT);
            } catch (Throwable t) {
                L.e("monitor bind failed: " + t);
                sListener = null;
                return false;
            }
            Thread t = new Thread(() -> acceptLoop(), "LocalApiMonitor");
            t.setDaemon(true);
            t.start();
            sAcceptThread = t;
            // Drain shared attr files written by other app processes.
            Thread pt = new Thread(() -> {
                while (sListener != null && !sListener.isClosed()) {
                    try { drainPendingAttrFiles(); flushPendingAttrs(); } catch (Throwable ignored) {}
                    try { Thread.sleep(150); } catch (InterruptedException ie) { return; }
                }
            }, "LocalApiMonitorAttrs");
            pt.setDaemon(true);
            pt.start();
            return true;
        }
    }

    public static boolean isOwned() {
        synchronized (LOCK) {
            return sListener != null && !sListener.isClosed();
        }
    }

    public static boolean gameConnected() {
        synchronized (LOCK) {
            for (Socket s : sGames) {
                if (s != null && s.isConnected() && !s.isClosed()) return true;
            }
            return false;
        }
    }

    private static void acceptLoop() {
        while (sListener != null && !sListener.isClosed()) {
            try {
                Socket s = sListener.accept();
                L.i("monitor: game server connected from " + s.getRemoteSocketAddress());
                DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(
                        s.getOutputStream()));
                final Socket sock = s;
                final DataOutputStream sout = out;
                Thread r = new Thread(() -> readLoop(sock, sout), "LocalApiMonitorRead");
                r.setDaemon(true);
                r.start();
            } catch (Throwable t) {
                if (sListener == null || sListener.isClosed()) return;
                L.e("monitor accept failed: " + t);
                try { Thread.sleep(300); } catch (InterruptedException ignored) { return; }
            }
        }
    }

    private static void readLoop(Socket sock, DataOutputStream sout) {
        boolean registered = false;
        try {
            DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(
                    sock.getInputStream()));
            while (true) {
                int len = in.readInt();
                if (len < 4 || len > 8 * 1024 * 1024) throw new IOException("bad frame len " + len);
                int type = in.readInt();
                int payload = len - 4;
                byte[] data = new byte[Math.max(0, payload)];
                in.readFully(data);
                String json = payload > 0 ? new String(data, "UTF-8") : "";
                L.d("monitor", "frame in type=" + type + " len=" + len
                        + " payload=" + payload + " hex=" + hexPrefix(data, 48));
                if (!registered) {
                    synchronized (LOCK) {
                        sGames.add(sock);
                        if (!sOuts.contains(sout)) sOuts.add(sout);
                    }
                    registered = true;
                    L.i("monitor: game connection registered " + sock.getRemoteSocketAddress());
                    try { drainPendingAttrFiles(); flushPendingAttrs(); } catch (Throwable ignored) {}
                }
                onGameFrame(type, json);
            }
        } catch (Throwable t) {
            L.i("monitor: game connection closed (" + t + ")");
            if (registered) {
                boolean empty;
                synchronized (LOCK) {
                    sGames.remove(sock);
                    sOuts.remove(sout);
                    empty = sGames.isEmpty();
                }
                if (empty) GameServerManager.onMonitorClosed();
            }
            try { sock.close(); } catch (IOException ignored) {}
        }
    }

    private static void onGameFrame(int type, String json) {
        switch (type) {
            case G2R_CONNECT:
                L.i("monitor: G2R_CONNECT " + abbreviate(json));
                try {
                    org.json.JSONObject j = new org.json.JSONObject(json);
                    org.json.JSONObject cfg = j.optJSONObject("config");
                    int port = cfg == null ? 0 : cfg.optInt("port", 0);
                    if (port > 0) GameServerManager.onMonitorReady(port);
                } catch (Throwable ignored) {}
                send(R2G_CONNECT_REPLY, "{}");
                flushPendingAttrs();
                break;
            case G2R_HEARTBEAT:
                break;
            case G2R_GAME_STATUS:
            case G2R_USER_IN:
            case G2R_USER_OUT:
                L.i("monitor: g2r type=" + type + " " + abbreviate(json));
                break;
            default:
                L.i("monitor: g2r type=" + type + " " + abbreviate(json));
                break;
        }
        // Flush any queued attrs on every frame so a late push is delivered
        // even if the GameServer never sends another G2R_CONNECT.
        if (!sPendingAttrs.isEmpty()) flushPendingAttrs();
    }

    private static String hexPrefix(byte[] data, int max) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(data.length, max);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02x", data[i] & 0xff));
        }
        if (data.length > n) sb.append(" ...");
        return sb.toString();
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }

    private static void send(int type, String json) {
        java.util.List<DataOutputStream> outs;
        synchronized (LOCK) {
            outs = new java.util.ArrayList<DataOutputStream>(sOuts);
        }
        if (outs.isEmpty()) {
            L.e("monitor: cannot send type " + type + " — no game connection");
            return;
        }
        byte[] payload;
        try { payload = json.getBytes("UTF-8"); }
        catch (Throwable t) { L.e("monitor send encode failed: " + t); return; }
        java.util.List<DataOutputStream> dead = new java.util.ArrayList<DataOutputStream>();
        for (DataOutputStream out : outs) {
            try {
                synchronized (LOCK) {
                    out.writeInt(payload.length + 4);
                    out.writeInt(type);
                    out.write(payload);
                    out.flush();
                }
            } catch (Throwable t) {
                L.e("monitor send type " + type + " failed: " + t);
                dead.add(out);
            }
        }
        if (!dead.isEmpty()) {
            synchronized (LOCK) { sOuts.removeAll(dead); }
        }
        L.d("monitor", "frame out type=" + type + " payload=" + payload.length
                + " hex=" + hexPrefix(payload, 48));
    }

    private static void flushPendingAttrs() {
        java.util.List<DataOutputStream> outs;
        synchronized (LOCK) {
            if (sPendingAttrs.isEmpty()) return;
            outs = new java.util.ArrayList<DataOutputStream>(sOuts);
        }
        if (outs.isEmpty()) return;
        synchronized (LOCK) {
            java.util.List<String> copy = new java.util.ArrayList<String>(sPendingAttrs);
            sPendingAttrs.clear();
            for (String payload : copy) {
                boolean ok = true;
                java.util.List<DataOutputStream> dead = new java.util.ArrayList<DataOutputStream>();
                for (DataOutputStream out : outs) {
                    try {
                        byte[] p = payload.getBytes("UTF-8");
                        out.writeInt(p.length + 4);
                        out.writeInt(R2G_USER_ATTR);
                        out.write(p);
                        out.flush();
                    } catch (Throwable t) {
                        L.e("monitor flushPendingAttrs failed: " + t);
                        ok = false;
                        dead.add(out);
                    }
                }
                if (!dead.isEmpty()) sOuts.removeAll(dead);
                if (ok) L.i("monitor: flushed queued user attr");
                else { sPendingAttrs.add(payload); break; }
            }
        }
    }

    private static long sAttrSeq = 0;

    private static String readTextFile(java.io.File f) throws IOException {
        byte[] buf = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        int n = 0;
        try {
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r < 0) break;
                n += r;
            }
        } finally { in.close(); }
        return new String(buf, 0, n, "UTF-8");
    }

    private static boolean sendAttrPayload(String payload) {
        java.util.List<DataOutputStream> outs;
        synchronized (LOCK) {
            outs = new java.util.ArrayList<DataOutputStream>(sOuts);
        }
        if (outs.isEmpty()) return false;
        boolean ok = false;
        java.util.List<DataOutputStream> dead = new java.util.ArrayList<DataOutputStream>();
        byte[] p;
        try { p = payload.getBytes("UTF-8"); } catch (Throwable t) { return false; }
        for (DataOutputStream out : outs) {
            try {
                synchronized (LOCK) {
                    out.writeInt(p.length + 4);
                    out.writeInt(R2G_USER_ATTR);
                    out.write(p);
                    out.flush();
                }
                ok = true;
            } catch (Throwable t) {
                L.e("monitor send attr failed: " + t);
                dead.add(out);
            }
        }
        if (!dead.isEmpty()) {
            synchronized (LOCK) { sOuts.removeAll(dead); }
        }
        return ok;
    }

    private static void drainPendingAttrFiles() {
        java.io.File dir = sSharedDir;
        if (dir == null || !dir.isDirectory()) return;
        java.io.File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;
        java.util.Arrays.sort(files, new java.util.Comparator<java.io.File>() {
            @Override public int compare(java.io.File a, java.io.File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        for (java.io.File f : files) {
            String name = f.getName();
            if (!name.startsWith("attr-") || !name.endsWith(".json")) continue;
            String payload;
            try { payload = readTextFile(f); } catch (Throwable t) { continue; }
            if (payload == null || payload.isEmpty()) { f.delete(); continue; }
            if (!sendAttrPayload(payload)) return; // no live connection; keep for later
            f.delete();
            L.i("monitor: pushed user attr from shared file " + name);
        }
    }

    public static void pushUserAttr(long uid, String requestId, int sex,
                                    String name, int vip, String country) {
        try {
            JSONObject o = new JSONObject();
            o.put("reqId", requestId == null ? "" : requestId);
            o.put("id", uid);
            o.put("clz", 1);
            o.put("team", 0);
            o.put("rid", 1);
            o.put("sex", sex == 0 ? 1 : sex);
            o.put("vip", vip);
            if (name != null && !name.isEmpty()) o.put("name", name);
            if (country != null && !country.isEmpty()) o.put("country", country);
            JSONObject skin = new JSONObject();
            skin.put("skin_color", "255-225-195-255");
            o.put("skin", skin);
            final String payload = o.toString();
            java.util.List<DataOutputStream> outs;
            synchronized (LOCK) {
                outs = new java.util.ArrayList<DataOutputStream>(sOuts);
            }
            boolean delivered = false;
            java.util.List<DataOutputStream> dead = new java.util.ArrayList<DataOutputStream>();
            if (!outs.isEmpty()) {
                for (DataOutputStream out : outs) {
                    try {
                        byte[] p = payload.getBytes("UTF-8");
                        synchronized (LOCK) {
                            out.writeInt(p.length + 4);
                            out.writeInt(R2G_USER_ATTR);
                            out.write(p);
                            out.flush();
                        }
                        delivered = true;
                    } catch (Throwable t) {
                        L.e("monitor pushUserAttr send failed: " + t);
                        dead.add(out);
                    }
                }
            }
            if (!dead.isEmpty()) {
                synchronized (LOCK) { sOuts.removeAll(dead); }
            }
            if (delivered) {
                L.i("monitor: pushed user attr uid=" + uid + " reqId=" + requestId);
            } else {
                java.io.File dir = sSharedDir;
                if (dir != null) {
                    try {
                        dir.mkdirs();
                        String fileName = "attr-" + String.format("%013d", System.currentTimeMillis())
                                + "-" + (sAttrSeq++) + ".json";
                        java.io.File tmp = new java.io.File(dir, fileName + ".tmp");
                        java.io.File dst = new java.io.File(dir, fileName);
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                        fo.write(payload.getBytes("UTF-8"));
                        fo.close();
                        if (!tmp.renameTo(dst)) {
                            java.io.FileOutputStream fo2 = new java.io.FileOutputStream(dst);
                            fo2.write(payload.getBytes("UTF-8"));
                            fo2.close();
                            tmp.delete();
                        }
                        L.i("monitor: queueing user attr uid=" + uid + " reqId=" + requestId
                                + " to shared dir (monitor owned by another process)");
                        return;
                    } catch (Throwable t) {
                        L.e("monitor: shared attr write failed: " + t);
                    }
                }
                L.i("monitor: queueing user attr uid=" + uid + " reqId=" + requestId
                        + " (no live game connection)");
                synchronized (LOCK) { sPendingAttrs.add(payload); }
                Thread rt = new Thread(() -> {
                    for (int i = 0; i < 60; i++) {
                        try { Thread.sleep(500); } catch (InterruptedException ie) { return; }
                        boolean hasConn = false;
                        synchronized (LOCK) { hasConn = !sOuts.isEmpty(); }
                        if (!hasConn) continue;
                        flushPendingAttrs();
                        boolean empty;
                        synchronized (LOCK) { empty = sPendingAttrs.isEmpty(); }
                        if (empty) return;
                    }
                }, "LocalApiMonitorRetry");
                rt.setDaemon(true);
                rt.start();
            }
        } catch (Throwable t) {
            L.e("monitor pushUserAttr failed: " + t);
        }
    }
}
