package io.github.bags156.messagecenter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HeardSongsTest {
    @Test public void sameSongInAnotherApp() {
        assertTrue(HeardSongs.matches("Anti-Hero", "Taylor Swift", "Anti-Hero", "Taylor Swift"));
        assertTrue(HeardSongs.matches("Anti-Hero", "Taylor Swift", "Anti-Hero", ""));
        assertTrue(HeardSongs.matches("Mr. Brightside", "The Killers", "Mr. Brightside - Remastered 2015", "The Killers"));
        assertTrue(HeardSongs.matches("Die With A Smile", "Lady Gaga & Bruno Mars", "Die With A Smile", "Lady Gaga, Bruno Mars"));
    }

    @Test public void aVideoOfTheSongCounts() {
        assertTrue(HeardSongs.matches("Taylor Swift - Anti-Hero (Official Music Video)", "Taylor Swift", "Anti-Hero", "Taylor Swift"));
        assertTrue(HeardSongs.matches("Anti-Hero (Official Music Video)", "TaylorSwiftVEVO", "Anti-Hero", "Taylor Swift"));
    }

    @Test public void notTheSameSong() {
        assertFalse(HeardSongs.matches("Mr. Brightside (Live)", "The Killers", "Mr. Brightside", "The Killers"));
        assertFalse(HeardSongs.matches("Home", "Phillip Phillips", "Home", "Michael Buble"));
        assertFalse(HeardSongs.matches("Yellow", "Coldplay", "Blue", "Coldplay"));
    }

    @Test public void foundByTheSongInsideAVideoTitle() {
        assertTrue(HeardSongs.keys("Taylor Swift - Anti-Hero (Official Music Video)").contains("anti hero"));
        assertTrue(HeardSongs.keys("Anti-Hero").contains("anti hero"));
    }
}
