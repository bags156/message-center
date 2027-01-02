package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.TimeZone;
import org.junit.Test;

public class TextCommandsTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Chicago");
    private static long at(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(ZONE); c.clear(); c.set(2027, Calendar.JANUARY, day, hour, minute, 0); return c.getTimeInMillis();
    }

    @Test public void readsTheCommand() {
        assertEquals("findme", TextCommands.name("/findme"));
        assertEquals("where", TextCommands.name("/Where pineapple"));
        assertEquals("remind", TextCommands.name("/remind: call mom"));
        assertEquals("help", TextCommands.name("/help?"));
        assertEquals("", TextCommands.name("/wherever"));
        assertEquals("", TextCommands.name("hi /help"));
        assertEquals("call mom", TextCommands.rest("/remind: call mom"));
    }

    @Test public void whereTakesTheCodeWord() {
        assertTrue(TextCommands.isWord(TextCommands.rest("/where \u201cPINEAPPLE\u201d"), "pineapple"));
        assertFalse(TextCommands.isWord("mango", "pineapple"));
        assertFalse(TextCommands.isWord("pineapple", "")); // no code word set: nobody can
    }

    @Test public void readsWhatAndWhen() {
        long two = at(1, 14, 0), ten = at(1, 22, 0);
        TextCommands.Ask a = TextCommands.remind("me to call mom at 5", two, ZONE);
        assertEquals("call mom", a.what); assertEquals(at(1, 17, 0), a.at);
        assertEquals(at(1, 14, 20), TextCommands.remind("pick up milk in 20 minutes", two, ZONE).at);
        assertEquals(at(1, 15, 0), TextCommands.remind("take meds in an hour", two, ZONE).at);
        assertEquals(at(1, 21, 0), TextCommands.remind("dinner at 9", two, ZONE).at);      // 9 tonight
        assertEquals(at(2, 9, 0), TextCommands.remind("dinner at 9", ten, ZONE).at);       // 9 tomorrow morning
        assertEquals(at(2, 9, 30), TextCommands.remind("walk at 9:30am", two, ZONE).at);
        assertEquals(at(2, 9, 0), TextCommands.remind("dentist tomorrow at 9", two, ZONE).at);
        assertEquals(at(1, 20, 0), TextCommands.remind("trash tonight", two, ZONE).at);
        assertEquals(at(2, 9, 0), TextCommands.remind("call grandma tomorrow", two, ZONE).at);
        assertEquals(at(1, 17, 30), TextCommands.remind("pay rent at 17:30", two, ZONE).at);
        // A number that isn't a time, a time that isn't at the end, and nothing to remind about.
        TextCommands.Ask buy = TextCommands.remind("buy 2", two, ZONE);
        assertEquals("buy 2", buy.what); assertEquals(0, buy.at);
        assertEquals(0, TextCommands.remind("meeting at 5 with Bo", two, ZONE).at);
        assertNull(TextCommands.remind("at 5", two, ZONE));
        assertNull(TextCommands.remind("", two, ZONE));
    }

    @Test public void saysWhenInTheReply() {
        long two = at(1, 14, 0);
        assertEquals("at 5:00 PM", TextCommands.when(at(1, 17, 0), two, ZONE));
        assertEquals("tomorrow at 9:00 AM", TextCommands.when(at(2, 9, 0), two, ZONE));
    }

    @Test public void helpListsOnlyWhatsOn() {
        assertEquals("", TextCommands.helpText(false, false, false, false));
        String some = TextCommands.helpText(true, false, false, true);
        assertTrue(some.startsWith("Texts you can send me:") && some.contains("/findme") && some.contains("/remind"));
        assertFalse(some.contains("/urgent") || some.contains("/where"));
    }

    @Test public void whereSaysHowCloseAndHowOld() {
        String t = TextCommands.whereText(36.3727, -94.2088, 18.4f, at(1, 13, 59), at(1, 14, 0), 64);
        assertTrue(t.contains("\u00b118 m, just now") && t.contains("https://maps.google.com/?q=36.37270,-94.20880") && t.endsWith("battery 64%"));
    }
}
