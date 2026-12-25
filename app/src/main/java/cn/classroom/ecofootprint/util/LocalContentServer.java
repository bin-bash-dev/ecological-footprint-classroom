package cn.classroom.ecofootprint.util;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class LocalContentServer {
    public static final String HOST = "classroom.local";
    public static final String START_URL = "https://classroom.local/index.html";

    private final Context context;
    private final File activeRoot;

    public LocalContentServer(Context context, File activeRoot) {
        this.context = context.getApplicationContext();
        this.activeRoot = activeRoot;
    }

    public WebResourceResponse intercept(String url, String method) {
        if (method != null && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return error(405, "Method Not Allowed", "Method not allowed");
        }
        Uri uri = Uri.parse(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !HOST.equalsIgnoreCase(uri.getHost())) {
            return forbidden();
        }
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
        if (path.startsWith("/")) path = path.substring(1);
        try {
            path = Uri.decode(path);
        } catch (Exception e) {
            return forbidden();
        }
        if (!isSafeRelative(path)) return forbidden();
        InputStream stream = open(path);
        if (stream == null) return error(404, "Not Found", "Not found: " + path);
        String mime = mimeType(path);
        boolean text = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg");
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        headers.put("X-Content-Type-Options", "nosniff");
        return new WebResourceResponse(mime, text ? "utf-8" : null, 200, "OK", headers, stream);
    }

    public WebResourceResponse forbidden() {
        return error(403, "Forbidden", "Blocked by classroom sandbox");
    }

    private WebResourceResponse error(int status, String reason, String body) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        return new WebResourceResponse("text/plain", "utf-8", status, reason, headers,
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    private boolean isSafeRelative(String path) {
        if (path == null || path.isEmpty() || path.startsWith("/") || path.contains("\\") || path.contains("\0")) return false;
        String[] segments = path.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) return false;
        }
        return true;
    }

    private InputStream open(String path) {
        if (activeRoot != null) {
            try {
                File rootCanonical = activeRoot.getCanonicalFile();
                File target = new File(rootCanonical, path).getCanonicalFile();
                if (!target.getPath().startsWith(rootCanonical.getPath() + File.separator)) return null;
                if (!target.isFile()) return null;
                return new FileInputStream(target);
            } catch (IOException e) {
                return null;
            }
        }
        try {
            return context.getAssets().open("calculator/" + path);
        } catch (IOException e) {
            return null;
        }
    }

    private String mimeType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "application/javascript";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".txt") || lower.endsWith(".md")) return "text/plain";
        return "application/octet-stream";
    }
}
