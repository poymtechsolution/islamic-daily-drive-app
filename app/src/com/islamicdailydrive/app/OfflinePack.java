package com.islamicdailydrive.app;
import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.regex.*;

/**
 * Offline packs (user chooses in the download dialog):
 *
 * LIGHT pack, about 100 MB (measured 2026-12-13):
 *  - full Qur'an text: Arabic (Uthmani) + English (Saheeh Intl, id 20) +
 *    Hausa (Abubakar Gumi, id 32) + Yoruba (id 125), all 114 surahs
 *    (~6.8 MB), from Quran.com API v4;
 *  - Qur'an recitation audio at 64 kbps (per-ayah files from
 *    cdn.islamic.network concatenated into one file per surah) for
 *    Juz Amma (78-114) plus Al-Fatihah, Al-Kahf, Ya-Sin, As-Sajdah,
 *    Ar-Rahman, Al-Waqi'ah, Ad-Dukhan, Al-Jumu'ah, Al-Mulk and
 *    Al-Muzzammil (~78 MB measured/estimated from real HEAD sizes);
 *  - morning/evening adhkar audio, Hisnul Muslim ids 75-98 (~13 MB);
 *  - prayer times for Ilorin (Aladhan, current + next year) and the
 *    website page itself.
 *  Other surahs' audio downloads on demand the first time it is played
 *  online (see intercept), then stays saved for offline.
 *
 * FULL pack, about 1.9 GB: everything above plus recitation audio for
 * all 114 surahs at 128 kbps (~1.79 GB) and all 160 adhkar audio files
 * (~84 MB). Full Qur'an audio is ~31 hours; even at 32 kbps it would be
 * ~450 MB, so it cannot fit in 100 MB at listenable quality.
 *
 * Downloads are resume-safe: completed files are skipped, partial files
 * use .part and are only renamed when complete.
 * Requests from the website are intercepted by URL pattern and served
 * from the pack (with HTTP Range support for audio seeking), so the site
 * works offline unchanged. Anything not in the pack falls back to the
 * generic OfflineCache / network.
 */
public class OfflinePack {
    public interface Progress {
        void onProgress(int doneFiles, int totalFiles, long doneBytes, String current);
        void onFinished(boolean complete, String message);
    }
    public static final int MODE_LIGHT = 1;
    public static final int MODE_FULL = 2;
    // Surahs whose 64 kbps recitation is in the light pack.
    private static final int[] LIGHT_SURAHS = {
        1, 18, 32, 36, 44, 55, 56, 62, 67, 73,
        78, 79, 80, 81, 82, 83, 84, 85, 86, 87, 88, 89, 90, 91, 92, 93,
        94, 95, 96, 97, 98, 99, 100, 101, 102, 103, 104, 105, 106, 107,
        108, 109, 110, 111, 112, 113, 114 };
    // Ayah count per surah (Quran.com chapters), for per-ayah audio URLs.
    private static final int[] AYAH_COUNT = {
        7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,
        98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,
        75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,
        14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,
        36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,
        3,6,3,5,4,5,6 };
    public static class Item {
        public final String[] urls; public final File file; public final String label;
        Item(String u, File f, String l) { urls = new String[]{u}; file = f; label = l; }
        Item(String[] u, File f, String l) { urls = u; file = f; label = l; }
    }
    private final File dir;
    public volatile boolean cancel = false;
    public OfflinePack(Context c) {
        dir = new File(c.getFilesDir(), "offline-pack");
        if (!dir.exists()) dir.mkdirs();
    }
    public File dir() { return dir; }

    public List<Item> items() { return items(MODE_FULL); }
    public List<Item> items(int mode) {
        List<Item> list = new ArrayList<>();
        // Website itself is bundled in the APK (assets/index.html) since
        // v1.5, so it is not part of the download pack.
        list.add(new Item("https://api.quran.com/api/v4/chapters?language=en",
                new File(dir, "chapters.json"), "Qur'an surah list"));
        for (int n = 1; n <= 114; n++) {
            list.add(new Item("https://api.quran.com/api/v4/verses/by_chapter/" + n
                    + "?language=en&words=false&translations=20,125,32"
                    + "&fields=text_uthmani&per_page=300",
                    new File(dir, "verses-" + n + ".json"), "Qur'an text surah " + n));
        }
        int year = Calendar.getInstance().get(Calendar.YEAR);
        for (int y = year; y <= year + 1; y++)
            for (int m = 1; m <= 12; m++)
                list.add(new Item("https://api.aladhan.com/v1/calendarByCity/" + y + "/" + m
                        + "?city=Ilorin&country=Nigeria&method=2",
                        new File(dir, "prayer-" + y + "-" + m + ".json"),
                        "Prayer times " + m + "/" + y));
        if (mode == MODE_LIGHT) {
            for (int i = 75; i <= 98; i++)
                list.add(new Item("https://www.hisnmuslim.com/audio/ar/" + i + ".mp3",
                        new File(dir, "adhkar-" + i + ".mp3"),
                        "Morning/evening adhkar audio " + i));
            for (int n : LIGHT_SURAHS)
                list.add(new Item(ayahAudioUrls(n), new File(dir, "surah-" + n + ".mp3"),
                        "Qur'an audio surah " + n + " (light)"));
        } else {
            for (int i = 1; i <= 160; i++)
                list.add(new Item("https://www.hisnmuslim.com/audio/ar/" + i + ".mp3",
                        new File(dir, "adhkar-" + i + ".mp3"), "Adhkar audio " + i));
            for (int n = 1; n <= 114; n++)
                list.add(new Item("https://cdn.islamic.network/quran/audio-surah/128/ar.alafasy/"
                        + n + ".mp3", new File(dir, "surah-" + n + ".mp3"),
                        "Qur'an audio surah " + n));
        }
        return list;
    }
    /** 64 kbps per-ayah recitation URLs for one surah; concatenated on
     *  download into a single surah MP3 (MP3 frames play back-to-back). */
    private static String[] ayahAudioUrls(int surah) {
        int first = 1;
        for (int n = 1; n < surah; n++) first += AYAH_COUNT[n - 1];
        String[] urls = new String[AYAH_COUNT[surah - 1]];
        for (int i = 0; i < urls.length; i++)
            urls[i] = "https://cdn.islamic.network/quran/audio/64/ar.alafasy/"
                    + (first + i) + ".mp3";
        return urls;
    }
    public int completeCount() { return completeCount(MODE_FULL); }
    public int completeCount(int mode) {
        int c = 0;
        for (Item it : items(mode)) if (it.file.exists() && it.file.length() > 0) c++;
        return c;
    }
    public long bytesOnDisk() {
        long t = 0;
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) t += f.length();
        return t;
    }
    public boolean isComplete() { return isComplete(MODE_FULL); }
    public boolean isComplete(int mode) {
        // Adhkar ids that 404 on the server are marked with a .skip file.
        for (Item it : items(mode)) {
            if (it.file.exists() && it.file.length() > 0) continue;
            if (new File(it.file.getAbsolutePath() + ".skip").exists()) continue;
            return false;
        }
        return true;
    }
    public void deleteAll() {
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    /** Blocking download loop; run on a background thread / service. */
    public void download(Progress p) { download(MODE_FULL, p); }
    public void download(int mode, Progress p) {
        cancel = false;
        List<Item> list = items(mode);
        int done = 0; long bytes = 0; int failed = 0;
        for (Item it : list) {
            if (cancel) { p.onFinished(false, "Download paused. Tap Download again to resume."); return; }
            if (it.file.exists() && it.file.length() > 0) {
                done++; bytes += it.file.length();
                p.onProgress(done, list.size(), bytes, it.label);
                continue;
            }
            if (new File(it.file.getAbsolutePath() + ".skip").exists()) { done++; continue; }
            p.onProgress(done, list.size(), bytes, it.label);
            int r = fetch(it, p, done, list.size(), bytes);
            if (r == 1) { done++; bytes += it.file.length(); }
            else if (r == 0) { done++; } // 404: marked skip
            else failed++;
            p.onProgress(done, list.size(), bytes, it.label);
        }
        if (failed == 0) p.onFinished(true,
            "Offline pack complete. Everything now works without data.");
        else p.onFinished(false, failed + " files failed (connection?). "
            + "Tap Download again to resume — finished files are kept.");
    }
    /** @return 1 ok, 0 not-found(skip), -1 failed. Multi-URL items
     *  (light-pack surah audio) are concatenated into one file. */
    private int fetch(Item it, Progress p, int done, int total, long baseBytes) {
        File part = new File(it.file.getAbsolutePath() + ".part");
        OutputStream out = null;
        try {
            out = new FileOutputStream(part);
            long got = 0; long last = 0;
            for (String u : it.urls) {
                HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                c.setConnectTimeout(20000); c.setReadTimeout(60000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "IslamicDailyDrive-Android");
                int code = c.getResponseCode();
                if (code == 404) {
                    c.disconnect();
                    if (it.urls.length == 1) {
                        out.close();
                        new FileOutputStream(it.file.getAbsolutePath() + ".skip").close();
                        return 0;
                    }
                    return -1;
                }
                if (code != 200) { c.disconnect(); return -1; }
                InputStream in = c.getInputStream();
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancel) { in.close(); c.disconnect(); return -1; }
                    out.write(buf, 0, n); got += n;
                    if (got - last > 2 * 1024 * 1024) {
                        last = got;
                        if (p != null) p.onProgress(done, total, baseBytes + got, it.label);
                    }
                }
                in.close(); c.disconnect();
            }
            out.close(); out = null;
            if (part.length() == 0) return -1;
            if (it.file.exists()) it.file.delete();
            return part.renameTo(it.file) ? 1 : -1;
        } catch (Exception e) { return -1; }
        finally { if (out != null) try { out.close(); } catch (Exception ignored) {} }
    }
    /** Download one surah/adhkar audio file on demand (first online play),
     *  so light-pack users can add individual surahs later. Blocking;
     *  called from shouldInterceptRequest's background thread. */
    private File downloadOnDemand(String url, File file) {
        if (file.exists() && file.length() > 0) return file;
        Item it = new Item(url, file, file.getName());
        return fetch(it, null, 0, 1, 0) == 1 ? file : null;
    }

    /** Local downloaded file for an audio URL, or null to stream it.
     *  Used by the native AudioService so offline-pack audio still
     *  plays from disk in the background. */
    public File resolveAudioFile(String url) {
        try {
            if (url == null) return null;
            Matcher m;
            File f = null;
            if ((m = P_SURAH_AUDIO.matcher(url)).find()
                    || (m = P_QURANICAUDIO.matcher(url)).find())
                f = new File(dir, "surah-" + Integer.parseInt(m.group(1)) + ".mp3");
            else if ((m = P_AYAH_AUDIO.matcher(url)).find())
                f = new File(dir, "ayah-" + m.group(1) + ".mp3");
            else if ((m = P_ADHKAR.matcher(url)).find())
                f = new File(dir, "adhkar-" + m.group(1) + ".mp3");
            return (f != null && f.exists() && f.length() > 0) ? f : null;
        } catch (Exception e) { return null; }
    }

    // ---------- request interception ----------
    private static final Pattern P_VERSES =
        Pattern.compile("api\\.quran\\.com/api/v4/verses/by_chapter/(\\d+)");
    private static final Pattern P_TRANS =
        Pattern.compile("api\\.quran\\.com/api/v4/translations/[^/]+/by_chapter/(\\d+)");
    private static final Pattern P_CHAPTERS =
        Pattern.compile("api\\.quran\\.com/api/v4/chapters(\\?|$)");
    private static final Pattern P_SURAH_AUDIO =
        Pattern.compile("audio-surah/\\d+/ar\\.alafasy/(\\d+)\\.mp3");
    private static final Pattern P_QURANICAUDIO =
        Pattern.compile("download\\.quranicaudio\\.com/quran/[^/]+/(\\d{3})\\.mp3");
    private static final Pattern P_RECITATION =
        Pattern.compile("api\\.quran\\.com/api/v4/chapter_recitations/\\d+/(\\d+)");
    private static final Pattern P_AYAH_AUDIO =
        Pattern.compile("verses\\.quran\\.com/Alafasy/mp3/(\\d{6})\\.mp3");
    private static final Pattern P_ADHKAR =
        Pattern.compile("hisnmuslim\\.com/audio/ar/(\\d+)\\.mp3");
    private static final Pattern P_TIMINGS =
        Pattern.compile("api\\.aladhan\\.com/v1/timings(?:ByCity)?/(\\d{2})-(\\d{2})-(\\d{4})");
    private static final Pattern P_CALENDAR =
        Pattern.compile("api\\.aladhan\\.com/v1/calendar(?:ByCity)?/(\\d{4})/(\\d{1,2})");

    public WebResourceResponse intercept(WebResourceRequest req) {
        return intercept(req, false);
    }
    public WebResourceResponse intercept(WebResourceRequest req, boolean online) {
        try {
            if (req == null || !"GET".equalsIgnoreCase(req.getMethod())) return null;
            String url = req.getUrl().toString();
            Matcher m;
            if ((m = P_VERSES.matcher(url)).find() || (m = P_TRANS.matcher(url)).find())
                return serveFile(new File(dir, "verses-" + m.group(1) + ".json"),
                        "application/json", req);
            if (P_CHAPTERS.matcher(url).find())
                return serveFile(new File(dir, "chapters.json"), "application/json", req);
            // Surah audio at ANY bitrate path maps to the saved file
            // (light pack stores 64 kbps, full pack 128 kbps). Missing
            // surahs download on demand when online, then stay saved.
            if ((m = P_SURAH_AUDIO.matcher(url)).find()
                    || (m = P_QURANICAUDIO.matcher(url)).find()) {
                int n = Integer.parseInt(m.group(1));
                File f = new File(dir, "surah-" + n + ".mp3");
                if ((!f.exists() || f.length() == 0) && online)
                    downloadOnDemand("https://cdn.islamic.network/quran/audio-surah/128/ar.alafasy/"
                            + n + ".mp3", f);
                return serveFile(f, "audio/mpeg", req);
            }
            // Site asks chapter_recitations for a surah audio URL: point
            // it at the islamic.network file our pack/intercept serves.
            if ((m = P_RECITATION.matcher(url)).find()) {
                int n = Integer.parseInt(m.group(1));
                String json = "{\"audio_file\":{\"audio_url\":\"https://cdn.islamic.network/quran/audio-surah/128/ar.alafasy/" + n + ".mp3\"}}";
                Map<String, String> hh = new HashMap<>();
                hh.put("Access-Control-Allow-Origin", "*");
                hh.put("Content-Type", "application/json");
                return new WebResourceResponse("application/json", "UTF-8", 200, "OK",
                        hh, new ByteArrayInputStream(json.getBytes("UTF-8")));
            }
            // Per-ayah audio (daily verse etc.): cache each ayah file.
            if ((m = P_AYAH_AUDIO.matcher(url)).find()) {
                File f = new File(dir, "ayah-" + m.group(1) + ".mp3");
                if ((!f.exists() || f.length() == 0) && online)
                    downloadOnDemand(url, f);
                return serveFile(f, "audio/mpeg", req);
            }
            if ((m = P_ADHKAR.matcher(url)).find()) {
                File f = new File(dir, "adhkar-" + m.group(1) + ".mp3");
                if ((!f.exists() || f.length() == 0) && online)
                    downloadOnDemand("https://www.hisnmuslim.com/audio/ar/"
                            + m.group(1) + ".mp3", f);
                return serveFile(f, "audio/mpeg", req);
            }
            if ((m = P_CALENDAR.matcher(url)).find())
                return serveFile(new File(dir, "prayer-" + m.group(1) + "-"
                        + Integer.parseInt(m.group(2)) + ".json"),
                        "application/json", req);
            if ((m = P_TIMINGS.matcher(url)).find())
                return serveTimings(Integer.parseInt(m.group(1)),
                        Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            return null;
        } catch (Exception e) { return null; }
    }

    private WebResourceResponse serveTimings(int day, int month, int year) {
        try {
            File f = new File(dir, "prayer-" + year + "-" + month + ".json");
            if (!f.exists()) return null;
            JSONObject root = new JSONObject(readText(f));
            JSONArray data = root.getJSONArray("data");
            if (day < 1 || day > data.length()) return null;
            JSONObject out = new JSONObject();
            out.put("code", 200); out.put("status", "OK");
            out.put("data", data.getJSONObject(day - 1));
            byte[] b = out.toString().getBytes("UTF-8");
            Map<String, String> hh = new HashMap<>();
            hh.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse("application/json", "UTF-8", 200, "OK",
                    hh, new ByteArrayInputStream(b));
        } catch (Exception e) { return null; }
    }
    private String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return new String(o.toByteArray(), "UTF-8");
    }

    /** Serve a local file, honouring Range: bytes=a-b for audio seeking. */
    private WebResourceResponse serveFile(File f, String mime, WebResourceRequest req) {
        try {
            if (!f.exists() || f.length() == 0) return null;
            long len = f.length();
            String range = null;
            Map<String, String> h = req.getRequestHeaders();
            if (h != null) {
                range = h.get("Range");
                if (range == null) range = h.get("range");
            }
            FileInputStream in = new FileInputStream(f);
            if (range != null && range.startsWith("bytes=")) {
                String spec = range.substring(6).trim();
                int dash = spec.indexOf('-');
                long start = 0, end = len - 1;
                try {
                    String a = spec.substring(0, dash), b = spec.substring(dash + 1);
                    if (!a.isEmpty()) start = Long.parseLong(a);
                    if (!b.isEmpty()) end = Long.parseLong(b);
                } catch (Exception ignored) {}
                if (start < 0) start = 0;
                if (end >= len) end = len - 1;
                if (start > end) { in.close(); return null; }
                in.skip(start);
                InputStream limited = new LimitedInputStream(in, end - start + 1);
                Map<String, String> headers = new HashMap<>();
                headers.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
                headers.put("Accept-Ranges", "bytes");
                headers.put("Content-Length", String.valueOf(end - start + 1));
                headers.put("Access-Control-Allow-Origin", "*");
                return new WebResourceResponse(mime, null, 206, "Partial Content",
                        headers, limited);
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Length", String.valueOf(len));
            headers.put("Accept-Ranges", "bytes");
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse(mime,
                    mime.startsWith("text") || mime.contains("json") ? "UTF-8" : null,
                    200, "OK", headers, in);
        } catch (Exception e) { return null; }
    }
    private static class LimitedInputStream extends FilterInputStream {
        private long remaining;
        LimitedInputStream(InputStream in, long limit) { super(in); remaining = limit; }
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int r = super.read(); if (r >= 0) remaining--; return r;
        }
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) return -1;
            int r = super.read(b, off, (int) Math.min(len, remaining));
            if (r > 0) remaining -= r; return r;
        }
    }
}
