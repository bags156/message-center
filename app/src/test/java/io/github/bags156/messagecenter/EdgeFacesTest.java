package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

import org.junit.Test;

/** The side panel's Missed tab and its reminders. */
public class EdgeFacesTest {
    private static final long HOUR = 60L * 60 * 1000, DAY = 24 * HOUR, NOW = 100 * DAY;

    private static List<String> ids(List<EdgePanelPlan.Missed> m) { List<String> out = new ArrayList<>(); for (EdgePanelPlan.Missed x : m) out.add(x.id); return out; }

    @Test public void whatCountsAsMissed() {
        List<EdgePanelPlan.Facts> chats = Arrays.asList(
            new EdgePanelPlan.Facts("unread", true, false, true, NOW - HOUR, "hey", 0, 0),
            new EdgePanelPlan.Facts("muted", true, true, true, NOW - HOUR, "hey", 0, 0),                     // muted or snoozed: never
            new EdgePanelPlan.Facts("old", true, false, true, NOW - 8 * DAY, "hey", 0, 0),                   // over a week ago
            new EdgePanelPlan.Facts("asked", false, false, true, NOW - 4 * HOUR, "Are you coming tonight?", 0, 0),
            new EdgePanelPlan.Facts("askedJustNow", false, false, true, NOW - HOUR, "Are you coming?", 0, 0), // give it a few hours
            new EdgePanelPlan.Facts("answered", false, false, false, NOW - 4 * HOUR, "Yes I'll be there?", 0, 0), // your message is newest
            new EdgePanelPlan.Facts("statement", false, false, true, NOW - 5 * HOUR, "See you then.", 0, 0),
            new EdgePanelPlan.Facts("dismissed", true, false, true, NOW - 2 * HOUR, "hey", NOW - HOUR, 0),
            new EdgePanelPlan.Facts("dismissedThenNew", true, false, true, NOW - 30 * 60_000L, "again", NOW - HOUR, 0),
            new EdgePanelPlan.Facts("reminder", false, true, false, NOW - 20 * DAY, "", 0, NOW - 10 * 60_000L), // due, even muted or old
            new EdgePanelPlan.Facts("reminderLater", false, false, false, NOW - DAY, "", 0, NOW + HOUR));
        List<EdgePanelPlan.Missed> missed = EdgePanelPlan.missed(chats, NOW);
        assertEquals(Arrays.asList("reminder", "dismissedThenNew", "unread", "asked"), ids(missed));
        assertEquals(EdgePanelPlan.REMINDER, missed.get(0).why);
        assertEquals(EdgePanelPlan.QUESTION, missed.get(3).why);
    }

    @Test public void readButNotAnsweredStaysUntilYouReply() {
        long at = NOW - 2 * HOUR;
        List<EdgePanelPlan.Facts> chats = Arrays.asList(
            new EdgePanelPlan.Facts("readSince", false, false, true, at, "ok", 0, 0, at),             // was missed, read, no reply: stays
            new EdgePanelPlan.Facts("newerSince", false, false, true, at, "ok", 0, 0, at - HOUR),     // a newer message was read before it was missed
            new EdgePanelPlan.Facts("replied", false, false, false, at, "ok", 0, 0, at - HOUR),       // you answered: gone
            new EdgePanelPlan.Facts("dismissed", false, false, true, at, "ok", NOW - HOUR, 0, at),    // dismissed: gone
            new EdgePanelPlan.Facts("automated", true, true, true, at, "Your bill is ready", 0, 0, 0)); // a short code or a group not for you: left out
        List<EdgePanelPlan.Missed> missed = EdgePanelPlan.missed(chats, NOW);
        assertEquals(Arrays.asList("readSince"), ids(missed));
        assertEquals(EdgePanelPlan.UNANSWERED, missed.get(0).why);
    }

    @Test public void questions() {
        assertTrue(EdgePanelPlan.question("Are you coming tonight?"));
        assertTrue(EdgePanelPlan.question("Dinner? 😊"));
        assertTrue(EdgePanelPlan.question("¿Dónde estás"));
        assertTrue(EdgePanelPlan.question("Free tomorrow?!?"));
        assertFalse(EdgePanelPlan.question("See you then."));
        assertFalse(EdgePanelPlan.question("What? No way!"));
        assertFalse(EdgePanelPlan.question(""));
    }

    @Test public void thisEveningOrTomorrowMorning() {
        TimeZone zone = TimeZone.getTimeZone("America/Chicago");
        java.util.Calendar at = java.util.Calendar.getInstance(zone); at.clear(); at.set(2026, java.util.Calendar.DECEMBER, 4, 13, 5);
        long lunch = at.getTimeInMillis();
        at.set(2026, java.util.Calendar.DECEMBER, 4, 18, 0); long six = at.getTimeInMillis();
        assertEquals(six, EdgePanelPlan.evening(lunch, zone));
        assertFalse(EdgePanelPlan.eveningIsTomorrow(lunch, zone));
        at.set(2026, java.util.Calendar.DECEMBER, 4, 19, 30); long late = at.getTimeInMillis();
        at.set(2026, java.util.Calendar.DECEMBER, 5, 8, 0); long morning = at.getTimeInMillis();
        assertEquals(morning, EdgePanelPlan.evening(late, zone));
        assertTrue(EdgePanelPlan.eveningIsTomorrow(late, zone));
    }
}
