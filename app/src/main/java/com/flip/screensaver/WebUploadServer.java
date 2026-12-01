package com.flip.screensaver;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 极简 HTTP 服务器：把 index.html 暴露到局域网，用户可在其它设备的浏览器里上传背景图片。
 * 为避免引入额外依赖，这里用 ServerSocket 手写实现（只支持本项目需要的几个路由）。
 */
final class WebUploadServer {

    private static final String TAG = "WebUploadServer";
    private static final String PREFS_NAME = "flipclock";
    private static final String PREFS_KEY = "settings.v2";
    private static final int MAX_BODY = 12 * 1024 * 1024;

    interface Listener {
        /** 浏览器端保存设置后回调，携带完整设置 JSON，供屏保实时刷新 */
        void onSettingsUpdated(String settingsJson);
    }

    private final Context appContext;
    private final int port;
    private final String sessionToken;
    private final Listener listener;

    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    WebUploadServer(Context context, int port, String sessionToken, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.port = port;
        this.sessionToken = sessionToken == null ? "" : sessionToken;
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        acceptThread = new Thread(this::acceptLoop, "htmlflip-upload-server");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.d(TAG, "HTTP server started on port " + port);
    }

    void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        acceptThread = null;
        Log.d(TAG, "HTTP server stopped");
    }

    private void acceptLoop() {
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            serverSocket = ss;
            while (running) {
                Socket socket = ss.accept();
                Thread worker = new Thread(() -> handle(socket), "htmlflip-upload-conn");
                worker.setDaemon(true);
                worker.start();
            }
        } catch (IOException e) {
            if (running) Log.e(TAG, "accept failed", e);
        }
    }

    private void handle(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(15000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.US);
            String target = parts[1];

            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) {
                    headers.put(line.substring(0, idx).trim().toLowerCase(Locale.US),
                            line.substring(idx + 1).trim());
                }
            }

            int contentLength = 0;
            try {
                contentLength = Integer.parseInt(headers.getOrDefault("content-length", "0"));
            } catch (NumberFormatException ignored) {
            }
            if (contentLength > MAX_BODY) {
                respond(out, 413, "application/json", "{\"ok\":false,\"error\":\"too large\"}");
                return;
            }

            byte[] body = contentLength > 0 ? readBody(in, contentLength) : new byte[0];
            String path = target.split("\\?")[0];

            if ("GET".equals(method)) {
                if ("/".equals(path) || "/index.html".equals(path)) {
                    // 页面带上会话 cookie，之后即使 URL 里没有 token 也能写入
                    serveAsset(out, "index.html", "text/html; charset=utf-8",
                            sessionToken.isEmpty() ? null
                                    : "fp_token=" + sessionToken + "; Path=/; SameSite=Lax");
                } else if ("/dsbridge.js".equals(path)) {
                    serveAsset(out, "dsbridge.js", "application/javascript; charset=utf-8");
                } else if ("/api/settings".equals(path)) {
                    respond(out, 200, "application/json",
                            "{\"settings\":" + JSONObject.quote(readSettings()) + "}");
                } else {
                    respond(out, 404, "text/plain; charset=utf-8", "not found");
                }
                return;
            }

            if ("POST".equals(method) && "/api/settings".equals(path)) {
                if (!tokenAllowed(target, headers)) {
                    respond(out, 403, "application/json", "{\"ok\":false,\"error\":\"invalid token\"}");
                    return;
                }
                saveSettings(out, new String(body, StandardCharsets.UTF_8));
                return;
            }

            if ("POST".equals(method) && "/api/background".equals(path)) {
                if (!tokenAllowed(target, headers)) {
                    respond(out, 403, "application/json", "{\"ok\":false,\"error\":\"invalid token\"}");
                    return;
                }
                handleUpload(out, body);
                return;
            }

            respond(out, 404, "text/plain; charset=utf-8", "not found");
        } catch (Exception e) {
            Log.e(TAG, "handle failed", e);
        }
    }

    private SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private String readSettings() {
        return prefs().getString(PREFS_KEY, "");
    }

    /** 浏览器端保存设置：整体写入 SharedPreferences，并实时推给屏保。 */
    private void saveSettings(OutputStream out, String json) throws IOException {
        try {
            JSONObject incoming = new JSONObject(json);
            String merged = incoming.toString();
            prefs().edit().putString(PREFS_KEY, merged).apply();
            if (listener != null) listener.onSettingsUpdated(merged);
            respond(out, 200, "application/json", "{\"ok\":true}");
        } catch (JSONException e) {
            respond(out, 400, "application/json", "{\"ok\":false,\"error\":\"bad json\"}");
        }
    }


    private void handleUpload(OutputStream out, byte[] body) throws IOException {
        String data;
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            data = json.optString("data", "");
        } catch (JSONException e) {
            respond(out, 400, "application/json", "{\"ok\":false,\"error\":\"bad json\"}");
            return;
        }
        if (!data.startsWith("data:image/")) {
            respond(out, 400, "application/json", "{\"ok\":false,\"error\":\"not an image\"}");
            return;
        }

        SharedPreferences prefs = prefs();
        String raw = prefs.getString(PREFS_KEY, "");
        JSONObject settings;
        try {
            settings = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            settings = new JSONObject();
        }
        try {
            settings.put("bgImage", data);
        } catch (JSONException e) {
            respond(out, 500, "application/json", "{\"ok\":false,\"error\":\"save failed\"}");
            return;
        }
        prefs.edit().putString(PREFS_KEY, settings.toString()).apply();

        if (listener != null) {
            listener.onSettingsUpdated(settings.toString());
        }
        respond(out, 200, "application/json", "{\"ok\":true}");
    }

    private boolean tokenAllowed(String target, Map<String, String> headers) {
        // 本站页面发起的同源请求直接放行：token 每次注册都会轮换，避免旧页面失效
        if (isSameOrigin(headers)) return true;
        if (sessionToken.isEmpty()) return true;
        String provided = headers.get("x-session-token");
        if (provided == null) {
            provided = queryToken(target);
        }
        if (provided == null) {
            provided = cookieToken(headers.get("cookie"));
        }
        return sessionToken.equals(provided);
    }

    /** Origin/Referer 的主机端口与本机 Host 一致即视为同源。 */
    private static boolean isSameOrigin(Map<String, String> headers) {
        String host = headers.get("host");
        if (host == null) return false;
        String origin = headers.get("origin");
        if (origin != null && originOf(origin).equalsIgnoreCase(host)) return true;
        String referer = headers.get("referer");
        return referer != null && originOf(referer).equalsIgnoreCase(host);
    }

    /** 从 URL 中提取 host:port。 */
    private static String originOf(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            if (uri.getHost() == null) return "";
            return uri.getPort() > 0
                    ? uri.getHost() + ":" + uri.getPort()
                    : uri.getHost();
        } catch (Exception e) {
            return "";
        }
    }

    /** 首屏会下发 fp_token Cookie，URL 里缺少 token 时用它兜底。 */
    private static String cookieToken(String cookieHeader) {
        if (cookieHeader == null) return null;
        for (String part : cookieHeader.split(";")) {
            String item = part.trim();
            if (item.startsWith("fp_token=")) return item.substring("fp_token=".length());
        }
        return null;
    }

    /** 兼容 ?token= / ?sessionToken= 两种参数名（LineOS 使用后者）。 */
    private static String queryToken(String target) {
        int q = target.indexOf('?');
        if (q < 0) return null;
        for (String pair : target.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq);
            if ("token".equalsIgnoreCase(name) || "sessionToken".equalsIgnoreCase(name)) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }

    private void serveAsset(OutputStream out, String name, String contentType) throws IOException {
        serveAsset(out, name, contentType, null);
    }

    private void serveAsset(OutputStream out, String name, String contentType, String setCookie)
            throws IOException {
        try (InputStream asset = appContext.getAssets().open(name)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = asset.read(chunk)) > 0) {
                buffer.write(chunk, 0, n);
            }
            byte[] data = buffer.toByteArray();
            String head = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: " + contentType + "\r\n"
                    + "Content-Length: " + data.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + (setCookie == null ? "" : "Set-Cookie: " + setCookie + "\r\n")
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(data);
            out.flush();
        }
    }

    private void respond(OutputStream out, int code, String contentType, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Error") + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + data.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(data);
        out.flush();
    }

    private static byte[] readBody(InputStream in, int length) throws IOException {
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(body, read, length - read);
            if (n < 0) break;
            read += n;
        }
        if (read == length) return body;
        byte[] trimmed = new byte[read];
        System.arraycopy(body, 0, trimmed, 0, read);
        return trimmed;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') buffer.write(c);
        }
        if (c == -1 && buffer.size() == 0) return null;
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
