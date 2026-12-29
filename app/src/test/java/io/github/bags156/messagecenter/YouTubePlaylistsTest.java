package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class YouTubePlaylistsTest {
    @Test public void onlyAnAppsScriptWebAppLink() {
        assertTrue(YouTubePlaylists.looksRight("https://script.google.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/exec"));
        assertTrue(YouTubePlaylists.looksRight("  https://script.google.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/exec  "));
        assertTrue(YouTubePlaylists.looksRight("https://script.google.com/a/example.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/exec"));
        assertFalse(YouTubePlaylists.looksRight("https://script.google.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/dev"));
        assertFalse(YouTubePlaylists.looksRight("https://example.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/exec"));
        assertFalse(YouTubePlaylists.looksRight("http://script.google.com/macros/s/AKfycbx1234567890abcdefghijklmnopqrstuv/exec"));
        assertFalse(YouTubePlaylists.looksRight(""));
    }

    @Test public void playlistNames() {
        assertEquals("Songs from Hannah Kay", YouTubePlaylists.nameFor("Hannah Kay"));
        assertEquals("Songs from Riley", YouTubePlaylists.nameFor("  Riley "));
        assertEquals("Songs from someone", YouTubePlaylists.nameFor(""));
    }

    @Test public void triesSpreadOut() {
        assertEquals(60_000, YouTubePlaylists.backoff(1));
        assertEquals(5 * 60_000, YouTubePlaylists.backoff(2));
        assertEquals(24 * 3600_000L, YouTubePlaylists.backoff(20));
        assertEquals(60_000, YouTubePlaylists.backoff(0));
    }

    /** A song's name from its link's page, for YouTube to search by. */
    @Test public void searchNameFromAPage() {
        assertEquals("Breathe Malcolm Todd", YouTubePlaylists.searchName("Breathe", "Malcolm Todd \u00b7 Song \u00b7 2025"));
        assertEquals("Breathe Malcolm Todd", YouTubePlaylists.searchName("Breathe - song and lyrics by Malcolm Todd | Spotify", ""));
        assertEquals("Breathe - Single by Malcolm Todd", YouTubePlaylists.searchName("\u200eBreathe - Single by Malcolm Todd - Apple Music", "Listen to Breathe by Malcolm Todd on Apple Music. 2025."));
        assertEquals("Girls", YouTubePlaylists.searchName("Girls", "A long description with no dot separators at all"));
        assertEquals("", YouTubePlaylists.searchName("", ""));
    }
}
