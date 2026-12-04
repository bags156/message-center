package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CallPlanTest {
    @Test public void callsWhenAllowedAsksOnceThenOpensThePhoneApp() {
        assertEquals(CallPlan.CALL, CallPlan.choose(true, false));
        assertEquals(CallPlan.CALL, CallPlan.choose(true, true));   // allowed later in Android's settings
        assertEquals(CallPlan.ASK, CallPlan.choose(false, false));  // the first time
        assertEquals(CallPlan.DIAL, CallPlan.choose(false, true));  // said no: the phone app, number filled in
    }
}
