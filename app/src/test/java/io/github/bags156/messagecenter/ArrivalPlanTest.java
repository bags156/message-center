package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArrivalPlanTest {
    @Test public void distancesAreRealisticMeters() {
        assertEquals(0, ArrivalPlan.meters(36.37, -94.21, 36.37, -94.21), 0.01);
        // One thousandth of a degree of latitude is about 111 m.
        assertEquals(111, ArrivalPlan.meters(36.370, -94.21, 36.371, -94.21), 1.5);
        // Two points 0.31° of latitude and 0.05° of longitude apart at 36°N: about 34.8 km in a straight line.
        assertEquals(34_800, ArrivalPlan.meters(36.3729, -94.2088, 36.0626, -94.1574), 300);
    }

    @Test public void alreadyThereWaitsForYouToLeaveFirst() {
        assertEquals(ArrivalPlan.AWAY_FIRST, ArrivalPlan.startState(0, ArrivalPlan.RADIUS_M));
        assertEquals(ArrivalPlan.AWAY_FIRST, ArrivalPlan.startState(180, ArrivalPlan.RADIUS_M));
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.startState(2_000, ArrivalPlan.RADIUS_M));
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.startState(-1, ArrivalPlan.RADIUS_M));
    }

    @Test public void onlyArrivingWhileReadySends() {
        assertTrue(ArrivalPlan.sends(ArrivalPlan.ARMED, true));
        assertFalse(ArrivalPlan.sends(ArrivalPlan.ARMED, false));
        assertFalse(ArrivalPlan.sends(ArrivalPlan.AWAY_FIRST, true));
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.after(ArrivalPlan.AWAY_FIRST, false));
        assertEquals(ArrivalPlan.AWAY_FIRST, ArrivalPlan.after(ArrivalPlan.AWAY_FIRST, true));
    }

    @Test public void justOnceLastsADayEveryTimeUntilCanceled() {
        long now = 1_800_000_000_000L;
        long once = ArrivalPlan.expires(now, false);
        assertEquals(now + ArrivalPlan.ONCE_FOR_MS, once);
        assertFalse(ArrivalPlan.expired(once, now + 1000)); assertTrue(ArrivalPlan.expired(once, once));
        assertEquals(0, ArrivalPlan.expires(now, true)); assertFalse(ArrivalPlan.expired(0, Long.MAX_VALUE));
    }

    @Test public void defaultMessagesReadNaturally() {
        assertEquals("Made it home!", ArrivalPlan.defaultText("Home"));
        assertEquals("Made it home!", ArrivalPlan.defaultText(" home "));
        assertEquals("Made it to Work!", ArrivalPlan.defaultText("Work"));
        assertEquals("Made it!", ArrivalPlan.defaultText(""));
    }
    @Test public void leavingTextsWaitUntilYouveBeenThere() {
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.startState(20, ArrivalPlan.RADIUS_M, true));
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.startState(-1, ArrivalPlan.RADIUS_M, true));
        assertEquals(ArrivalPlan.AWAY_FIRST, ArrivalPlan.startState(5_000, ArrivalPlan.RADIUS_M, true));
        assertTrue(ArrivalPlan.sends(ArrivalPlan.ARMED, false, true));
        assertFalse(ArrivalPlan.sends(ArrivalPlan.ARMED, true, true));
        assertFalse(ArrivalPlan.sends(ArrivalPlan.AWAY_FIRST, false, true));
        assertEquals(ArrivalPlan.ARMED, ArrivalPlan.after(ArrivalPlan.AWAY_FIRST, true, true));
        assertEquals(ArrivalPlan.AWAY_FIRST, ArrivalPlan.after(ArrivalPlan.AWAY_FIRST, false, true));
        assertEquals("Leaving home now.", ArrivalPlan.defaultLeaveText("Home"));
        assertEquals("Leaving Work now.", ArrivalPlan.defaultLeaveText("Work"));
    }

    @Test public void checkInTimeIsTheNextOneAhead() {
        java.util.TimeZone zone = java.util.TimeZone.getTimeZone("America/Chicago");
        java.util.Calendar now = java.util.Calendar.getInstance(zone); now.clear(); now.set(2026, java.util.Calendar.NOVEMBER, 11, 20, 30);
        long nine = ArrivalPlan.deadline(now.getTimeInMillis(), zone, 21, 0), eight = ArrivalPlan.deadline(now.getTimeInMillis(), zone, 20, 0);
        assertEquals(30 * 60_000L, nine - now.getTimeInMillis());
        assertEquals(23 * 3_600_000L + 30 * 60_000L, eight - now.getTimeInMillis());
    }

    @Test public void theLateTextGoesOnlyIfYouHaventMadeIt() {
        long deadline = 1_800_000_000_000L;
        assertTrue(ArrivalPlan.late(deadline, deadline, 0, false, false));
        assertFalse(ArrivalPlan.late(deadline, deadline - 10 * 60_000L, 0, false, false));
        assertFalse(ArrivalPlan.late(deadline, deadline, deadline - 1000, false, false));
        assertFalse(ArrivalPlan.late(deadline, deadline, 0, true, false));
        assertFalse(ArrivalPlan.late(deadline, deadline, 0, false, true));
        assertFalse(ArrivalPlan.late(0, deadline, 0, false, false));
        // A late text the phone couldn't send on time still goes a little after, but not once it's stale news.
        assertTrue(ArrivalPlan.late(deadline, deadline + 10 * 60_000L, 0, false, false));
        assertFalse(ArrivalPlan.late(deadline, deadline + 31 * 60_000L, 0, false, false));
        assertTrue(ArrivalPlan.missed(deadline, deadline + 31 * 60_000L));
        assertFalse(ArrivalPlan.missed(deadline, deadline + 29 * 60_000L));
        assertEquals("Not home yet, running late.", ArrivalPlan.defaultLateText("home"));
        // It keeps watching for "made it" well after the check-in time.
        assertEquals(deadline + 12 * 3_600_000L, ArrivalPlan.expires(deadline - 20 * 3_600_000L, false, deadline));
        assertEquals(0, ArrivalPlan.expires(deadline, true, deadline));
    }

    @org.junit.Test public void onePerChatPlaceAndDirection() throws Exception {
        org.json.JSONObject a = new org.json.JSONObject("{id:'a',chat:'h',place:'Morrilton',on:'arrive',created:1}");
        org.json.JSONObject b = new org.json.JSONObject("{id:'b',chat:'h',place:'morrilton',on:'arrive',created:2}");
        org.json.JSONObject leave = new org.json.JSONObject("{id:'c',chat:'h',place:'Morrilton',on:'leave',created:3}");
        org.json.JSONObject other = new org.json.JSONObject("{id:'d',chat:'k',place:'Morrilton',on:'arrive',created:4}");
        org.junit.Assert.assertEquals(java.util.Arrays.asList("a"), ArrivalPlan.repeats(java.util.Arrays.asList(a, b, leave, other)));
        org.junit.Assert.assertEquals(java.util.Arrays.asList("a"), ArrivalPlan.repeats(java.util.Arrays.asList(b, a)));
        org.junit.Assert.assertTrue(ArrivalPlan.repeats(java.util.Arrays.asList(a, leave, other)).isEmpty());
    }
    @org.junit.Test public void placesFoundBySearchAreSizedToFit() {
        // A town's point is its middle: the whole town counts.
        org.junit.Assert.assertEquals(ArrivalPlan.TOWN_M, ArrivalPlan.sizeFor(null, "Morrilton", "Morrilton"), 0);
        org.junit.Assert.assertEquals(ArrivalPlan.TOWN_M, ArrivalPlan.sizeFor(null, null, "Morrilton"), 0);
        // A street address is a spot.
        org.junit.Assert.assertEquals(ArrivalPlan.RADIUS_M, ArrivalPlan.sizeFor("Broadway Street", "201", "Morrilton"), 0);
        // A park or a neighborhood: a bit wider.
        org.junit.Assert.assertEquals(ArrivalPlan.NEARBY_M, ArrivalPlan.sizeFor(null, "Petit Jean State Park", "Morrilton"), 0);
        org.junit.Assert.assertEquals(ArrivalPlan.NEARBY_M, ArrivalPlan.sizeFor(null, "Ozark National Forest", null), 0);
        org.junit.Assert.assertEquals(ArrivalPlan.RADIUS_M, ArrivalPlan.snap(150), 0);
        org.junit.Assert.assertEquals(ArrivalPlan.NEARBY_M, ArrivalPlan.snap(1000), 0);
        org.junit.Assert.assertEquals(ArrivalPlan.TOWN_M, ArrivalPlan.snap(5000), 0);
    }
    @org.junit.Test public void followingLocation() {
        // Inside within the circle; clearly out past it; in between keeps what it was; too vague says nothing.
        org.junit.Assert.assertEquals(Boolean.TRUE, ArrivalPlan.side(4000, ArrivalPlan.TOWN_M, 30, null));
        org.junit.Assert.assertEquals(Boolean.FALSE, ArrivalPlan.side(7000, ArrivalPlan.TOWN_M, 30, null));
        org.junit.Assert.assertNull(ArrivalPlan.side(5500, ArrivalPlan.TOWN_M, 30, null));
        org.junit.Assert.assertEquals(Boolean.TRUE, ArrivalPlan.side(5500, ArrivalPlan.TOWN_M, 30, Boolean.TRUE));
        org.junit.Assert.assertNull(ArrivalPlan.side(100, ArrivalPlan.RADIUS_M, 900, null));
        org.junit.Assert.assertEquals(Boolean.TRUE, ArrivalPlan.side(120, ArrivalPlan.RADIUS_M, 40, Boolean.FALSE));
        // Often when close and moving; rarely when far or still.
        org.junit.Assert.assertEquals(30_000L, ArrivalPlan.followEvery(1_500, true));
        org.junit.Assert.assertEquals(10 * 60_000L, ArrivalPlan.followEvery(100_000, true));
        org.junit.Assert.assertEquals(5 * 60_000L, ArrivalPlan.followEvery(1_500, false));
        // With the motion sensor to wake it, a still phone checks only every 20 minutes.
        org.junit.Assert.assertEquals(20 * 60_000L, ArrivalPlan.followEvery(1_500, false, true));
        // Nothing ready to go: rarer still while the phone is still and the sensor will wake it.
        org.junit.Assert.assertEquals(30 * 60_000L, ArrivalPlan.idleEvery(false, true));
        org.junit.Assert.assertEquals(10 * 60_000L, ArrivalPlan.idleEvery(true, true));
        org.junit.Assert.assertEquals(10 * 60_000L, ArrivalPlan.idleEvery(false, false));
        // GPS only near a small place while moving; a town is told apart by Wi-Fi and cell towers.
        org.junit.Assert.assertTrue(ArrivalPlan.followPrecisely(2_000, true, ArrivalPlan.RADIUS_M));
        org.junit.Assert.assertFalse(ArrivalPlan.followPrecisely(2_000, false, ArrivalPlan.RADIUS_M));
        org.junit.Assert.assertFalse(ArrivalPlan.followPrecisely(2_000, true, ArrivalPlan.TOWN_M));
        org.junit.Assert.assertTrue(ArrivalPlan.moving(1_000, 60_000, 80));
        org.junit.Assert.assertFalse(ArrivalPlan.moving(50, 60_000, 80));
        // A cell-tower fix jumping around isn't driving: the move has to beat the fixes' blur.
        org.junit.Assert.assertFalse(ArrivalPlan.moving(900, 60_000, 1_500));
    }
}
