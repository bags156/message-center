package io.github.bags156.messagecenter;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shared queue: while it's on for a chat (a group or one person), song links sent there, by anyone,
 * from any music app, play next on this phone in the music app you play it in (YouTube Music, Spotify,
 * Apple Music…). One chat at a time. Each link is matched to the song in that app (as "Open in…"
 * matches them), marked with 👍 so whoever sent it knows it's in, and started when the song before it
 * ends (SharedQueuePlayer). Kept on this phone only.
 */
final class SharedQueue {
    private SharedQueue() {}

    static final String FINDING = "finding", WAITING = "waiting", PLAYING = "playing", PLAYED = "played", SKIPPED = "skipped", MISSING = "missing";
    private static final ExecutorService lane = CpuUse.one("Shared queue");

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences("shared_queue", Context.MODE_PRIVATE); }

    /** The chat the queue is on for, or "". */
    static String chat(Context c) { return prefs(c).getString("chat", ""); }
    static boolean on(Context c, String chat) { return chat != null && !chat.isEmpty() && chat.equals(chat(c)); }
    static long since(Context c) { return prefs(c).getLong("since", 0); }
    /** Paused: songs still join, but none starts by itself. */
    static boolean paused(Context c) { return prefs(c).getBoolean("paused", false); }
    static void setPaused(Context c, boolean paused) { prefs(c).edit().putBoolean("paused", paused).apply(); changed(c); }
    /** How the app last agreed to start a song (SharedQueuePlayer tries that first). */
    static String method(Context c, MusicLinks.App app) { return prefs(c).getString("method_" + app.name(), ""); }
    static void setMethod(Context c, MusicLinks.App app, String method) { prefs(c).edit().putString("method_" + app.name(), method).apply(); }

    /** Apps the queue can play in, in the order it picks one by itself. */
    static final MusicLinks.App[] PLAYERS = { MusicLinks.App.YOUTUBE_MUSIC, MusicLinks.App.SPOTIFY, MusicLinks.App.APPLE_MUSIC,
        MusicLinks.App.AMAZON_MUSIC, MusicLinks.App.TIDAL, MusicLinks.App.DEEZER, MusicLinks.App.SOUNDCLOUD };
    /** The ones on this phone. */
    static List<MusicLinks.App> players(Context c) {
        List<MusicLinks.App> out = new ArrayList<>();
        for (MusicLinks.App a : PLAYERS) if (MusicApps.installed(c, a)) out.add(a);
        return out;
    }
    /** The app the queue plays in: the one you picked while it's installed, else the first one installed; null if none. */
    static MusicLinks.App player(Context c) {
        MusicLinks.App picked = MusicLinks.App.named(prefs(c).getString("player", ""));
        if (picked != null && MusicApps.installed(c, picked)) return picked;
        List<MusicLinks.App> have = players(c);
        return have.isEmpty() ? null : have.get(0);
    }
    static void setPlayer(Context c, MusicLinks.App app) { prefs(c).edit().putString("player", app.name()).apply(); changed(c); }
    /** What to call the app in words: its name, or "your music app" when there's none. */
    static String playerName(Context c) { MusicLinks.App a = player(c); return a == null ? "your music app" : a.label; }

    private static final Pattern SPOTIFY_TRACK = Pattern.compile("(?:open\\.spotify\\.com/(?:intl-[a-z]{2}/)?track/|spotify:track:)([A-Za-z0-9]{22})");
    /** The track a Spotify link or URI is for, or "". */
    static String spotifyTrack(String url) {
        if (url == null) return "";
        Matcher m = SPOTIFY_TRACK.matcher(url);
        return m.find() ? m.group(1) : "";
    }

    static void start(Context c, String chat) { start(c, chat, false); }
    /** told: the chat was texted that it's on (so turning it off offers to text them too). */
    static void start(Context c, String chat, boolean told) {
        synchronized (SharedQueue.class) { prefs(c).edit().putString("chat", chat).putLong("since", System.currentTimeMillis()).putString("items", "[]").putBoolean("paused", false).putBoolean("told", told).apply(); }
        changed(c);
    }
    static boolean told(Context c) { return prefs(c).getBoolean("told", false); }

    /** The text to the chat when the queue goes on (to a group, or one person) or off: the last one you sent, else these. */
    static String message(Context c, boolean on, boolean group) {
        String kind = on ? (group ? "on_group" : "on_person") : "off";
        return prefs(c).getString("text_" + kind, defaultMessage(on, group));
    }
    static String defaultMessage(boolean on, boolean group) {
        if (!on) return "Queue's closed. Thanks for the songs!";
        return group ? "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next."
            : "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next.";
    }
    /** Keeps your wording for next time (back to the default if you put it back). */
    static void keepMessage(Context c, boolean on, boolean group, String text) {
        String kind = on ? (group ? "on_group" : "on_person") : "off";
        if (text.equals(defaultMessage(on, group))) prefs(c).edit().remove("text_" + kind).apply(); else prefs(c).edit().putString("text_" + kind, text).apply();
    }
    static void stop(Context c) {
        synchronized (SharedQueue.class) { prefs(c).edit().remove("chat").remove("since").remove("items").remove("paused").remove("told").apply(); }
        changed(c);
    }

    static synchronized List<JSONObject> items(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString("items", "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i)); } catch (Exception ignored) {}
        return out;
    }
    private static synchronized void save(Context c, List<JSONObject> items) {
        JSONArray a = new JSONArray(); for (JSONObject o : items) a.put(o);
        prefs(c).edit().putString("items", a.toString()).apply();
    }
    static synchronized JSONObject item(Context c, String key) { for (JSONObject o : items(c)) if (o.optString("key").equals(key)) return o; return null; }
    /** The song the queue started that's playing now, or null. */
    static JSONObject playing(Context c) { for (JSONObject o : items(c)) if (PLAYING.equals(o.optString("state"))) return o; return null; }
    /** The next song waiting its turn, or null. */
    static JSONObject next(Context c) { return nextOf(items(c)); }
    static JSONObject nextOf(List<JSONObject> items) { for (JSONObject o : items) if (WAITING.equals(o.optString("state"))) return o; return null; }
    static int waiting(Context c) { int n = 0; for (JSONObject o : items(c)) if (WAITING.equals(o.optString("state"))) n++; return n; }

    static void set(Context c, String key, String state) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) {
                try {
                    if (o.optString("key").equals(key)) o.put("state", state);
                    else if (PLAYING.equals(state) && PLAYING.equals(o.optString("state"))) o.put("state", PLAYED); // one playing at a time
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
    }
    static void remove(Context c, String key) {
        synchronized (SharedQueue.class) { List<JSONObject> items = items(c); items.removeIf(o -> o.optString("key").equals(key)); save(c, items); }
        changed(c);
    }

    /** What a song is called in the queue: its name and artist, or what's happening with it. */
    static String label(JSONObject o) {
        String title = o.optString("title"), artist = o.optString("artist");
        if (!title.isEmpty()) return artist.isEmpty() ? title : title + " · " + artist;
        switch (o.optString("state")) {
            case FINDING: return "Finding the song…";
            case MISSING: return "A link it couldn't find a song for";
            default: return "A song";
        }
    }

    private static final Pattern YOUTUBE = Pattern.compile("(?i)^https?://(?:(?:www|m|music)\\.)?(?:youtube\\.com/(?:watch\\?(?:[^#]*&)?v=|shorts/|embed/)|youtu\\.be/)([A-Za-z0-9_-]{11})");
    /** The video a YouTube or YouTube Music link plays (it plays in YouTube Music too), or "". */
    static String youtubeId(String url) {
        if (url == null) return "";
        Matcher m = YOUTUBE.matcher(url.trim());
        return m.find() ? m.group(1) : "";
    }

    /** The links in a message that may be songs: YouTube videos, song links from music apps, and their short links. */
    static List<String> songLinks(String text) {
        List<String> out = new ArrayList<>();
        for (String u : ChatText.urls(text == null ? "" : text)) {
            String url = u.toLowerCase(Locale.ROOT).startsWith("http") ? u : "https://" + u;
            if (!youtubeId(url).isEmpty()) { out.add(url); continue; }
            try { MusicLinks.Link l = MusicLinks.parse(url); if (l != null && (l.isShort() || l.kind == MusicLinks.Kind.SONG)) out.add(url); } catch (RuntimeException ignored) {}
        }
        return out;
    }

    /**
     * Whether a song had reached its end (its last 15 seconds) when it changed: the song ended rather
     * than someone skipping it. pos at posAt (elapsed-realtime ms), moving at speed while playing.
     */
    static boolean endedNaturally(long pos, long posAt, float speed, boolean playing, long dur, long now) {
        if (dur <= 0) return false;
        long at = playing && posAt > 0 ? pos + (long) ((now - posAt) * (speed <= 0 ? 1f : speed)) : pos;
        return at >= dur - 15_000;
    }

    /**
     * A message arrived in the chat the queue is on for: its song links join the queue (once each, only
     * messages sent since it was turned on), then are looked up in the background.
     */
    static void arrived(Context context, JSONObject message, JSONObject chat) {
        Context c = context.getApplicationContext();
        String id = message.optString("conversationID");
        if (!on(c, id) || message.optLong("timestamp") / 1000 < since(c)) return;
        List<String> links = songLinks(PairedProtocol.text(message));
        if (links.isEmpty()) return;
        String messageId = message.optString("messageID");
        boolean mine = PairedProtocol.outgoing(message, chat);
        String by = "You";
        if (!mine && chat != null) { JSONObject p = PairedProtocol.participant(chat, message.optString("participantID")); by = p == null ? "" : PairedProtocol.firstName(p); }
        List<JSONObject> added = new ArrayList<>();
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) if (o.optString("message").equals(messageId)) return;
            for (int i = 0; i < links.size(); i++) {
                try {
                    JSONObject o = new JSONObject().put("key", messageId + "#" + i).put("message", messageId).put("url", links.get(i))
                        .put("by", by).put("mine", mine).put("at", System.currentTimeMillis()).put("state", FINDING);
                    items.add(o); added.add(o);
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
        for (JSONObject o : added) lane.execute(() -> resolve(c, o.optString("key"), o.optString("url"), id, messageId, mine, 1));
    }

    /** The reply to someone whose link can't join (it isn't a song, or YouTube Music doesn't have it). */
    static String notFound(Context c) { return "Couldn't find that song on " + playerName(c) + ". Try a different link?"; }
    static final String TRY_AGAIN = "Couldn't add that song just now. Try sending it again?";


    /** Finds a link's song in the app the queue plays in (its link there, else its name to search for). Network: runs in the queue's lane. */
    private static void resolve(Context c, String key, String url, String chat, String messageId, boolean mine, int attempt) {
        boolean failed = false;
        MusicLinks.App app = player(c);
        boolean youtube = app == null || app == MusicLinks.App.YOUTUBE_MUSIC;
        String video = youtubeId(url), title = "", artist = "", play = "";
        long ms = 0;
        boolean song = false;
        try {
            String version;
            try { version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { version = "1"; }
            MusicLinks.Net net = new MusicLinks.Http("MessageCenter/" + version + " ( https://github.com/bags156/message-center )");
            MusicLinks.Link link = video.isEmpty() ? MusicLinks.expand(MusicLinks.parse(url), net)
                : new MusicLinks.Link(MusicLinks.App.YOUTUBE_MUSIC, MusicLinks.Kind.SONG, video, "", "", "https://music.youtube.com/watch?v=" + video);
            if (link != null && video.isEmpty() && link.app == MusicLinks.App.YOUTUBE_MUSIC && link.kind == MusicLinks.Kind.SONG) video = link.id;
            MusicLinks.Item item = link == null ? null : MusicLinks.identify(link, net);
            if (item != null && item.kind == MusicLinks.Kind.SONG) {
                song = true; title = item.title; artist = item.artist; ms = item.ms;
                if (youtube) {
                    if (video.isEmpty()) {
                        MusicLinks.Match m = MusicLinks.find(item, MusicLinks.App.YOUTUBE_MUSIC, net, Locale.getDefault().getCountry());
                        if (m != null && m.exact()) video = youtubeId(m.url);
                    }
                } else if (link.app == app && link.kind == MusicLinks.Kind.SONG && !link.url.isEmpty()) play = link.url; // already a link to it there
                else {
                    MusicLinks.Match m = MusicLinks.find(item, app, net, Locale.getDefault().getCountry());
                    if (m != null && m.exact()) play = m.url;
                }
            } else if (!video.isEmpty()) song = item == null; // a YouTube video it couldn't name still plays (in YouTube Music)
        } catch (Exception e) {
            Diagnostics.note("Shared queue: a song lookup failed: " + e.getClass().getSimpleName());
            song = !video.isEmpty();
            failed = !song;
        }
        // The connection failed (not the song): look once more in a little while before giving up.
        if (failed && attempt < 2) { new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> lane.execute(() -> resolve(c, key, url, chat, messageId, mine, attempt + 1)), 20_000); return; }
        boolean ok = song && (youtube ? !video.isEmpty() || !title.isEmpty() : !play.isEmpty() || !title.isEmpty());
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            boolean found = false;
            for (JSONObject o : items) {
                if (!o.optString("key").equals(key)) continue;
                try { o.put("video", video).put("play", play).put("app", app == null ? "" : app.name()).put("title", title).put("artist", artist).put("ms", ms).put("state", ok ? WAITING : MISSING); found = true; } catch (Exception ignored) {}
            }
            if (!found) return; // turned off, or removed, meanwhile
            save(c, items);
        }
        // For the problem report: how it went, never what the song was.
        Diagnostics.note("Shared queue: a link " + (ok ? video.isEmpty() && play.isEmpty() ? "joined (by name)" : "joined" : "wasn't a song it could find") + " for " + (app == null ? "no app" : app.name()));
        if (ok && !mine) PairedService.reactQuietly(chat, messageId, "\uD83D\uDC4D");
        // Their link can't be used: say so, as a reply to it, so they can send another.
        if (!ok && !mine && on(c, chat)) PairedService.sendOrQueue(c, chat, failed ? TRY_AGAIN : notFound(c), messageId, (v, e) -> { if (!e.isEmpty()) Diagnostics.note("Shared queue: the reply about a link didn't send"); });
        changed(c);
    }

    private static void changed(Context c) { PairedService.queueChanged(); }
}
