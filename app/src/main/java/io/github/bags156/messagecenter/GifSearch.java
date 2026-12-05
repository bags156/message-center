package io.github.bags156.messagecenter;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * GIF search through GIPHY (Google's Tenor API, which keyboards and apps used, closed in June 2026).
 * It uses the app's own GIPHY key, built in from the repository secret GIPHY_KEY (shared by everyone
 * using the app), or your own key if you've added one, kept on this phone only (not in backups). What
 * you search for goes to GIPHY; nothing else does.
 */
final class GifSearch {
    private GifSearch() {}
    static final String KEY = "giphy_key";
    /** Where to get a key. */
    static final String SIGN_UP = "https://developers.giphy.com/dashboard/";
    /** Results a page. */
    static final int PAGE = 24;

    /** Your own key if you've added one, else the app's. */
    static String key(Context c) { String own = ownKey(c); return own.isEmpty() ? BuildConfig.GIPHY_KEY.trim() : own; }
    /** A key you added yourself ("" if none). */
    static String ownKey(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE).getString(KEY, "").trim(); }
    /** Whether this build has the app's own key, so GIF search works without setting anything up. */
    static boolean builtIn() { return !BuildConfig.GIPHY_KEY.trim().isEmpty(); }
    static void setKey(Context c, String key) {
        String k = key == null ? "" : key.trim();
        if (k.isEmpty()) c.getSharedPreferences("paired", Context.MODE_PRIVATE).edit().remove(KEY).apply();
        else c.getSharedPreferences("paired", Context.MODE_PRIVATE).edit().putString(KEY, k).apply();
    }

    /** One result: what the grid shows (small and animated), and what's sent. */
    static final class Gif {
        final String id, title, preview, send; final int width, height; final long sendSize;
        Gif(String id, String title, String preview, String send, int width, int height, long sendSize) {
            this.id = id; this.title = title; this.preview = preview; this.send = send; this.width = width; this.height = height; this.sendSize = sendSize;
        }
    }
    /** A search (or, with no words, what's trending) that didn't work, said for people. */
    static final class Problem extends Exception { Problem(String message) { super(message); } }

    /**
     * GIPHY's answer as results. small: for a text (SMS/MMS) chat, whose carrier takes much less than RCS
     * does: a 200-pixel-wide GIF instead of one up to 2 MB.
     */
    static List<Gif> parse(String json, boolean small) throws Exception {
        List<Gif> out = new ArrayList<>();
        JSONArray data = new JSONObject(json).optJSONArray("data");
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject g = data.optJSONObject(i); if (g == null) continue;
            JSONObject images = g.optJSONObject("images"); if (images == null) continue;
            JSONObject grid = first(images, "fixed_width", "fixed_width_downsampled", "fixed_width_small");
            JSONObject send = small ? first(images, "fixed_width", "fixed_width_small", "downsized") : first(images, "downsized", "downsized_medium", "original");
            if (grid == null || send == null) continue;
            String preview = grid.optString("webp", ""); if (preview.isEmpty()) preview = grid.optString("url", "");
            String sendUrl = send.optString("url", "");
            if (!preview.startsWith("https://") || !sendUrl.startsWith("https://")) continue;
            out.add(new Gif(g.optString("id"), g.optString("title", "GIF"), preview, sendUrl,
                number(grid.optString("width")), number(grid.optString("height")), number(send.optString("size"))));
        }
        return out;
    }
    private static JSONObject first(JSONObject images, String... names) {
        for (String n : names) { JSONObject r = images.optJSONObject(n); if (r != null && !r.optString("url", "").isEmpty()) return r; }
        return null;
    }
    private static int number(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }

    /** Searches (or, with no words, gets what's trending). Off the main thread. */
    static List<Gif> find(Context c, String words, int offset, boolean small) throws Exception {
        String key = key(c);
        if (key.isEmpty()) throw new Problem("Add your GIPHY key first.");
        String q = words == null ? "" : words.trim();
        if (q.length() > 50) q = q.substring(0, 50);
        String lang = java.util.Locale.getDefault().getLanguage();
        String url = q.isEmpty()
            ? "https://api.giphy.com/v1/gifs/trending?api_key=" + enc(key) + "&limit=" + PAGE + "&offset=" + offset + "&rating=pg-13"
            : "https://api.giphy.com/v1/gifs/search?api_key=" + enc(key) + "&q=" + enc(q) + "&limit=" + PAGE + "&offset=" + offset + "&rating=pg-13&lang=" + enc(lang.length() == 2 ? lang : "en");
        return parse(new String(get(url, 2L << 20), StandardCharsets.UTF_8), small);
    }
    /** Whether a key works: one trending GIF. Off the main thread. */
    static void check(String key) throws Exception {
        get("https://api.giphy.com/v1/gifs/trending?api_key=" + enc(key.trim()) + "&limit=1&rating=pg-13", 1L << 20);
    }
    /** A grid picture's bytes. */
    static byte[] preview(Gif g) throws Exception { return get(g.preview, 4L << 20); }
    /** Downloads the GIF to send into dir. */
    static File download(Gif g, File dir) throws Exception {
        byte[] bytes = get(g.send, 9L << 20);
        if (!dir.isDirectory()) dir.mkdirs();
        File f = new File(dir, java.util.UUID.randomUUID() + "-giphy-" + g.id.replaceAll("[^A-Za-z0-9]", "") + ".gif");
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
        return f;
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
    private static byte[] get(String url, long most) throws Exception {
        if (!url.startsWith("https://")) throw new Problem("GIPHY sent a link this app won't open.");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10_000); h.setReadTimeout(20_000); h.setInstanceFollowRedirects(true);
        h.setRequestProperty("Accept", "application/json, image/webp, image/gif");
        try {
            int code = h.getResponseCode();
            if (code == 401 || code == 403) throw new Problem("GIPHY didn't accept the key. Check it in Settings → Photos & media → GIF search.");
            if (code == 429) throw new Problem("This hour's GIF searches are used up (GIPHY allows 100 an hour on a free key). Try again later.");
            if (code / 100 != 2) throw new Problem("GIPHY had a problem (" + code + "). Try again in a moment.");
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n; long total = 0;
                while ((n = in.read(buf)) > 0) { total += n; if (total > most) throw new Problem("That GIF is too big to send."); out.write(buf, 0, n); }
                return out.toByteArray();
            }
        } catch (java.io.IOException e) { throw new Problem("Couldn't reach GIPHY. Check your connection."); }
        finally { h.disconnect(); }
    }
}
