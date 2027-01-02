package com.localapi;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

/**
 * The loopback HTTP daemon. Binds 127.0.0.1 only. Routes every request
 * through RoutingTable (generated from the app's own Retrofit interfaces):
 * "H:<name>" entries run real state-backed handlers, everything else gets a
 * schema-true default ({"code":1,"data":[]} for list endpoints etc.) so the
 * Gson models never crash on a type mismatch.
 */
public class LocalHttpd extends NanoHTTPD {

    private static final String TAG_OK = "application/json";
    private final StateStore store;
    private boolean started;

    public LocalHttpd(int port, StateStore store) {
        super("127.0.0.1", port);
        this.store = store;
        // The icon route must work no matter which boot path built the store,
        // so point GameIcons at the store here too (idempotent).
        GameIcons.ensure(store);
    }

    @Override
    public void start(int timeout, boolean daemon) throws java.io.IOException {
        super.start(timeout, daemon);
        this.started = true;
    }

    @Override
    public void stop() {
        this.started = false;
        super.stop();
    }

    public boolean isUp() {
        return started;
    }

    @Override
    public Response serve(final IHTTPSession session) {
        final String verb = session.getMethod().name();
        final String uri = session.getUri();

        // LocalServer.probeServing() liveness probe — answer silently (no REQ/
        // RES/UNMAPPED log noise in the diagnostics, the probe runs every few
        // seconds from every non-holder app process).
        if ("GET".equals(verb) && "/localapi/diagnostics/maps".equals(uri)) {
            L.i("MAP_DIAG endpoint requested");
            return respond(MapAssets.diagnosticsJson(store));
        }
        // Diagnostics / logging endpoints (powerful observability).
        if ("GET".equals(verb) && uri != null && uri.startsWith("/localapi/diagnostics/")) {
            String sub = uri.substring("/localapi/diagnostics/".length());
            if (sub.startsWith("bundle")) {
                if (sub.endsWith(".zip") || sub.equals("bundle.zip")) {
                    File z = DiagnosticBundle.create();
                    if (z == null || !z.exists()) {
                        return respond("{\"code\":0,\"message\":\"bundle creation failed\"}");
                    }
                    try {
                        byte[] data = new byte[(int) z.length()];
                        java.io.FileInputStream in = new java.io.FileInputStream(z);
                        int off = 0;
                        while (off < data.length) {
                            int r = in.read(data, off, data.length - off);
                            if (r < 0) break;
                            off += r;
                        }
                        in.close();
                        ByteArrayInputStream bais = new ByteArrayInputStream(data);
                        Response r = newFixedLengthResponse(Response.Status.OK,
                                "application/zip", bais, data.length);
                        r.addHeader("Content-Disposition",
                                "attachment; filename=\"diagnostic-bundle.zip\"");
                        r.addHeader("Access-Control-Allow-Origin", "*");
                        L.i("bundle: served " + data.length + " bytes");
                        return r;
                    } catch (Throwable t) {
                        L.e("bundle serve failed: " + t);
                        return respond("{\"code\":0,\"message\":\"bundle serve failed\"}");
                    }
                }
                return respond(DiagnosticBundle.info().toString());
            }
            if (sub.startsWith("health")) {
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                out.put("health", GameServerHealth.toJson());
                org.json.JSONObject gs = new org.json.JSONObject();
                gs.put("alive", GameServerManager.isAlive());
                gs.put("listening", GameServerManager.isListening());
                gs.put("exitReason", GameServerManager.exitReason());
                gs.put("runtimeMs", GameServerManager.runtimeMs());
                out.put("gameServer", gs);
                return respond(out.toString());
            }
            if (sub.startsWith("logs")) {
                int n = 200;
                int minLevel = L.TRACE;
                String tag = null;
                try {
                    String qn = session.getParameters().get("n") == null ? null
                            : session.getParameters().get("n").get(0);
                    if (qn != null) n = Integer.parseInt(qn);
                } catch (Throwable ignored) {}
                try {
                    String ql = session.getParameters().get("level") == null ? null
                            : session.getParameters().get("level").get(0);
                    if (ql != null) minLevel = parseLevel(ql);
                } catch (Throwable ignored) {}
                try {
                    String qt = session.getParameters().get("tag") == null ? null
                            : session.getParameters().get("tag").get(0);
                    if (qt != null && !qt.isEmpty()) tag = qt;
                } catch (Throwable ignored) {}
                org.json.JSONArray arr = new org.json.JSONArray();
                for (L.Entry e : L.recentEntries(n, minLevel, tag)) {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ts", e.ts);
                    o.put("level", e.levelName());
                    o.put("tag", e.tag);
                    o.put("thread", e.thread);
                    o.put("caller", e.caller);
                    o.put("message", e.message);
                    if (e.throwable != null) o.put("throwable", e.throwable);
                    arr.put(o);
                }
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                out.put("ringSize", L.ringSize());
                out.put("threshold", L.levelName(L.getThreshold()));
                out.put("entries", arr);
                return respond(out.toString());
            }
            if (sub.startsWith("metrics")) {
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                org.json.JSONObject c = new org.json.JSONObject();
                for (java.util.Map.Entry<String, Long> kv : L.countersSnapshot().entrySet()) {
                    c.put(kv.getKey(), kv.getValue());
                }
                out.put("counters", c);
                out.put("ringSize", L.ringSize());
                org.json.JSONObject gs = new org.json.JSONObject();
                gs.put("alive", GameServerManager.isAlive());
                gs.put("gameAddr", GameServerManager.gameAddr());
                gs.put("listening", GameServerManager.isListening());
                gs.put("listeningMs", GameServerManager.listeningMs());
                gs.put("box64Mode", GameServerManager.box64Mode());
                gs.put("box64Dynarec", GameServerManager.box64Dynarec());
                gs.put("box64NodynaRec", GameServerManager.box64NodynaRec());
                gs.put("box64DynarecTest", GameServerManager.box64DynarecTest());
                gs.put("dynarecFallbackUsed", GameServerManager.dynarecFallbackUsed());
                gs.put("hasExited", GameServerManager.hasExited());
                gs.put("exitCode", GameServerManager.exitCode());
                gs.put("exitReason", GameServerManager.exitReason());
                gs.put("runtimeMs", GameServerManager.runtimeMs());
                out.put("gameServer", gs);
                return respond(out.toString());
            }
            if (sub.startsWith("crash")) {
                // tail of crash.log
                File crashFile = (L.getLogDir() == null)
                        ? new File("log/crash.log")
                        : new File(L.getLogDir(), "crash.log");
                String text = readTailFile(null, crashFile.getAbsolutePath(), 64 * 1024);
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                out.put("crash", text);
                return respond(out.toString());
            }
            if (sub.startsWith("level")) {
                String set = null;
                try {
                    set = session.getParameters().get("set") == null ? null
                            : session.getParameters().get("set").get(0);
                } catch (Throwable ignored) {}
                if (set != null && !set.isEmpty()) {
                    L.setThreshold(parseLevel(set));
                }
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                out.put("threshold", L.levelName(L.getThreshold()));
                return respond(out.toString());
            }
            if (sub.startsWith("gs") || sub.startsWith("gameserver")) {
                org.json.JSONObject out = new org.json.JSONObject();
                out.put("code", 1);
                out.put("alive", GameServerManager.isAlive());
                out.put("gameAddr", GameServerManager.gameAddr());
                out.put("listening", GameServerManager.isListening());
                out.put("listeningMs", GameServerManager.listeningMs());
                out.put("box64Mode", GameServerManager.box64Mode());
                out.put("box64Dynarec", GameServerManager.box64Dynarec());
                out.put("box64NodynaRec", GameServerManager.box64NodynaRec());
                out.put("box64DynarecTest", GameServerManager.box64DynarecTest());
                out.put("dynarecFallbackUsed", GameServerManager.dynarecFallbackUsed());
                out.put("hasExited", GameServerManager.hasExited());
                out.put("exitCode", GameServerManager.exitCode());
                out.put("exitReason", GameServerManager.exitReason());
                out.put("runtimeMs", GameServerManager.runtimeMs());
                out.put("ringSize", L.ringSize());
                return respond(out.toString());
            }
            // default: dump recent ring as text-ish json
            org.json.JSONObject out = new org.json.JSONObject();
            out.put("code", 1);
            out.put("ringSize", L.ringSize());
            out.put("entries", L.dumpRecent(100));
            return respond(out.toString());
        }
        if (uri != null && uri.endsWith("/health")) {
            return respond("{\"code\":1,\"data\":\"ok\"}");
        }

        // Instant local purchase used by the on-device LocalPay helper
        // (bypasses Google Play billing on devices without Google services).
        if ("GET".equals(verb) && uri != null
                && uri.equals("/localapi/local_purchase")) {
            String userId = session.getParameters().get("userId") == null ? null
                    : session.getParameters().get("userId").get(0);
            String sku = session.getParameters().get("sku") == null ? null
                    : session.getParameters().get("sku").get(0);
            return respond(Handlers.localPurchase(userId, sku, store));
        }

        // Uploaded files are served back at /files/<id> (the URL returned by
        // the upload handlers). Plain GET, served before the Retrofit routing.
        if ("GET".equals(verb) && uri != null && uri.startsWith("/files/")) {
            return serveStoredFile(uri.substring("/files/".length()));
        }

        // Skin icons: streamed straight from the local icon store (extracted
        // once from the downloaded icon pack; CDN proxy on a cache miss).
        // Served before the Retrofit routing — the client's image loader hits
        // this URL directly (iconUrl fields are rewritten to it).
        if ("GET".equals(verb) && uri != null
                && uri.startsWith("/localapi/skins/icons/")) {
            return serveSkinIcon(uri.substring("/localapi/skins/icons/".length()));
        }
        // Default game cover icon shipped as a seed asset.
        if ("GET".equals(verb) && uri != null
                && uri.equals("/localapi/game_icon.jpg")) {
            return serveGameIcon();
        }
        // Per-game icons shipped as a seed asset dir.
        if ("GET".equals(verb) && uri != null
                && uri.startsWith("/localapi/game_icons/")) {
            return serveGameIconFile(uri.substring("/localapi/game_icons/".length()));
        }

        // Official map/skin-resource assets (MapAssets/DressRes): the engine
        // and the dress updater download zips/csv/yml from the original CDN
        // object-key paths — served here from the local pack store. HEAD is
        // handled too: the engine probes HEAD first and uses its
        // Content-Length to size the ranged GET. Without it the probe fell
        // through to the generic JSON envelope (35 bytes), the download was
        // truncated, and the map failed checksum verification.
        if (("GET".equals(verb) || "HEAD".equals(verb)) && uri != null
                && (uri.startsWith("/sandbox/games/maps/")
                    || uri.startsWith("/sandbox/games/plugins/")
                    || uri.startsWith("/sandbox/dresses/dress-resources/"))) {
            return serveAsset(session, uri);
        }

        final byte[] rawBody = readBody(session);
        final String body = new String(rawBody, java.nio.charset.StandardCharsets.UTF_8);
        final byte[] fileBytes = extractMultipartFile(session, rawBody);

        final java.util.Map<String, String> pathParams = new java.util.HashMap<>();
        final String fUri = uri;
        final String fBody = body;
        final Handlers.Ctx ctx = new Handlers.Ctx() {
            public String query(String name) {
                List<String> vals = session.getParameters().get(name);
                return (vals == null || vals.isEmpty()) ? null : vals.get(0);
            }

            public java.util.List<String> queryValues(String name) {
                List<String> vals = session.getParameters().get(name);
                return vals == null ? java.util.Collections.<String>emptyList() : vals;
            }

            public String header(String name) {
                String v = session.getHeaders().get(name);
                if (v == null && name.equals("userid")) {
                    v = session.getHeaders().get("user-id");
                }
                if (v == null && name.equals("access-token")) {
                    v = session.getHeaders().get("accesstoken");
                }
                return v;
            }

            public String body() {
                return fBody;
            }

            public byte[] fileBytes() {
                return fileBytes;
            }

            public String path() {
                return fUri;
            }

            public String pathParam(String name) {
                return pathParams.get(name);
            }
        };

        long t0 = System.nanoTime();
        String json = route(verb, uri, ctx, pathParams);
        // Session-28 observability: the RES line now carries latency +
        // auth-state (spec: method/route/status/latency/auth/size/result).
        // Fields APPENDED — the automation's RES assertions are substring
        // prefix checks and stay compatible. auth=tok means an Access-Token
        // header was present (not that it resolved — handlers own that).
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        String auth = ctx.header("access-token") == null ? "anon" : "tok";
        String code = envelopeCode(json);
        L.i("REQ " + verb + " " + uri
                + (fBody.isEmpty() ? "" : " body=" + Handlers.abbrev(fBody)));
        L.counterInc("http." + verb + "." + code);
        L.i("RES " + verb + " " + uri + " " + json.length() + "b " + code
                + " " + ms + "ms auth=" + auth);
        if (!"code=1".equals(code)) {
            L.w("api", "RES-FAIL " + verb + " " + uri + " " + code
                    + " " + ms + "ms auth=" + auth);
        }
        return respond(json);
    }

    /** Leading "code":N from an envelope JSON — traffic observability for UI assertions. */
    private static String envelopeCode(String json) {
        if (json == null) return "code=?";
        int i = json.indexOf("\"code\":");
        if (i < 0) return "code=?";
        i += 7;
        int j = i;
        while (j < json.length() && (Character.isDigit(json.charAt(j))
                || (j == i && json.charAt(j) == '-'))) j++;
        return (j > i) ? "code=" + json.substring(i, j) : "code=?";
    }

    /**
     * GET /sandbox/games/maps/<key> and /sandbox/dresses/dress-resources/<key>
     * — official map + decorate assets served from the local packs (packs are
     * sha256/md5-verified against the release manifests, so bytes served are
     * the bytes on GitHub). key is the original CDN object key minus the
     * leading slash; dress-resource requests resolve to the decorate pack.
     */
    private Response serveAsset(IHTTPSession session, String uri) {
        String verb = session.getMethod().name();
        L.i("ASSET REQ " + verb + " " + uri);
        byte[] data = uri.startsWith("/sandbox/dresses/dress-resources/")
                ? DressRes.packBytes(store)
                : MapAssets.fileBytes(store, uri.substring(1));
        if (data == null) {
            L.e("ASSET MISS " + verb + " " + uri
                    + " -> legacy HTTP 200 JSON miss envelope; inspect maps diagnostics");
            return respond("{\"code\":0,\"message\":\"asset not available\"}");
        }
        String lower = uri.toLowerCase(java.util.Locale.US);
        String mime;
        if (lower.endsWith(".zip")) {
            mime = "application/zip";
        } else if (lower.endsWith(".csv")) {
            mime = "text/csv";
        } else if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            mime = "text/yaml";
        } else if (lower.endsWith(".md5") || lower.endsWith(".ini")
                || lower.endsWith(".txt")) {
            mime = "text/plain";
        } else {
            mime = "application/octet-stream";
        }
        // Ranged GET: the engine asks for bytes=start-end after its HEAD probe.
        int start = 0;
        int end = data.length - 1;
        boolean partial = false;
        String range = session.getHeaders().get("range");
        if (range != null && !"HEAD".equals(verb)) {
            String rng = range.trim().toLowerCase(java.util.Locale.US);
            if (rng.startsWith("bytes=")) {
                try {
                    String spec = rng.substring("bytes=".length());
                    int dash = spec.indexOf('-');
                    if (dash >= 0) {
                        String a = spec.substring(0, dash).trim();
                        String b = spec.substring(dash + 1).trim();
                        int s = a.isEmpty() ? 0 : Integer.parseInt(a);
                        int e = b.isEmpty() ? data.length - 1 : Integer.parseInt(b);
                        if (s >= 0 && s < data.length) {
                            if (e >= data.length) e = data.length - 1;
                            if (e >= s) {
                                start = s;
                                end = e;
                                partial = true;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
        int len = end - start + 1;
        byte[] slice = data;
        if (partial && (start != 0 || len != data.length)) {
            slice = new byte[len];
            System.arraycopy(data, start, slice, 0, len);
        }
        InputStream in = new ByteArrayInputStream(slice);
        Response r = partial
                ? newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, in, len)
                : newFixedLengthResponse(Response.Status.OK, mime, in, len);
        r.addHeader("Accept-Ranges", "bytes");
        if (partial) {
            r.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + data.length);
        }
        r.addHeader("Access-Control-Allow-Origin", "*");
        r.addHeader("Cache-Control", "max-age=86400");
        L.i("ASSET OK " + verb + " " + uri + " bytes=" + len
                + (partial ? " range=" + start + "-" + end + "/" + data.length : "")
                + " mime=" + mime);
        return r;
    }

    /** GET /localapi/game_icon.png — the default game cover icon (seed asset). */
    private Response serveGameIcon() {
        try {
            java.io.File f = new java.io.File(new java.io.File(store.baseDir(), "localapi"), "game_icon.jpg");
            if (!f.exists() || f.length() == 0) {
                // fallback: base dir directly
                f = new java.io.File(store.baseDir(), "game_icon.jpg");
            }
            if (!f.exists() || f.length() == 0) {
                return respond("{\"code\":0,\"message\":\"icon not available\"}");
            }
            byte[] data = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            in.close();
            String mime = "image/jpeg";
            java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(data);
            Response r = newFixedLengthResponse(Response.Status.OK, mime, bais, data.length);
            r.addHeader("Access-Control-Allow-Origin", "*");
            r.addHeader("Cache-Control", "max-age=86400");
            return r;
        } catch (Throwable t) {
            return respond("{\"code\":0,\"message\":\"icon not available\"}");
        }
    }

    /** GET /localapi/skins/icons/<id>.png — one skin icon's bytes. */
    private Response serveSkinIcon(String name) {
        long id = -1;
        try {
            id = Long.parseLong(name.replaceAll("\\.[a-zA-Z]+$", ""));
        } catch (Throwable ignore) {
            // falls through to the miss response
        }
        byte[] data = id > 0 ? Skins.iconBytes(store, id) : null;
        if (data == null) {
            L.i("SKINICON miss " + name);
            return respond("{\"code\":0,\"message\":\"icon not available\"}");
        }
        String mime = Skins.sniffMime(data);
        InputStream in = new ByteArrayInputStream(data);
        Response r = newFixedLengthResponse(Response.Status.OK, mime, in, data.length);
        r.addHeader("Access-Control-Allow-Origin", "*");
        r.addHeader("Cache-Control", "max-age=86400");
        L.i("SKINICON " + id + " " + data.length + "b " + mime);
        return r;
    }

    /** GET /files/<id> — serve an uploaded file's bytes with its stored type. */
    private Response serveStoredFile(String id) {
        try {
            org.json.JSONObject meta = store.fileMeta(id);
            byte[] data = store.readFile(id);
            if (meta == null || data == null) {
                return respond("{\"code\":0,\"message\":\"file not found\"}");
            }
            String type = meta.optString("fileType", "");
            String mime = type != null && type.contains("/") ? type
                    : (type != null && !type.isEmpty() ? "image/" + type : "application/octet-stream");
            InputStream in = new ByteArrayInputStream(data);
            Response r = newFixedLengthResponse(Response.Status.OK, mime, in, data.length);
            r.addHeader("Access-Control-Allow-Origin", "*");
            L.i("FILE " + id + " " + data.length + "b " + mime);
            return r;
        } catch (Throwable t) {
            L.e("file serve failed: " + t);
            return respond("{\"code\":0,\"message\":\"file serve failed\"}");
        }
    }

    /** GET /localapi/game_icons/<scriptId> — one game's icon bytes. */
    private Response serveGameIconFile(String token) {
        try {
            // token may carry a trailing slash or extension; strip it
            String key = token;
            int slash = key.indexOf('/');
            if (slash >= 0) key = key.substring(0, slash);
            byte[] data = GameIcons.iconBytes(key);
            if (data == null) {
                L.i("GAMEICON miss " + key);
                return respond("{\"code\":0,\"message\":\"icon not available\"}");
            }
            String mime = GameIcons.sniffMime(data);
            InputStream in = new ByteArrayInputStream(data);
            Response r = newFixedLengthResponse(Response.Status.OK, mime, in, data.length);
            r.addHeader("Access-Control-Allow-Origin", "*");
            r.addHeader("Cache-Control", "max-age=86400");
            L.i("GAMEICON " + key + " " + data.length + "b " + mime);
            return r;
        } catch (Throwable t) {
            L.e("game icon serve failed: " + t);
            return respond("{\"code\":0,\"message\":\"icon not available\"}");
        }
    }

    /**
     * Multipart file-part extractor for the @Multipart upload endpoints
     * (POST /user/api/v1/file, /user/api/v1/{version}/directory/file).
     * Returns the first file part's raw bytes, or null when the request is
     * not multipart.
     */
    private static byte[] extractMultipartFile(IHTTPSession session, byte[] raw) {
        try {
            String ctype = session.getHeaders().get("content-type");
            if (ctype == null || !ctype.toLowerCase(java.util.Locale.US)
                    .contains("multipart/form-data")) {
                return null;
            }
            String boundary = null;
            for (String piece : ctype.split(";")) {
                String p = piece.trim();
                if (p.startsWith("boundary=")) {
                    boundary = p.substring("boundary=".length());
                    if (boundary.startsWith("\"") && boundary.endsWith("\"")
                            && boundary.length() >= 2) {
                        boundary = boundary.substring(1, boundary.length() - 1);
                    }
                }
            }
            if (boundary == null || boundary.isEmpty() || raw.length == 0) {
                return null;
            }
            byte[] delim = ("--" + boundary).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            // first boundary position
            int start = indexOf(raw, delim, 0);
            if (start < 0) return null;
            int partHead = start + delim.length;
            // skip the trailing -- of the final boundary if present
            if (partHead + 1 < raw.length && raw[partHead] == '-' && raw[partHead + 1] == '-') {
                return null;
            }
            // headers end at CRLFCRLF; body runs to the next CRLF + boundary
            int hdrEnd = indexOf(raw, "\r\n\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8), partHead);
            if (hdrEnd < 0) return null;
            int bodyStart = hdrEnd + 4;
            int next = indexOf(raw, delim, bodyStart);
            if (next < 0) return null;
            int bodyEnd = next - 2; // strip the CRLF before the boundary
            if (bodyEnd <= bodyStart) return null;
            byte[] out = new byte[bodyEnd - bodyStart];
            System.arraycopy(raw, bodyStart, out, 0, out.length);
            return out;
        } catch (Throwable t) {
            L.e("multipart parse failed: " + t);
            return null;
        }
    }

    /** Byte-array indexOf (no dependencies). */
    private static int indexOf(byte[] hay, byte[] needle, int from) {
        if (needle.length == 0 || hay.length < needle.length) return -1;
        outer:
        for (int i = Math.max(0, from); i <= hay.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /**
     * Raw body reader: drains exactly Content-Length bytes from the socket so
     * keep-alive connections stay in sync. NanoHTTPD 2.3.1's parseBody hides
     * JSON bodies of PUT requests, so we read them ourselves. Returns the raw
     * bytes (multipart uploads are binary — never re-encode from a String).
     */
    private static byte[] readBody(IHTTPSession session) {
        try {
            String len = session.getHeaders().get("content-length");
            if (len == null) {
                return new byte[0];
            }
            int n = Integer.parseInt(len.trim());
            if (n <= 0) {
                return new byte[0];
            }
            byte[] buf = new byte[n];
            java.io.InputStream in = session.getInputStream();
            int off = 0;
            while (off < n) {
                int r = in.read(buf, off, n - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            return buf;
        } catch (Throwable t) {
            L.e("body read failed: " + t);
            return new byte[0];
        }
    }

    private static int parseLevel(String s) {
        if (s == null) return L.TRACE;
        String u = s.trim().toUpperCase(java.util.Locale.US);
        if ("TRACE".equals(u)) return L.TRACE;
        if ("DEBUG".equals(u)) return L.DEBUG;
        if ("INFO".equals(u)) return L.INFO;
        if ("WARN".equals(u) || "WARNING".equals(u)) return L.WARN;
        if ("ERROR".equals(u)) return L.ERROR;
        if ("FATAL".equals(u)) return L.FATAL;
        if ("GAME".equals(u)) return L.GAME;
        try { return Integer.parseInt(u); } catch (Throwable ignored) { return L.INFO; }
    }

    private static File logDirOrFiles() {
        File d = L.getLogDir();
        if (d != null) return d.getParentFile();
        return null;
    }

    private static String readTailFile(File base, String rel, int max) {
        try {
            File f = (base == null) ? new File(rel) : new File(base, rel);
            if (!f.exists()) return "";
            long len = f.length();
            long start = Math.max(0, len - max);
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            raf.close();
            return new String(buf, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "read failed: " + t;
        }
    }

    private String route(String verb, String uri, Handlers.Ctx ctx,
                         java.util.Map<String, String> pathParams) {
        String cleanUri = uri == null ? "/" : (uri.length() > 1 ? uri.replaceAll("/+$", "") : uri);
        String kind;
        try {
            RoutingTable.Match m = RoutingTable.match(verb, cleanUri);
            if (m != null) {
                kind = m.kind;
                pathParams.putAll(m.params);
            } else {
                kind = null;
            }
        } catch (Throwable t) {
            L.e("routing table lookup failed: " + t);
            kind = null;
        }
        if (kind == null) {
            // Unknown to the app's own Retrofit map — still answer OK so no
            // caller can hard-fail; log loudly for API-surface expansion.
            L.i("UNMAPPED " + verb + " " + cleanUri + " -> generic ok");
            return Handlers.envelope("obj", null);
        }
        if (kind.startsWith("H:")) {
            try {
                return Handlers.handle(kind.substring(2), ctx, store);
            } catch (Throwable t) {
                L.e("handler " + kind + " threw: " + t);
                return Handlers.envelope("obj", null);
            }
        }
        return Handlers.envelope(kind, null);
    }

    private static Response respond(String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        InputStream in = new ByteArrayInputStream(bytes);
        Response r = newFixedLengthResponse(Response.Status.OK, TAG_OK, in, bytes.length);
        r.addHeader("Access-Control-Allow-Origin", "*");
        return r;
    }
}
