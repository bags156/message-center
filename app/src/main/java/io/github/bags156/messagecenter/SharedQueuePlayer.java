package io.github.bags156.messagecenter;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.Settings;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;

/**
 * Plays the shared queue (SharedQueue) in the music app you picked (YouTube Music, Spotify, Apple
 * Music…). Those apps don't let other apps add to their own queue, so this watches what the app plays
 * (its media session, seen with the notification access Song playing uses) and, when a song ends with
 * one waiting, starts that one: by its link, its ID or its name through the app's own controls (no
 * screen change), else by opening it in the app. Skipping a queued song there moves on to the next.
 * Main thread only.
 */
final class SharedQueuePlayer {
    private static final List<String> METHODS = Arrays.asList("uri", "media", "search", "open");
    private static final long CHECK_MS = 6_000, OPEN_CHECK_MS = 10_000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager.OnActiveSessionsChangedListener sessions;
    private MediaController yt; // the player app's session (named for the first one, YouTube Music)
    private String watching = "";
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { detail("app: song info" + (metadata == null ? " (none)" : sameId(metadata) ? " (same song)" : " (another song)")); guard("a song change", SharedQueuePlayer.this::seen); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { noteState(state); guard("a play state change", SharedQueuePlayer.this::seen); }
        // The app's Up Next can fill in after its song info: read it then (the list only, and only for the song already seen,
        // so a change of song is still judged by seen()).
        @Override public void onQueueChanged(List<MediaSession.QueueItem> queue) { guard("an Up Next change", () -> { if (yt != null && !id.isEmpty() && songKey(yt.getMetadata()).equals(id)) readList(yt.getPlaybackState()); }); }
        @Override public void onSessionDestroyed() { detail("app: its session ended"); if (yt != null) yt.unregisterCallback(this); yt = null; }
    };
    // What the app last said it was playing.
    private String id = "", title = "", artist = "";
    private long dur, pos, posAt;
    private float speed = 1f;
    private boolean playing;
    // A song being started: which, how far down METHODS, and the check that it did.
    private String startingKey = "", startingMethod = "";
    private int step;
    private final Runnable verify = () -> guard("a start check", this::verify);
    private final Runnable early = () -> guard("the early switch", this::early);
    private String lastState = "";
    /** Notes a new play state in detail (its number only). */
    private void noteState(PlaybackState state) {
        String now = state == null ? "none" : String.valueOf(state.getState());
        if (!now.equals(lastState)) { lastState = now; detail("app: state " + now); }
    }
    private String earlyId = "";
    private String beforeId = ""; // the song before the one playing, to tell the app's previous button from a skip
    // Whether the position the app reports belongs to the song now playing. Right after a change the app can
    // still report the last song's position (near its end), which made a song that had just started look ended.
    private String freshId = "";
    private long idAt, settleUntil;
    private boolean posFresh;
    private String settleId = "", settleTitle = "", confirmedId = "";
    private final Runnable settled = () -> guard("a settle check", this::settled);
    // The app's own next song (when it shares its list), and whether it said it was skipping (1 ahead, -1 back) since the last song.
    private boolean nextKnown;
    private String nextId = "", nextTitle = "";
    /**
     * When the app last stopped outside a start of the queue's own. Starting a new song (one you picked: it
     * replaces what's playing) goes stopped → playing; Next doesn't stop (every Next in your test runs went
     * straight to the next song). So a change right after a stop is your pick, even with no Up Next to go by.
     */
    private long stoppedAt;
    /** The song the app's Up Next above was read for: while it's still that song, a read with no list keeps it. */
    private String listFor = "";
    private int skipping;
    private long skipAt;
    private String skipFrom = "";
    private final Runnable nothingNext = () -> guard("a skip check", this::nothingNext);

    /** The app said it was skipping ahead but stayed on the same song (nothing next in its own list): the queue goes next. */
    private void nothingNext() {
        if (yt == null || !startingKey.isEmpty() || skipping != 1 || !skipFrom.equals(id)) return;
        skipping = 0;
        Diagnostics.note("Shared queue: a skip in the app didn't change the song; playing the next queued song");
        JSONObject ours = SharedQueue.playing(c);
        if (ours != null && is(ours, id, title)) SharedQueue.set(c, ours.optString("key"), SharedQueue.SKIPPED);
        playNext();
    }
    // A song that couldn't start by itself: it waits for a tap on its notification, or for you to unlock.
    private boolean awaiting;
    /** Your playlist's songs that wouldn't start in a row: two, and it stops going back to it. */
    private int homeFails;
    private BroadcastReceiver unlocked;
    // The song the app last reported at (or past) its end: an app can report the next song's start before its name.
    private String nearEndId = "";
    private final StringBuilder tried = new StringBuilder();
    private static final String CHANNEL = "shared_queue";
    private static final int NOTE = 0x5051;

    private static SharedQueuePlayer live;

    SharedQueuePlayer(Context context) {
        c = context.getApplicationContext();
        synchronized (SharedQueuePlayer.class) { if (live != null && live != this) { SharedQueuePlayer old = live; new Handler(Looper.getMainLooper()).post(old::detach); } live = this; }
        if (!SharedQueue.chat(c).isEmpty()) Diagnostics.note("Shared queue: the player started (Message Center opened or restarted)");
    }

    /** Runs a step, noting where it failed (class, method, line: no data) rather than crashing the app. */
    private void guard(String what, Runnable step) {
        try { step.run(); }
        catch (RuntimeException e) {
            String at = "";
            for (StackTraceElement f : e.getStackTrace()) if (f.getClassName().startsWith("io.github.bags156")) { at = f.getClassName().replaceAll(".*\\.", "") + "." + f.getMethodName() + ":" + f.getLineNumber(); break; }
            Diagnostics.note("Shared queue: " + what + " failed: " + e.getClass().getSimpleName() + (at.isEmpty() ? "" : " at " + at));
        }
    }

    /** Extra notes while the queue test runs (numbers and states only, no song names). */
    private static void detail(String what) { if (QueueTest.current() != null) Diagnostics.note("Shared queue: [detail] " + what); }

    private boolean sameId(MediaMetadata md) { return songKey(md).equals(id); }

    /** The queue changed (on, off, a song joined): watch the music app while it's on. */
    void check() {
        if (SharedQueue.chat(c).isEmpty()) { detach(); return; }
        // A song left "playing" that never started (the app was closed mid-switch): it goes back to waiting, first in line.
        JSONObject stale = SharedQueue.playing(c);
        if (stale != null && startingKey.isEmpty() && !stale.optBoolean("heard")) {
            Diagnostics.note("Shared queue: a song that never started went back to waiting");
            SharedQueue.set(c, stale.optString("key"), SharedQueue.WAITING);
            return; // that change calls check again
        }
        MusicLinks.App app = SharedQueue.player(c);
        if (sessions != null && !watching.equals(app == null ? "" : app.pkg)) detach(); // picked another app
        attach();
        if (yt != null) scheduleEarly();
    }
    private String pkg() { MusicLinks.App app = SharedQueue.player(c); return app == null ? "" : app.pkg; }

    /** The music app's session, watching it if not yet (null if it has none: nothing played since it opened). */
    MediaController session() { attach(); if (yt == null) { MediaSessionManager msm = c.getSystemService(MediaSessionManager.class); try { if (msm != null) pick(msm.getActiveSessions(NowPlaying.access(c))); } catch (RuntimeException ignored) {} } return yt; }

    private void attach() {
        if (sessions != null || !NowPlaying.allowed(c)) return;
        watching = pkg();
        MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
        if (msm == null) return;
        sessions = list -> { detail("app sessions changed (" + (list == null ? 0 : list.size()) + " playing apps)"); guard("a session change", () -> pick(list)); };
        try {
            msm.addOnActiveSessionsChangedListener(sessions, NowPlaying.access(c), main);
            pick(msm.getActiveSessions(NowPlaying.access(c)));
        } catch (RuntimeException e) { sessions = null; Diagnostics.note("Shared queue: can't watch what's playing: " + e.getClass().getSimpleName()); }
    }

    void detach() {
        MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
        if (sessions != null && msm != null) try { msm.removeOnActiveSessionsChangedListener(sessions); } catch (RuntimeException ignored) {}
        sessions = null;
        if (yt != null) yt.unregisterCallback(callback);
        yt = null; id = ""; beforeId = ""; freshId = ""; posFresh = false; settleUntil = 0; startingKey = ""; main.removeCallbacks(verify); main.removeCallbacks(early); main.removeCallbacks(settled);
        stopWaiting();
    }

    private void pick(List<MediaController> list) {
        MediaController found = null;
        String pkg = pkg();
        if (list != null && !pkg.isEmpty()) for (MediaController m : list) if (pkg.equals(m.getPackageName())) { found = m; break; }
        if (found != null && yt != null && found.getSessionToken().equals(yt.getSessionToken())) return;
        detail("watching " + (found == null ? "no session" : yt == null ? "the app's session" : "a new session of the app"));
        if (yt != null) yt.unregisterCallback(callback);
        yt = found;
        if (yt == null) return;
        yt.registerCallback(callback, main);
        // The app can switch to another session as it changes songs (a skip did): judged like any change, so it isn't missed.
        if (!id.isEmpty()) { Diagnostics.note("Shared queue: the music app switched sessions"); seen(); }
        else { read(); if (!startingKey.isEmpty() && startedRight()) confirmed(); }
    }

    /** Notes what the app is playing, deciding nothing. */
    private void read() {
        MediaMetadata md = yt == null ? null : yt.getMetadata();
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        title = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_TITLE);
        artist = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_ARTIST);
        id = songKey(md);
        dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (!id.isEmpty() && !id.equals(freshId)) { freshId = id; idAt = SystemClock.elapsedRealtime(); posFresh = false; }
        if (st != null) {
            pos = st.getPosition(); posAt = st.getLastPositionUpdateTime(); speed = st.getPlaybackSpeed(); playing = st.getState() == PlaybackState.STATE_PLAYING;
            if (st.getState() == PlaybackState.STATE_STOPPED && startingKey.isEmpty()) stoppedAt = SystemClock.elapsedRealtime();
            // A position counts once it was reported after this song appeared (or just before, near its start).
            if (!posFresh && (posAt >= idAt || (pos < 10_000 && posAt >= idAt - 3_000))) posFresh = true;
            if (st.getState() == PlaybackState.STATE_SKIPPING_TO_NEXT) { if (skipping != 1) { skipping = 1; skipAt = SystemClock.elapsedRealtime(); skipFrom = id; main.removeCallbacks(nothingNext); main.postDelayed(nothingNext, 2_500); } }
            else if (st.getState() == PlaybackState.STATE_SKIPPING_TO_PREVIOUS) skipping = -1;
        }
        readList(st);
        scheduleEarly();
    }


    /** What the app has next in its own list (see read()), for the song it's playing now. */
    private void readList(PlaybackState st) {
        // What the app has next in its own list, when it shares that list: tells a skip (to that song) from a song you picked.
        // Switching songs, the app empties its list for a moment (stopped, buffering) while still naming the old song: those
        // reads keep the list it had for that song, or a song you picked would look like a skip (your 18:46 test run).
        boolean wasKnown = nextKnown; String wasId = nextId, wasTitle = nextTitle;
        nextKnown = false; nextId = ""; nextTitle = "";
        try {
            List<MediaSession.QueueItem> q = yt == null ? null : yt.getQueue();
            long active = st == null ? MediaSession.QueueItem.UNKNOWN_ID : st.getActiveQueueItemId();
            if (q != null && !q.isEmpty() && active != MediaSession.QueueItem.UNKNOWN_ID) {
                for (int i = 0; i < q.size(); i++) {
                    if (q.get(i).getQueueId() != active) continue;
                    // The list must be for the song the app names now: mid-switch it can already point at the next one,
                    // and a list read from there would make a Next press look like a song you picked.
                    CharSequence here = q.get(i).getDescription().getTitle();
                    if (here != null && !title.isEmpty() && !MusicLinks.sameName(here.toString().trim(), title) && !here.toString().trim().equalsIgnoreCase(title)) break;
                    nextKnown = i + 1 < q.size();
                    StringBuilder names = new StringBuilder();
                    for (int j = i + 1; j < Math.min(q.size(), i + 6); j++) {
                        CharSequence t = q.get(j).getDescription().getTitle();
                        if (t != null) names.append(t.toString().trim()).append('\n');
                        if (j == i + 1) { String m = q.get(j).getDescription().getMediaId(); nextId = m == null ? "" : m; }
                    }
                    nextTitle = names.toString();
                    break;
                }
            }
        } catch (RuntimeException ignored) {}
        if (nextKnown) listFor = id;
        else if (wasKnown && !id.isEmpty() && id.equals(listFor)) { nextKnown = true; nextId = wasId; nextTitle = wasTitle; }
        else listFor = "";
    }

    /**
     * With a song waiting, starts it just before the playing song ends (SharedQueue.EARLY_MS), so the
     * app doesn't start a song of its own (YouTube Music's autoplay) in between. Rescheduled whenever the
     * app reports a change (a seek, a pause, another song).
     */
    private void scheduleEarly() {
        main.removeCallbacks(early);
        earlyId = "";
        if (yt == null || !startingKey.isEmpty() || SharedQueue.paused(c) || SharedQueue.next(c) == null) return;
        // Without a position for this song yet: one the queue just started began when it appeared.
        boolean ourStart = !posFresh && !id.isEmpty() && id.equals(confirmedId);
        if (!posFresh && !ourStart) return;
        long wait = ourStart ? SharedQueue.earlyDelay(0, idAt, speed, playing, dur, SystemClock.elapsedRealtime(), SharedQueue.EARLY_MS)
            : SharedQueue.earlyDelay(pos, posAt, speed, playing, dur, SystemClock.elapsedRealtime(), SharedQueue.EARLY_MS);
        if (wait < 0) return;
        earlyId = id;
        main.postDelayed(early, wait);
    }

    private void early() {
        String was = earlyId;
        MediaMetadata md = yt == null ? null : yt.getMetadata();
        String nowId = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_MEDIA_ID);
        if (!nowId.isEmpty() && !nowId.equals(id)) { detail("early switch found another song; judging the change"); seen(); return; }
        read(); // reschedules if anything changed
        if (!was.equals(id) || !startingKey.isEmpty()) return;
        boolean ourStart = !posFresh && id.equals(confirmedId);
        if (!posFresh && !ourStart) return;
        long wait = ourStart ? SharedQueue.earlyDelay(0, idAt, speed, playing, dur, SystemClock.elapsedRealtime(), SharedQueue.EARLY_MS)
            : SharedQueue.earlyDelay(pos, posAt, speed, playing, dur, SystemClock.elapsedRealtime(), SharedQueue.EARLY_MS);
        if (wait > 400) return; // it moved (a seek): the new time is already scheduled
        main.removeCallbacks(early);
        if (SharedQueue.paused(c) || SharedQueue.next(c) == null) return;
        Diagnostics.note("Shared queue: starting the next song just before this one ends");
        nearEndId = id;
        playNext();
    }

    /**
     * Which song the app is playing: its media ID and its name together. YouTube Music can keep the same
     * media ID from one song to the next (the test's play-by-play showed a skip and a picked song going by
     * with no change in it), so the name has to count too. "" when the app names nothing.
     */
    static String songKey(MediaMetadata md) {
        if (md == null) return "";
        String media = text(md, MediaMetadata.METADATA_KEY_MEDIA_ID), name = text(md, MediaMetadata.METADATA_KEY_TITLE);
        if (media.isEmpty() && name.isEmpty()) return "";
        return media + "|" + MusicLinks.core(name, true);
    }
    /** Whether a song's name is among the app's upcoming songs (names, one per line). */
    private static boolean upcoming(String names, String name) {
        if (names.isEmpty() || name.isEmpty()) return false;
        for (String n : names.split("\n")) if (!n.isEmpty() && MusicLinks.sameName(n, name)) return true;
        return false;
    }
    /** The media ID part of a songKey. */
    private static String mediaOf(String key) { int bar = key.indexOf('|'); return bar < 0 ? key : key.substring(0, bar); }

    private static String text(MediaMetadata md, String key) { CharSequence v = md.getText(key); return v == null ? "" : v.toString().trim(); }

    /** The app changed song or stopped: if a song ended (or a queued one was skipped), start the next one waiting. */
    private void seen() {
        long now = SystemClock.elapsedRealtime();
        if (!id.isEmpty() && posFresh && SharedQueue.endedNaturally(pos, posAt, speed, playing, dur, now)) nearEndId = id;
        String prevId = id, prevTitle = title, prevArtist = artist, prevNextId = nextId, prevNextTitle = nextTitle;
        boolean prevNextKnown = nextKnown, prevFresh = posFresh;
        long prevIdAt = idAt;
        long prevDur = dur, prevPos = pos, prevAt = posAt;
        float prevSpeed = speed;
        boolean prevPlaying = playing;
        read();
        // Between songs the app can briefly name none: keep the last one, so the real change still counts.
        if (id.isEmpty() && !prevId.isEmpty()) { id = prevId; title = prevTitle; if (dur <= 0) dur = prevDur; }
        if (id.equals(nearEndId) && posFresh && pos > 5_000 && !SharedQueue.endedNaturally(pos, posAt, speed, playing, dur, now)) nearEndId = ""; // went back in the song
        if (!startingKey.isEmpty()) { if (startedRight()) confirmed(); return; }
        // Stopped or paused at the very end (autoplay off): that song ended. (A stop anywhere else, like the
        // app switching songs, isn't an end.)
        PlaybackState now0 = yt == null ? null : yt.getPlaybackState();
        boolean pausedNow = now0 != null && now0.getState() == PlaybackState.STATE_PAUSED;
        boolean atEnd = prevPlaying && pausedNow && id.equals(prevId) && posFresh && dur > 0 && pos >= dur - 3_000;
        boolean changed = !prevId.isEmpty() && !id.equals(prevId);
        if (!changed && !atEnd) return;
        JSONObject ours = SharedQueue.playing(c);
        // Still the same song under another ID (YouTube Music swaps a music video for the song's audio as it plays): nothing changed.
        if (changed && ((ours != null && is(ours, id, title)) || (!prevTitle.isEmpty() && MusicLinks.sameName(title, prevTitle)))) {
            freshId = id; if (prevIdAt > 0) idAt = prevIdAt; posFresh = prevFresh; // the same song: its position still counts
            if (prevId.equals(confirmedId)) confirmedId = id;
            Diagnostics.note("Shared queue: the app changed the song's ID; still the same song");
            return;
        }
        // Just after a queued song started, the app can still be settling (other names, a stop): checked again when that's over.
        if (now < settleUntil) { Diagnostics.note("Shared queue: a change just after a song started; checking again in a moment"); return; }
        boolean ended = atEnd || prevId.equals(nearEndId) || (prevFresh && SharedQueue.endedNaturally(prevPos, prevAt, prevSpeed, prevPlaying, prevDur, now));
        if (ended && prevDur > 30_000 && prevIdAt > 0 && now - prevIdAt < 15_000) ended = false; // a song can't end seconds after it started
        // No position for it (the app never reported one): it ended if it was on for about its whole length.
        if (!ended && !prevFresh && prevIdAt > 0 && prevDur > 0 && now - prevIdAt >= prevDur - 20_000) ended = true;
        nearEndId = "";
        long secs = prevIdAt > 0 ? (now - prevIdAt) / 1000 : -1;
        // Into the night's log for the recap, whatever it was (queued, your playlist, the app's own), once it played a while.
        if (ended || secs >= 30) logSong(prevId, prevTitle, prevArtist, ours);
        // How the song changed, if it didn't end: back (the previous button), ahead (skip: the app's next
        // song, or it said it was skipping), or a song you picked yourself (anything else, when the app
        // shares its list; without the list, a change counts as a skip).
        int skipped = skipping; skipping = 0;
        boolean back = changed && (skipped < 0 || id.equals(beforeId));
        boolean restarted = stoppedAt > 0 && now - stoppedAt < 4_000;
        boolean ahead = changed && !back && (skipped > 0 || (!prevNextKnown && !restarted)
            || (!prevNextId.isEmpty() && prevNextId.equals(mediaOf(id))) || upcoming(prevNextTitle, title));
        boolean picked = changed && !back && !ahead && !ended;
        if (changed) beforeId = prevId;
        detail("change: queued song " + (ours == null ? "none" : is(ours, prevId, prevTitle) ? "was playing" : "not the one playing") + ", ended " + ended + " (fresh " + prevFresh + ", " + (prevIdAt > 0 ? (now - prevIdAt) / 1000 + " s in" : "start unknown") + ", length " + prevDur / 1000 + " s)"
            + ", ahead " + ahead + " (skip state " + skipped + ", app list " + (prevNextKnown ? "known" : "unknown") + (restarted ? ", it stopped first" : "") + "), back " + back + ", picked " + picked + (atEnd ? ", paused at end" : ""));
        if (ours != null && is(ours, prevId, prevTitle)) {
            if (picked && SharedQueue.home(ours)) {
                // You played a song of your own over your playlist's: you took over, so it stops going back to it.
                SharedQueue.set(c, ours.optString("key"), prevDur > 0 && prevPos > prevDur / 2 ? SharedQueue.PLAYED : SharedQueue.SKIPPED);
                SharedQueue.clearHome(c);
                Diagnostics.note("Shared queue: you played a song of your own over your playlist; it won't go back to it now");
                settleOn(now);
                return;
            }
            if (picked) {
                // You stepped in with a song of your own: theirs goes back to the front if it was barely heard, and the queue picks up after yours.
                boolean halfway = prevDur > 0 && prevPos > prevDur / 2;
                SharedQueue.set(c, ours.optString("key"), halfway ? SharedQueue.PLAYED : SharedQueue.WAITING);
                Diagnostics.note("Shared queue: you played a song of your own over a queued one; the queue picks up after it");
                settleOn(now);
                return;
            }
            Diagnostics.note("Shared queue: a queued song " + (ended ? "ended" : back ? "was left with the previous button" : "was skipped in the app") + " after " + secs + " s");
            SharedQueue.set(c, ours.optString("key"), ended ? SharedQueue.PLAYED : SharedQueue.SKIPPED);
            if (!back) playNext();
        } else if (picked) {
            if (SharedQueue.hasHome(SharedQueue.items(c))) { SharedQueue.clearHome(c); Diagnostics.note("Shared queue: you played a song of your own; it won't go back to your playlist now"); }
            if (SharedQueue.next(c) != null) Diagnostics.note("Shared queue: you played a song of your own; the queue picks up after it");
            settleOn(now);
        } else if (ended || (changed && !back)) {
            // A song ended, or you skipped ahead in the app: with songs waiting, the queue's next one plays instead of the app's.
            if (!ended && SharedQueue.next(c) != null && !SharedQueue.paused(c)) Diagnostics.note("Shared queue: skipped in the app; playing the next queued song");
            playNext();
        }
    }

    /**
     * A song you picked can take a moment to settle in the app too (another ID, its full name, a new Up Next not
     * shared yet): changes in the next 2.5 s are checked once that's over, so they aren't taken for a skip of your
     * song (your 20:07 test run: the pick was seen, then its own update right after counted as a skip).
     */
    private void settleOn(long now) {
        settleUntil = now + 2_500; settleId = id; settleTitle = title;
        main.removeCallbacks(settled); main.postDelayed(settled, 2_600);
    }

    /** Starts the next song waiting, unless the queue is paused. */
    private void playNext() {
        if (SharedQueue.paused(c)) return;
        JSONObject next = SharedQueue.next(c);
        if (next != null) start(next.optString("key"));
    }

    /** The song playing was voted off: start the next one waiting, else skip ahead in the app. */
    void skip() {
        if (!SharedQueue.paused(c) && SharedQueue.next(c) != null) { start(""); return; }
        if (yt != null) try { yt.getTransportControls().skipToNext(); } catch (RuntimeException ignored) {}
    }
    /** Pauses the queue and the music app. */
    void pauseAll() {
        SharedQueue.setPaused(c, true);
        attach();
        if (yt != null) try { yt.getTransportControls().pause(); } catch (RuntimeException ignored) {}
    }

    /** The queue goes on: the paused song plays again, or the next one waiting starts. */
    void resumeAll() {
        SharedQueue.setPaused(c, false);
        attach();
        if (SharedQueue.playing(c) == null && SharedQueue.next(c) != null) { start(""); return; }
        if (yt != null) try { yt.getTransportControls().play(); } catch (RuntimeException ignored) {}
    }

    /** Starts this song now (key; "" for the next one waiting). */
    void start(String key) {
        JSONObject item = key.isEmpty() ? SharedQueue.next(c) : SharedQueue.item(c, key);
        if (item == null) return;
        attach();
        main.removeCallbacks(verify);
        stopWaiting();
        logCurrent(); // the song it's replacing, if it played a while
        if (!SharedQueue.home(item) && QueueTest.current() == null) keepHome();
        startingKey = item.optString("key"); step = 0; tried.setLength(0); skipping = 0;
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        Diagnostics.note("Shared queue: starting a song (app session " + (yt == null ? "not seen" : "seen, actions " + (st == null ? 0 : st.getActions())) + ", switch permission " + (Settings.canDrawOverlays(c) ? "on" : "off") + (locked() ? ", locked" : "") + (startedBy() ? ", it last started by " + SharedQueue.method(c, SharedQueue.player(c)) : "") + ")");
        SharedQueue.set(c, startingKey, SharedQueue.PLAYING);
        tryNext();
    }

    /** The song playing now into the night's log, if it's been on a while (a song starting over it, or the queue closing). */
    void logCurrent() {
        if (yt == null || id.isEmpty()) return;
        long on = idAt > 0 ? SystemClock.elapsedRealtime() - idAt : 0;
        if (on >= 30_000 || nearEndId.equals(id)) logSong(id, title, artist, SharedQueue.playing(c));
    }

    private void logSong(String songId, String name, String by0, JSONObject ours) {
        boolean queued = ours != null && is(ours, songId, name);
        String by = !queued || SharedQueue.home(ours) ? "" : ours.optBoolean("mine") ? "me" : ours.optString("by");
        String video = queued && !ours.optString("video").isEmpty() ? ours.optString("video") : mediaOf(songId).matches("[A-Za-z0-9_-]{11}") ? mediaOf(songId) : "";
        SharedQueue.logPlayed(c, name, queued && !ours.optString("artist").isEmpty() ? ours.optString("artist") : by0, video, by);
    }

    /**
     * Before the queue's first song plays over what you were listening to: your playlist's next songs (the
     * app's Up Next after the song playing), up to 50, kept to go back to when nothing's waiting.
     */
    private void keepHome() {
        if (yt == null || SharedQueue.playing(c) != null || SharedQueue.hasHome(SharedQueue.items(c))) return;
        MusicLinks.App app = SharedQueue.player(c);
        try {
            List<MediaSession.QueueItem> q = yt.getQueue();
            PlaybackState st = yt.getPlaybackState();
            long active = st == null ? MediaSession.QueueItem.UNKNOWN_ID : st.getActiveQueueItemId();
            if (q == null || q.isEmpty() || active == MediaSession.QueueItem.UNKNOWN_ID) { Diagnostics.note("Shared queue: the app doesn't share its Up Next, so there's no playlist to go back to"); return; }
            List<JSONObject> songs = new java.util.ArrayList<>(); int withIds = 0;
            for (int i = 0; i < q.size(); i++) {
                if (q.get(i).getQueueId() != active) continue;
                for (int j = i + 1; j < q.size() && songs.size() < 50; j++) {
                    android.media.MediaDescription d = q.get(j).getDescription();
                    String name = d.getTitle() == null ? "" : d.getTitle().toString().trim(), by = d.getSubtitle() == null ? "" : d.getSubtitle().toString().trim();
                    String media = d.getMediaId() == null ? "" : d.getMediaId();
                    if (name.isEmpty()) continue;
                    boolean video = app == MusicLinks.App.YOUTUBE_MUSIC && media.matches("[A-Za-z0-9_-]{11}");
                    if (video) withIds++;
                    songs.add(new JSONObject().put("title", name).put("artist", by).put("video", video ? media : ""));
                }
                break;
            }
            if (songs.isEmpty()) { Diagnostics.note("Shared queue: nothing after this song in the app's Up Next, so no playlist to go back to"); return; }
            SharedQueue.setHome(c, songs, app == null ? "" : app.name());
            Diagnostics.note("Shared queue: kept your playlist's next " + songs.size() + " songs to go back to (" + withIds + " with song IDs)");
        } catch (Exception e) { Diagnostics.note("Shared queue: couldn't keep your playlist (" + e.getClass().getSimpleName() + ")"); }
    }

    private boolean startedBy() { MusicLinks.App a = SharedQueue.player(c); return a != null && METHODS.contains(SharedQueue.method(c, a)); }

    /** What a music app's controls take from other apps, in words (yes/no only), for the queue test and reports. */
    static String controls(MediaController m) {
        PlaybackState st = m == null ? null : m.getPlaybackState();
        if (st == null) return "no play state yet";
        long a = st.getActions(); boolean list = false; int shown = 0, ids = 0; String shape = "";
        try {
            List<MediaSession.QueueItem> q = m.getQueue(); list = q != null && !q.isEmpty();
            if (list) for (int i = 0; i < Math.min(10, q.size()); i++) {
                shown++; String id = q.get(i).getDescription().getMediaId();
                if (id != null && id.matches("[A-Za-z0-9_-]{11}")) ids++;
                if (i == 0) shape = shape(id);
            }
        } catch (RuntimeException ignored) {}
        return "a song by link " + yes(a, PlaybackState.ACTION_PLAY_FROM_URI) + ", by ID " + yes(a, PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)
            + ", by name " + yes(a, PlaybackState.ACTION_PLAY_FROM_SEARCH) + ", Next " + yes(a, PlaybackState.ACTION_SKIP_TO_NEXT)
            + ", jumping in a song " + yes(a, PlaybackState.ACTION_SEEK_TO) + ", shares its Up Next " + (list ? "yes (" + ids + " of " + shown + " with song IDs" + (shape.isEmpty() ? "" : "; its IDs look like " + shape) + ")" : "no")
            + ", takes Add to queue " + (takesQueue(m) ? "yes" : "no");
    }
    /** The shape of an ID with what it says hidden: letters as a, digits as 9, the rest kept ("aaaa_9a…"), for the report. */
    static String shape(String id) {
        if (id == null || id.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(id.length(), 48); i++) { char ch = id.charAt(i); b.append(Character.isLetter(ch) ? 'a' : Character.isDigit(ch) ? '9' : ch); }
        return b.append(id.length() > 48 ? "… (" + id.length() + " characters)" : "").toString();
    }

    /** Whether the app takes "add to queue" from other apps (MediaSessionCompat's FLAG_HANDLES_QUEUE_COMMANDS). */
    static boolean takesQueue(MediaController m) {
        try { return m != null && (m.getFlags() & 4L) != 0; } catch (RuntimeException e) { return false; }
    }
    private static String yes(long actions, long one) { return (actions & one) != 0 ? "yes" : "no"; }

    private List<String> order() {
        MusicLinks.App app = SharedQueue.player(c);
        String known = app == null ? "" : SharedQueue.method(c, app);
        if (!METHODS.contains(known)) return METHODS;
        List<String> out = new java.util.ArrayList<>(); out.add(known);
        for (String m : METHODS) if (!m.equals(known)) out.add(m);
        return out;
    }

    private void tryNext() {
        JSONObject item = SharedQueue.item(c, startingKey);
        if (item == null) { startingKey = ""; return; }
        List<String> order = order();
        while (step < order.size()) {
            String m = order.get(step++);
            boolean sent = attempt(m, item);
            tried.append(tried.length() == 0 ? "" : ", ").append(m).append(sent ? "" : " (not offered)");
            if (sent) { startingMethod = m; main.postDelayed(verify, m.equals("open") ? OPEN_CHECK_MS : CHECK_MS); return; }
        }
        if (SharedQueue.home(item)) { // your playlist's song won't start: on to its next one; two in a row, and it stops going back (no taps asked for these)
            boolean giveUp = ++homeFails >= 2;
            Diagnostics.note("Shared queue: your playlist's song didn't start (tried " + tried + ")" + (giveUp ? "; not going back to it" : "; trying its next one"));
            SharedQueue.setWhy(c, startingKey, SharedQueue.MISSING, "start");
            if (giveUp) { SharedQueue.clearHome(c); homeFails = 0; }
            startingKey = "";
            playNext();
            return;
        }
        String url = openUrl(item);
        Diagnostics.note("Shared queue: the music app didn't start a song (tried " + tried + (locked() ? "; locked" : "") + ")");
        if (url.isEmpty()) { // nothing to open it with: it can't play here, so move on
            SharedQueue.setWhy(c, startingKey, SharedQueue.MISSING, "start");
            startingKey = "";
            playNext();
            return;
        }
        // It couldn't start by itself: it waits, next in line, for a tap on its notification (or for you to unlock).
        SharedQueue.set(c, startingKey, SharedQueue.WAITING);
        awaiting = true;
        notifyTap(item, url);
        if (locked()) waitForUnlock();
    }

    /**
     * A YouTube Music link to the song with its radio after it. Started on its own, a song has nothing after
     * it in YouTube Music, so its Next button did nothing (the queue test showed it staying on the song);
     * with the radio after it, Next moves on, and the queue sees that as a skip and plays its own next song.
     */
    static String watch(String video) { return "https://music.youtube.com/watch?v=" + video + "&list=RDAMVM" + video; }

    private boolean locked() { KeyguardManager k = c.getSystemService(KeyguardManager.class); return k != null && k.isKeyguardLocked(); }

    /** The link that opens this song in the music app ("" if there's none). */
    private String openUrl(JSONObject item) {
        MusicLinks.App app = SharedQueue.player(c);
        if (app == null) return "";
        boolean youtube = app == MusicLinks.App.YOUTUBE_MUSIC, spotify = app == MusicLinks.App.SPOTIFY;
        boolean found = app.name().equals(item.optString("app")) || (youtube && item.optString("app").isEmpty());
        String video = youtube ? item.optString("video") : "", play = found ? item.optString("play") : "", track = spotify ? SharedQueue.spotifyTrack(play) : "";
        String url = youtube && !video.isEmpty() ? watch(video) : spotify && !track.isEmpty() ? "spotify:track:" + track : play;
        String name = item.optString("title");
        if (url.isEmpty() && !name.isEmpty()) {
            MusicLinks.Item words = new MusicLinks.Item(MusicLinks.Kind.SONG); words.title = name; words.artist = item.optString("artist");
            MusicLinks.Match m = MusicLinks.search(words, app);
            if (m != null) url = !m.alt.isEmpty() ? m.alt : m.url;
        }
        return url;
    }

    /** "Up next: <song>", tap to play it in the music app (a tap can always open it, even after a lock screen). */
    private void notifyTap(JSONObject item, String url) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        MusicLinks.App app = SharedQueue.player(c);
        if (nm == null || app == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Shared queue", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent tap = PendingIntent.getActivity(c, NOTE, new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(app.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Up next: " + SharedQueue.label(item))
            .setContentText(locked() ? "Tap to play it in " + app.label + ", or unlock your phone." : app.label + " didn't switch by itself. Tap to play it.")
            .setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC).build();
        try { nm.notify(NOTE, n); } catch (RuntimeException e) { Diagnostics.note("Shared queue: couldn't show the tap-to-play notification"); }
    }

    /** Tries the waiting song again once you unlock. */
    private void waitForUnlock() {
        if (unlocked != null) return;
        unlocked = new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                String key = startingKey;
                if (!awaiting || key.isEmpty()) { stopWaiting(); return; }
                Diagnostics.note("Shared queue: unlocked; trying the waiting song again");
                main.postDelayed(() -> { if (awaiting && key.equals(startingKey)) start(key); }, 600);
            }
        };
        try { c.registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED); } catch (RuntimeException e) { unlocked = null; }
    }

    private void stopWaiting() {
        awaiting = false;
        if (unlocked != null) { try { c.unregisterReceiver(unlocked); } catch (RuntimeException ignored) {} unlocked = null; }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTE);
    }

    private boolean supports(long action) {
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        return st != null && (st.getActions() & action) != 0;
    }

    private boolean attempt(String method, JSONObject item) {
        MusicLinks.App app = SharedQueue.player(c);
        if (app == null) return false;
        boolean youtube = app == MusicLinks.App.YOUTUBE_MUSIC, spotify = app == MusicLinks.App.SPOTIFY;
        // Its link in this app, if it was found for this app (the queue may have been on another app then).
        boolean found = app.name().equals(item.optString("app")) || (youtube && item.optString("app").isEmpty());
        String video = youtube ? item.optString("video") : "", play = found ? item.optString("play") : "";
        String track = spotify ? SharedQueue.spotifyTrack(play) : "";
        String name = item.optString("title"), artist = item.optString("artist");
        try {
            switch (method) {
                case "uri": {
                    String uri = youtube ? (video.isEmpty() ? "" : watch(video)) : spotify ? (track.isEmpty() ? "" : "spotify:track:" + track) : play;
                    if (yt == null || uri.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_URI)) return false;
                    yt.getTransportControls().playFromUri(Uri.parse(uri), null); return true;
                }
                case "media": {
                    String id = youtube ? video : spotify && !track.isEmpty() ? "spotify:track:" + track : "";
                    if (yt == null || id.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)) return false;
                    yt.getTransportControls().playFromMediaId(id, null); return true;
                }
                case "search": {
                    if (yt == null || name.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_SEARCH)) return false;
                    Bundle extras = new Bundle();
                    extras.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE);
                    extras.putString(MediaStore.EXTRA_MEDIA_TITLE, name);
                    if (!artist.isEmpty()) extras.putString(MediaStore.EXTRA_MEDIA_ARTIST, artist);
                    yt.getTransportControls().playFromSearch((name + " " + artist).trim(), extras); return true;
                }
                default: {
                    String url = openUrl(item);
                    if (url.isEmpty() || SharedQueue.home(item)) return false; // your playlist's songs never open the app over what you're doing
                    c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(app.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return true;
                }
            }
        } catch (RuntimeException e) { return false; }
    }

    private void verify() {
        if (startingKey.isEmpty()) return;
        read();
        if (startedRight()) confirmed(); else tryNext();
    }

    private boolean startedRight() {
        JSONObject item = SharedQueue.item(c, startingKey);
        return item != null && is(item, id, title);
    }

    /** Whether the app's song (its ID, title) is this queued one. */
    private static boolean is(JSONObject item, String playingId, String playingTitle) {
        String video = item.optString("video"), name = item.optString("title"), track = SharedQueue.spotifyTrack(item.optString("play"));
        String media = mediaOf(playingId);
        if (!video.isEmpty() && video.equals(media)) return true;
        if (!track.isEmpty() && media.contains(track)) return true;
        return SharedQueue.namesMatch(playingTitle, name);
    }

    private void confirmed() {
        main.removeCallbacks(verify);
        JSONObject started = SharedQueue.item(c, startingKey);
        if (started != null && SharedQueue.home(started)) homeFails = 0;
        SharedQueue.heard(c, startingKey);
        SharedQueue.playingNow(c, startingKey);
        JSONObject item = SharedQueue.item(c, startingKey);
        if (item != null && !SharedQueue.PLAYING.equals(item.optString("state"))) SharedQueue.set(c, startingKey, SharedQueue.PLAYING);
        boolean byTap = awaiting;
        stopWaiting();
        MusicLinks.App app = SharedQueue.player(c);
        if (app != null && !byTap) SharedQueue.setMethod(c, app, startingMethod);
        Diagnostics.note("Shared queue: a song started (" + (byTap ? "after a tap or unlock" : startingMethod) + ")");
        startingKey = "";
        settleUntil = SystemClock.elapsedRealtime() + 2_500; settleId = id; settleTitle = title; confirmedId = id;
        main.removeCallbacks(settled); main.postDelayed(settled, 2_600);
        scheduleEarly();
    }

    /** After a song's start settled: if the app moved off it meanwhile, handle that now, as a change from it. */
    private void settled() {
        settleUntil = 0;
        if (yt == null || !startingKey.isEmpty() || settleId.isEmpty()) return;
        id = settleId; title = settleTitle; settleId = "";
        seen();
    }
}
