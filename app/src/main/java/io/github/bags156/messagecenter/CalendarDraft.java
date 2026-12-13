package io.github.bags156.messagecenter;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * "Add to calendar" from a held (or tapped) message: the events to finish in your calendar app.
 * Each date the message mentions is one: "Friday at 6" an hour from then, "May 21-28" whole days.
 * Its title is what it's for when the message names it ("May 21-28 Big Island" → Big Island;
 * "Dinner Friday at 6" → Dinner with Peyton), else who it's with; the message is its notes.
 * With no date in it, the event starts at the next whole hour.
 */
final class CalendarDraft {
    final long start, end;
    final String title, notes;
    /** Whether the date came from the message (not just the next hour), and whether it's whole days. */
    final boolean fromMessage, allDay;
    /** Where the date is in the message (-1 if it has none). */
    final int at;
    /** When, for a list: "Fri, May 21", "May 21–28, 2027", "Fri, Dec 11 · 6:00 PM". */
    final String when;

    private CalendarDraft(long start, long end, String title, String notes, boolean fromMessage, boolean allDay, int at, String when) {
        this.start = start; this.end = end; this.title = title; this.notes = notes; this.fromMessage = fromMessage; this.allDay = allDay; this.at = at; this.when = when;
    }

    /** The first date the message mentions, else an hour from the next whole hour. */
    static CalendarDraft of(String text, String who, long now, TimeZone zone) {
        List<CalendarDraft> all = all(text, who, now, zone);
        return all.isEmpty() ? nextHour(text, who, now, zone) : all.get(0);
    }

    /** An hour from the next whole hour, titled after who it's with, the message as notes. */
    static CalendarDraft nextHour(String text, String who, long now, TimeZone zone) {
        long start = nextHour(now, zone);
        return new CalendarDraft(start, start + 3_600_000L, fallback(who), notes(text), false, false, -1, "");
    }

    /** Every date the message mentions, in order (none: empty). {@code sent} is when it was sent: "Friday" is the one after that. */
    static List<CalendarDraft> all(String text, String who, long sent, TimeZone zone) {
        List<CalendarDraft> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        List<SmartText.Hit> hits = new ArrayList<>();
        for (SmartText.Hit h : SmartText.all(text, sent, zone)) if (h.kind.equals("date") || h.kind.equals("days")) hits.add(h);
        List<DaySpans.Span> spans = DaySpans.find(text, sent, zone);
        List<int[]> ranges = new ArrayList<>();
        for (SmartText.Hit h : hits) ranges.add(new int[]{h.start, h.end});
        String[] labels = DaySpans.labelsFor(text, ranges);
        for (int i = 0; i < hits.size(); i++) {
            SmartText.Hit h = hits.get(i); String label = labels[i];
            if (h.kind.equals("date")) {
                String title = label.isEmpty() ? fallback(who) : who == null || who.isEmpty() ? label : label + " with " + who;
                DateFormat day = new java.text.SimpleDateFormat("EEE, MMM d", java.util.Locale.getDefault()), time = DateFormat.getTimeInstance(DateFormat.SHORT);
                day.setTimeZone(zone); time.setTimeZone(zone);
                out.add(new CalendarDraft(h.time, h.time + 3_600_000L, title, notes(text), true, false, h.start, day.format(h.time) + " · " + time.format(h.time)));
            } else {
                for (DaySpans.Span s : spans) if (s.start == h.start) {
                    out.add(new CalendarDraft(s.first(zone), s.last(zone), label.isEmpty() ? fallback(who) : label, notes(text), true, true, h.start, s.when(sent, zone)));
                    break;
                }
            }
        }
        return out;
    }

    private static String fallback(String who) { return who == null || who.isEmpty() ? "Plans" : "With " + who; }
    private static String notes(String text) { return text == null ? "" : text.trim(); }

    /** The next whole hour from now (at 2:00 sharp, 3:00). */
    static long nextHour(long now, TimeZone zone) {
        Calendar at = Calendar.getInstance(zone); at.setTimeInMillis(now);
        at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0); at.set(Calendar.MILLISECOND, 0);
        at.add(Calendar.HOUR_OF_DAY, 1);
        return at.getTimeInMillis();
    }
}
