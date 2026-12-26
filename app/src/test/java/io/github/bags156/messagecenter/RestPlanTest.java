package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RestPlanTest {
    @Test public void restsOnlyWhenNothingNeedsTheConnection() {
        assertEquals("", RestPlan.blocked(true, true, true, false, true, false, false, false));
        assertFalse(RestPlan.blocked(false, true, true, false, true, false, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, false, true, false, true, false, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, false, false, true, false, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, true, true, true, false, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, true, false, false, false, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, true, false, true, true, false, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, true, false, true, false, true, false).isEmpty());
        assertFalse(RestPlan.blocked(true, true, true, false, true, false, false, true).isEmpty());
    }

    @Test public void aTextWithNoNotificationMeansTheyCantBeCountedOn() {
        long rested = 1_000_000, woke = rested + 3_600_000, text = rested + 600_000;
        assertTrue(RestPlan.unannounced(text, rested, woke, 0));
        assertTrue(RestPlan.unannounced(text, rested, woke, rested - 60_000));
        assertFalse(RestPlan.unannounced(text, rested, woke, text + 2_000));
        // From before the rest, or just before waking: says nothing.
        assertFalse(RestPlan.unannounced(rested - 1, rested, woke, 0));
        assertFalse(RestPlan.unannounced(woke - 5_000, rested, woke, 0));
        // Never rested.
        assertFalse(RestPlan.unannounced(text, 0, 0, 0));
    }

    @Test public void replayedAfterARestIsNew() {
        assertTrue(RestPlan.cameWhileResting(1_100_000, 1_000_000));
        assertFalse(RestPlan.cameWhileResting(900_000, 1_000_000));
        assertFalse(RestPlan.cameWhileResting(900_000, 0));
    }
}
