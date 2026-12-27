package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.TimeZone;

import org.junit.Test;

public class RepeatPlanTest {
    private static final TimeZone CHICAGO = TimeZone.getTimeZone("America/Chicago");

    private static long at(int y, int month, int d, int h, int m) {
        Calendar c = Calendar.getInstance(CHICAGO); c.clear(); c.set(y, month - 1, d, h, m, 0); return c.getTimeInMillis();
    }

    @Test public void dailyAndWeeklyKeepTheTimeOfDay() {
        long first = at(2026, 12, 28, 8, 0);
        assertEquals(at(2026, 12, 29, 8, 0), RepeatPlan.next(first, RepeatPlan.DAILY, 28, first, CHICAGO));
        assertEquals(at(2027, 1, 4, 8, 0), RepeatPlan.next(first, RepeatPlan.WEEKLY, 28, first, CHICAGO));
    }

    @Test public void throughDaylightSavingItStaysAt8() {
        long sat = at(2027, 3, 13, 8, 0); // clocks go forward that night
        assertEquals(at(2027, 3, 14, 8, 0), RepeatPlan.next(sat, RepeatPlan.DAILY, 13, sat, CHICAGO));
    }

    @Test public void weekdaysSkipTheWeekend() {
        long friday = at(2027, 1, 1, 7, 30);
        assertEquals(at(2027, 1, 4, 7, 30), RepeatPlan.next(friday, RepeatPlan.WEEKDAYS, 1, friday, CHICAGO));
    }

    @Test public void monthlyOnThe31stUsesShortMonthsLastDayThenComesBack() {
        long jan31 = at(2027, 1, 31, 9, 0);
        long feb = RepeatPlan.next(jan31, RepeatPlan.MONTHLY, 31, jan31, CHICAGO);
        assertEquals(at(2027, 2, 28, 9, 0), feb);
        assertEquals(at(2027, 3, 31, 9, 0), RepeatPlan.next(feb, RepeatPlan.MONTHLY, 31, feb, CHICAGO));
    }

    @Test public void afterTheyMissedSeveralItJumpsToTheNextFutureOne() {
        long first = at(2026, 12, 1, 8, 0), now = at(2026, 12, 26, 12, 0);
        assertEquals(at(2026, 12, 27, 8, 0), RepeatPlan.next(first, RepeatPlan.DAILY, 1, now, CHICAGO));
    }

    @Test public void labelsAndValidity() {
        assertEquals("Every weekday", RepeatPlan.label(RepeatPlan.WEEKDAYS));
        assertEquals("", RepeatPlan.label(""));
        assertTrue(RepeatPlan.valid(RepeatPlan.MONTHLY));
        assertFalse(RepeatPlan.valid("yearly"));
    }
}
