package io.github.bags156.messagecenter;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * When a repeating scheduled text goes next. It keeps the time of day you picked (through daylight
 * saving changes). Monthly ones keep their day, or the month's last day when it's shorter (the 31st
 * goes on Feb 28 or 29, then the 31st again). Plain Java.
 */
final class RepeatPlan {
    private RepeatPlan() {}
    static final String DAILY = "daily", WEEKDAYS = "weekdays", WEEKLY = "weekly", MONTHLY = "monthly";
    /** A repeating text that's this late (the phone was off, say) is skipped rather than sent hours late. */
    static final long LATE_MS = 60 * 60_000L;

    static boolean valid(String repeat) { return DAILY.equals(repeat) || WEEKDAYS.equals(repeat) || WEEKLY.equals(repeat) || MONTHLY.equals(repeat); }

    /** The first time after `after` that a text set for `at` (repeating as `repeat`) goes. day: the month day it was set for. */
    static long next(long at, String repeat, int day, long after, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone); c.setTimeInMillis(at);
        int hour = c.get(Calendar.HOUR_OF_DAY), minute = c.get(Calendar.MINUTE);
        for (int guard = 0; guard < 2000 && c.getTimeInMillis() <= after; guard++) step(c, repeat, day, hour, minute);
        return c.getTimeInMillis();
    }

    private static void step(Calendar c, String repeat, int day, int hour, int minute) {
        switch (repeat) {
            case WEEKLY: c.add(Calendar.DAY_OF_YEAR, 7); break;
            case MONTHLY: {
                c.set(Calendar.DAY_OF_MONTH, 1); c.add(Calendar.MONTH, 1);
                c.set(Calendar.DAY_OF_MONTH, Math.min(day, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                break;
            }
            case WEEKDAYS: do c.add(Calendar.DAY_OF_YEAR, 1); while (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY || c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY); break;
            default: c.add(Calendar.DAY_OF_YEAR, 1);
        }
        c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
    }

    /** "Every week", for the chat and menus. */
    static String label(String repeat) {
        switch (repeat == null ? "" : repeat) {
            case DAILY: return "Every day";
            case WEEKDAYS: return "Every weekday";
            case WEEKLY: return "Every week";
            case MONTHLY: return "Every month";
            default: return "";
        }
    }
}
