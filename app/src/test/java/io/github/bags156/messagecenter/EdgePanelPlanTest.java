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
    @Test public void dragAnywhereSnapsNearAnEdge() {
        // 1080 px wide, 60 px handle, snaps within 80 px.
        EdgePanelPlan.Across a = EdgePanelPlan.across(1000, 60, 1080, 80);   // near the right edge
        assertTrue(a.right); assertEquals(0, a.inset);
        a = EdgePanelPlan.across(30, 60, 1080, 80);                         // near the left edge
        assertFalse(a.right); assertEquals(0, a.inset);
        a = EdgePanelPlan.across(300, 60, 1080, 80);                        // left half, away from the edge: stays there
        assertFalse(a.right); assertEquals(300, a.inset);
        a = EdgePanelPlan.across(700, 60, 1080, 80);                        // right half: measured from the right
        assertTrue(a.right); assertEquals(320, a.inset);
        a = EdgePanelPlan.across(-50, 60, 1080, 80);                        // dragged off the screen: back on it
        assertFalse(a.right); assertEquals(0, a.inset);
        assertEquals(296, EdgePanelPlan.insetShare(320, 1080));
        assertEquals(320, EdgePanelPlan.inset(296, 60, 1080));
        assertEquals(480, EdgePanelPlan.inset(500, 600, 1080));             // never past the far edge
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
