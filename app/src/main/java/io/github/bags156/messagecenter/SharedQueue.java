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
    private static String pidOf(Context c, String key) { JSONObject o = item(c, key); return o == null ? "" : o.optString("pid"); }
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
        synchronized (SharedQueue.class) { prefs(c).edit().putString("chat", chat).putLong("since", System.currentTimeMillis()).putString("items", "[]").putBoolean("paused", false).putBoolean("told", told)
            .remove("snoozed").remove("strikes").remove("said").remove("seen").remove("log").remove("dm").apply(); }
        changed(c);
    }
    static boolean told(Context c) { return prefs(c).getBoolean("told", false); }

    /** The text to the chat when the queue goes on (to a group, or one person) or off: the last one you sent, else these. */
    static String message(Context c, boolean on, boolean group) {
        String kind = on ? (group ? "on_group" : "on_person") : "off";
        String saved = prefs(c).getString("text_" + kind, "");
        return saved.isEmpty() || OLD_DEFAULTS.contains(saved) ? defaultMessage(on, group) : saved;
    }
    /** Earlier default wordings: kept as-is, they'd hide the newer default. */
    private static final java.util.Set<String> OLD_DEFAULTS = new java.util.HashSet<>(java.util.Arrays.asList(
        "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next.",
        "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next.",
        "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next. Text /queue to see what's up.",
        "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next. Text /queue to see what's up.",
        "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next. Curious what's left in the queue? Send /queue.",
        "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next. Curious what's left in the queue? Send /queue.",
        "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next. Send /queue to see what's left, or /help for more.",
        "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next. Send /queue to see what's left, or /help for more.",
        "Queue's open! Drop any song link in here (Spotify, Apple Music, YouTube, whatever) and it'll play next. Send /help to see all the commands."));
    static String defaultMessage(boolean on, boolean group) {
        if (!on) return "Queue's closed. Thanks for the songs!";
        return group ? "Queue's open! Drop any song link in here or text it to me (Spotify, Apple Music, YouTube, whatever) and it'll play next. Send /help to see all the commands."
            : "Queue's open! Send me any song link (Spotify, Apple Music, YouTube, whatever) and it'll play next. Send /help to see all the commands.";
    }
    /** Keeps your wording for next time (back to the default if you put it back). */
    static void keepMessage(Context c, boolean on, boolean group, String text) {
        String kind = on ? (group ? "on_group" : "on_person") : "off";
        if (text.equals(defaultMessage(on, group))) prefs(c).edit().remove("text_" + kind).apply(); else prefs(c).edit().putString("text_" + kind, text).apply();
    }
    // --- Keeping it quiet: the chat's notifications, and replies to one person instead of everyone ------

    /** While the queue's on, its chat posts no notifications (mentions and alert words still do). On at first. */
    static boolean quietOn(Context c) { return prefs(c).getBoolean("quiet", true); }
    static void setQuiet(Context c, boolean on) { prefs(c).edit().putBoolean("quiet", on).apply(); }
    static boolean quiets(Context c, String chatId) { return quietOn(c) && on(c, chatId); }

    /**
     * Replies go to the one person instead of the whole group: "your song's on", what /mine and the other
     * commands answer, "couldn't find that song", skip-vote counts and snoozes come as a text to them, and
     * reactions stay off the group (every one pings everyone). The opening message and the recap still go
     * to the group. On at first.
     */
    static boolean privateOn(Context c) { return prefs(c).getBoolean("private", true); }
    static void setPrivate(Context c, boolean on) { prefs(c).edit().putBoolean("private", on).apply(); }

    /** The queue's group member a one-to-one chat is with (their entry in the group), or null. */
    static JSONObject memberFor(Context c, JSONObject chat) {
        JSONObject other = PairedProtocol.other(chat);
        if (other == null) return null;
        JSONObject group = groupChat(c);
        return group == null ? null : sameNumberIn(group, PairedProtocol.number(other));
    }
    /** The queue's chat as stored (from the connection, else straight from the store). */
    static JSONObject groupChat(Context c) {
        JSONObject g = PairedService.storedChat(chat(c));
        if (g == null && !chat(c).isEmpty()) try (PairedStore st = new PairedStore(c)) { g = st.chat(chat(c)); } catch (Exception ignored) {}
        return g;
    }
    static JSONObject sameNumberIn(JSONObject group, String number) {
        String want = digits(number);
        if (want.length() < 7) return null;
        JSONArray ps = group.optJSONArray("participants");
        if (ps != null) for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p == null || p.optBoolean("isMe")) continue;
            String d = digits(PairedProtocol.number(p));
            if (d.length() >= 7 && (d.endsWith(want.substring(Math.max(0, want.length() - 10))) || want.endsWith(d.substring(Math.max(0, d.length() - 10))))) return p;
        }
        return null;
    }
    static String digits(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }
    private static String once(Context c, String pid) { return privateOn(c) && !pid.isEmpty() ? ":" + pid : ""; }

    /** A song link or command texted to you privately by someone in the queue's group: no buzz either, while it's quiet. */
    static boolean quietsPrivate(Context c, JSONObject chat, JSONObject message) {
        if (!quietOn(c) || chat(c).isEmpty() || chat == null || message == null || on(c, chat.optString("conversationID"))) return false;
        String text = PairedProtocol.text(message);
        return (isCommand(text) || !songLinks(text).isEmpty()) && memberFor(c, chat) != null;
    }

    /**
     * Tells one person something about the queue: in their own chat if that's where they wrote (replying
     * to their message), else, with replies kept private, as a text to them; else in the group.
     */
    private static void tell(Context c, String where, String pid, String text, String replyTo) {
        if (!where.isEmpty() && !where.equals(chat(c))) { say(c, where, text, replyTo); return; }
        if (privateOn(c) && !pid.isEmpty()) { textPrivately(c, pid, text); return; }
        say(c, where.isEmpty() ? chat(c) : where, text, replyTo);
    }

    /** A text to one person in the queue's group, in your one-to-one chat with them (found, or made, once a night). */
    static void textPrivately(Context c, String pid, String text) {
        JSONObject p = PairedProtocol.participant(groupChat(c), pid);
        String number = PairedProtocol.number(p);
        if (number.isEmpty()) { Diagnostics.note("Shared queue: no number to text someone privately"); return; }
        String known = map(c, "dm").optString(digits(number), "");
        if (!known.isEmpty() && PairedService.storedChat(known) != null) { say(c, known, text, ""); return; }
        PairedService.execute(cl -> cl.createChat(number.startsWith("+") ? number : "+" + digits(number)), (raw, e) -> {
            try {
                if (!e.isEmpty()) throw new IllegalStateException(e);
                JSONObject chat = new JSONObject(raw); String id = chat.getString("conversationID");
                PairedService.keepChat(chat);
                synchronized (SharedQueue.class) { JSONObject m = map(c, "dm"); m.put(digits(number), id); prefs(c).edit().putString("dm", m.toString()).apply(); }
                say(c, id, text, "");
            } catch (Exception x) { Diagnostics.note("Shared queue: couldn't text someone privately (" + x.getClass().getSimpleName() + ")"); }
        });
    }

    // --- Now playing, the recap, and closing when the night's over ---------------------------------

    /** Sets a true flag on a song (thumbed: it got a 👍; marked: it got its 🎶). */
    private static void mark(Context c, String key, String flag) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) if (o.optString("key").equals(key)) try { o.put(flag, true); } catch (Exception ignored) {}
            save(c, items);
        }
    }

    /** A friend's song just started: a 🎶 on their message (in place of a 👍 from before), once, when you're talking in the chat. */
    static void playingNow(Context c, String key) {
        JSONObject o = item(c, key);
        if (o == null || o.optBoolean("mine") || o.optBoolean("marked") || !talk(c) || o.optString("message").isEmpty()) return;
        mark(c, key, "marked");
        String via = o.optString("via");
        // Sent to you privately: the 🎶 goes on it there. Sent in the group with replies kept private: a text to them.
        if (!via.isEmpty() && privateOn(c)) say(c, via, playingWords(o), o.optString("message"));
        else if (!via.isEmpty()) PairedService.reactQuietly(via, o.optString("message"), "\uD83C\uDFB6", "add");
        else if (privateOn(c) && !o.optString("pid").isEmpty()) textPrivately(c, o.optString("pid"), playingWords(o));
        else PairedService.reactQuietly(chat(c), o.optString("message"), "\uD83C\uDFB6", o.optBoolean("thumbed") ? "switch" : "add");
    }

    /** "🎶 Your song is playing now: Mr. Brightside by The Killers". */
    static String playingWords(JSONObject o) {
        String title = o.optString("title"), artist = o.optString("artist");
        if (title.isEmpty()) return "\uD83C\uDFB6 Your song is playing now!";
        return "\uD83C\uDFB6 Your song is playing now: " + title + (artist.isEmpty() ? "" : " by " + artist);
    }

    /** Whether closing the queue also sends the recap (your last choice; on at first). */
    static boolean recapOn(Context c) { return prefs(c).getBoolean("recap", true); }
    static void setRecap(Context c, boolean on) { prefs(c).edit().putBoolean("recap", on).apply(); }

    /**
     * The recap: every song that played while the queue was on, in order (the night's log: queued songs,
     * your playlist and anything the app played between), with who sent the queued ones. Without a log
     * (from before there was one), the queued songs that played.
     */
    static String recapText(List<JSONObject> items, List<JSONObject> log) {
        if (log == null || log.isEmpty()) return recapText(items);
        StringBuilder b = new StringBuilder("Tonight's music, ").append(log.size()).append(log.size() == 1 ? " song:" : " songs:");
        for (int i = 0; i < log.size(); i++) {
            if (i == 60) { b.append("\n\u2026and ").append(log.size() - 60).append(" more"); break; }
            JSONObject o = log.get(i);
            String by = o.optString("by");
            b.append('\n').append(i + 1).append(". ").append(label(o)).append(by.isEmpty() ? "" : " (" + by + ")");
        }
        b.append("\n\nMake it a playlist in your music app (Spotify, Apple Music, YouTube Music and more):\n").append(playlistLink(log, System.currentTimeMillis()));
        return b.toString();
    }
    static String recapText(Context c) { return recapText(items(c), log(c)); }

    /** The playlist page (the app's GitHub Pages site): it reads the songs from the link itself, after "#". */
    static final String PLAYLIST_PAGE = "https://bags156.github.io/message-center/#";

    /**
     * A link to the playlist page with the songs inside it: JSON {t, d, s:[[title, artist, by, video]]},
     * deflated (raw) and base64url'd after "#z", so nothing is stored anywhere and the page can't be sent
     * the songs (a link's part after # never leaves the phone that opens it). Up to 150 songs. Plain Java.
     */
    static String playlistLink(List<JSONObject> songs, long when) {
        try {
            JSONArray s = new JSONArray();
            for (JSONObject o : songs) {
                if (s.length() == 150) break;
                String by = o.optBoolean("mine") ? "me" : o.optString("by");
                s.put(new JSONArray().put(o.optString("title")).put(o.optString("artist")).put(by).put(o.optString("video")));
            }
            byte[] raw = new JSONObject().put("t", "Tonight's music").put("d", when).put("s", s).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            java.util.zip.Deflater deflater = new java.util.zip.Deflater(9, true);
            deflater.setInput(raw); deflater.finish();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf));
            deflater.end();
            return PLAYLIST_PAGE + "z" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
        } catch (Exception e) { return ""; }
    }

    /** The night's log: every song that played (at least 30 s, or to its end), in order. */
    static synchronized List<JSONObject> log(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString("log", "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i)); } catch (Exception ignored) {}
        return out;
    }
    /** A song played: into the log (not twice in a row; at most 300). by: who queued it ("" for your playlist and the app's own). */
    static synchronized void logPlayed(Context c, String title, String artist, String video, String by) {
        if (title == null || title.trim().isEmpty() || chat(c).isEmpty()) return;
        List<JSONObject> log = log(c);
        if (!log.isEmpty()) { JSONObject last = log.get(log.size() - 1); if (namesMatch(title, last.optString("title")) || namesMatch(last.optString("title"), title)) return; }
        try { log.add(new JSONObject().put("title", title.trim()).put("artist", artist == null ? "" : artist.trim()).put("video", video == null ? "" : video).put("by", by == null ? "" : by).put("at", System.currentTimeMillis())); } catch (Exception ignored) {}
        while (log.size() > 300) log.remove(0);
        JSONArray a = new JSONArray(); for (JSONObject o : log) a.put(o);
        prefs(c).edit().putString("log", a.toString()).apply();
    }

    /** The recap from the queued songs alone (no log). */
    static String recapText(List<JSONObject> items) {
        List<JSONObject> played = new ArrayList<>();
        for (JSONObject o : items) {
            String st = o.optString("state");
            if ((PLAYED.equals(st) || PLAYING.equals(st)) && o.optBoolean("heard")) played.add(o);
        }
        if (played.isEmpty()) return "";
        java.util.Collections.sort(played, (x, y) -> Long.compare(x.optLong("started"), y.optLong("started")));
        StringBuilder b = new StringBuilder("Tonight's queue, ").append(played.size()).append(played.size() == 1 ? " song:" : " songs:");
        for (int i = 0; i < played.size(); i++) {
            if (i == 40) { b.append("\n\u2026and ").append(played.size() - 40).append(" more"); break; }
            JSONObject o = played.get(i);
            String by = o.optBoolean("mine") ? "me" : o.optString("by");
            b.append('\n').append(i + 1).append(". ").append(label(o)).append(by.isEmpty() ? "" : " (" + by + ")");
        }
        b.append("\n\nMake it a playlist in your music app (Spotify, Apple Music, YouTube Music and more):\n").append(playlistLink(played, System.currentTimeMillis()));
        return b.toString();
    }

    /**
     * One link that plays the songs in order as a YouTube playlist, no account needed: YouTube makes a
     * playlist from a list of video IDs (up to 50), which anyone can save to their own playlists. "" when
     * fewer than two songs have a YouTube ID (songs played in another app don't).
     */
    static String playAll(List<JSONObject> played) {
        StringBuilder ids = new StringBuilder();
        int n = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JSONObject o : played) {
            String v = o.optString("video");
            if (!v.matches("[A-Za-z0-9_-]{11}") || !seen.add(v)) continue;
            if (n == 50) break;
            ids.append(n++ == 0 ? "" : ",").append(v);
        }
        return n < 2 ? "" : "https://www.youtube.com/watch_videos?video_ids=" + ids;
    }

    /** Turns the queue off: the closing text (if tell), then the recap (if asked and anything played). */
    static void close(Context c, boolean tell, String words, boolean recap, PairedService.Result done) {
        SharedQueuePlayer player = PairedService.queuePlayer();
        if (player != null) player.logCurrent(); // the song playing as it closes counts too
        String chat = chat(c), summary = recap ? recapText(c) : "";
        stop(c);
        if (chat.isEmpty()) return;
        if (tell && !words.isEmpty()) PairedService.sendOrQueue(c, chat, words, "", done);
        if (!summary.isEmpty()) PairedService.sendOrQueue(c, chat, summary, "", done);
    }

    /** How long the queue waits with nothing coming in or playing before it closes itself. */
    static final long IDLE_CLOSE_MS = 2 * 60 * 60_000L;

    /** When the queue was last busy: a song joining, waiting or playing (now, if one's waiting). */
    static long lastBusy(List<JSONObject> items, long since, long now) {
        long last = since;
        for (JSONObject o : items) {
            String st = o.optString("state");
            // Your playlist's songs waiting aren't the queue being used, but one playing is: it doesn't close mid-playlist.
            if (home(o) && (WAITING.equals(st) || FINDING.equals(st))) continue;
            if (WAITING.equals(st) || FINDING.equals(st)) return now;
            last = Math.max(last, o.optLong("at"));
            long started = o.optLong("started");
            if (started > 0) last = Math.max(last, started + Math.max(o.optLong("ms"), 5 * 60_000L));
        }
        return last;
    }

    static void stop(Context c) {
        synchronized (SharedQueue.class) { prefs(c).edit().remove("chat").remove("since").remove("items").remove("paused").remove("told").remove("snoozed").remove("strikes").remove("said").remove("seen").remove("log").remove("dm").apply(); }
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
    static JSONObject nextOf(List<JSONObject> items) { List<JSONObject> l = upNext(items, false); return l.isEmpty() ? null : l.get(0); }
    /** Songs waiting (and being found, if asked) in play order: by turn, so people take turns, then as they came. */
    static List<JSONObject> upNext(List<JSONObject> items, boolean finding) {
        List<JSONObject> l = new ArrayList<>();
        for (JSONObject o : items) { String st = o.optString("state"); if (WAITING.equals(st) || (finding && FINDING.equals(st))) l.add(o); }
        java.util.Collections.sort(l, (x, y) -> Integer.compare(x.optInt("turn"), y.optInt("turn")));
        return l;
    }
    // --- Your playlist: what was playing before the queue, so it goes back to it -----------------------

    /**
     * When the queue's first song starts over what you were playing, your playlist's next songs (the
     * music app's Up Next then) are kept as "home" songs. They wait behind every queued song and play
     * when none is waiting, so with nothing coming in, it goes back to your playlist. They aren't
     * anyone's songs: no turns, no limit, not in /queue or /mine. Playing a song of your own over one
     * drops the rest (you took over).
     */
    static boolean home(JSONObject o) { return o.optBoolean("home"); }
    static final int HOME_TURN = 1_000_000;
    static boolean hasHome(List<JSONObject> items) { for (JSONObject o : items) if (home(o) && WAITING.equals(o.optString("state"))) return true; return false; }
    static int homeWaiting(List<JSONObject> items) { int n = 0; for (JSONObject o : items) if (home(o) && WAITING.equals(o.optString("state"))) n++; return n; }

    /** Keeps these songs (title, artist, video) as your playlist's next songs, in place of any kept before. */
    static void setHome(Context c, List<JSONObject> songs, String app) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            items.removeIf(o -> home(o) && WAITING.equals(o.optString("state")));
            long now = System.currentTimeMillis();
            for (int i = 0; i < songs.size(); i++) {
                JSONObject s = songs.get(i);
                try {
                    items.add(new JSONObject().put("key", "home:" + now + ":" + i).put("home", true).put("mine", true).put("by", "")
                        .put("title", s.optString("title")).put("artist", s.optString("artist")).put("video", s.optString("video"))
                        .put("app", app).put("state", WAITING).put("turn", HOME_TURN + i).put("at", now));
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
    }
    /** Drops your playlist's songs still waiting (you played something of your own, or they won't start). */
    static void clearHome(Context c) {
        synchronized (SharedQueue.class) { List<JSONObject> items = items(c); if (!items.removeIf(o -> home(o) && WAITING.equals(o.optString("state")))) return; save(c, items); }
        changed(c);
    }

    /** Who sent a song, for taking turns: "me" for yours. */
    static String who(JSONObject o) { if (o.optBoolean("mine")) return "me"; String pid = o.optString("pid"); return pid.isEmpty() ? "by:" + o.optString("by") : pid; }
    /**
     * The turn for someone's next song: the round now playing, or one after their own latest song
     * still to come (or playing). Someone new goes in the current round; someone with songs waiting goes after them.
     */
    static int turnFor(List<JSONObject> items, String who) {
        int base = 0, last = -1;
        for (JSONObject o : items) {
            if (home(o)) continue;
            String st = o.optString("state");
            if (PLAYING.equals(st) || PLAYED.equals(st)) base = Math.max(base, o.optInt("turn"));
            if (who.equals(who(o)) && (WAITING.equals(st) || FINDING.equals(st) || PLAYING.equals(st))) last = Math.max(last, o.optInt("turn"));
        }
        return Math.max(base, last + 1);
    }
    /** Queued songs waiting (not your playlist's). */
    static int waiting(Context c) { int n = 0; for (JSONObject o : items(c)) if (!home(o) && WAITING.equals(o.optString("state"))) n++; return n; }

    static void set(Context c, String key, String state) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) {
                try {
                    if (o.optString("key").equals(key)) { o.put("state", state); if (PLAYING.equals(state)) o.put("started", System.currentTimeMillis()); }
                    // One playing at a time: the one before counts as played only if it was heard, else it waits again.
                    else if (PLAYING.equals(state) && PLAYING.equals(o.optString("state"))) o.put("state", o.optBoolean("heard") ? PLAYED : WAITING);
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
    }
    /** The music app is really playing this song (so it can count as played). */
    static void heard(Context c, String key) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) if (o.optString("key").equals(key)) try { o.put("heard", true); } catch (Exception ignored) {}
            save(c, items);
        }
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
    /** How far before a song's end the next queued song starts, so the app's own autoplay never gets a turn. */
    static final long EARLY_MS = 100;
    /** How long from now until lead ms before the song's end (-1 if it isn't playing, has no length, or that's passed). */
    static long earlyDelay(long pos, long posAt, float speed, boolean playing, long dur, long now, long lead) {
        if (!playing || dur <= 0 || posAt <= 0) return -1;
        float rate = speed <= 0 ? 1f : speed;
        long at = pos + (long) ((now - posAt) * rate);
        long wait = (long) ((dur - lead - at) / rate);
        return wait < 0 ? -1 : wait;
    }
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
        // A song (or command) texted to you privately by someone in the queue's group counts too, as theirs.
        JSONObject member = null;
        if (!on(c, id)) {
            if (chat(c).isEmpty() || chat == null || PairedProtocol.outgoing(message, chat)) return;
            member = memberFor(c, chat);
            if (member == null) return;
        }
        String text = PairedProtocol.text(message), messageId = message.optString("messageID");
        String cmd = command(text);
        boolean command = !cmd.isEmpty();
        List<String> links = command ? new ArrayList<>() : songLinks(text);
        if (!command && links.isEmpty()) return;
        if (message.optLong("timestamp") / 1000 < since(c)) { Diagnostics.note("Shared queue: a link from before it started was left out"); return; }
        // Each message once: it can come again (a reaction, a delivery update, or after opening the chat saved it first).
        if (!firstLook(c, messageId)) return;
        boolean mine = member == null && PairedProtocol.outgoing(message, chat);
        JSONObject group = member == null ? chat : groupChat(c);
        String pid = member != null ? PairedProtocol.participantID(member) : message.optString("participantID"), by = "You";
        // Commands ("/queue", "/skip", ...): answered as a reply (when you're talking in the chat).
        if (command) { handle(c, id, group, message, messageId, mine, cmd, mine ? "" : pid); return; }
        if (!mine) { JSONObject p = member != null ? member : group == null ? null : PairedProtocol.participant(group, pid); by = p == null ? "" : PairedProtocol.firstName(p); }
        int room = links.size();
        if (!mine) {
            long until = snoozedUntil(c, pid), now = System.currentTimeMillis();
            if (until > now) {
                Diagnostics.note("Shared queue: a snoozed person's link was left out");
                if (talk(c) && sayOnce(c, "snoozed:" + pid, until - now)) tell(c, id, pid, "Your songs are snoozed for " + minutes(until - now) + " more.", messageId);
                return;
            }
            int limit = limit(c);
            if (limit > 0) room = Math.min(room, limit - waitingFrom(items(c), pid));
            if (room <= 0) {
                Diagnostics.note("Shared queue: a link over the per-person limit was left out");
                if (talk(c) && sayOnce(c, "limit:" + pid, QUIET_MS)) tell(c, id, pid, "You've got " + limit + " songs waiting. Send more once one plays.", messageId);
                return;
            }
        }
        List<JSONObject> added = new ArrayList<>();
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) if (o.optString("message").equals(messageId)) return;
            for (int i = 0; i < Math.min(room, links.size()); i++) {
                try {
                    JSONObject o = new JSONObject().put("key", messageId + "#" + i).put("message", messageId).put("url", links.get(i))
                        .put("by", by).put("pid", mine ? "" : pid).put("mine", mine).put("at", System.currentTimeMillis()).put("state", FINDING);
                    if (member != null) o.put("via", id); // texted to you privately: its replies and 🎶 go there
                    o.put("turn", turnFor(items, who(o)));
                    items.add(o); added.add(o);
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
        for (JSONObject o : added) lane.execute(() -> resolve(c, o.optString("key"), o.optString("url"), id, messageId, mine, 1));
    }

    /**
     * Your own songs, added without texting anyone (shared to Message Center, or pasted in the queue's sheet):
     * they join as yours, the same as a link you send in the chat. How many links it found.
     */
    static int addMine(Context context, String text) {
        Context c = context.getApplicationContext();
        String chat = chat(c);
        List<String> links = songLinks(text);
        if (chat.isEmpty() || links.isEmpty()) return 0;
        List<JSONObject> added = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (int i = 0; i < links.size(); i++) {
                try {
                    JSONObject o = new JSONObject().put("key", "me:" + now + "#" + i).put("message", "").put("url", links.get(i))
                        .put("by", "You").put("pid", "").put("mine", true).put("at", now).put("state", FINDING);
                    o.put("turn", turnFor(items, who(o)));
                    items.add(o); added.add(o);
                } catch (Exception ignored) {}
            }
            save(c, items);
        }
        changed(c);
        Diagnostics.note("Shared queue: you added " + added.size() + (added.size() == 1 ? " song" : " songs") + " without texting");
        for (JSONObject o : added) lane.execute(() -> resolve(c, o.optString("key"), o.optString("url"), chat, "", true, 1));
        return added.size();
    }

    // Repeats: a song already waiting ("queued") or playing, or the last one played within 20 minutes ("just").
    static final String QUEUED = "queued", JUST = "just";
    static final long JUST_MS = 20 * 60_000L;
    static String repeatOf(List<JSONObject> items, JSONObject song, long now) {
        JSONObject last = null;
        for (JSONObject o : items) {
            if (o == song || o.optString("key").equals(song.optString("key")) || home(o)) continue;
            String st = o.optString("state");
            if ((WAITING.equals(st) || PLAYING.equals(st)) && sameSong(o, song)) return WAITING.equals(st) ? QUEUED : PLAYING;
            if (PLAYED.equals(st) && (last == null || o.optLong("started") > last.optLong("started"))) last = o;
        }
        for (JSONObject o : items) if (PLAYING.equals(o.optString("state"))) return ""; // something else is playing: not back to back
        return last != null && now - last.optLong("started") < JUST_MS && sameSong(last, song) ? JUST : "";
    }
    /**
     * Whether the name a music app shows is this song's name, allowing for a YouTube video's own naming:
     * "Rick Astley - Never Gonna Give You Up (Official Music Video)" is "Never Gonna Give You Up". A
     * different version ("Live", "Remix") still doesn't match.
     */
    static boolean namesMatch(String playing, String name) {
        if (playing == null || name == null || playing.trim().isEmpty() || name.trim().isEmpty()) return false;
        if (MusicLinks.sameName(playing, name)) return true;
        if (!MusicLinks.versions(playing).equals(MusicLinks.versions(name))) return false;
        for (String part : name.split("\\s+[-\u2013\u2014|]\\s+")) if (!part.equals(name) && MusicLinks.sameName(playing, part)) return true;
        for (String part : playing.split("\\s+[-\u2013\u2014|]\\s+")) if (!part.equals(playing) && MusicLinks.sameName(part, name)) return true;
        String a = MusicLinks.core(playing, true).replace(" ", ""), b = MusicLinks.core(name, true).replace(" ", "");
        return a.length() >= 6 && b.length() >= 6 && (a.contains(b) || b.contains(a));
    }

    /** The same song: the same link, the same song in your music app, or the same name and artist. */
    static boolean sameSong(JSONObject a, JSONObject b) {
        for (String f : new String[]{"url", "video", "play"}) { String x = a.optString(f); if (!x.isEmpty() && x.equals(b.optString(f))) return true; }
        String t = songName(a.optString("title"));
        return !t.isEmpty() && t.equals(songName(b.optString("title"))) && artistName(a.optString("artist")).equals(artistName(b.optString("artist")));
    }
    static String songName(String title) {
        String t = title.toLowerCase(Locale.ROOT).replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ")
            .replaceAll("\\s-\\s.*(remaster|single version|radio edit|explicit|clean|official).*$", " ")
            .replaceAll("\\s(feat\\.?|ft\\.)\\s.*$", " ");
        return t.replaceAll("[^\\p{L}\\p{N}]+", "");
    }
    static String artistName(String artist) {
        String a = artist.toLowerCase(Locale.ROOT).replaceAll("\\s-\\stopic$", "").split(",|&|\\s(feat\\.?|ft\\.|with)\\s")[0];
        return a.replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /** True the first time the queue sees this message (song links or /queue), false after. */
    private static synchronized boolean firstLook(Context c, String messageId) {
        if (messageId.isEmpty()) return true;
        JSONObject m = map(c, "seen");
        if (m.has(messageId)) return false;
        try { m.put(messageId, System.currentTimeMillis()); } catch (Exception ignored) {}
        prefs(c).edit().putString("seen", m.toString()).apply();
        return true;
    }

    // People's turns: a few songs waiting each, votes to skip, and snoozes.
    // No limit by default: taking turns already keeps it fair (someone sending lots only adds to the end).
    static final int DEFAULT_LIMIT = 0;
    static final int[] LIMITS = {3, 5, 10, 0};
    /** Songs each person can have waiting (0 = no limit). Yours never count. */
    static int limit(Context c) { return prefs(c).getInt("limit", DEFAULT_LIMIT); }
    static void setLimit(Context c, int n) { prefs(c).edit().putInt("limit", n).apply(); changed(c); }
    static String limitName(int n) { return n == 0 ? "No limit" : n + " songs"; }
    static final long SNOOZE_MS = 30 * 60_000L, STRIKES_MS = 60 * 60_000L, QUIET_MS = 10 * 60_000L;

    static int waitingFrom(List<JSONObject> items, String pid) {
        int n = 0;
        for (JSONObject o : items) { String st = o.optString("state"); if (!home(o) && pid.equals(o.optString("pid")) && (WAITING.equals(st) || FINDING.equals(st))) n++; }
        return n;
    }
    /** How many 👎 skip a song: half of everyone in the chat but whoever sent it, rounded up, at least one. */
    static int votesNeeded(int people) { return Math.max(1, (int) Math.ceil((people - 1) / 2.0)); }

    /**
     * The queue command in a text, or "" if it isn't one:
     * queue ("/queue", "/q", "/next", "queue", "what's next", "up next"), now ("/now", "/np", "what's playing"),
     * mine ("/mine"), skip ("/skip"), remove ("/remove", "/undo"), pause ("/pause"), play ("/play", "/resume"),
     * help ("/help", "/commands"). A "?" or "!" after it is fine; anything else in the text means it's not a command.
     */
    static String command(String text) {
        if (text == null) return "";
        String t = text.trim().toLowerCase(Locale.ROOT).replace('\u2019', '\'').replaceAll("[?!.]+$", "").trim();
        if (t.matches("/(queue|q|next|up ?next|list)|/?((the )?queue|what'?s (next|on)|up next|what'?s in the queue)")) return "queue";
        if (t.matches("/(now|np|playing|song)|what'?s playing")) return "now";
        if (t.matches("/(mine|me|my ?songs)")) return "mine";
        if (t.matches("/(skip|veto)")) return "skip";
        if (t.matches("/(remove|undo|unqueue|oops)")) return "remove";
        if (t.matches("/(pause|stop)")) return "pause";
        if (t.matches("/(play|resume|unpause)")) return "play";
        if (t.matches("/(help|commands|h)")) return "help";
        return "";
    }
    static boolean isCommand(String text) { return !command(text).isEmpty(); }

    static final String HELP = "Queue commands:\n/queue: what's up next\n/now: what's playing\n/mine: when your songs will play\n/skip: vote to skip this song\n/remove: take back your last song (or reply /remove to the song you want out)\nSend any song link to add it.";

    /** Does what a command asks; the answer goes in the chat only when you're talking there (and not too often). */
    private static void handle(Context c, String chat, JSONObject chatJson, JSONObject message, String messageId, boolean mine, String cmd, String pid) {
        Diagnostics.note("Shared queue: /" + cmd + (mine ? " from you" : " from someone"));
        String reply = "";
        switch (cmd) {
            // (Answered once a minute or so: to everyone in the group, or, with replies kept private, to each person.)
            case "queue": if (sayOnce(c, "list" + once(c, pid), 60_000)) reply = listText(items(c)); break;
            case "help": if (sayOnce(c, "help" + once(c, pid), 60_000)) reply = HELP; break;
            case "now": if (sayOnce(c, "now" + once(c, pid), 30_000)) reply = nowText(items(c)); break;
            case "mine": if (sayOnce(c, "mine:" + (mine ? "me" : pid), 30_000)) reply = mineText(items(c), mine, pid, System.currentTimeMillis()); break;
            case "remove": { String target = repliedTo(message); reply = target.isEmpty() ? removeLatest(c, mine, pid) : removeReplied(c, target, mine, pid); break; }
            case "skip": reply = skipVote(c, chat(c), chatJson, mine, pid); break;
            case "pause": case "play":
                if (!mine) { if (sayOnce(c, "host:" + pid, QUIET_MS)) reply = "Only the person running the queue can " + cmd + " it."; break; }
                if ("pause".equals(cmd)) PairedService.queuePause(); else PairedService.queueResume();
                reply = "pause".equals(cmd) ? "Queue paused." : "Queue's back on.";
                break;
            default: break;
        }
        if (!reply.isEmpty() && talk(c)) { if (mine) say(c, chat, reply, messageId); else tell(c, chat, pid, reply, messageId); }
    }

    /** The reply to "/now": the song playing from the queue and who sent it. */
    static String nowText(List<JSONObject> items) {
        for (JSONObject o : items) if (PLAYING.equals(o.optString("state"))) return "Now playing: " + line(o) + (home(o) ? " (back to the playlist)" : "");
        return "Nothing from the queue is playing right now.";
    }

    /** A song's length for guessing when later ones play (3.5 minutes when it isn't known yet). */
    private static final long TYPICAL_MS = 210_000;

    /**
     * The reply to "/mine": where that person's songs are (yours if mine), and about when each plays: what's
     * left of the song playing (from when it started) plus the length of each song ahead.
     */
    static String mineText(List<JSONObject> items, boolean mine, String pid, long now) {
        StringBuilder b = new StringBuilder();
        long ahead = 0;
        for (JSONObject o : items) if (PLAYING.equals(o.optString("state"))) {
            long ms = o.optLong("ms"), started = o.optLong("started");
            ahead = ms > 0 && started > 0 ? Math.max(0, started + ms - now) : TYPICAL_MS / 2;
            if (belongs(o, mine, pid)) b.append("Yours is playing now: ").append(label(o)).append('\n');
        }
        List<JSONObject> next = upNext(items, true);
        next.removeIf(SharedQueue::home); // your playlist only plays when no queued song is waiting
        int n = 0;
        for (int i = 0; i < next.size(); i++) {
            JSONObject o = next.get(i);
            if (belongs(o, mine, pid)) {
                long min = Math.max(1, Math.round(ahead / 60_000.0));
                b.append(n++ == 0 ? "Your songs up next:\n" : "").append(i + 1).append(". ").append(label(o))
                    .append(i == 0 ? " (next, in about " + min + " min)" : " (in about " + min + " min)").append('\n');
            }
            long ms = o.optLong("ms");
            ahead += ms > 0 ? ms : TYPICAL_MS;
        }
        if (b.length() == 0) return "You don't have any songs waiting. Send a song link to add one.";
        // Why a time can grow: a newcomer's first song joins the round that's playing, ahead of later rounds.
        if (n > 0) b.append("Times can shift: songs go one per person, so someone who hasn't had a turn yet can slot in before yours.");
        return b.toString().trim();
    }
    private static boolean belongs(JSONObject o, boolean mine, String pid) { return !home(o) && (mine ? o.optBoolean("mine") : !pid.isEmpty() && pid.equals(o.optString("pid"))); }

    /** "/remove": takes back that person's newest song still waiting. */
    static String removeLatest(Context c, boolean mine, String pid) {
        JSONObject last = null;
        for (JSONObject o : items(c)) {
            String st = o.optString("state");
            if ((WAITING.equals(st) || FINDING.equals(st)) && belongs(o, mine, pid) && (last == null || o.optLong("at") >= last.optLong("at"))) last = o;
        }
        if (last == null) return "You don't have any songs waiting to take back.";
        remove(c, last.optString("key"));
        Diagnostics.note("Shared queue: someone took back a song");
        return "Took out " + label(last) + ".";
    }

    /** The message a text replies to ("" if it isn't a reply). */
    static String repliedTo(JSONObject message) {
        JSONObject r = message.optJSONObject("replyMessage");
        return r == null ? "" : PairedProtocol.string(r, "messageID");
    }

    /**
     * "/remove" as a reply to one song's message: only whoever sent that song can take it out, and only
     * while it's still to play (once it's playing, it's too late: it plays through).
     */
    static String removeReplied(Context c, String target, boolean mine, String pid) {
        List<JSONObject> songs = new ArrayList<>();
        for (JSONObject o : items(c)) if (o.optString("message").equals(target)) songs.add(o);
        if (songs.isEmpty()) return "That message isn't a song in the queue.";
        JSONObject first = songs.get(0);
        if (!belongs(first, mine, pid)) {
            String by = first.optBoolean("mine") ? "" : first.optString("by");
            return "Only " + (by.isEmpty() ? "the person who sent it" : by) + " can take that one out.";
        }
        boolean took = false, playing = false;
        for (JSONObject o : songs) {
            String st = o.optString("state");
            if (WAITING.equals(st) || FINDING.equals(st)) { remove(c, o.optString("key")); took = true; }
            else if (PLAYING.equals(st)) playing = true;
        }
        if (took) { Diagnostics.note("Shared queue: someone took back a song they replied to"); return "Took out " + label(first) + "."; }
        if (playing) return "Too late, that one's already playing.";
        return PLAYED.equals(first.optString("state")) ? "That one already played." : "That one's already out of the queue.";
    }

    /** "/skip": you, or whoever sent the song, skips it now; anyone else adds a vote (half the chat skips it, like 👎). */
    static String skipVote(Context c, String chat, JSONObject chatJson, boolean mine, String pid) {
        JSONObject p = playing(c);
        if (p == null) return "Nothing from the queue is playing to skip.";
        String key = p.optString("key"), sender = p.optString("pid");
        boolean now = mine || (!pid.isEmpty() && pid.equals(sender));
        int votes = 0, need;
        JSONArray people = chatJson == null ? null : chatJson.optJSONArray("participants");
        need = votesNeeded(people == null ? 2 : people.length());
        if (!now) {
            synchronized (SharedQueue.class) {
                List<JSONObject> items = items(c);
                for (JSONObject o : items) if (o.optString("key").equals(key)) {
                    JSONArray v = o.optJSONArray("skipVotes"); if (v == null) v = new JSONArray();
                    boolean had = false; for (int i = 0; i < v.length(); i++) if (pid.equals(v.optString(i))) had = true;
                    if (!had) v.put(pid);
                    try { o.put("skipVotes", v); } catch (Exception ignored) {}
                    votes = v.length();
                }
                save(c, items);
            }
            if (votes < need) return "Skip vote: " + votes + " of " + need + ".";
        }
        setWhy(c, key, SKIPPED, "vote");
        PairedService.queueSkip();
        Diagnostics.note("Shared queue: a song was skipped by " + (now ? "its sender or you" : "votes"));
        if (!now && !sender.isEmpty()) strike(c, chat, sender, p.optString("by"));
        return now ? "Skipped." : "Voted off.";
    }
    /** The reply to "/queue": what's playing and the next ten, with who sent each ("me" for yours, since it comes from you). */
    static String listText(List<JSONObject> items) {
        StringBuilder b = new StringBuilder();
        for (JSONObject o : items) if (PLAYING.equals(o.optString("state"))) b.append("Now playing: ").append(line(o)).append(home(o) ? " (back to the playlist)" : "").append('\n');
        List<JSONObject> next = upNext(items, false);
        boolean back = next.removeIf(SharedQueue::home);
        if (next.isEmpty()) {
            if (back) return b.append("Nothing up next from the queue, so it's back to the playlist. Send a song link to add one.").toString();
            if (b.length() == 0) return "Nothing's in the queue yet. Send a song link to add one.";
            return b.append("Nothing up next yet. Send a song link to add one.").toString();
        }
        b.append("Up next:\n");
        for (int n = 0; n < next.size(); n++) {
            if (n == 10) { b.append("…and ").append(next.size() - 10).append(" more\n"); break; }
            b.append(n + 1).append(". ").append(line(next.get(n))).append('\n');
        }
        return b.toString().trim();
    }
    /** For the bar when nothing's playing or waiting: what happened to the last song ("Breathe played"), else how to add one. */
    static String lastWord(Context c) {
        List<JSONObject> items = items(c);
        for (int i = items.size() - 1; i >= 0; i--) {
            JSONObject o = items.get(i);
            String st = o.optString("state"), why = o.optString("why"), name = o.optString("title");
            if (name.isEmpty() || FINDING.equals(st)) continue;
            String what = PLAYED.equals(st) ? "played" : MISSING.equals(st) ? "couldn't play" : "vote".equals(why) ? "was voted off"
                : QUEUED.equals(why) || PLAYING.equals(why) ? "was already in the queue" : JUST.equals(why) ? "just played" : "was skipped";
            return name + " " + what + " \u00b7 send a song link to add one";
        }
        return "Send a song link to add it";
    }
    private static String line(JSONObject o) {
        String by = home(o) ? "" : o.optBoolean("mine") ? "me" : o.optString("by");
        return label(o) + (by.isEmpty() ? "" : " (from " + by + ")");
    }
    private static String minutes(long ms) { long m = Math.max(1, (ms + 59_999) / 60_000); return m == 1 ? "1 minute" : m + " minutes"; }

    /** Whether you're talking in the chat (you told it the queue's on): only then does it 👍 songs or reply. */
    static boolean talk(Context c) { return told(c); }

    private static JSONObject map(Context c, String name) { try { return new JSONObject(prefs(c).getString(name, "{}")); } catch (Exception e) { return new JSONObject(); } }
    static long snoozedUntil(Context c, String pid) { return pid == null || pid.isEmpty() ? 0 : map(c, "snoozed").optLong(pid, 0); }
    static synchronized void snooze(Context c, String pid, long until) {
        JSONObject m = map(c, "snoozed");
        try { if (until > System.currentTimeMillis()) m.put(pid, until); else m.remove(pid); } catch (Exception ignored) {}
        prefs(c).edit().putString("snoozed", m.toString()).apply();
        changed(c);
    }
    /** True the first time in window for this key (so replies don't pile up), false after. */
    private static synchronized boolean sayOnce(Context c, String key, long window) {
        JSONObject m = map(c, "said"); long now = System.currentTimeMillis();
        if (now - m.optLong(key, 0) < window) return false;
        try { m.put(key, now); } catch (Exception ignored) {}
        prefs(c).edit().putString("said", m.toString()).apply();
        return true;
    }
    private static void say(Context c, String chat, String text, String replyTo) {
        PairedService.sendOrQueue(c, chat, text, replyTo, (v, e) -> { if (!e.isEmpty()) Diagnostics.note("Shared queue: a reply didn't send"); });
    }

    /**
     * A song's message changed (its reactions): with enough 👎 it's voted off (skipped if playing, else
     * taken out). Your own 👎, or that of whoever sent it, is enough alone. Two songs from one person
     * voted off within an hour snooze them for 30 minutes.
     */
    static void updated(Context context, JSONObject message, JSONObject chat) {
        Context c = context.getApplicationContext();
        String id = message.optString("conversationID"), messageId = message.optString("messageID");
        if (!on(c, id) || chat == null) return;
        List<JSONObject> songs = new ArrayList<>();
        for (JSONObject o : items(c)) {
            String st = o.optString("state");
            if (o.optString("message").equals(messageId) && (WAITING.equals(st) || FINDING.equals(st) || PLAYING.equals(st))) songs.add(o);
        }
        if (songs.isEmpty()) return;
        JSONObject first = songs.get(0);
        String sender = first.optString("pid");
        java.util.Set<String> downs = new java.util.HashSet<>();
        boolean decided = false;
        for (String[] r : PairedProtocol.reactors(message)) {
            if (!"\uD83D\uDC4E".equals(r[0])) continue;
            downs.add(r[1]);
            boolean byMe = PairedProtocol.isMe(chat, r[1]);
            if (byMe || (!sender.isEmpty() && sender.equals(r[1])) || (first.optBoolean("mine") && byMe)) decided = true;
        }
        JSONArray sv = first.optJSONArray("skipVotes");
        if (sv != null) for (int i = 0; i < sv.length(); i++) downs.add(sv.optString(i));
        JSONArray people = chat.optJSONArray("participants");
        if (!decided && (downs.isEmpty() || downs.size() < votesNeeded(people == null ? 2 : people.length()))) return;
        boolean wasPlaying = false;
        for (JSONObject o : songs) {
            if (PLAYING.equals(o.optString("state"))) wasPlaying = true;
            setWhy(c, o.optString("key"), SKIPPED, "vote");
        }
        Diagnostics.note("Shared queue: a song was voted off");
        if (wasPlaying) PairedService.queueSkip();
        if (talk(c)) { if (privateOn(c)) { if (!sender.isEmpty()) textPrivately(c, sender, "Your song " + label(first) + " was voted off."); } else say(c, id, "Voted off.", messageId); }
        // A second song voted off within the hour: that person sits out for a while.
        if (!sender.isEmpty() && !decidedBySender(message, sender)) strike(c, id, sender, first.optString("by"));
    }
    private static boolean decidedBySender(JSONObject message, String sender) {
        for (String[] r : PairedProtocol.reactors(message)) if ("\uD83D\uDC4E".equals(r[0]) && sender.equals(r[1])) return true;
        return false;
    }
    private static void strike(Context c, String chat, String pid, String name) {
        long now = System.currentTimeMillis();
        int strikes;
        synchronized (SharedQueue.class) {
            JSONObject m = map(c, "strikes");
            JSONArray was = m.optJSONArray(pid), kept = new JSONArray();
            if (was != null) for (int i = 0; i < was.length(); i++) if (now - was.optLong(i) < STRIKES_MS) kept.put(was.optLong(i));
            kept.put(now);
            strikes = kept.length();
            try { if (strikes >= 2) m.remove(pid); else m.put(pid, kept); } catch (Exception ignored) {}
            prefs(c).edit().putString("strikes", m.toString()).apply();
        }
        if (strikes < 2) return;
        snooze(c, pid, now + SNOOZE_MS);
        if (talk(c)) { if (privateOn(c)) textPrivately(c, pid, "Two of your songs were voted off this hour, so your songs are snoozed for 30 minutes."); else say(c, chat, (name.isEmpty() ? "That person's" : name + "'s") + " songs are snoozed for 30 minutes.", ""); }
    }
    /** Sets a song's state with a reason ("vote", "start"), shown in the queue. */
    static void setWhy(Context c, String key, String state, String why) {
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            for (JSONObject o : items) if (o.optString("key").equals(key)) try { o.put("state", state).put("why", why); } catch (Exception ignored) {}
            save(c, items);
        }
        changed(c);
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
        String repeat = "";
        synchronized (SharedQueue.class) {
            List<JSONObject> items = items(c);
            boolean found = false;
            for (JSONObject o : items) {
                if (!o.optString("key").equals(key)) continue;
                try {
                    o.put("video", video).put("play", play).put("app", app == null ? "" : app.name()).put("title", title).put("artist", artist).put("ms", ms).put("state", ok ? WAITING : MISSING);
                    found = true;
                    // The same song already waiting, playing, or just played: it doesn't go in again.
                    if (ok) { repeat = repeatOf(items, o, System.currentTimeMillis()); if (!repeat.isEmpty()) o.put("state", SKIPPED).put("why", repeat); }
                } catch (Exception ignored) {}
            }
            if (!found) return; // turned off, or removed, meanwhile
            save(c, items);
        }
        if (!repeat.isEmpty()) {
            Diagnostics.note("Shared queue: a repeat didn't join (" + repeat + ")");
            if (!mine && talk(c) && sayOnce(c, "repeat:" + pidOf(c, key), 2 * 60_000L)) tell(c, chat, pidOf(c, key), PLAYING.equals(repeat) ? "That one's playing now." : JUST.equals(repeat) ? "That one just played." : "That one's already in the queue.", messageId);
            changed(c);
            return;
        }
        // For the problem report: how it went, never what the song was.
        Diagnostics.note("Shared queue: a link " + (ok ? video.isEmpty() && play.isEmpty() ? "joined (by name)" : "joined" : "wasn't a song it could find") + " for " + (app == null ? "no app" : app.name()));
        // No 👍 when a song joins: every reaction pings the whole group, so a song gets one, its 🎶 when it starts.
        // A link with no song to be found gets a ❌ (not when the lookup itself failed: that one's worth another try),
        // and the first time, a reply saying why, so they can send another.
        // (Sent privately: the ❌ goes on it there. Replies kept private: no ❌ in the group, the text goes to them.)
        boolean privately = !on(c, chat), open = !chat(c).isEmpty();
        if (!ok && !failed && !mine && open && talk(c) && (privately || !privateOn(c))) PairedService.reactQuietly(chat, messageId, "\u274C", "add");
        if (!ok && !mine && open && talk(c) && sayOnce(c, "missing:" + pidOf(c, key), QUIET_MS)) tell(c, chat, pidOf(c, key), failed ? TRY_AGAIN : notFound(c), messageId);
        changed(c);
    }

    private static void changed(Context c) { PairedService.queueChanged(); }
}
