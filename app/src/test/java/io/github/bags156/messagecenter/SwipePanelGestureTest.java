package io.github.bags156.messagecenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class SwipePanelGestureTest {
    @Test public void opensOnlyInwardFromEachEdge(){
        assertTrue(SwipePanelGesture.opens(true,-70,4,28));assertTrue(SwipePanelGesture.opens(false,70,-4,28));
        assertFalse(SwipePanelGesture.opens(true,70,0,28));assertFalse(SwipePanelGesture.opens(false,-70,0,28));
    }
    @Test public void tapsVerticalDragsAndDiagonalsDoNotOpen(){
        assertFalse(SwipePanelGesture.opens(true,-8,0,28));assertFalse(SwipePanelGesture.opens(false,0,90,28));
        assertFalse(SwipePanelGesture.opens(true,-60,60,28));assertFalse(SwipePanelGesture.opens(false,60,-60,28));
    }
    @Test public void closingIsTowardTheChosenEdge(){
        assertTrue(SwipePanelGesture.closes(true,90,10,48));assertTrue(SwipePanelGesture.closes(false,-90,10,48));
        assertFalse(SwipePanelGesture.closes(true,-90,0,48));assertFalse(SwipePanelGesture.closes(false,90,0,48));
        assertFalse(SwipePanelGesture.closes(true,10,90,48));
    }
}
