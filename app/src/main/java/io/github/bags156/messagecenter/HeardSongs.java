package io.github.bags156.messagecenter;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;

/**
 * Songs (and podcast episodes) that played on this phone, in any app, for at least 30 seconds, so a
 * song a friend sent can show you've heard it. Android only says what's playing to an app with
 * notification access (which Message Center has for the shared queue and Google's duplicates).
 * Kept only on this phone, in the app's own storage (not backed up), and never sent anywhere or
 * written to a problem report.
 */
final class HeardSongs {
    private HeardSongs() {}

    /** Long enough to count as heard, not just skipped past. */
    static final long COUNTS_MS = 30_000;
    /** The newest this many plays are kept (years of listening for most people). */
    static final int KEEP = 3000;
    /** A song played a little before its text arrived (the clocks differ, or it was playing as they sent it) still counts. */
    static final long SLACK_MS = 2 * 60_000;

    private static final ExecutorService disk = CpuUse.one("heard");
    /** Plays as [title, artist, at], oldest first, and the index from name to plays (loaded once). */
    private static List<String[]> plays;
    private static Map<String, List<Integer>> index;

    private static File file(Context c) { return new File(c.getFilesDir(), "heard_songs.json"); }

    private static synchronized void load(Context c) {
        if (plays != null) return;
        plays = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) { JSONArray p = a.getJSONArray(i); plays.add(new String[]{p.optString(0), p.optString(1), String.valueOf(p.optLong(2))}); }
        } catch (Exception ignored) {}
        reindex();
    }

    private static void reindex() {
        index = new HashMap<>();
        for (int i = 0; i < plays.size(); i++) for (String k : keys(plays.get(i)[0])) index.computeIfAbsent(k, x -> new ArrayList<>()).add(i);
    }

    /** Reads the plays ahead of a screen that will ask about many songs. Off the main thread. */
    static void warm(Context c) { load(c.getApplicationContext()); }

    /** A song played (for COUNTS_MS or more). */
    static void record(Context context, String title, String artist, long at) {
        if (title == null || title.trim().isEmpty()) return;
        Context c = context.getApplicationContext();
        disk.execute(() -> {
            synchronized (HeardSongs.class) {
                load(c);
                if (!plays.isEmpty()) { String[] last = plays.get(plays.size() - 1); if (last[0].equals(title.trim()) && at - Long.parseLong(last[2]) < 10 * 60_000L) return; }
                plays.add(new String[]{title.trim(), artist == null ? "" : artist.trim(), String.valueOf(at)});
                boolean trimmed = false;
                while (plays.size() > KEEP) { plays.remove(0); trimmed = true; }
                if (trimmed) reindex();
                else for (String k : keys(title.trim())) index.computeIfAbsent(k, x -> new ArrayList<>()).add(plays.size() - 1);
                JSONArray a = new JSONArray();
                for (String[] p : plays) a.put(new JSONArray().put(p[0]).put(p[1]).put(Long.parseLong(p[2])));
                try { Files.write(file(c).toPath(), a.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
            }
        });
    }

    /** This song played here since (a little before) the time given: the time its text came. */
    static synchronized boolean heard(Context c, String title, String artist, long since) {
        if (title == null || title.trim().isEmpty()) return false;
        load(c.getApplicationContext());
        Set<Integer> seen = new HashSet<>();
        for (String k : keys(title)) {
            List<Integer> at = index.get(k);
            if (at == null) continue;
            for (int i : at) {
                if (!seen.add(i)) continue;
                String[] p = plays.get(i);
                if (Long.parseLong(p[2]) >= since - SLACK_MS && matches(p[0], p[1], title, artist)) return true;
            }
        }
        return false;
    }

    /**
     * The name a play is found by, and the names inside it: a video's "Artist - Song (Official Video)"
     * is found by "Song" as well. Plain Java.
     */
    static Set<String> keys(String title) {
        Set<String> out = new LinkedHashSet<>();
        String core = MusicLinks.core(title, false);
        add(out, core);
        for (String part : core.split("\\s+[-\u2013\u2014|]\\s+")) add(out, part);
        return out;
    }
    private static void add(Set<String> out, String s) { String k = MusicLinks.core(s, true); if (!k.isEmpty()) out.add(k); }

    /**
     * What played is the song sent: the same name (and version: a remix isn't the original), by the
     * same artist when both say who. A video's channel ("TaylorSwiftVEVO") or its title naming the
     * artist counts. Plain Java.
     */
    static boolean matches(String playedTitle, String playedArtist, String title, String artist) {
        if (!SharedQueue.namesMatch(playedTitle, title)) return false;
        if (artist == null || artist.trim().isEmpty() || playedArtist == null || playedArtist.trim().isEmpty()) return true;
        String channel = playedArtist.replaceFirst("(?i)\\s*(vevo|official|music)$", "");
        if (MusicLinks.sameArtist(channel + " " + playedTitle, artist) || MusicLinks.sameArtist(artist, channel)) return true;
        String a = letters(MusicLinks.firstArtist(artist)), p = letters(channel);
        return a.length() >= 4 && p.contains(a);
    }
    private static String letters(String s) { return MusicLinks.norm(s).replace(" ", ""); }

    // Watching what plays: while Android has notification access connected (NowPlayingAccess).

    private static Watch watch;

    static synchronized void watch(Context c) { if (watch == null) watch = new Watch(c.getApplicationContext()); }
    static synchronized void unwatch() { if (watch != null) { watch.stop(); watch = null; } }

    private static final class Watch implements MediaSessionManager.OnActiveSessionsChangedListener {
        private final Context c;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Map<MediaSession.Token, Track> tracks = new HashMap<>();
        private MediaSessionManager sessions;

        Watch(Context c) {
            this.c = c;
            try {
                sessions = c.getSystemService(MediaSessionManager.class);
                sessions.addOnActiveSessionsChangedListener(this, NowPlaying.access(c), main);
                onActiveSessionsChanged(sessions.getActiveSessions(NowPlaying.access(c)));
            } catch (Exception ignored) {}
        }

        void stop() {
            try { if (sessions != null) sessions.removeOnActiveSessionsChangedListener(this); } catch (Exception ignored) {}
            for (Track t : tracks.values()) t.close();
            tracks.clear();
        }

        @Override public void onActiveSessionsChanged(List<MediaController> list) {
            Set<MediaSession.Token> live = new HashSet<>();
            if (list != null) for (MediaController mc : list) {
                // Message Center's own players (voice messages, videos in chats) aren't songs you listened to.
                if (c.getPackageName().equals(mc.getPackageName())) continue;
                live.add(mc.getSessionToken());
                if (!tracks.containsKey(mc.getSessionToken())) tracks.put(mc.getSessionToken(), new Track(mc));
            }
            for (MediaSession.Token t : new ArrayList<>(tracks.keySet())) if (!live.contains(t)) { Track gone = tracks.remove(t); if (gone != null) gone.close(); }
        }

        /** One app's player: how long its song has played, counted only while it's playing. */
        private final class Track extends MediaController.Callback {
            private final MediaController mc;
            private String title = "", artist = "";
            private long since, played;
            private boolean counted;
            private final Runnable due = this::check;

            Track(MediaController mc) {
                this.mc = mc;
                try { mc.registerCallback(this, main); } catch (Exception ignored) {}
                onMetadataChanged(mc.getMetadata());
                onPlaybackStateChanged(mc.getPlaybackState());
            }

            @Override public void onMetadataChanged(MediaMetadata md) {
                String t = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                String a = md == null ? "" : text(md, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).replaceFirst("\\s+-\\s+Topic$", "");
                if (t.equals(title) && a.equals(artist)) return; // the picture or the length filled in: the same song
                boolean playing = since > 0;
                pause();
                title = t; artist = a; played = 0; counted = false;
                if (playing) start();
            }

            @Override public void onPlaybackStateChanged(PlaybackState st) {
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) start(); else pause();
            }

            @Override public void onSessionDestroyed() { close(); }

            private void start() {
                if (since > 0) return;
                since = SystemClock.elapsedRealtime();
                main.removeCallbacks(due);
                if (!counted) main.postDelayed(due, Math.max(0, COUNTS_MS - played));
            }

            private void pause() {
                if (since > 0) { played += SystemClock.elapsedRealtime() - since; since = 0; }
                main.removeCallbacks(due);
            }

            private void check() {
                long total = played + (since > 0 ? SystemClock.elapsedRealtime() - since : 0);
                if (counted || title.isEmpty()) return;
                if (total >= COUNTS_MS) { counted = true; record(c, title, artist, System.currentTimeMillis()); }
                else if (since > 0) main.postDelayed(due, COUNTS_MS - total);
            }

            void close() { pause(); try { mc.unregisterCallback(this); } catch (Exception ignored) {} }
        }
    }

    private static String text(MediaMetadata md, String... keys) {
        for (String k : keys) { CharSequence v = md.getText(k); if (v != null && v.toString().trim().length() > 0) return v.toString().trim(); }
        return "";
    }
}
