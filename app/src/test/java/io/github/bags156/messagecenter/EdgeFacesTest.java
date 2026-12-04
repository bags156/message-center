package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.junit.Test;

public class EdgeFacesTest {
    @Test public void facesAreUnreadArrivalsAndDueRemindersNewestFirst() {
        Map<String, Long> waiting = new HashMap<>(), reminders = new HashMap<>();
        waiting.put("mom", 100L); waiting.put("sam", 300L); waiting.put("readNow", 400L);
        reminders.put("daniel", 200L);   // due
        reminders.put("later", 9000L);   // not yet
        reminders.put("sam", 50L);       // waiting too: shown once, at its latest
        long[] newest = new long[1];
        List<String> faces = EdgePanelPlan.faces(waiting, reminders, new HashSet<>(Arrays.asList("mom", "sam")), 1000L, newest);
        assertEquals(Arrays.asList("sam", "daniel", "mom"), faces);
        assertEquals(300L, newest[0]);
        assertTrue(EdgePanelPlan.faces(new HashMap<>(), new HashMap<>(), new HashSet<>(), 0, newest).isEmpty());
    }

    @Test public void facesFadeInChatHeadSteps() {
        assertEquals(0, EdgePanelPlan.stage(0, 5000, 120000));
        assertEquals(1, EdgePanelPlan.stage(5000, 5000, 120000));
        assertEquals(2, EdgePanelPlan.stage(125000, 5000, 120000));
        assertEquals(5000, EdgePanelPlan.untilNextStage(0, 5000, 120000));
        assertEquals(120000, EdgePanelPlan.untilNextStage(5000, 5000, 120000));
        assertEquals(-1, EdgePanelPlan.untilNextStage(200000, 5000, 120000));
    }

    @Test public void thisEveningOrTomorrowMorning() {
        TimeZone zone = TimeZone.getTimeZone("America/Chicago");
        java.util.Calendar at = java.util.Calendar.getInstance(zone); at.clear(); at.set(2026, java.util.Calendar.DECEMBER, 4, 13, 5);
        long lunch = at.getTimeInMillis();
        at.set(2026, java.util.Calendar.DECEMBER, 4, 18, 0); long six = at.getTimeInMillis();
        assertEquals(six, EdgePanelPlan.evening(lunch, zone));
        assertFalse(EdgePanelPlan.eveningIsTomorrow(lunch, zone));
        at.set(2026, java.util.Calendar.DECEMBER, 4, 19, 30); long late = at.getTimeInMillis();
        at.set(2026, java.util.Calendar.DECEMBER, 5, 8, 0); long morning = at.getTimeInMillis();
        assertEquals(morning, EdgePanelPlan.evening(late, zone));
        assertTrue(EdgePanelPlan.eveningIsTomorrow(late, zone));
    }
}
