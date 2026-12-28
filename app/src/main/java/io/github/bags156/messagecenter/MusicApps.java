package io.github.bags156.messagecenter;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The music and podcast apps you listen with (chosen the first time you tap "Open in…" under a
 * song, or in Settings → Apps), and where each shared song, album, artist, or podcast is in
 * them. Each link is looked up once, in the background, when it arrives or is first shown, and
 * the answer is kept: a month for an exact match, three days for a search (a song out today may
 * be listed exactly later), a day when nothing was found. A failed connection isn't kept.
 */
final class MusicApps {
    private MusicApps() {}

    static final String MUSIC = "music_app", PODCASTS = "podcast_app"; // "" asks the first time; "off" leaves links alone

    interface Done { void done(JSONObject result); }

    // What you're waiting on (a song you pasted, an "Open in…" on screen) has its own lane, so it never
    // waits behind the lookups for songs arriving in the background.
    private static final ExecutorService now = CpuUse.pool("music", 2), later = CpuUse.one("music-later");
    /** Runs on the main thread when an unfinished answer (shown already) has been finished. */
    static volatile Runnable updated;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Map<String, JSONObject> memory = new HashMap<>();
    private static final Map<String, List<Done>> waiting = new HashMap<>();
    private static final long DAY = 24L * 60 * 60 * 1000;

    /** A song, album, artist, or podcast link (not a playlist: a person's own playlist has no match elsewhere). */
    static MusicLinks.Link link(String url) {
        MusicLinks.Link l = MusicLinks.parse(url);
        return l == null || l.kind == MusicLinks.Kind.PLAYLIST ? null : l;
    }

    /** Podcasts open in the podcast app. A short link isn't known until it's followed: Pocket Casts' are podcasts, the rest music. */
    static boolean podcast(MusicLinks.Link l) { return l.kind != null ? l.kind.podcast() : l.app == MusicLinks.App.POCKET_CASTS; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }
    static MusicLinks.App chosen(Context c, boolean podcast) { return MusicLinks.App.named(prefs(c).getString(podcast ? PODCASTS : MUSIC, "")); }
    static boolean off(Context c, boolean podcast) { return "off".equals(prefs(c).getString(podcast ? PODCASTS : MUSIC, "")); }
    /** null: leave these links as they are. */
    static void choose(Context c, boolean podcast, MusicLinks.App app) { prefs(c).edit().putString(podcast ? PODCASTS : MUSIC, app == null ? "off" : app.name()).apply(); }

    static String label(Context c, boolean podcast) {
        if (off(c, podcast)) return "Off";
        MusicLinks.App app = chosen(c, podcast);
        return app == null ? "Ask the first time" : app.label;
    }

    static boolean installed(Context c, MusicLinks.App app) {
        if (app.pkg.isEmpty()) return false;
        try { c.getPackageManager().getPackageInfo(app.pkg, 0); return true; } catch (Exception e) { return false; }
    }

    /** The apps to choose from: the ones on this phone first. */
    static List<MusicLinks.App> choices(Context c, boolean podcast) {
        List<MusicLinks.App> here = new ArrayList<>(), others = new ArrayList<>();
        for (MusicLinks.App a : MusicLinks.App.values()) {
            if (podcast ? !a.podcasts : !a.music) continue;
            (installed(c, a) ? here : others).add(a);
        }
        here.addAll(others);
        return here;
    }

    private static String key(String url, MusicLinks.App app) { return app.name() + " " + url; }
    private static File file(Context c, String url, MusicLinks.App app) { return new File(new File(c.getCacheDir(), "music-v1"), MediaCache.hash(key(url, app)) + ".json"); }

    /** What's known already (in memory, or saved from before), or null. Has "url", "alt", "how" (exact, show, search, none) and "kind". */
    static JSONObject peek(Context c, String url, MusicLinks.App app) {
        String k = key(url, app);
        synchronized (memory) { JSONObject hit = memory.get(k); if (hit != null) return hit; }
        File f = file(c, url, app);
        if (!f.isFile()) return null;
        try {
            JSONObject saved = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (System.currentTimeMillis() - saved.optLong("at") > keep(saved.optString("how"))) return null;
            if (!saved.optString("how").equals("exact") && saved.optString("kind").equals("SONG") && !saved.has("universal") && !saved.has("v")) return null; // from before song.link pages
            String kind = saved.optString("kind");
            if ((kind.equals("SHOW") || kind.equals("EPISODE") || saved.optString("how").equals("none")) && saved.optInt("v") < 3) return null; // from before podcasts were matched exactly
            synchronized (memory) { memory.put(k, saved); }
            return saved;
        } catch (Exception e) { return null; }
    }

    private static long keep(String how) {
        switch (how) { case "exact": case "show": return 30 * DAY; case "search": return 3 * DAY; case "none": return DAY; default: return 0; }
    }

    /** Finds it; done (if any) runs on the main thread. Someone waiting (done given) gets an answer within about 3 seconds. */
    static void find(Context context, String url, MusicLinks.App app, Done done) { find(context, url, app, 3000, done); }

    /**
     * budgetMs: how long the slow part (MusicBrainz) may take before an unfinished answer is given
     * (marked "partial": the app's search, or the song.link page); it's then finished in the
     * background, saved, and updated runs. Without done it all happens in the background lane.
     */
    static void find(Context context, String url, MusicLinks.App app, long budgetMs, Done done) {
        Context c = context.getApplicationContext();
        JSONObject ready = peek(c, url, app);
        if (ready != null) { if (done != null) main.post(() -> done.done(ready)); return; }
        String k = key(url, app);
        synchronized (memory) {
            List<Done> list = waiting.get(k);
            if (list != null) { if (done != null) list.add(done); return; }
            list = new ArrayList<>(); if (done != null) list.add(done); waiting.put(k, list);
        }
        (done == null ? later : now).execute(() -> {
            JSONObject result = lookUp(c, url, app, done == null ? 0 : budgetMs);
            boolean failed = "error".equals(result.optString("how")), partial = result.optBoolean("partial");
            if (!failed && !partial) save(c, url, app, result);
            List<Done> list;
            synchronized (memory) { if (!failed) memory.put(k, result); list = waiting.remove(k); }
            if (list != null) for (Done d : list) main.post(() -> d.done(result));
            if (partial) later.execute(() -> {
                JSONObject full = lookUp(c, url, app, 0);
                if ("error".equals(full.optString("how"))) { synchronized (memory) { memory.remove(k); } return; }
                save(c, url, app, full);
                synchronized (memory) { memory.put(k, full); }
                Runnable u = updated;
                if (u != null && !full.optString("how").equals(result.optString("how"))) main.post(u);
            });
        });
    }

    private static JSONObject lookUp(Context c, String url, MusicLinks.App app, long budgetMs) {
        JSONObject out = new JSONObject();
        long start = System.currentTimeMillis();
        MusicLinks.deadline.set(budgetMs > 0 ? start + budgetMs : 0L); MusicLinks.ranOut.set(false);
        try {
            MusicLinks.Net net = new MusicLinks.Http("MessageCenter/" + version(c) + " ( https://github.com/bags156/message-center )");
            out.put("at", start).put("v", 3);
            MusicLinks.Link link = MusicLinks.expand(MusicLinks.parse(url), net);
            MusicLinks.Item item = link == null ? null : MusicLinks.identify(link, net);
            if (link != null && link.app == app) { out.put("how", "exact").put("url", url).put("kind", link.kind.name()); return out; }
            // A YouTube Music link that turns out to be a podcast episode goes to your podcast app, if you've picked one
            // (when it's being opened for you; a link you send goes to their app, which still finds podcasts).
            if (item != null && item.kind.podcast() && !podcast(link) && app == chosen(c, false)) {
                if (off(c, true)) { out.put("how", "none").put("kind", item.kind.name()); return out; }
                MusicLinks.App pod = chosen(c, true);
                if (pod != null && pod != app) { app = pod; out.put("app", pod.name()); }
                if (link.app == app) { out.put("how", "exact").put("url", url).put("kind", item.kind.name()); return out; }
            }
            MusicLinks.Match m = item == null ? null : MusicLinks.find(item, app, net, java.util.Locale.getDefault().getCountry());
            out.put("kind", item == null ? (link == null || link.kind == null ? "" : link.kind.name()) : item.kind.name());
            if (m == null) out.put("how", "none");
            else out.put("how", m.how).put("url", m.url).put("alt", m.alt);
            // Not the exact song: its song.link page still opens it anywhere (in their app if it's there).
            if (item != null && item.kind == MusicLinks.Kind.SONG && (m == null || !m.exact())) {
                String page = MusicLinks.songLink(link, null);
                if (page == null && app != MusicLinks.App.APPLE_MUSIC) { MusicLinks.Match apple = MusicLinks.find(item, MusicLinks.App.APPLE_MUSIC, net, java.util.Locale.getDefault().getCountry()); page = MusicLinks.songLink(null, apple != null && apple.exact() ? apple.url : null); }
                if (page != null) out.put("universal", page);
            }
            if (MusicLinks.ranOut.get() && !out.optString("how").equals("exact")) out.put("partial", true);
            // For the problem report: how it went, never what the song was.
            Diagnostics.note("Music link: " + (link == null ? "?" : link.app.name()) + " → " + app.name() + " " + out.optString("how") + " in " + (System.currentTimeMillis() - start) + " ms");
        } catch (Exception e) {
            try { out.put("how", "error"); } catch (Exception ignored) {}
            Diagnostics.note("Music link lookup failed: " + e.getClass().getSimpleName());
        } finally { MusicLinks.deadline.set(0L); }
        return out;
    }

    private static void save(Context c, String url, MusicLinks.App app, JSONObject result) {
        try { File f = file(c, url, app); File dir = f.getParentFile(); if (dir != null && !dir.isDirectory()) dir.mkdirs(); Files.write(f.toPath(), result.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (Exception ignored) {}
    }

    private static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "1"; }
    }

    /** A song link arrived: look it up now, so it's ready by the time the chat is opened. */
    static void arrived(Context c, String text) {
        if (!prefs(c).getBoolean("link_previews", true)) return;
        String url = ChatText.firstUrl(text);
        MusicLinks.Link l = url.isEmpty() ? null : link(url);
        if (l == null) return;
        MusicLinks.App app = chosen(c, podcast(l));
        if (app != null && app != l.app) find(c, url, app, null);
        // Its name, too, so its card can say once you've heard it (HeardSongs).
        if (hearable(l, null)) name(c, url, null);
    }

    // A link's name: what its own service calls it, for the Songs tab, its playlist and "Heard".

    private static final Map<String, JSONObject> names = new HashMap<>();
    private static final Map<String, List<Done>> naming = new HashMap<>();
    private static File nameFile(Context c, String url) { return new File(new File(c.getCacheDir(), "music-v1"), MediaCache.hash("NAME " + url) + ".json"); }

    /** A song or podcast episode (something that plays, so can be heard), or a short link that may be one. name: its found name, if known. */
    static boolean hearable(MusicLinks.Link l, JSONObject name) {
        String kind = name == null ? "" : name.optString("kind");
        if (!kind.isEmpty()) return kind.equals("SONG") || kind.equals("EPISODE");
        return l != null && (l.kind == null || l.kind == MusicLinks.Kind.SONG || l.kind == MusicLinks.Kind.EPISODE);
    }

    /** What's known of a link's name ({title, artist, kind, video}), or null if it hasn't been asked yet. */
    static JSONObject peekName(Context c, String url) {
        synchronized (names) { JSONObject m = names.get(url); if (m != null) return m; }
        File f = nameFile(c, url);
        if (!f.isFile()) return null;
        try {
            JSONObject j = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (System.currentTimeMillis() - j.optLong("at") > (j.optString("title").isEmpty() ? DAY : 365 * DAY)) return null;
            synchronized (names) { names.put(url, j); }
            return j;
        } catch (Exception e) { return null; }
    }

    /**
     * Finds a link's name from its own service, one at a time in the background, and keeps it (names
     * don't change). done (if any) runs on the main thread; "title" is empty when it couldn't be found.
     * Only the link is sent (its service's ID for the song), never a message.
     */
    static void name(Context context, String url, Done done) {
        Context c = context.getApplicationContext();
        JSONObject known = peekName(c, url);
        if (known != null) { if (done != null) main.post(() -> done.done(known)); return; }
        synchronized (naming) {
            List<Done> w = naming.get(url);
            if (w != null) { if (done != null) w.add(done); return; }
            w = new ArrayList<>(); if (done != null) w.add(done); naming.put(url, w);
        }
        later.execute(() -> {
            JSONObject out = new JSONObject();
            boolean keep = true;
            try {
                out.put("at", System.currentTimeMillis());
                MusicLinks.Net net = new MusicLinks.Http("MessageCenter/" + version(c) + " ( https://github.com/bags156/message-center )");
                MusicLinks.Link link = MusicLinks.expand(MusicLinks.parse(url), net);
                MusicLinks.Item item = link == null ? null : MusicLinks.identify(link, net);
                if (item != null) out.put("title", item.title).put("artist", item.artist.isEmpty() ? item.show : item.artist).put("kind", item.kind.name());
                else if (link != null && link.kind != null) out.put("kind", link.kind.name());
                if (link != null && link.app == MusicLinks.App.YOUTUBE_MUSIC && link.id.matches("[A-Za-z0-9_-]{11}")) out.put("video", link.id);
            } catch (Exception e) { keep = false; } // no connection: asked again next time
            if (keep) try { File f = nameFile(c, url); File dir = f.getParentFile(); if (dir != null && !dir.isDirectory()) dir.mkdirs(); Files.write(f.toPath(), out.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
            if (keep) synchronized (names) { names.put(url, out); }
            List<Done> w;
            synchronized (naming) { w = naming.remove(url); }
            if (w != null && !w.isEmpty()) main.post(() -> { for (Done d : w) d.done(out); });
        });
    }

    /** The music service a song link is from, if it's a song, album, or artist link (not a podcast or playlist). */
    static MusicLinks.App musicService(String url) {
        MusicLinks.Link l = url == null || url.isEmpty() ? null : link(url);
        return l == null || !l.app.music || podcast(l) ? null : l.app;
    }

    /** Someone sent a song in a one-to-one chat: that's the service they use (until they send one from another). */
    static void learn(ChatSettings settings, String chatId, String text) {
        String url = ChatText.firstUrl(text);
        if (url.matches("(?i)https?://(www\\.)?(song\\.link|odesli\\.co)/.*")) return;
        MusicLinks.App app = musicService(url);
        if (app != null) settings.learnMusic(chatId, app.name());
    }

    private static final java.util.Set<String> scanned = new java.util.HashSet<>();

    /**
     * The music app the person in this one-to-one chat uses: as you set it in the chat's details,
     * or the service of the last song they sent (looked for back through the chat the first time).
     * Null when it isn't known or you've said to leave the songs you send as they are.
     */
    static MusicLinks.App theirs(ChatSettings settings, PairedStore store, String chatId) {
        String set = settings.theirMusic(chatId);
        if (set.equals("off")) return null;
        MusicLinks.App manual = MusicLinks.App.named(set);
        if (manual != null) return manual;
        MusicLinks.App learned = MusicLinks.App.named(settings.learnedMusic(chatId));
        if (learned != null) return learned;
        synchronized (scanned) { if (!scanned.add(chatId)) return null; }
        List<JSONObject> recent = store.messages(chatId, 400);
        for (int i = recent.size() - 1; i >= 0; i--) {
            JSONObject m = recent.get(i);
            if (PairedProtocol.outgoing(m)) continue;
            MusicLinks.App app = musicService(ChatText.firstUrl(PairedProtocol.text(m)));
            if (app != null) { settings.learnMusic(chatId, app.name()); return app; }
        }
        return null;
    }

    /** Opens the match in the app: the app itself when it's on this phone, otherwise its web page. */
    static boolean open(Activity a, JSONObject result, MusicLinks.App app) {
        String url = result.optString("url"), alt = result.optString("alt");
        boolean here = installed(a, app);
        if (here) for (String u : new String[]{url, alt}) {
            if (u.isEmpty()) continue;
            Intent pinned = new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(app.pkg);
            if (pinned.resolveActivity(a.getPackageManager()) == null) continue;
            try { a.startActivity(pinned); return true; } catch (Exception ignored) {}
        }
        for (String u : new String[]{url, alt}) {
            if (u.isEmpty()) continue;
            try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE)); return true; } catch (Exception ignored) {}
        }
        return false;
    }

    /** "Same song", "Same show", "The show", "Search": how close the match is, for the button. */
    static String how(JSONObject r) {
        String how = r.optString("how");
        if (how.equals("search")) return "Search";
        if (how.equals("show")) return "The show";
        if (!how.equals("exact")) return "";
        switch (r.optString("kind")) {
            case "ALBUM": return "Same album";
            case "ARTIST": return "Same artist";
            case "SHOW": return "Same show";
            case "EPISODE": return "Same episode";
            default: return "Same song";
        }
    }
}
