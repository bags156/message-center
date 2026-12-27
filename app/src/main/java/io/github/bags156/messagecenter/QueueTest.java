package io.github.bags156.messagecenter;

import android.provider.MediaStore;
import android.os.Bundle;
import android.media.session.PlaybackState;
import android.app.KeyguardManager;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Tries the shared queue on this phone with made-up friends: they "send" song links into a pretend group
 * chat (nothing is sent to anyone, and the queue stays quiet), and the queue plays them in your music app
 * for real. The test then does what you'd do at a hangout: lets a song end, skips one, plays one of its
 * own, and (if asked) does it again with the phone locked. Each step says what happened, and the results
 * go into the problem report too (without song names).
 */
final class QueueTest {
    interface Listener { void changed(String text, boolean done); }

    static final String CHAT = "queue-test";
    private static final long POLL_MS = 400;
    // Made-up friends with real songs on different apps (links the music check confirms).
    private static final String[][] SONGS = {
        {"t1", "Dana", "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"},
        {"t2", "Riley", "https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B"},
        {"t3", "Rowan", "https://youtu.be/dQw4w9WgXcQ"},
        {"t4", "Reese", "https://youtu.be/9bZkp7q19f0"},
    };
    /** "Your" pick, played straight in YouTube Music, not through the queue. */
    private static final String PICK_ID = "kJQP7kiw5Fk";

    private static QueueTest running;

    private final Context c;
    private final boolean withLock;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> lines = new ArrayList<>();
    private Listener listener;
    private String now = "";
    private boolean done;
    private int passed, failed;
    private JSONObject chat;
    private MediaController app;
    private String player = "your music app";

    // The queue's own notes during the step, shown under a step that fails (no song names in them).
    private final List<String> noted = new ArrayList<>();

    private QueueTest(Context c, boolean withLock) { this.c = c.getApplicationContext(); this.withLock = withLock; }

    static QueueTest current() { return running != null && !running.done ? running : null; }

    /** Starts the test (on the main thread). Returns null with the listener told why, if it can't start. */
    static QueueTest begin(Context c, boolean withLock, Listener l) {
        if (current() != null) { current().listen(l); return current(); }
        QueueTest t = new QueueTest(c, withLock);
        running = t;
        t.listener = l;
        Diagnostics.watcher = line -> { if (line.startsWith("Shared queue: ") && !line.startsWith("Shared queue: [detail]")) t.main.post(() -> { t.noted.add(line.substring(14)); while (t.noted.size() > 4) t.noted.remove(0); }); };
        t.setUp();
        return t;
    }

    void listen(Listener l) { listener = l; tell(); }

    void stop() { if (!done) { line("– Stopped"); finish(); } }

    // --- Steps --------------------------------------------------------------------------------------

    private void setUp() {
        MusicLinks.App a = SharedQueue.player(c);
        SharedQueuePlayer qp = PairedService.queuePlayer();
        if (a == null) { fail("No music app to play in. Install YouTube Music (or another music app) first."); finish(); return; }
        player = a.label;
        if (!NowPlaying.allowed(c)) { fail("The queue can't see what's playing. Turn that on when you start the queue, then try again."); finish(); return; }
        if (qp == null || (app = qp.session()) == null) { fail("Play any song in " + player + " first, then start the test."); finish(); return; }
        Diagnostics.note("Queue test: started (" + a.name() + (withLock ? ", with a locked check" : "") + ")");
        // What the app's controls take from other apps (including whether it takes "add to queue"), for the screenshot and the report.
        // (What its controls take is read once a song plays: paused, apps offer fewer, like no jumping in a song.)
        if (!SharedQueue.chat(c).isEmpty()) SharedQueue.stop(c);
        try {
            JSONArray people = new JSONArray().put(new JSONObject("{ID:{participantID:'me',number:'+15550000000'},isMe:true}"));
            for (String[] s : SONGS) people.put(new JSONObject().put("ID", new JSONObject().put("participantID", s[0]).put("number", "+1555777010" + s[0].charAt(1))).put("fullName", s[1] + " Check"));
            chat = new JSONObject().put("conversationID", CHAT).put("name", "Queue test").put("type", "RCS").put("isGroupChat", true).put("participants", people);
        } catch (Exception e) { fail("Couldn't set up the pretend chat."); finish(); return; }
        SharedQueue.start(c, CHAT); // quiet: no texts, 👍s or replies
        step("Friends send 3 song links (2 from Spotify, 1 from YouTube)");
        main.postDelayed(() -> { for (int i = 0; i < 3; i++) send(i); }, 600);
        waitFor(() -> waiting() >= 3, 30_000, ok -> {
            if (ok) pass("Friends' songs joined the queue (3 of 3)");
            else { fail("Only " + waiting() + " of 3 songs joined (the others couldn't be found in " + player + ")"); if (waiting() == 0) { finish(); return; } }
            firstSong();
        });
    }

    private void firstSong() {
        step("Starting the first song in " + player);
        long t0 = SystemClock.elapsedRealtime();
        PairedService.queuePlay("");
        waitFor(() -> heardNow() != null, 20_000, ok -> {
            if (!ok) { fail(player + " didn't start the first song"); finish(); return; }
            pass("The first song started (" + secs(t0) + " s)");
            { String what = SharedQueuePlayer.controls(app); line("– " + player + "'s controls while playing: " + what); Diagnostics.note("Queue test: " + SharedQueue.player(c).name() + " controls: " + what); }
            keepsPlaying(heardNow().optString("key"));
        });
    }

    private void keepsPlaying(String key) {
        step("Letting it play for 12 seconds");
        main.postDelayed(() -> {
            JSONObject o = SharedQueue.item(c, key);
            if (o != null && SharedQueue.PLAYING.equals(o.optString("state"))) pass("It kept playing (not marked finished early)");
            else fail("It was marked " + (o == null ? "gone" : o.optString("state")) + " while still playing");
            handoff(key, false, this::skipStep);
        }, 12_000);
    }

    /** Jumps near the end of the song playing and checks the next queued one takes over, with nothing in between. */
    private void handoff(String fromKey, boolean locked, Runnable then) {
        step(locked ? "With the phone locked, jumping to near the end of the song" : "Jumping to near the end of the song (as if it played out)");
        long[] foreign = {0, 0};
        if (!seekNearEnd()) { fail("Couldn't jump ahead in the song (" + player + " didn't give its length)"); then.run(); return; }
        long t0 = SystemClock.elapsedRealtime();
        waitFor(() -> {
            JSONObject h = heardNow();
            long t = SystemClock.elapsedRealtime();
            if (!playingIsQueued()) { if (foreign[1] != 0) foreign[0] += t - foreign[1]; foreign[1] = t; } else foreign[1] = 0;
            return h != null && !h.optString("key").equals(fromKey);
        }, 30_000, ok -> {
            JSONObject from = SharedQueue.item(c, fromKey);
            if (!ok) fail((locked ? "With the phone locked, the next song didn't start" : "The next song didn't start when the last one ended")
                + (pausedNow() ? " (" + player + " was paused, so the song never reached its end: another app may have taken over the sound)" : ""));
            else {
                String how = locked ? "With the phone locked, the next song started" : "The next song started as the last one ended";
                if (foreign[0] > 1_500) fail(how + ", but another song played for about " + Math.round(foreign[0] / 1000.0) + " s first");
                else pass(how + " (" + secs(t0) + " s after the jump)");
                if (from != null && !SharedQueue.PLAYED.equals(from.optString("state"))) fail("The song before it shows as " + from.optString("state") + ", not played");
            }
            then.run();
        });
    }

    /**
     * The skip is yours to do: Next pressed by the test itself went unanswered by YouTube Music (it may only
     * take Next from its own buttons), and what matters is what happens when you press it.
     */
    private void skipStep() {
        step("Another friend sends a song");
        send(3);
        waitFor(() -> waiting() >= 2, 25_000, joined -> main.postDelayed(() -> {
            JSONObject before = heardNow();
            if (before == null) { fail("Nothing from the queue was playing to skip"); pickStep(); return; }
            String key = before.optString("key");
            String wasId = SharedQueuePlayer.songKey(meta());
            boolean[] moved = {false};
            step("Your turn: press Next in " + player + " (its notification or the app) within 25 seconds");
            waitFor(() -> {
                String nowId = SharedQueuePlayer.songKey(meta());
                if (!nowId.isEmpty() && !nowId.equals(wasId)) moved[0] = true;
                JSONObject h = heardNow(); return h != null && !h.optString("key").equals(key);
            }, 25_000, ok -> {
                JSONObject b = SharedQueue.item(c, key);
                if (ok) pass("Pressing Next played the next queued song" + (b != null && SharedQueue.SKIPPED.equals(b.optString("state")) ? "" : " (the skipped one shows as " + (b == null ? "gone" : b.optString("state")) + ")"));
                else if (moved[0]) fail(player + " moved on after Next, but the queue didn't put its next song on");
                else fail(player + " stayed on the same song (if you pressed Next, it didn't move on)");
                pickStep();
            });
        }, 3_000));
    }

    /** Waits (up to 8 s) for the app to share its Up Next for the song just started: picking before that looks like a skip. */
    private void pickStep() { waitFor(this::sharesUpNext, 8_000, shares -> pickNow()); }

    private void pickNow() {
        boolean youtube = SharedQueue.player(c) == MusicLinks.App.YOUTUBE_MUSIC;
        PlaybackState ps = app.getPlaybackState();
        boolean search = ps != null && (ps.getActions() & PlaybackState.ACTION_PLAY_FROM_SEARCH) != 0;
        if (!youtube && !search) { line("– Skipped the \"song you pick\" check (" + player + " doesn't take a song by name from other apps)"); lockStep(); return; }
        step("Playing a song of \"your own\" in " + player);
        if (youtube) app.getTransportControls().playFromUri(Uri.parse("https://music.youtube.com/watch?v=" + PICK_ID), null);
        else { // other apps (Apple Music): by name, the way a voice assistant asks
            Bundle extras = new Bundle();
            extras.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE);
            extras.putString(MediaStore.EXTRA_MEDIA_TITLE, "Despacito"); extras.putString(MediaStore.EXTRA_MEDIA_ARTIST, "Luis Fonsi");
            app.getTransportControls().playFromSearch("Despacito Luis Fonsi", extras);
        }
        waitFor(this::pickPlaying, 10_000, started -> {
            if (!started) { fail(player + " didn't play the picked song"); lockStep(); return; }
            main.postDelayed(() -> {
                if (!pickPlaying()) { fail("The queue jumped in over a song you picked (" + player + " may not tell other apps its Up Next)"); lockStep(); return; }
                pass("A song you pick keeps playing");
                step("Jumping to near the end of your song");
                if (!seekNearEnd()) { fail("Couldn't jump ahead in your song"); lockStep(); return; }
                waitFor(() -> heardNow() != null && !pickPlaying(), 30_000, ok -> {
                    if (ok) pass("After your song, the queue picked up again");
                    else fail("The queue didn't pick up after your song ended");
                    lockStep();
                });
            }, 8_000);
        });
    }

    private void lockStep() {
        if (!withLock) { finish(); return; }
        JSONObject h = heardNow();
        if (h == null || waiting() == 0) { line("– Skipped the locked check (nothing left in the queue)"); finish(); return; }
        step("Lock your phone now (you have 20 seconds)");
        waitFor(this::locked, 20_000, isLocked -> {
            if (!isLocked) { line("– Skipped the locked check (the phone wasn't locked)"); finish(); return; }
            main.postDelayed(() -> handoff(h.optString("key"), true, this::finish), 2_000);
        });
    }

    private void finish() {
        if (done) return;
        done = true;
        main.removeCallbacksAndMessages(null);
        Diagnostics.watcher = null;
        if (app != null) try { app.getTransportControls().pause(); } catch (RuntimeException ignored) {}
        if (CHAT.equals(SharedQueue.chat(c))) SharedQueue.stop(c);
        now = "";
        if (passed + failed > 0) lines.add((failed == 0 ? "All " + passed + " checks passed." : passed + " passed, " + failed + " failed.") + " " + player + " is paused, and the test queue is cleared.");
        Diagnostics.note("Queue test: done, " + passed + " passed, " + failed + " failed");
        tell();
    }

    // --- Helpers ------------------------------------------------------------------------------------

    private void send(int i) {
        String[] s = SONGS[i];
        try {
            JSONObject m = new JSONObject().put("messageID", "queue-test-" + s[0] + "-" + System.currentTimeMillis()).put("conversationID", CHAT).put("participantID", s[0])
                .put("timestamp", (System.currentTimeMillis() + 1000) * 1000)
                .put("messageInfo", new JSONArray().put(new JSONObject().put("messageContent", new JSONObject().put("content", s[2]))));
            SharedQueue.arrived(c, m, chat);
        } catch (Exception e) { Diagnostics.note("Queue test: a pretend message couldn't be made"); }
    }

    private int waiting() { int n = 0; for (JSONObject o : SharedQueue.items(c)) if (!SharedQueue.home(o) && SharedQueue.WAITING.equals(o.optString("state"))) n++; return n; }

    /** The queued song playing, once the music app really started it. */
    private JSONObject heardNow() { JSONObject p = SharedQueue.playing(c); return p != null && p.optBoolean("heard") ? p : null; }

    private MediaMetadata meta() { try { return app.getMetadata(); } catch (RuntimeException e) { return null; } }

    private boolean playingIsQueued() {
        MediaMetadata md = meta();
        if (md == null) return true;
        String id = text(md, MediaMetadata.METADATA_KEY_MEDIA_ID), title = text(md, MediaMetadata.METADATA_KEY_TITLE);
        for (JSONObject o : SharedQueue.items(c)) {
            String v = o.optString("video"), name = o.optString("title");
            if ((!v.isEmpty() && v.equals(id)) || SharedQueue.namesMatch(title, name)) return true;
        }
        return false;
    }

    private boolean pickPlaying() {
        MediaMetadata md = meta();
        if (md == null) return false;
        String id = text(md, MediaMetadata.METADATA_KEY_MEDIA_ID), title = text(md, MediaMetadata.METADATA_KEY_TITLE).toLowerCase(java.util.Locale.ROOT);
        return id.contains(PICK_ID) || title.contains("despacito");
    }

    private boolean seekNearEnd() {
        MediaMetadata md = meta();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (dur <= 10_000) return false;
        app.getTransportControls().seekTo(dur - 8_000);
        // Paused (another app took the sound, say): play on, or the song never reaches its end.
        if (pausedNow()) { Diagnostics.note("Queue test: " + player + " was paused; playing on"); app.getTransportControls().play(); }
        return true;
    }

    private boolean pausedNow() {
        try { PlaybackState s = app.getPlaybackState(); return s != null && s.getState() == PlaybackState.STATE_PAUSED; } catch (RuntimeException e) { return false; }
    }

    /** Whether the app's Up Next has the song playing and one after it (what the queue goes by to tell a skip from your pick). */
    private boolean sharesUpNext() {
        try {
            PlaybackState s = app.getPlaybackState(); java.util.List<android.media.session.MediaSession.QueueItem> q = app.getQueue();
            if (s == null || q == null) return false;
            long active = s.getActiveQueueItemId();
            for (int i = 0; i < q.size(); i++) if (q.get(i).getQueueId() == active) return i + 1 < q.size();
            return false;
        } catch (RuntimeException e) { return false; }
    }

    private boolean locked() { KeyguardManager k = c.getSystemService(KeyguardManager.class); return k != null && k.isKeyguardLocked(); }

    private static String text(MediaMetadata md, String key) { CharSequence s = md.getText(key); return s == null ? "" : s.toString(); }

    private static long secs(long t0) { return Math.max(1, Math.round((SystemClock.elapsedRealtime() - t0) / 1000.0)); }

    interface Check { boolean ok(); }
    interface Then { void run(boolean ok); }

    /** Checks every 0.4 s until it's true or the time's up, then carries on (unless the test was stopped). */
    private void waitFor(Check check, long timeout, Then then) {
        long end = SystemClock.elapsedRealtime() + timeout;
        Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (done) return;
            boolean ok;
            try { ok = check.ok(); } catch (RuntimeException e) { ok = false; }
            if (ok || SystemClock.elapsedRealtime() >= end) then.run(ok);
            else main.postDelayed(poll[0], POLL_MS);
        };
        main.postDelayed(poll[0], POLL_MS);
    }

    private void step(String what) { now = what; noted.clear(); tell(); }
    private void pass(String what) { passed++; line("\u2713 " + what); }
    private void fail(String what) {
        failed++;
        String saw = noted.isEmpty() ? "noticed nothing" : String.join("; ", noted);
        line("\u2717 " + what);
        lines.add("    (the queue: " + saw + ")");
        tell();
    }
    private void line(String what) {
        lines.add(what); now = "";
        Diagnostics.note("Queue test: " + (what.startsWith("\u2713") ? "pass" : what.startsWith("\u2717") ? "FAIL" : "note") + " " + label(what));
        tell();
    }
    /** The step's words for the report: no song names are in them, but numbers and app names are fine. */
    private static String label(String what) { return what.length() > 2 ? what.substring(2) : what; }

    private void tell() {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        if (!now.isEmpty() && !done) b.append("\u2026 ").append(now).append('\n');
        Listener l = listener;
        if (l != null) { String text = b.toString().trim(); boolean d = done; main.post(() -> l.changed(text, d)); }
    }
}
