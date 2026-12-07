package io.github.bags156.messagecenter;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * "Add to calendar" from a held message: the event to finish in your calendar app. It starts at the
 * day and time the message mentions ("Friday at 6"), else at the next whole hour; it's titled after
 * the chat; the message is its notes.
 */
final class CalendarDraft {
    final long start, end;
    final String title, notes;
    /** Whether the start came from the message (not just the next hour). */
    final boolean fromMessage;

    private CalendarDraft(long start, String title, String notes, boolean fromMessage) {
        this.start = start; this.end = start + 3_600_000L; this.title = title; this.notes = notes; this.fromMessage = fromMessage;
    }

    static CalendarDraft of(String text, String who, long now, TimeZone zone) {
        List<SmartText.Hit> when = SmartText.dateTimes(text, now, zone);
        boolean found = !when.isEmpty();
        return new CalendarDraft(found ? when.get(0).time : nextHour(now, zone),
            who == null || who.isEmpty() ? "Plans" : "With " + who, text == null ? "" : text.trim(), found);
    }

    /** The next whole hour from now (at 2:00 sharp, 3:00). */
    static long nextHour(long now, TimeZone zone) {
        Calendar at = Calendar.getInstance(zone); at.setTimeInMillis(now);
        at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0); at.set(Calendar.MILLISECOND, 0);
        at.add(Calendar.HOUR_OF_DAY, 1);
        return at.getTimeInMillis();
    }
}
