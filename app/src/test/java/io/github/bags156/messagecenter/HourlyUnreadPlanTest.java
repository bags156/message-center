package io.github.bags156.messagecenter;

import org.junit.Test;
import java.time.Instant;
import java.util.TimeZone;
import static org.junit.Assert.*;

public class HourlyUnreadPlanTest {
    private long at(String s) { return Instant.parse(s).toEpochMilli(); }
    private long next(String s, String zone) { return HourlyUnreadPlan.nextHour(at(s), TimeZone.getTimeZone(zone)); }

    @Test public void alignsToLocalHourAndNeverFiresImmediatelyOnEnable() {
        assertEquals(at("2026-12-02T21:00:00Z"), next("2026-12-02T20:37:12Z", "America/Chicago"));
        assertEquals(at("2026-12-02T21:00:00Z"), next("2026-12-02T20:00:00Z", "America/Chicago"));
        assertEquals(at("2026-12-03T06:00:00Z"), next("2026-12-03T05:59:59.999Z", "America/Chicago"));
    }

    @Test public void supportsQuarterHourTimeZones() {
        assertEquals(at("2026-12-02T21:15:00Z"), next("2026-12-02T20:37:12Z", "Asia/Kathmandu"));
    }

    @Test public void handlesSpringAndRepeatedAutumnHours() {
        assertEquals(at("2026-03-08T08:00:00Z"), next("2026-03-08T07:45:00Z", "America/Chicago"));
        assertEquals(at("2026-11-01T07:00:00Z"), next("2026-11-01T06:45:00Z", "America/Chicago"));
        assertEquals(at("2026-11-01T08:00:00Z"), next("2026-11-01T07:45:00Z", "America/Chicago"));
    }

    @Test public void halfHourDaylightSavingStillFindsMinuteZero() {
        assertEquals(at("2026-04-04T15:30:00Z"), next("2026-04-04T14:45:00Z", "Australia/Lord_Howe"));
        assertEquals(at("2026-10-03T16:00:00Z"), next("2026-10-03T15:20:00Z", "Australia/Lord_Howe"));
    }

    @Test public void onlyUnreadChatsStartAReminder() {
        long hour = at("2026-12-02T21:00:00Z");
        assertTrue(HourlyUnreadPlan.shouldShow(hour, hour, 0, 3));
        assertFalse(HourlyUnreadPlan.shouldShow(hour, hour, 0, 0));
        assertFalse(HourlyUnreadPlan.shouldShow(hour - 1, hour, 0, 3));
    }

    @Test public void dismissedOrDuplicateHourNeverReappears() {
        long hour = at("2026-12-02T21:00:00Z");
        assertFalse(HourlyUnreadPlan.shouldShow(hour + 10_000, hour, hour, 3));
        assertTrue(HourlyUnreadPlan.shouldShow(hour + 3_600_000, hour + 3_600_000, hour, 3));
    }

    @Test public void staleAlarmsDoNotSurfaceLongAfterTheirHour() {
        long hour = at("2026-12-02T21:00:00Z");
        assertTrue(HourlyUnreadPlan.shouldShow(hour + 299_999, hour, 0, 1));
        assertFalse(HourlyUnreadPlan.shouldShow(hour + 300_000, hour, 0, 1));
        assertFalse(HourlyUnreadPlan.shouldShow(hour + 3_600_000, hour, 0, 1));
    }

    @Test public void fiveMinutesExpiresWithoutRefreshExtendingIt() {
        long shown = at("2026-12-02T21:00:01Z"), expires = shown + HourlyUnreadPlan.VISIBLE_MS;
        assertEquals(300_000, HourlyUnreadPlan.remaining(expires, shown));
        assertEquals(180_000, HourlyUnreadPlan.remaining(expires, shown + 120_000));
        assertEquals(0, HourlyUnreadPlan.remaining(expires, shown + 300_000));
        assertEquals(0, HourlyUnreadPlan.remaining(expires, shown + 900_000));
    }
}
