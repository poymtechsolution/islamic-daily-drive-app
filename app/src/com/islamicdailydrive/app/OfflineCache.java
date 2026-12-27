package com.islamicdailydrive.app;
import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;

/**
 * Offline download cache.
 * While online, every GET response the page loads (page HTML, scripts,
 * styles, images, fonts, and previously-fetched Qur'an/prayer API data)
 * is saved to the phone. While offline, the saved copies are served, so
 * the app opens and its built-in content works without data.
 * Live features that were never downloaded (new prayer-time lookups for a
 * new city, uncached audio recitation) still need internet.
 */
public class OfflineCache {
    private static final long MAX_ITEM = 10L * 1024 * 1024; // 10 MB per file
    private final File dir;
    public OfflineCache(Context c) {
        dir = new File(c.getFilesDir(), "offline-cache");
        if (!dir.exists()) dir.mkdirs();
    }
    public boolean hasHome() { return fileFor(MainActivity.HOME).exists(); }

    public WebResourceResponse intercept(WebResourceRequest req, boolean online) {
        try {
            if (req == null || !"GET".equalsIgnoreCase(req.getMethod())) return null;
            String url = req.getUrl().toString();
            String lower = url.toLowerCase();
            if (!lower.startsWith("https://")) return null;
            // External social/video sites open outside the app; never cache them.
            if (lower.contains("facebook.com") || lower.contains("youtube.com")
                    || lower.contains("youtu.be") || lower.contains("tiktok.com")) return null;
            Map<String, String> headers = req.getRequestHeaders();
            if (headers != null && (headers.containsKey("Range") || headers.containsKey("range")))
                return null; // let media streaming go direct

            File cached = fileFor(url);
            if (!online) return cached.exists() ? serve(cached) : null;

            // Online: fetch fresh, save a copy, serve it.
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000); conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                String ua = headers.get("User-Agent");
                if (ua != null) conn.setRequestProperty("User-Agent", ua);
                String acc = headers.get("Accept");
                if (acc != null) conn.setRequestProperty("Accept", acc);
            }
            int code = conn.getResponseCode();
            if (code != 200) { conn.disconnect(); return cached.exists() ? serve(cached) : null; }
            String type = conn.getContentType();
            if (type == null) type = "application/octet-stream";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InputStream in = conn.getInputStream();
            byte[] buf = new byte[16384]; int n; long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_ITEM) { in.close(); conn.disconnect(); return null; } // too big: direct load
                out.write(buf, 0, n);
            }
            in.close(); conn.disconnect();
            byte[] data = out.toByteArray();
            save(cached, type, data);
            return response(type, data);
        } catch (Exception e) {
            try {
                File cached = fileFor(req.getUrl().toString());
                if (cached.exists()) return serve(cached);
            } catch (Exception ignored) {}
            return null;
        }
    }

    private File fileFor(String url) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return new File(dir, sb.toString());
        } catch (Exception e) { return new File(dir, String.valueOf(url.hashCode())); }
    }
    private void save(File f, String type, byte[] data) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write((type + "\n").getBytes("UTF-8"));
            fos.write(data); fos.close();
        } catch (Exception ignored) {}
    }
    private WebResourceResponse serve(File f) {
        try {
            FileInputStream fis = new FileInputStream(f);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = fis.read(buf)) > 0) all.write(buf, 0, n);
            fis.close();
            byte[] raw = all.toByteArray();
            int nl = 0; while (nl < raw.length && raw[nl] != '\n') nl++;
            String type = new String(raw, 0, nl, "UTF-8");
            byte[] data = new byte[raw.length - nl - 1];
            System.arraycopy(raw, nl + 1, data, 0, data.length);
            return response(type, data);
        } catch (Exception e) { return null; }
    }
    private WebResourceResponse response(String type, byte[] data) {
        String mime = type, charset = "UTF-8";
        int semi = type.indexOf(';');
        if (semi > 0) {
            mime = type.substring(0, semi).trim();
            String rest = type.substring(semi + 1).toLowerCase();
            int ci = rest.indexOf("charset=");
            if (ci >= 0) charset = rest.substring(ci + 8).trim();
        }
        Map<String, String> hh = new HashMap<>();
        hh.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse(mime, charset, 200, "OK", hh,
                new ByteArrayInputStream(data));
    }
}
