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
        @Override public void onMetadataChanged(MediaMetadata metadata) { seen(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { seen(); }
        @Override public void onSessionDestroyed() { if (yt != null) yt.unregisterCallback(this); yt = null; }
    };
    // What the app last said it was playing.
    private String id = "", title = "";
    private long dur, pos, posAt;
    private float speed = 1f;
    private boolean playing;
    // A song being started: which, how far down METHODS, and the check that it did.
    private String startingKey = "", startingMethod = "";
    private int step;
    private final Runnable verify = this::verify;

    SharedQueuePlayer(Context context) { c = context.getApplicationContext(); }

    /** The queue changed (on, off, a song joined): watch the music app while it's on. */
    void check() {
        if (SharedQueue.chat(c).isEmpty()) { detach(); return; }
        MusicLinks.App app = SharedQueue.player(c);
        if (sessions != null && !watching.equals(app == null ? "" : app.pkg)) detach(); // picked another app
        attach();
    }
    private String pkg() { MusicLinks.App app = SharedQueue.player(c); return app == null ? "" : app.pkg; }

    private void attach() {
        if (sessions != null || !NowPlaying.allowed(c)) return;
        watching = pkg();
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
        String pkg = pkg();
        if (list != null && !pkg.isEmpty()) for (MediaController m : list) if (pkg.equals(m.getPackageName())) { found = m; break; }
        if (found != null && yt != null && found.getSessionToken().equals(yt.getSessionToken())) return;
        if (yt != null) yt.unregisterCallback(callback);
        yt = found;
        if (yt != null) { yt.registerCallback(callback, main); read(); if (!startingKey.isEmpty() && startedRight()) confirmed(); }
    }

    /** Notes what the app is playing, deciding nothing. */
    private void read() {
        MediaMetadata md = yt == null ? null : yt.getMetadata();
        PlaybackState st = yt == null ? null : yt.getPlaybackState();
        id = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_MEDIA_ID);
        title = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_TITLE);
        dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st != null) { pos = st.getPosition(); posAt = st.getLastPositionUpdateTime(); speed = st.getPlaybackSpeed(); playing = st.getState() == PlaybackState.STATE_PLAYING; }
    }

    private static String text(MediaMetadata md, String key) { CharSequence v = md.getText(key); return v == null ? "" : v.toString().trim(); }

    /** The app changed song or stopped: if a song ended (or a queued one was skipped), start the next one waiting. */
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
        JSONObject ours = SharedQueue.playing(c);
        // Still our song under another ID (YouTube Music swaps a music video for the song's audio as it plays): nothing changed.
        if (ours != null && !stopped && is(ours, id, title)) { Diagnostics.note("Shared queue: the app changed the song's ID; still the same song"); return; }
        boolean ended = SharedQueue.endedNaturally(prevPos, prevAt, prevSpeed, prevPlaying, prevDur, SystemClock.elapsedRealtime());
        if (ours != null && is(ours, prevId, prevTitle)) {
            Diagnostics.note("Shared queue: a queued song " + (ended ? "ended" : "was skipped in the app"));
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

    /** The song playing was voted off: start the next one waiting, else skip ahead in the app. */
    void skip() {
        if (!SharedQueue.paused(c) && SharedQueue.next(c) != null) { start(""); return; }
        if (yt != null) try { yt.getTransportControls().skipToNext(); } catch (RuntimeException ignored) {}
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
            if (attempt(m, item)) { startingMethod = m; main.postDelayed(verify, m.equals("open") ? OPEN_CHECK_MS : CHECK_MS); return; }
        }
        // Nothing worked: stop here rather than run through the whole queue.
        Diagnostics.note("Shared queue: the music app didn't start a song");
        SharedQueue.setWhy(c, startingKey, SharedQueue.MISSING, "start");
        startingKey = "";
        SharedQueue.setPaused(c, true);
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
                    String uri = youtube ? (video.isEmpty() ? "" : "https://music.youtube.com/watch?v=" + video) : spotify ? (track.isEmpty() ? "" : "spotify:track:" + track) : play;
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
                    String url = youtube && !video.isEmpty() ? "https://music.youtube.com/watch?v=" + video : spotify && !track.isEmpty() ? "spotify:track:" + track : play;
                    if (url.isEmpty() && !name.isEmpty()) {
                        MusicLinks.Item words = new MusicLinks.Item(MusicLinks.Kind.SONG); words.title = name; words.artist = artist;
                        MusicLinks.Match m = MusicLinks.search(words, app);
                        if (m != null) url = !m.alt.isEmpty() ? m.alt : m.url;
                    }
                    if (url.isEmpty()) return false;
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
        if (!video.isEmpty() && video.equals(playingId)) return true;
        if (!track.isEmpty() && playingId.contains(track)) return true;
        return !name.isEmpty() && !playingTitle.isEmpty() && MusicLinks.sameName(playingTitle, name);
    }

    private void confirmed() {
        main.removeCallbacks(verify);
        MusicLinks.App app = SharedQueue.player(c);
        if (app != null) SharedQueue.setMethod(c, app, startingMethod);
        Diagnostics.note("Shared queue: a song started (" + startingMethod + ")");
        startingKey = "";
    }
}
