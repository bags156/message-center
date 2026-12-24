package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

public class SharedQueueTest {
    @Test public void readsYouTubeVideoLinks() {
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://www.youtube.com/watch?feature=share&v=dQw4w9WgXcQ"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://youtu.be/dQw4w9WgXcQ?t=42"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://youtube.com/shorts/dQw4w9WgXcQ"));
        assertEquals("", SharedQueue.youtubeId("https://www.youtube.com/@SomeChannel"));
        assertEquals("", SharedQueue.youtubeId("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"));
    }

    @Test public void findsSongLinksInAMessage() {
        List<String> links = SharedQueue.songLinks("add this one https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC and https://youtu.be/dQw4w9WgXcQ, not https://example.com/song");
        assertEquals(Arrays.asList("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", "https://youtu.be/dQw4w9WgXcQ"), links);
        assertTrue(SharedQueue.songLinks("an album https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo").isEmpty());
        assertTrue(SharedQueue.songLinks("no links here").isEmpty());
    }

    @Test public void tellsAnEndFromASkip() {
        long now = 1_000_000;
        // 3:30 song, last told 3:10 in, 15 s ago, playing: it ended.
        assertTrue(SharedQueue.endedNaturally(190_000, now - 15_000, 1f, true, 210_000, now));
        // Last told 1:00 in, a second ago: skipped.
        assertFalse(SharedQueue.endedNaturally(60_000, now - 1_000, 1f, true, 210_000, now));
        // Paused at 3:20: near enough the end.
        assertTrue(SharedQueue.endedNaturally(200_000, now - 60_000, 1f, false, 210_000, now));
        // Unknown length: never counted as an end.
        assertFalse(SharedQueue.endedNaturally(500_000, now, 1f, true, 0, now));
    }

    @Test public void nextIsTheFirstWaiting() throws Exception {
        JSONObject played = new JSONObject().put("key", "a").put("state", SharedQueue.PLAYED);
        JSONObject finding = new JSONObject().put("key", "b").put("state", SharedQueue.FINDING);
        JSONObject first = new JSONObject().put("key", "c").put("state", SharedQueue.WAITING);
        JSONObject second = new JSONObject().put("key", "d").put("state", SharedQueue.WAITING);
        assertEquals("c", SharedQueue.nextOf(Arrays.asList(played, finding, first, second)).optString("key"));
        assertNull(SharedQueue.nextOf(Arrays.asList(played, finding)));
    }

    @Test public void readsSpotifyTracks() {
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x"));
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC"));
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("spotify:track:4uLU6hMCjMI75M1A2tKUQC"));
        assertEquals("", SharedQueue.spotifyTrack("https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo"));
        assertEquals("", SharedQueue.spotifyTrack(""));
    }
}
