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
}
