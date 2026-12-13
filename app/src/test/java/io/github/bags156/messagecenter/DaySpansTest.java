package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import org.junit.BeforeClass;
import org.junit.Test;

public class DaySpansTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Chicago");
    @BeforeClass public static void english() { Locale.setDefault(Locale.US); }
    private static long at(int y, int mo, int d) { Calendar c = Calendar.getInstance(ZONE); c.clear(); c.set(y, mo, d, 22, 23, 0); return c.getTimeInMillis(); }
    private static final long DEC12 = at(2026, Calendar.DECEMBER, 12);

    /** Each span as "label|y-m-d..y-m-d|text". */
    private static List<String> spans(String text, long now) {
        List<String> out = new ArrayList<>();
        for (DaySpans.Span s : DaySpans.find(text, now, ZONE))
            out.add(s.label + "|" + s.year1 + "-" + (s.month1 + 1) + "-" + s.day1 + ".." + s.year2 + "-" + (s.month2 + 1) + "-" + s.day2 + "|" + text.substring(s.start, s.end));
        return out;
    }

    @Test public void momsHawaiiDates() {
        assertEquals(List.of("Big Island|2027-5-21..2027-5-28|May 21-28", "Kauai|2027-5-28..2027-5-30|May28-30"),
            spans("May 21-28 Big Island, and Kauai  May28-30", DEC12));
    }

    @Test public void rangeForms() {
        assertEquals("|2027-6-3..2027-6-10|June 3 to 10", spans("June 3 to 10 works", DEC12).get(0));
        assertEquals("|2027-5-30..2027-6-2|May 30 – June 2", spans("May 30 – June 2", DEC12).get(0));
        assertEquals("|2027-5-28..2027-6-3|May 28-3", spans("May 28-3", DEC12).get(0));
        assertEquals("|2027-6-3..2027-6-10|6/3-6/10", spans("6/3-6/10", DEC12).get(0));
        assertEquals("|2027-5-21..2027-5-28|21-28 May", spans("21-28 May", DEC12).get(0));
        assertEquals("|2027-5-21..2027-5-21|the 21st of May", spans("the 21st of May", DEC12).get(0));
        assertEquals("|2026-12-28..2027-1-3|Dec 28 - Jan 3", spans("Dec 28 - Jan 3", DEC12).get(0));
        assertEquals("|2027-5-21..2027-5-21|Friday, May 21st, 2027", spans("Friday, May 21st, 2027", DEC12).get(0));
    }

    @Test public void theComingOneUnlessItWasJustNow() {
        assertEquals("|2026-12-10..2026-12-10|Dec 10", spans("how was Dec 10", DEC12).get(0));
        assertEquals("|2027-1-5..2027-1-5|Jan 5", spans("Jan 5", DEC12).get(0));
        assertEquals("|2026-10-1..2026-10-1|Oct 1", spans("Oct 1", DEC12).get(0));
        assertEquals("|2027-9-1..2027-9-1|Sept 1", spans("Sept 1", DEC12).get(0));
    }

    @Test public void notDates() {
        assertTrue(spans("you may 2 times", DEC12).isEmpty());
        assertTrue(spans("add 1/2 cup sugar", DEC12).isEmpty());
        assertTrue(spans("rated it 7/10", DEC12).isEmpty());
        assertTrue(spans("open 24/7", DEC12).isEmpty());
        assertTrue(spans("May 2023 was fun", DEC12).isEmpty());
        assertTrue(spans("Feb 30", DEC12).isEmpty());
        assertTrue(spans("Marathon 5k", DEC12).isEmpty());
        assertTrue(spans("2 may come", DEC12).isEmpty());
        assertTrue(spans("we're 3.5/10 on it", DEC12).isEmpty());
        // A day with a time is SmartText's, not a whole day.
        assertTrue(spans("Dinner May 21 at 6pm", DEC12).isEmpty());
    }

    @Test public void bareNumbersWithAWordThatMakesThemDates() {
        assertEquals("|2027-6-3..2027-6-3|6/3", spans("due on 6/3", DEC12).get(0));
        assertEquals("|2027-5-3..2027-5-3|may 3", spans("on may 3", DEC12).get(0));
    }

    @Test public void labels() {
        assertEquals("Trip to Maui", spans("Trip to Maui May 21-28 with dad", DEC12).get(0).split("\\|")[0]);
        assertEquals("", spans("Hawaii works for us June 3-10!", DEC12).get(0).split("\\|")[0]);
        assertEquals("Hawaii", spans("Is Hawaii June 3-10 ok?", DEC12).get(0).split("\\|")[0]);
        assertEquals("", spans("Can you do June 3-5?", DEC12).get(0).split("\\|")[0]);
        List<String> two = spans("Maui May 1-3 Oahu May 4-6", DEC12);
        assertEquals("Maui", two.get(0).split("\\|")[0]);
        assertEquals("Oahu", two.get(1).split("\\|")[0]);
        List<String> after = spans("May 1-3 Maui then May 4-6 Oahu", DEC12);
        assertEquals("Maui", after.get(0).split("\\|")[0]);
        assertEquals("Oahu", after.get(1).split("\\|")[0]);
    }

    @Test public void when() {
        List<DaySpans.Span> s = DaySpans.find("May 21-28 Big Island, Kauai May28-30, home Jun 2, Dec 28 - Jan 3, Dec 20", DEC12, ZONE);
        assertEquals("May 21–28, 2027", s.get(0).when(DEC12, ZONE));
        assertEquals("Wed, Jun 2, 2027", s.get(2).when(DEC12, ZONE));
        assertEquals("Dec 28, 2026 – Jan 3, 2027", s.get(3).when(DEC12, ZONE));
        assertEquals("Sun, Dec 20", s.get(4).when(DEC12, ZONE));
        assertEquals("May 28 – Jun 3, 2027", DaySpans.find("May 28-3", DEC12, ZONE).get(0).when(DEC12, ZONE));
    }

    @Test public void calendarDrafts() {
        List<CalendarDraft> d = CalendarDraft.all("May 21-28 Big Island, and Kauai  May28-30", "Mom", DEC12, ZONE);
        assertEquals(2, d.size());
        assertEquals("Big Island", d.get(0).title);
        assertTrue(d.get(0).allDay);
        assertEquals(DaySpans.noon(2027, Calendar.MAY, 21, ZONE), d.get(0).start);
        assertEquals(DaySpans.noon(2027, Calendar.MAY, 28, ZONE), d.get(0).end);
        assertEquals("Kauai", d.get(1).title);
        assertEquals("May 28–30, 2027", d.get(1).when);
        // Mixed: a time and whole days, in order.
        List<CalendarDraft> mixed = CalendarDraft.all("Dinner Friday at 6, then Austin June 3-5", "Peyton", at(2026, Calendar.DECEMBER, 7), ZONE);
        assertEquals(2, mixed.size());
        assertEquals("Dinner with Peyton", mixed.get(0).title);
        assertTrue(!mixed.get(0).allDay);
        assertEquals("Austin", mixed.get(1).title);
        // No name: who it's with.
        assertEquals("With Mom", CalendarDraft.all("what about june 3-5", "Mom", DEC12, ZONE).get(0).title);
    }

    @Test public void smartTextHits() {
        List<SmartText.Hit> h = SmartText.all("May 21-28 Big Island, and Kauai  May28-30", DEC12, ZONE);
        assertEquals(2, h.size());
        assertEquals("days", h.get(0).kind);
        assertEquals("May28-30", h.get(1).value);
    }
}
