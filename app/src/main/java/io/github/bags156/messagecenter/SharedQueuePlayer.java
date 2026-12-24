package io.github.bags156.messagecenter;

import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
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
 * Plays the shared queue (SharedQueue) in YouTube Music. YouTube Music doesn't let other apps add to
 * its own queue, so this watches what it plays (its media session, seen with the notification access
 * Song playing uses) and, when a song ends with one waiting, starts that one: by its link, its ID or
 * its name through YouTube Music's own controls (no screen change), else by opening it in YouTube
 * Music. Skipping a queued song in YouTube Music moves on to the next. Main thread only.
 */
final class SharedQueuePlayer {
    private static final String YT = MusicLinks.App.YOUTUBE_MUSIC.pkg;
    private static final List<String> METHODS = Arrays.asList("uri", "media", "search", "open");
    private static final long CHECK_MS = 6_000, OPEN_CHECK_MS = 10_000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager.OnActiveSessionsChangedListener sessions;
    private MediaController yt;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { seen(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { seen(); }
        @Override public void onSessionDestroyed() { if (yt != null) yt.unregisterCallback(this); yt = null; }
    };
    // What YouTube Music last said it was playing.
    private String id = "", title = "";
    private long dur, pos, posAt;
    private float speed = 1f;
    private boolean playing;
    // A song being started: which, how far down METHODS, and the check that it did.
    private String startingKey = "", startingMethod = "";
    private int step;
    private final Runnable verify = this::verify;

    SharedQueuePlayer(Context context) { c = context.getApplicationContext(); }

    /** The queue changed (on, off, a song joined): watch YouTube Music while it's on. */
    void check() { if (SharedQueue.chat(c).isEmpty()) detach(); else attach(); }

    private void attach() {
        if (sessions != null || !NowPlaying.allowed(c)) return;
        MediaSessionManager msm = c.getSystemService(MediaSessionManager.class);
        if (msm == null) return;
        sessions = this::pick;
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
        yt = null; id = ""; startingKey = ""; main.removeCallbacks(verify);
    }

    private void pick(List<MediaController> list) {
        MediaController found = null;
        if (list != null) for (MediaController m : list) if (YT.equals(m.getPackageName())) { found = m; break; }
        if (found != null && yt != null && found.getSessionToken().equals(yt.getSessionToken())) return;
        if (yt != null) yt.unregisterCallback(callback);
        yt = found;
        if (yt != null) { yt.registerCallback(callback, main); read(); if (!startingKey.isEmpty() && startedRight()) confirmed(); }
    }

    /** Notes what YouTube Music is playing, deciding nothing. */
    private void read() {
        MediaMetadata md = yt == null ? null : yt.getMetadata();
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        id = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_MEDIA_ID);
        title = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_TITLE);
        dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st != null) { pos = st.getPosition(); posAt = st.getLastPositionUpdateTime(); speed = st.getPlaybackSpeed(); playing = st.getState() == PlaybackState.STATE_PLAYING; }
    }

    private static String text(MediaMetadata md, String key) { CharSequence v = md.getText(key); return v == null ? "" : v.toString().trim(); }

    /** YouTube Music changed song or stopped: if a song ended (or a queued one was skipped), start the next one waiting. */
    private void seen() {
        String prevId = id, prevTitle = title;
        long prevDur = dur, prevPos = pos, prevAt = posAt;
        float prevSpeed = speed;
        boolean prevPlaying = playing;
        read();
        if (!startingKey.isEmpty()) { if (startedRight()) confirmed(); return; }
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        boolean stopped = prevPlaying && st != null && (st.getState() == PlaybackState.STATE_STOPPED || st.getState() == PlaybackState.STATE_NONE);
        boolean changed = !prevId.isEmpty() && !id.equals(prevId);
        if (!changed && !stopped) return;
        boolean ended = SharedQueue.endedNaturally(prevPos, prevAt, prevSpeed, prevPlaying, prevDur, SystemClock.elapsedRealtime());
        JSONObject ours = SharedQueue.playing(c);
        if (ours != null && is(ours, prevId, prevTitle)) {
            SharedQueue.set(c, ours.optString("key"), ended ? SharedQueue.PLAYED : SharedQueue.SKIPPED);
            playNext();
        } else if (ended) playNext();
    }

    /** Starts the next song waiting, unless the queue is paused. */
    private void playNext() {
        if (SharedQueue.paused(c)) return;
        JSONObject next = SharedQueue.next(c);
        if (next != null) start(next.optString("key"));
    }

    /** Starts this song now (key; "" for the next one waiting). */
    void start(String key) {
        JSONObject item = key.isEmpty() ? SharedQueue.next(c) : SharedQueue.item(c, key);
        if (item == null) return;
        attach();
        main.removeCallbacks(verify);
        startingKey = item.optString("key"); step = 0;
        SharedQueue.set(c, startingKey, SharedQueue.PLAYING);
        tryNext();
    }

    private List<String> order() {
        String known = SharedQueue.method(c);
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
            if (attempt(m, item)) { startingMethod = m; main.postDelayed(verify, m.equals("open") ? OPEN_CHECK_MS : CHECK_MS); return; }
        }
        // Nothing worked: stop here rather than run through the whole queue.
        Diagnostics.note("Shared queue: YouTube Music didn't start a song");
        SharedQueue.set(c, startingKey, SharedQueue.MISSING);
        startingKey = "";
        SharedQueue.setPaused(c, true);
    }

    private boolean supports(long action) {
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        return st != null && (st.getActions() & action) != 0;
    }

    private boolean attempt(String method, JSONObject item) {
        String video = item.optString("video"), name = item.optString("title"), artist = item.optString("artist");
        try {
            switch (method) {
                case "uri":
                    if (yt == null || video.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_URI)) return false;
                    yt.getTransportControls().playFromUri(Uri.parse("https://music.youtube.com/watch?v=" + video), null); return true;
                case "media":
                    if (yt == null || video.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)) return false;
                    yt.getTransportControls().playFromMediaId(video, null); return true;
                case "search": {
                    if (yt == null || name.isEmpty() || !supports(PlaybackState.ACTION_PLAY_FROM_SEARCH)) return false;
                    Bundle extras = new Bundle();
                    extras.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE);
                    extras.putString(MediaStore.EXTRA_MEDIA_TITLE, name);
                    if (!artist.isEmpty()) extras.putString(MediaStore.EXTRA_MEDIA_ARTIST, artist);
                    yt.getTransportControls().playFromSearch((name + " " + artist).trim(), extras); return true;
                }
                default: {
                    String url = !video.isEmpty() ? "https://music.youtube.com/watch?v=" + video
                        : name.isEmpty() ? "" : "https://music.youtube.com/search?q=" + Uri.encode((name + " " + artist).trim());
                    if (url.isEmpty()) return false;
                    c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(YT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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

    /** Whether YouTube Music's song (ID, title) is this queued one. */
    private static boolean is(JSONObject item, String playingId, String playingTitle) {
        String video = item.optString("video"), name = item.optString("title");
        if (!video.isEmpty() && video.equals(playingId)) return true;
        return !name.isEmpty() && !playingTitle.isEmpty() && MusicLinks.sameName(playingTitle, name);
    }

    private void confirmed() {
        main.removeCallbacks(verify);
        SharedQueue.setMethod(c, startingMethod);
        Diagnostics.note("Shared queue: a song started (" + startingMethod + ")");
        startingKey = "";
    }
}
