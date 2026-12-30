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
 *
 * The real GameServer is spawned by the deployer and talks to a monitor over
 * TCP with a tiny framed-JSON protocol (framing: [i32 len][i32 type][json],
 * where len = 4 + payload size). Message ids (from dev/server/src/Network/
 * RoomClient.cpp):
 *
 *   G2R_CONNECT 1, G2R_DISCONNECT 3, G2R_HEARTBEAT 4, G2R_GAME_STATUS 150,
 *   G2R_USER_IN 151, G2R_USER_OUT 152, G2R_SYNC_USERS 155,
 *   G2R_USER_MANOR_SOLD 156, G2R_REPORT_FRAME_TIME 161
 *   R2G_CONNECT_REPLY 2, R2G_USER_ATTR 154, R2G_USER_MANOR_RELEASE 157,
 *   R2G_BROADCAST_MESSAGE 158, R2G_SELECTABLE_ACTION_INFO 159,
 *   R2G_KICK_USER_OUT 160
 *
 * Local lifecycle: the GameServer connects at boot and sends G2R_CONNECT;
 * we answer R2G_CONNECT_REPLY. When the client's engine asks the localapi
 * for a dispatch, the dispatch handler calls pushUserAttr(...) with the SAME
 * requestId the client received — that satisfies the login gate in
 * C2SInitPacketHandles (attrInfo.requestId == m_dispatchRequestId).
 */
public final class MonitorServer {
    public static final int PORT = 18081;

    // G2R (game server -> room/monitor)
    private static final int G2R_CONNECT = 1;
    private static final int G2R_HEARTBEAT = 4;
    private static final int G2R_GAME_STATUS = 150;
    private static final int G2R_USER_IN = 151;
    private static final int G2R_USER_OUT = 152;
    // R2G (room/monitor -> game server)
    private static final int R2G_CONNECT_REPLY = 2;
    private static final int R2G_USER_ATTR = 154;

    private static final Object LOCK = new Object();
    private static ServerSocket sListener;
    // Support multiple concurrent game-server connections so a new accept
    // does not clobber an existing one (which caused connection flapping and
    // lost user-attr pushes). Attrs are pushed to every connected game.
    private static final java.util.Set<Socket> sGames = new java.util.HashSet<Socket>();
    private static final java.util.List<DataOutputStream> sOuts =
            new java.util.ArrayList<DataOutputStream>();
    private static final java.util.List<String> sPendingAttrs =
            new java.util.ArrayList<String>();
    private static Thread sAcceptThread;
    private static Thread sReadThread;

    private MonitorServer() {}

    /** Probe whether a monitor is already serving on the loopback port. */
    public static boolean probe() {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(
                    java.net.InetAddress.getByName("127.0.0.1"), PORT), 250);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Bind + accept loop. Idempotent; failures are logged, never fatal.
     *  Returns true only if this process owns the monitor listener. */
    public static boolean start() {
        synchronized (LOCK) {
            if (sListener != null && !sListener.isClosed()) return true;
            if (probe()) {
                L.i("monitor: already serving on 127.0.0.1:" + PORT + " (sibling) — standing by");
                return false;
            }
            try {
                sListener = new ServerSocket();
                // Bind IPv4 explicitly: GameServer connects to 127.0.0.1:18081
                // (InetAddress.getLoopbackAddress() can return IPv6 ::1).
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
            return true;
        }
    }

    /** True if this process owns the monitor listener. */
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
                DataOutputStream out;
                synchronized (LOCK) {
                    sGames.add(s);
                    out = new DataOutputStream(new java.io.BufferedOutputStream(
                            s.getOutputStream()));
                    sOuts.add(out);
                }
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
                onGameFrame(type, json);
            }
        } catch (Throwable t) {
            L.i("monitor: game connection closed (" + t + ")");
            synchronized (LOCK) {
                sGames.remove(sock);
                sOuts.remove(sout);
            }
            try { sock.close(); } catch (IOException ignored) {}
        }
    }

    private static void onGameFrame(int type, String json) {
        switch (type) {
            case G2R_CONNECT:
                L.i("monitor: G2R_CONNECT " + abbreviate(json));
                send(R2G_CONNECT_REPLY, "{}");
                flushPendingAttrs();
                break;
            case G2R_HEARTBEAT:
                break; // steady state, too noisy to log
            case G2R_GAME_STATUS:
            case G2R_USER_IN:
            case G2R_USER_OUT:
                L.i("monitor: g2r type=" + type + " " + abbreviate(json));
                break;
            default:
                L.i("monitor: g2r type=" + type + " " + abbreviate(json));
                break;
        }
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
            }
        }
        L.d("monitor", "frame out type=" + type + " payload=" + payload.length
                + " hex=" + hexPrefix(payload, 48));
    }

    /** Flush any queued user-attr payloads to the current game connection. */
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
                    }
                }
                if (ok) L.i("monitor: flushed queued user attr");
                else { synchronized (LOCK) { sPendingAttrs.add(payload); } break; }
            }
        }
    }

    /**
     * Push the user attributes the game server needs before it accepts the
     * player's login (RoomClient::_parseUserAttr requires reqId/id/clz/team/
     * rid/sex/vip; skin is optional — the server falls back to defaults).
     */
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
            // skin: server-side defaults kick in for zero/absent parts; a
            // neutral skin_color avoids a fully transparent model.
            JSONObject skin = new JSONObject();
            skin.put("skin_color", "255-225-195-255");
            o.put("skin", skin);
            String payload = o.toString();
            java.util.List<DataOutputStream> outs;
            synchronized (LOCK) {
                outs = new java.util.ArrayList<DataOutputStream>(sOuts);
            }
            if (!outs.isEmpty()) {
                boolean ok = true;
                for (DataOutputStream out : outs) {
                    try {
                        byte[] p = payload.getBytes("UTF-8");
                        synchronized (LOCK) {
                            out.writeInt(p.length + 4);
                            out.writeInt(R2G_USER_ATTR);
                            out.write(p);
                            out.flush();
                        }
                    } catch (Throwable t) {
                        L.e("monitor pushUserAttr send failed: " + t);
                        ok = false;
                    }
                }
                if (ok) L.i("monitor: pushed user attr uid=" + uid + " reqId=" + requestId);
                else sPendingAttrs.add(payload);
            } else {
                L.i("monitor: queueing user attr uid=" + uid + " reqId=" + requestId
                        + " (no game connection yet)");
                synchronized (LOCK) { sPendingAttrs.add(payload); }
            }
        } catch (Throwable t) {
            L.e("monitor pushUserAttr failed: " + t);
        }
    }
}
