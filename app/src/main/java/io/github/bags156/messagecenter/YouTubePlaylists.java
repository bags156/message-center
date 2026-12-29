package io.github.bags156.messagecenter;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Songs people send, added to a YouTube playlist for each person ("Songs from Hannah Kay"), which
 * YouTube Music shows too. The adding is done by a small Google Apps Script that you publish in your
 * own Google account (script()), so it runs as you, with no developer setup: Message Center finds each
 * song on YouTube Music and sends the script just its video ID, the playlist's name and this phone's
 * private key (so no one else who finds the script's link can add to your playlists). Who's on is
 * chosen per person, by number, and covers what they send in any chat. Nothing is sent for anyone else.
 */
final class YouTubePlaylists {
    private YouTubePlaylists() {}

    private static final ExecutorService worker = CpuUse.one("yt-playlists");
    /** Made when first needed (not in unit tests, which have no main thread). */
    private static final class Main { static final Handler h = new Handler(Looper.getMainLooper()); }
    private static final long DAY = 24 * 60 * 60 * 1000L;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("yt_playlists", Context.MODE_PRIVATE); }

    /** This phone's private key for the script, made once. */
    static synchronized String key(Context c) {
        String k = prefs(c).getString("key", "");
        if (k.isEmpty()) {
            byte[] b = new byte[24];
            new SecureRandom().nextBytes(b);
            k = android.util.Base64.encodeToString(b, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
            prefs(c).edit().putString("key", k).apply();
        }
        return k;
    }

    static String link(Context c) { return prefs(c).getString("url", ""); }
    static boolean ready(Context c) { return !link(c).isEmpty(); }
    static String channel(Context c) { return prefs(c).getString("channel", ""); }
    /** The script's version (from connecting): 2 and up searches YouTube for songs with no exact match. */
    static int version(Context c) { return prefs(c).getInt("version", 1); }
    /** The script that's pasted is older than the one Message Center gives now. */
    static boolean oldScript(Context c) { return ready(c) && version(c) < SCRIPT_VERSION; }
    static final int SCRIPT_VERSION = 2;
    /** The last thing that went wrong (for Settings), or "". */
    static String problem(Context c) { return prefs(c).getString("problem", ""); }

    /** A web app link from Apps Script: https://script.google.com/macros/s/…/exec. Plain Java. */
    static boolean looksRight(String url) {
        return url != null && url.trim().matches("https://script\\.google\\.com/(a/[^/]+/)?macros/s/[A-Za-z0-9_-]{20,}/exec/?");
    }

    /** Turns it off: forgets the link (the people chosen and the key stay, for turning it back on). */
    static void forget(Context c) { prefs(c).edit().remove("url").remove("channel").remove("problem").remove("version").apply(); }

    /** The script to paste into script.google.com, with this phone's key in it. */
    static String script(Context c) {
        return "// Message Center: adds the songs people send you to a YouTube playlist for each person.\n"
            + "// 1. Here in Apps Script: Services (+) > YouTube Data API v3 > Add.\n"
            + "// 2. Deploy > New deployment > Select type: Web app. Execute as: Me. Who has access: Anyone.\n"
            + "//    Deploy, then allow it (Google warns it isn't verified: it's your own script; Advanced > Go to it).\n"
            + "// 3. Copy the Web app URL into Message Center.\n"
            + "// KEY is your phone's private key: only Message Center on your phone can add songs.\n"
            + "const KEY = '" + key(c) + "';\n\n"
            + "function doPost(e) {\n"
            + "  try {\n"
            + "    const req = JSON.parse(e.postData.contents);\n"
            + "    if (req.key !== KEY) return reply({ ok: false, error: 'wrong key' });\n"
            + "    if (req.ping) {\n"
            + "      const me = YouTube.Channels.list('snippet', { mine: true });\n"
            + "      return reply({ ok: true, version: 2, channel: me.items && me.items.length ? me.items[0].snippet.title : '' });\n"
            + "    }\n"
            + "    let video = req.video;\n"
            + "    if (!video && req.query) {\n"
            + "      // No exact match on YouTube Music: YouTube's own search finds the song.\n"
            + "      const found = YouTube.Search.list('id', { q: req.query, type: 'video', videoCategoryId: '10', maxResults: 1 });\n"
            + "      if (!found.items || !found.items.length || !found.items[0].id.videoId) return reply({ ok: false, error: 'not found on YouTube' });\n"
            + "      video = found.items[0].id.videoId;\n"
            + "    }\n"
            + "    if (!video) return reply({ ok: false, error: 'no song' });\n"
            + "    const lock = LockService.getScriptLock();\n"
            + "    lock.waitLock(30000);\n"
            + "    try {\n"
            + "      const playlist = playlistFor(String(req.playlist || 'Songs from Message Center'));\n"
            + "      const have = YouTube.PlaylistItems.list('id', { playlistId: playlist, videoId: video, maxResults: 1 });\n"
            + "      if (have.items && have.items.length) return reply({ ok: true, already: true });\n"
            + "      YouTube.PlaylistItems.insert({ snippet: { playlistId: playlist, resourceId: { kind: 'youtube#video', videoId: video } } }, 'snippet');\n"
            + "      return reply({ ok: true, video: video, searched: !req.video });\n"
            + "    } finally {\n"
            + "      lock.releaseLock();\n"
            + "    }\n"
            + "  } catch (err) {\n"
            + "    return reply({ ok: false, error: String((err && err.message) || err) });\n"
            + "  }\n"
            + "}\n\n"
            + "function playlistFor(title) {\n"
            + "  const props = PropertiesService.getScriptProperties();\n"
            + "  const saved = props.getProperty('playlist:' + title);\n"
            + "  if (saved) {\n"
            + "    const found = YouTube.Playlists.list('id', { id: saved });\n"
            + "    if (found.items && found.items.length) return saved;\n"
            + "  }\n"
            + "  let page;\n"
            + "  do {\n"
            + "    const mine = YouTube.Playlists.list('id,snippet', { mine: true, maxResults: 50, pageToken: page });\n"
            + "    for (const p of mine.items || []) if (p.snippet.title === title) { props.setProperty('playlist:' + title, p.id); return p.id; }\n"
            + "    page = mine.nextPageToken;\n"
            + "  } while (page);\n"
            + "  const made = YouTube.Playlists.insert({ snippet: { title: title, description: 'Songs sent to you, added by Message Center.' }, status: { privacyStatus: 'private' } }, 'snippet,status');\n"
            + "  props.setProperty('playlist:' + title, made.id);\n"
            + "  return made.id;\n"
            + "}\n\n"
            + "function reply(o) {\n"
            + "  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);\n"
            + "}\n";
    }

    interface Done { void done(String channel, String error); }

    /** Checks a pasted link: the script answers with its key and says whose YouTube it is. done on the main thread. */
    static void connect(Context context, String url, Done done) {
        Context c = context.getApplicationContext();
        String u = url.trim();
        worker.execute(() -> {
            String channel = null, error = null;
            int version = 1;
            try {
                JSONObject r = call(u, new JSONObject().put("key", key(c)).put("ping", true));
                if (r.optBoolean("ok")) { channel = r.optString("channel"); version = r.optInt("version", 1); }
                else error = explain(r.optString("error"));
            } catch (Exception e) { error = explain(e.getMessage()); }
            if (channel != null) {
                prefs(c).edit().putString("url", u).putString("channel", channel).putInt("version", version).remove("problem").apply();
                Diagnostics.note("YouTube playlists: connected (script " + version + ")");
                // A newer script can find songs the last one couldn't: try them again.
                if (version >= SCRIPT_VERSION) retrySkipped(c);
            }
            String ch = channel, er = error;
            Main.h.post(() -> done.done(ch, er));
            if (channel != null) kick(c);
        });
    }

    private static String explain(String e) {
        String s = e == null ? "" : e;
        if (s.contains("wrong key")) return "The script has a different key. Copy the script from Message Center again and paste it over the old one, then deploy a new version.";
        if (s.contains("YouTube is not defined")) return "The script's YouTube service isn't on. In Apps Script: Services (+) › YouTube Data API v3 › Add, then deploy a new version.";
        if (s.toLowerCase(java.util.Locale.ROOT).contains("quota")) return "YouTube's daily limit is used up. It goes on by itself tomorrow.";
        if (s.startsWith("HTTP 401") || s.startsWith("HTTP 403") || s.contains("not JSON")) return "The script didn't answer. Check it's deployed as a Web app with Who has access: Anyone, and that you allowed it.";
        if (s.isEmpty()) return "The script didn't answer. Check the connection and try again.";
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    // People

    /** People whose songs go to playlists: number key → {name, playlist}. */
    private static JSONObject people(Context c) {
        try { return new JSONObject(prefs(c).getString("people", "{}")); } catch (Exception e) { return new JSONObject(); }
    }
    static boolean on(Context c, String number) { return people(c).has(Nicknames.key(number)); }
    static String playlistName(Context c, String number) { JSONObject p = people(c).optJSONObject(Nicknames.key(number)); return p == null ? "" : p.optString("playlist"); }
    /** The playlist's name for someone: "Songs from Hannah Kay". Plain Java. */
    static String nameFor(String person) { return "Songs from " + (person == null || person.trim().isEmpty() ? "someone" : person.trim()); }

    static void set(Context c, String number, String person, boolean on) {
        String k = Nicknames.key(number);
        if (k.isEmpty()) return;
        JSONObject all = people(c);
        try { if (on) all.put(k, new JSONObject().put("name", person).put("playlist", nameFor(person))); else all.remove(k); } catch (Exception ignored) {}
        prefs(c).edit().putString("people", all.toString()).apply();
    }

    /** Everyone on, as [number key, name, playlist], by name. */
    static List<String[]> everyone(Context c) {
        JSONObject all = people(c);
        List<String[]> out = new ArrayList<>();
        for (Iterator<String> it = all.keys(); it.hasNext(); ) { String k = it.next(); JSONObject p = all.optJSONObject(k); if (p != null) out.add(new String[]{k, p.optString("name"), p.optString("playlist")}); }
        out.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
        return out;
    }

    // Songs

    /** A new message: songs in it from someone who's on go in their playlist. */
    static void arrived(Context c, JSONObject chat, JSONObject message) {
        if (!ready(c) || chat == null) return;
        JSONObject p = PairedProtocol.participant(chat, message.optString("participantID"));
        String number = PairedProtocol.number(p);
        if (number.isEmpty() || !on(c, number)) return;
        List<String> urls = new ArrayList<>();
        for (String url : ChatText.urls(PairedProtocol.text(message))) { MusicLinks.Link l = MusicApps.link(url); if (l != null && (l.kind == null || l.kind == MusicLinks.Kind.SONG || l.kind == MusicLinks.Kind.ALBUM)) urls.add(url); }
        if (!urls.isEmpty()) add(c, urls, playlistName(c, number));
    }

    /** Songs to add (oldest first); ones already added to this playlist are skipped. */
    static synchronized void add(Context context, List<String> urls, String playlist) {
        Context c = context.getApplicationContext();
        JSONArray q = queue(c);
        JSONObject done = done(c);
        int added = 0;
        for (String url : urls) {
            String id = url + "|" + playlist;
            if (done.has(MediaCache.hash(id)) || queued(q, id)) continue;
            try { q.put(new JSONObject().put("url", url).put("playlist", playlist).put("at", System.currentTimeMillis()).put("next", 0).put("tries", 0)); added++; } catch (Exception ignored) {}
        }
        if (added == 0) return;
        prefs(c).edit().putString("queue", q.toString()).apply();
        kick(c);
    }

    /** In the playlist already, waiting to go in, or set aside (tried again when a newer script connects). */
    static synchronized boolean handled(Context c, String url, String playlist) {
        String id = url + "|" + playlist, h = MediaCache.hash(id);
        return done(c).has(h) || skipped(c).has(h) || queued(queue(c), id);
    }

    /** Songs waiting to go in (no connection yet, or YouTube's daily limit). */
    static int waiting(Context c) { return queue(c).length(); }
    /** Where a song stands for a playlist: "added", "aside", "waiting:<tries>", or "" (never sent). */
    static synchronized String status(Context c, String url, String playlist) {
        String id = url + "|" + playlist, h = MediaCache.hash(id);
        if (done(c).has(h)) return "added";
        if (skipped(c).has(h)) return "aside";
        JSONArray q = queue(c);
        for (int i = 0; i < q.length(); i++) { JSONObject o = q.optJSONObject(i); if (o != null && id.equals(o.optString("url") + "|" + o.optString("playlist"))) return "waiting:" + o.optInt("tries"); }
        return "";
    }
    /** One song, tried again now. */
    static void retryOne(Context c, String url, String playlist) {
        java.util.Map<String, List<String>> one = new java.util.HashMap<>();
        one.put(playlist, java.util.Collections.singletonList(url));
        retry(c, one);
        tryNow(c);
    }
    /** Stops trying these (not on YouTube, or a link that's gone): counted as done, so they're never shown or tried again. */
    static synchronized void giveUp(Context c, java.util.Map<String, List<String>> byPlaylist) {
        JSONObject all = skipped(c), done = done(c);
        for (java.util.Map.Entry<String, List<String>> e : byPlaylist.entrySet()) for (String url : e.getValue()) {
            String h = MediaCache.hash(url + "|" + e.getKey());
            all.remove(h);
            try { done.put(h, -System.currentTimeMillis()); } catch (Exception ignored) {} // negative: given up, not added
        }
        prefs(c).edit().putString("skipped", all.toString()).putString("done", done.toString()).apply();
    }
    /** Why a song was set aside (see skip), or "". */
    static synchronized String why(Context c, String url, String playlist) { JSONObject o = skipped(c).optJSONObject(MediaCache.hash(url + "|" + playlist)); return o == null ? "" : o.optString("why", "old"); }
    /** This song was set aside: no match on YouTube (or a week of problems). */
    static synchronized boolean setAside(Context c, String url, String playlist) { return skipped(c).has(MediaCache.hash(url + "|" + playlist)); }
    /** Puts this chat's set-aside songs back in line (YouTube may find them now). */
    static synchronized void retry(Context c, java.util.Map<String, List<String>> byPlaylist) {
        JSONObject all = skipped(c);
        for (java.util.Map.Entry<String, List<String>> e : byPlaylist.entrySet()) for (String url : e.getValue()) all.remove(MediaCache.hash(url + "|" + e.getKey()));
        prefs(c).edit().putString("skipped", all.toString()).apply();
        for (java.util.Map.Entry<String, List<String>> e : byPlaylist.entrySet()) add(c, e.getValue(), e.getKey());
    }
    /** This song is waiting to go in this playlist. */
    static synchronized boolean waiting(Context c, String url, String playlist) { return queued(queue(c), url + "|" + playlist); }
    /** Tries every waiting song now, rather than at its next turn. */
    static synchronized void tryNow(Context context) {
        Context c = context.getApplicationContext();
        JSONArray q = queue(c);
        for (int i = 0; i < q.length(); i++) { JSONObject o = q.optJSONObject(i); if (o != null) try { o.put("next", 0); } catch (Exception ignored) {} }
        prefs(c).edit().putString("queue", q.toString()).apply();
        kick(c);
    }

    /** Songs that couldn't be matched (an older script, or YouTube found nothing), kept to try again. */
    private static JSONObject skipped(Context c) { try { return new JSONObject(prefs(c).getString("skipped", "{}")); } catch (Exception e) { return new JSONObject(); } }
    static int skippedCount(Context c) { return skipped(c).length(); }
    private static synchronized void skip(Context c, JSONObject item) { skip(c, item, "failed"); }
    /** why: "old" (the script can't search yet), "noname" (no name to search by), "notfound" (YouTube found nothing), "failed" (a week of problems). */
    private static synchronized void skip(Context c, JSONObject item, String why) {
        JSONObject all = skipped(c);
        try { all.put(MediaCache.hash(item.optString("url") + "|" + item.optString("playlist")), new JSONObject().put("url", item.optString("url")).put("playlist", item.optString("playlist")).put("why", why)); } catch (Exception ignored) {}
        prefs(c).edit().putString("skipped", all.toString()).apply();
    }
    /** Puts the skipped songs back in line. */
    static synchronized void retrySkipped(Context c) {
        JSONObject all = skipped(c);
        if (all.length() == 0) return;
        prefs(c).edit().remove("skipped").apply();
        java.util.Map<String, List<String>> byPlaylist = new java.util.LinkedHashMap<>();
        for (Iterator<String> it = all.keys(); it.hasNext(); ) { JSONObject o = all.optJSONObject(it.next()); if (o != null) byPlaylist.computeIfAbsent(o.optString("playlist"), k -> new ArrayList<>()).add(o.optString("url")); }
        for (java.util.Map.Entry<String, List<String>> e : byPlaylist.entrySet()) add(c, e.getValue(), e.getKey());
    }

    private static boolean queued(JSONArray q, String id) {
        for (int i = 0; i < q.length(); i++) { JSONObject o = q.optJSONObject(i); if (o != null && id.equals(o.optString("url") + "|" + o.optString("playlist"))) return true; }
        return false;
    }
    private static JSONArray queue(Context c) { try { return new JSONArray(prefs(c).getString("queue", "[]")); } catch (Exception e) { return new JSONArray(); } }
    private static JSONObject done(Context c) { try { return new JSONObject(prefs(c).getString("done", "{}")); } catch (Exception e) { return new JSONObject(); } }

    private static boolean running;
    private static final Runnable later = () -> {};

    /** Works through the waiting songs, one at a time, in the background. */
    static void kick(Context context) {
        Context c = context.getApplicationContext();
        synchronized (YouTubePlaylists.class) { if (running || !ready(c)) return; running = true; }
        worker.execute(() -> {
            long wakeAt = 0;
            try { wakeAt = work(c); } finally { synchronized (YouTubePlaylists.class) { running = false; } }
            if (wakeAt > 0) { Main.h.removeCallbacksAndMessages(later); Main.h.postAtTime(() -> kick(c), later, android.os.SystemClock.uptimeMillis() + Math.max(5_000, wakeAt - System.currentTimeMillis())); }
        });
    }

    /** Adds what's due; returns when to look again (0: nothing left). */
    private static long work(Context c) {
        while (true) {
            JSONObject item;
            synchronized (YouTubePlaylists.class) {
                JSONArray q = queue(c);
                item = null;
                long soonest = 0, now = System.currentTimeMillis();
                for (int i = 0; i < q.length(); i++) {
                    JSONObject o = q.optJSONObject(i);
                    if (o == null) continue;
                    if (o.optLong("next") <= now) { item = o; break; }
                    if (soonest == 0 || o.optLong("next") < soonest) soonest = o.optLong("next");
                }
                if (item == null) return soonest;
            }
            String outcome = addOne(c, item);
            synchronized (YouTubePlaylists.class) {
                JSONArray q = queue(c), kept = new JSONArray();
                String id = item.optString("url") + "|" + item.optString("playlist");
                for (int i = 0; i < q.length(); i++) {
                    JSONObject o = q.optJSONObject(i);
                    if (o == null) continue;
                    if (!id.equals(o.optString("url") + "|" + o.optString("playlist"))) { kept.put(o); continue; }
                    if (outcome.equals("added") || outcome.equals("skip")) continue;
                    int tries = o.optInt("tries") + 1;
                    // A week of trying: set aside (shown, and tried again with a newer script) rather than lost.
                    if (tries > 8 && !outcome.equals("quota")) { skip(c, o); continue; }
                    // The script turned down this exact video: next time YouTube searches by name, soon.
                    boolean byName = outcome.equals("refused") && version(c) >= 2 && !o.optBoolean("search");
                    try { o.put("tries", tries).put("next", System.currentTimeMillis() + (outcome.equals("quota") ? untilTomorrow() : byName ? 30_000 : backoff(tries))); if (byName) o.put("search", true); } catch (Exception ignored) {}
                    kept.put(o);
                }
                SharedPreferences.Editor e = prefs(c).edit().putString("queue", kept.toString());
                if (outcome.equals("added")) {
                    JSONObject done = done(c);
                    try { done.put(MediaCache.hash(id), System.currentTimeMillis()); } catch (Exception ignored) {}
                    e.putString("done", done.toString()).remove("problem");
                }
                e.apply();
            }
            if (outcome.equals("stop")) return 0; // the script itself needs fixing: wait for Settings (or the next song)
        }
    }

    /** One song: found on YouTube Music, then sent to the script. "added", "skip" (not a song there), "retry", "quota" or "stop". */
    private static String addOne(Context c, JSONObject item) {
        String url = item.optString("url"), playlist = item.optString("playlist");
        MusicLinks.Link l = MusicApps.link(url);
        String video = null;
        // An album: its songs go in one by one, each found like any song; the album itself then counts as done.
        if (l != null && (l.kind == MusicLinks.Kind.ALBUM || l.kind == null && "ALBUM".equals(kindOf(c, url)))) return addAlbum(c, item);
        // After the script turned down its exact video (unavailable, or not allowed in playlists), it goes by name.
        boolean byName = item.optBoolean("search");
        if (byName) video = null;
        else if (l != null && l.app == MusicLinks.App.YOUTUBE_MUSIC && l.kind == MusicLinks.Kind.SONG) video = l.id;
        else {
            JSONObject[] found = new JSONObject[1];
            CountDownLatch wait = new CountDownLatch(1);
            MusicApps.find(c, url, MusicLinks.App.YOUTUBE_MUSIC, 0, r -> { found[0] = r; wait.countDown(); });
            try { wait.await(90, TimeUnit.SECONDS); } catch (InterruptedException e) { return "retry"; }
            JSONObject r = found[0];
            if (r == null || r.optString("how").equals("error")) return "retry";
            String kind = r.optString("kind");
            if (!kind.isEmpty() && !kind.equals("SONG")) return "skip";
            MusicLinks.Link there = MusicLinks.parse(r.optString("url"));
            if (there != null && there.app == MusicLinks.App.YOUTUBE_MUSIC && there.kind == MusicLinks.Kind.SONG) video = there.id;
        }
        String query = "";
        if (video == null || !video.matches("[A-Za-z0-9_-]{11}")) {
            video = null;
            // No exact match on YouTube Music: the script (2 and up) has YouTube search for it by name.
            JSONObject n = nameOf(c, url);
            if (n != null && !"SONG".equals(n.optString("kind", "SONG"))) return "skip";
            query = n == null ? "" : (n.optString("title") + " " + n.optString("artist")).trim();
            // No name from its own service: the name its link's page gives ("Song", "Artist · Song · 2024").
            if (query.isEmpty()) query = pageName(c, url);
            if (query.isEmpty()) { Diagnostics.note("YouTube playlists: a song had no exact match on YouTube Music and no name to search by, set aside"); skip(c, item, "noname"); return "skip"; }
            if (freshVersion(c) < 2) {
                Diagnostics.note("YouTube playlists: a song had no exact match on YouTube Music; the script is too old to search, set aside");
                prefs(c).edit().putString("problem", "The script at your link is still the old one. In Apps Script, edit the existing deployment (Deploy \u203a Manage deployments \u203a pencil) and pick New version. If you made a New deployment instead, its link changed: copy that Web app URL and paste it in Message Center.").apply();
                skip(c, item, "old");
                return "skip";
            }
        }
        long started = System.currentTimeMillis();
        try {
            JSONObject body = new JSONObject().put("key", key(c)).put("playlist", playlist);
            if (video != null) body.put("video", video); else body.put("query", query);
            JSONObject r = call(link(c), body);
            if (r.optBoolean("ok")) {
                Diagnostics.note("YouTube playlists: song " + (r.optBoolean("already") ? "was already there" : "added") + (r.optBoolean("searched") ? " (found by YouTube's search)" : "") + " in " + (System.currentTimeMillis() - started) / 100 / 10.0 + "s");
                return "added";
            }
            String error = r.optString("error");
            if (error.contains("not found on YouTube")) { Diagnostics.note("YouTube playlists: YouTube's search found nothing, set aside"); skip(c, item, "notfound"); return "skip"; }
            prefs(c).edit().putString("problem", explain(error)).apply();
            Diagnostics.note("YouTube playlists: the script said no (" + explain(error) + ")");
            if (error.toLowerCase(java.util.Locale.ROOT).contains("quota")) return "quota";
            if (error.contains("wrong key") || error.contains("YouTube is not defined")) return "stop";
            return "refused";
        } catch (Exception e) {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (why.startsWith("HTTP 4") || why.contains("not JSON")) prefs(c).edit().putString("problem", explain(why)).apply();
            Diagnostics.note("YouTube playlists: couldn't reach the script (" + (why.length() > 60 ? why.substring(0, 60) : why) + ")");
            return "retry";
        }
    }

    private static long versionCheckedAt;
    /**
     * The script's version, asked again when it seems old (at most once a minute): you may have pasted the
     * newer one into Apps Script since connecting, and this way it's used without connecting again. Background.
     */
    private static int freshVersion(Context c) {
        if (version(c) >= SCRIPT_VERSION || System.currentTimeMillis() - versionCheckedAt < 60_000) return version(c);
        versionCheckedAt = System.currentTimeMillis();
        try {
            JSONObject r = call(link(c), new JSONObject().put("key", key(c)).put("ping", true));
            if (r.optBoolean("ok")) {
                int v = r.optInt("version", 1);
                SharedPreferences.Editor e = prefs(c).edit().putInt("version", v).putString("channel", r.optString("channel", channel(c)));
                if (v >= SCRIPT_VERSION) e.remove("problem");
                e.apply();
                Diagnostics.note("YouTube playlists: the script is version " + v);
            }
        } catch (Exception ignored) {}
        return version(c);
    }

    /**
     * A song's name from its link's page, for YouTube to search by when its service didn't say: the page's
     * title, plus the artist where the page puts it first in its description ("Artist · Song · 2024"). Background.
     */
    private static String pageName(Context c, String url) {
        JSONObject p = LinkPreviews.peekSaved(c, url);
        if (p == null) {
            JSONObject[] got = new JSONObject[1];
            CountDownLatch wait = new CountDownLatch(1);
            LinkPreviews.load(c, url, r -> { got[0] = r; wait.countDown(); });
            try { wait.await(30, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            p = got[0];
        }
        return p == null ? "" : searchName(p.optString("title"), p.optString("description"));
    }
    /** Plain Java: "Breathe" + "Malcolm Todd · Song · 2025" → "Breathe Malcolm Todd"; services' names and "on Apple Music" taken off. */
    static String searchName(String title, String description) {
        String t = title == null ? "" : title.replace("\u200e", "").replaceAll("(?i)\\s*[|\u2013\u2014-]\\s*(spotify|apple music|youtube music|youtube|deezer|tidal|amazon music|soundcloud)\\s*$", "")
            .replaceAll("(?i)\\s+on (apple music|spotify|deezer|tidal|amazon music)$", "").replaceAll("(?i)\\s*-\\s*song and lyrics by\\s*", " ").trim();
        String d = description == null ? "" : description.trim();
        String artist = "";
        if (d.contains("\u00b7")) { String first = d.substring(0, d.indexOf('\u00b7')).trim(); if (!first.isEmpty() && first.length() <= 60) artist = first; }
        String q = (t + " " + artist).trim().replaceAll("\\s+", " ");
        return q.length() > 120 ? q.substring(0, 120) : q;
    }

    /** A link's name (title, artist, kind), found now if it hasn't been. Background thread. */
    private static JSONObject nameOf(Context c, String url) {
        JSONObject known = MusicApps.peekName(c, url);
        if (known != null && !known.optString("title").isEmpty()) return known;
        JSONObject[] got = new JSONObject[1];
        CountDownLatch wait = new CountDownLatch(1);
        MusicApps.name(c, url, r -> { got[0] = r; wait.countDown(); });
        try { wait.await(60, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return got[0] == null || got[0].optString("title").isEmpty() ? null : got[0];
    }

    private static String kindOf(Context c, String url) { JSONObject n = MusicApps.peekName(c, url); return n == null ? "" : n.optString("kind"); }

    /** An album's songs (from Apple's catalog), lined up for the same playlist. */
    private static String addAlbum(Context c, JSONObject item) {
        String url = item.optString("url"), playlist = item.optString("playlist");
        List<String> songs;
        try {
            MusicLinks.Net net = new MusicLinks.Http("MessageCenter/" + BuildConfig.VERSION_NAME + " ( https://github.com/bags156/message-center )");
            songs = MusicLinks.albumSongs(MusicLinks.expand(MusicLinks.parse(url), net), net);
        } catch (Exception e) { return "retry"; }
        if (songs.isEmpty()) { Diagnostics.note("YouTube playlists: an album's songs couldn't be found, set aside"); skip(c, item, "noalbum"); return "skip"; }
        Diagnostics.note("YouTube playlists: an album's " + songs.size() + " songs lined up");
        add(c, songs, playlist);
        return "added";
    }

    /** Minutes, then hours, between tries. Plain Java. */
    static long backoff(int tries) { long[] steps = {60_000, 5 * 60_000, 30 * 60_000, 2 * 3600_000L, 6 * 3600_000L, 12 * 3600_000L, DAY}; return steps[Math.min(Math.max(tries, 1), steps.length) - 1]; }
    /** YouTube's daily limit starts over at midnight Pacific time; a little after that. */
    private static long untilTomorrow() {
        java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/Los_Angeles"));
        long now = cal.getTimeInMillis();
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1); cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 10); cal.set(java.util.Calendar.SECOND, 0);
        return cal.getTimeInMillis() - now;
    }

    /**
     * A POST to the script. Apps Script runs it, then answers with a redirect to where its reply is
     * waiting, which is fetched with a GET.
     */
    private static JSONObject call(String url, JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(20_000); h.setReadTimeout(60_000);
        h.setRequestMethod("POST"); h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = h.getResponseCode();
        String text;
        if (code >= 300 && code < 400) {
            String where = h.getHeaderField("Location");
            h.disconnect();
            if (where == null) throw new IOException("HTTP " + code);
            HttpURLConnection g = (HttpURLConnection) new URL(where).openConnection();
            g.setConnectTimeout(20_000); g.setReadTimeout(60_000);
            code = g.getResponseCode();
            text = read(code < 400 ? g.getInputStream() : g.getErrorStream());
            g.disconnect();
        } else {
            text = read(code < 400 ? h.getInputStream() : h.getErrorStream());
            h.disconnect();
        }
        if (code != 200) throw new IOException("HTTP " + code);
        try { return new JSONObject(text); } catch (Exception e) { throw new IOException("not JSON"); }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream s = in) { ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n; while ((n = s.read(b)) > 0 && out.size() < 1_000_000) out.write(b, 0, n); return out.toString("UTF-8"); }
    }
}
