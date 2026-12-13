package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.TimeZone;
import org.junit.Test;

public class CalendarDraftTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Chicago");

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(ZONE); c.clear(); c.set(year, month, day, hour, minute, 0); return c.getTimeInMillis();
    }

    @Test public void usesTheDayAndTimeTheMessageMentions() {
        long now = at(2026, Calendar.DECEMBER, 7, 10, 15); // a Monday
        CalendarDraft e = CalendarDraft.of("Dinner Friday at 6?", "Peyton", now, ZONE);
        assertTrue(e.fromMessage);
        assertEquals(at(2026, Calendar.DECEMBER, 11, 18, 0), e.start);
        assertEquals(e.start + 3_600_000L, e.end);
        assertEquals("Dinner with Peyton", e.title);
        assertEquals("Dinner Friday at 6?", e.notes);
    }

    @Test public void withoutATimeItStartsAtTheNextWholeHour() {
        long now = at(2026, Calendar.DECEMBER, 7, 10, 15);
        CalendarDraft e = CalendarDraft.of("We should get the car looked at", "Kyle", now, ZONE);
        assertFalse(e.fromMessage);
        assertEquals(at(2026, Calendar.DECEMBER, 7, 11, 0), e.start);
    }

    @Test public void theNextHourRollsOverMidnight() {
        assertEquals(at(2026, Calendar.DECEMBER, 8, 0, 0), CalendarDraft.nextHour(at(2026, Calendar.DECEMBER, 7, 23, 40), ZONE));
    }

    @Test public void aNamedPlanWithoutAChatIsJustItsName() {
        assertEquals("Lunch", CalendarDraft.of("Lunch tomorrow at noon", "", at(2026, Calendar.DECEMBER, 7, 9, 0), ZONE).title);
    }

    @Test public void noChatNameMeansPlans() {
        assertEquals("Plans", CalendarDraft.of("see you tomorrow at noon", "", at(2026, Calendar.DECEMBER, 7, 9, 0), ZONE).title);
    }
}
