package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FindMyPhoneTest {
    @Test public void readsWhatATextAsks() {
        assertEquals(FindMyPhone.BARE, FindMyPhone.ask("/findme", "Pineapple"));
        assertEquals(FindMyPhone.BARE, FindMyPhone.ask("  /FindMe  ", ""));
        assertEquals(FindMyPhone.WORD, FindMyPhone.ask("/findme pineapple", "Pineapple"));
        assertEquals(FindMyPhone.WORD, FindMyPhone.ask("/findme \u201cPINEAPPLE\u201d", "Pineapple"));
        assertEquals(FindMyPhone.OTHER, FindMyPhone.ask("/findme mango", "Pineapple"));
        assertEquals(FindMyPhone.OTHER, FindMyPhone.ask("/findme pineapple", "")); // no code word set
        assertEquals(FindMyPhone.NONE, FindMyPhone.ask("/findmenow", "Pineapple"));
        assertEquals(FindMyPhone.NONE, FindMyPhone.ask("can you /findme", "Pineapple"));
        assertEquals(FindMyPhone.NONE, FindMyPhone.ask("", "Pineapple"));
    }

    @Test public void pinnedPeopleNeedNoWordOthersDo() {
        assertTrue(FindMyPhone.allowed(FindMyPhone.BARE, true));
        assertTrue(FindMyPhone.allowed(FindMyPhone.OTHER, true));
        assertTrue(FindMyPhone.allowed(FindMyPhone.WORD, false));
        assertFalse(FindMyPhone.allowed(FindMyPhone.BARE, false));
        assertFalse(FindMyPhone.allowed(FindMyPhone.OTHER, false));
        assertFalse(FindMyPhone.allowed(FindMyPhone.NONE, true));
    }

    @Test public void theCodeWordIsOneWord() {
        assertEquals("Pineapple", FindMyPhone.cleanWord("  Pineapple "));
        assertEquals("Pineapple", FindMyPhone.cleanWord("\"Pineapple\""));
        assertEquals("", FindMyPhone.cleanWord(""));
        assertNull(FindMyPhone.cleanWord("two words"));
        assertNull(FindMyPhone.cleanWord("x".repeat(41)));
    }

    @Test public void theChimeIsLoudButNotClipped() {
        short[] pcm = FindMyPhone.chime(8_000);
        assertEquals((int) (8_000 * 2.4), pcm.length);
        int peak = 0;
        for (short s : pcm) peak = Math.max(peak, Math.abs(s));
        assertTrue(peak > 0.85 * Short.MAX_VALUE && peak <= Short.MAX_VALUE);
    }
}
