package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GoogleCopiesTest {
    @Test public void sameTextMatchesWhateverTheSpacingAndCase() {
        assertEquals("on my way, 10 min", GoogleCopies.words("  On my\u00a0way,\n10 min\u200b "));
        assertTrue(GoogleCopies.matches(GoogleCopies.words("On my way, 10 min"), GoogleCopies.words("on my way,  10 min"), false));
    }

    @Test public void differentTextsDontMatch() {
        assertFalse(GoogleCopies.matches("ok", "okay", false));
        assertFalse(GoogleCopies.matches("see you at 7", "see you at 8", false));
        assertFalse(GoogleCopies.matches("", "anything", false));
    }

    @Test public void aLongTextGoogleCutShortStillMatches() {
        String ours = GoogleCopies.words("Can you grab milk, eggs and bread on the way home tonight? Thanks!");
        assertTrue(GoogleCopies.matches(GoogleCopies.words("Can you grab milk, eggs and bread on the way…"), ours, false));
        // A short start isn't enough to be sure.
        assertFalse(GoogleCopies.matches("can you", ours, false));
    }

    @Test public void aPhotoMatchesGooglesShortLabel() {
        assertTrue(GoogleCopies.matches("photo", "", true));
        assertTrue(GoogleCopies.matches("sent a picture", "", true));
        assertFalse(GoogleCopies.matches("look at this photo i took yesterday at the lake", "", true));
        assertFalse(GoogleCopies.matches("lol", "", true));
    }
}
