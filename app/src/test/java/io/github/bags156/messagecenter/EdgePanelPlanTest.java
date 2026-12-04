package io.github.bags156.messagecenter;

import static org.junit.Assert.*;
import org.junit.Test;

public class EdgePanelPlanTest {
    @Test public void handleStaysOnScreenAndRemembersWhereItWent() {
        // 2400 px tall, 100 px status bar, 60 px navigation bar, 300 px handle.
        assertEquals(570, EdgePanelPlan.top(2400, 100, 60, 300, 30));
        assertEquals(100, EdgePanelPlan.top(2400, 100, 60, 300, 0));      // clamped to 5%, then under the status bar
        assertEquals(1890, EdgePanelPlan.top(2400, 100, 60, 300, 100));   // clamped to 85% down
        assertEquals(1700, EdgePanelPlan.top(2400, 100, 400, 300, 85));   // kept above a tall bottom inset
        assertEquals(30, EdgePanelPlan.spotFor(570, 300, 2400));
        assertEquals(85, EdgePanelPlan.spotFor(2300, 300, 2400));
        assertEquals(5, EdgePanelPlan.spotFor(-200, 300, 2400));
    }
    @Test public void panelCentresOnTheHandle() {
        assertEquals(500, EdgePanelPlan.panelTop(2400, 120, 80, 600, 800));
        assertEquals(120, EdgePanelPlan.panelTop(2400, 120, 80, 600, 200));
        assertEquals(1720, EdgePanelPlan.panelTop(2400, 120, 80, 600, 2300));
    }
    @Test public void onlyASwipeInOpensIt() {
        assertTrue(EdgePanelPlan.inward(true, -60, 10, 40));    // right edge, finger moves left
        assertFalse(EdgePanelPlan.inward(true, 60, 0, 40));     // right edge, moving away from the screen
        assertTrue(EdgePanelPlan.inward(false, 60, -5, 40));    // left edge, finger moves right
        assertFalse(EdgePanelPlan.inward(true, -50, 80, 40));   // mostly up or down: not a swipe in
        assertFalse(EdgePanelPlan.inward(true, -20, 0, 40));    // too short
    }
}
