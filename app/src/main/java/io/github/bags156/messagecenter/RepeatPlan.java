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
    /** A monthly text's day for "the last day of the month" (28th to 31st, whichever it is). */
    static final int LAST = -1;
    /** The first one can't be sooner than this from now (picking 8:00 at 7:59:50 waits for tomorrow's). */
    static final long SOONEST_MS = 30_000L;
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
                c.set(Calendar.DAY_OF_MONTH, dayIn(c, day));
                break;
            }
            case WEEKDAYS: do c.add(Calendar.DAY_OF_YEAR, 1); while (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY || c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY); break;
            default: c.add(Calendar.DAY_OF_YEAR, 1);
        }
        c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
    }

    /** The day a monthly text goes in c's month: its own day, or the month's last when that's sooner (or LAST). */
    private static int dayIn(Calendar c, int day) { int max = c.getActualMaximum(Calendar.DAY_OF_MONTH); return day <= 0 ? max : Math.min(day, max); }

    /**
     * The first time a new repeating text goes, from what was picked: the time of day, plus the day of the
     * week (Calendar.SUNDAY..SATURDAY) for weekly ones or the day of the month (1-31, or LAST) for monthly ones.
     * It's the next such time from now: later today if it hasn't passed, otherwise the next matching day.
     */
    static long first(String repeat, int weekday, int day, int hour, int minute, long now, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone); c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        long soonest = now + SOONEST_MS;
        if (MONTHLY.equals(repeat)) {
            c.set(Calendar.DAY_OF_MONTH, dayIn(c, day));
            if (c.getTimeInMillis() < soonest) { c.set(Calendar.DAY_OF_MONTH, 1); c.add(Calendar.MONTH, 1); c.set(Calendar.DAY_OF_MONTH, dayIn(c, day)); }
            return c.getTimeInMillis();
        }
        for (int guard = 0; guard < 14; guard++) {
            int dow = c.get(Calendar.DAY_OF_WEEK);
            boolean fits = WEEKLY.equals(repeat) ? dow == weekday : !WEEKDAYS.equals(repeat) || dow != Calendar.SATURDAY && dow != Calendar.SUNDAY;
            if (fits && c.getTimeInMillis() >= soonest) break;
            c.add(Calendar.DAY_OF_YEAR, 1); c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute);
        }
        return c.getTimeInMillis();
    }

    /** "1st", "22nd", "last day". */
    static String ordinal(int day) {
        if (day <= 0) return "last day";
        int t = day % 100;
        String end = t >= 11 && t <= 13 ? "th" : day % 10 == 1 ? "st" : day % 10 == 2 ? "nd" : day % 10 == 3 ? "rd" : "th";
        return day + end;
    }

    /** What a repeating text does, in words: "Every Friday", "Every month on the 15th", "Every month on the last day". */
    static String describe(String repeat, int day, long at, TimeZone zone) {
        if (WEEKLY.equals(repeat)) {
            Calendar c = Calendar.getInstance(zone); c.setTimeInMillis(at);
            return "Every " + c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, java.util.Locale.US);
        }
        if (MONTHLY.equals(repeat)) return "Every month on the " + ordinal(day);
        return label(repeat);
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
