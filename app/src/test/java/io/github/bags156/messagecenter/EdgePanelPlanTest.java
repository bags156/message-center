package io.github.bags156.messagecenter;

import static org.junit.Assert.*;
import org.junit.Test;

public class EdgePanelPlanTest {
    @Test public void handleStaysOnScreenAndRemembersWhereItWent() {
        // 2400 px tall, 100 px status bar, 60 px navigation bar, 300 px handle.
        assertEquals(570, EdgePanelPlan.top(2400, 100, 60, 300, 30));
        assertEquals(100, EdgePanelPlan.top(2400, 100, 60, 300, 0));      // clamped to 2%, then under the status bar
        assertEquals(2040, EdgePanelPlan.top(2400, 100, 60, 300, 100));   // clamped to 98%, then above the navigation bar
        assertEquals(1700, EdgePanelPlan.top(2400, 100, 400, 300, 90));   // kept above a tall bottom inset
        assertEquals(30, EdgePanelPlan.spotFor(570, 300, 2400));
        assertEquals(98, EdgePanelPlan.spotFor(2300, 300, 2400));
        assertEquals(92, EdgePanelPlan.spotFor(2060, 300, 2400));       // low on the screen stays low
        assertEquals(2, EdgePanelPlan.spotFor(-200, 300, 2400));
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
    @Test public void alwaysLandsOnAnEdge() {
        // 1080 px wide, 60 px handle: its own edge unless it's in the far third (middle past 360 or 720 px).
        assertTrue(EdgePanelPlan.landsOnRight(true, 1000, 60, 1080));
        assertTrue(EdgePanelPlan.landsOnRight(true, 450, 60, 1080));       // the middle of the screen: back to its own edge
        assertFalse(EdgePanelPlan.landsOnRight(true, 200, 60, 1080));      // most of the way to the left: the left edge
        assertFalse(EdgePanelPlan.landsOnRight(false, 600, 60, 1080));     // from the left, the middle: back to the left
        assertTrue(EdgePanelPlan.landsOnRight(false, 800, 60, 1080));      // most of the way to the right: the right edge
        assertFalse(EdgePanelPlan.landsOnRight(true, -50, 60, 1080));      // dragged off the screen: back on it
    }
    @Test public void aMoveThatWasASwipeInOpens() {
        assertTrue(EdgePanelPlan.meantToOpen(true, -300, 40, 100));         // right edge, mostly sideways toward the middle
        assertTrue(EdgePanelPlan.meantToOpen(false, 300, -120, 100));       // left edge, at an angle
        assertFalse(EdgePanelPlan.meantToOpen(true, -150, 300, 100));       // mostly down: a move
        assertFalse(EdgePanelPlan.meantToOpen(true, 50, 0, 100));           // away from the screen
        assertFalse(EdgePanelPlan.meantToOpen(false, 60, 0, 100));          // too short
    }
    @Test public void panelBesideTheHandle() {
        assertEquals(30, EdgePanelPlan.panelInset(0, 800, 1080, 30));
        assertEquals(250, EdgePanelPlan.panelInset(320, 800, 1080, 30));
    }
    @Test public void aSwipeInOpensAnyOtherDragMoves() {
        assertEquals(EdgePanelPlan.OPEN, EdgePanelPlan.drag(true, -60, 10, 40, 30));
        assertEquals(EdgePanelPlan.NONE, EdgePanelPlan.drag(true, -20, 5, 40, 30));   // heading in, not far yet
        assertEquals(EdgePanelPlan.MOVE, EdgePanelPlan.drag(true, -10, 50, 40, 30));  // mostly down: moving it
        assertEquals(EdgePanelPlan.MOVE, EdgePanelPlan.drag(false, -40, 0, 40, 30));  // away from the screen's middle
        assertEquals(EdgePanelPlan.NONE, EdgePanelPlan.drag(true, 5, 10, 40, 30));    // barely moved
    }
}
