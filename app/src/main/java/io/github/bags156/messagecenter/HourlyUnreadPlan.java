package io.github.bags156.messagecenter;

import java.util.Calendar;
import java.util.TimeZone;

/** Wall-clock hours and the lifetime of one hourly unread reminder. */
final class HourlyUnreadPlan {
    static final long VISIBLE_MS = 5 * 60_000L;
    private HourlyUnreadPlan() {}

    /** The next local :00, including repeated hours and half-hour daylight-saving changes. */
    static long nextHour(long now, TimeZone zone) {
        long next = Math.floorDiv(now, 60_000L) * 60_000L + 60_000L;
        Calendar clock = Calendar.getInstance(zone);
        for (int minute = 0; minute < 180; minute++, next += 60_000L) {
            clock.setTimeInMillis(next);
            if (clock.get(Calendar.MINUTE) == 0) return next;
        }
        throw new IllegalStateException("No next local hour");
    }

    /** Duplicate or very late alarms never resurrect a reminder that was dismissed. */
    static boolean shouldShow(long now, long scheduled, long lastSlot, int unread) {
        return unread > 0 && scheduled > 0 && scheduled != lastSlot
            && now >= scheduled && now - scheduled < VISIBLE_MS;
    }

    static long remaining(long expires, long now) { return Math.max(0, expires - now); }
}
