package io.github.bags156.messagecenter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PromotionalTest {
    @Test public void businessNumbers() {
        assertTrue(SmartText.businessSender("28302"));
        assertTrue(SmartText.businessSender("Chase"));
        assertTrue(SmartText.businessSender("+18335551234"));
        assertTrue(SmartText.businessSender("(888) 555-0100"));
        assertTrue(SmartText.businessSender("1-800-555-0199"));
        assertTrue(SmartText.businessSender("acme@rbm.goog"));
        assertFalse(SmartText.businessSender("+15015550123"));
        assertFalse(SmartText.businessSender("(479) 555-0142"));
        assertFalse(SmartText.businessSender("+448005550100"));
        assertFalse(SmartText.businessSender("friend@example.com"));
        assertFalse(SmartText.businessSender(""));
    }

    @Test public void marketingLines() {
        assertTrue(SmartText.marketing("20% off everything today! Reply STOP to opt out"));
        assertTrue(SmartText.marketing("Your order shipped. Txt STOP to cancel"));
        assertTrue(SmartText.marketing("Deals inside. STOP to end"));
        assertTrue(SmartText.marketing("New drop. Reply STOP2END"));
        assertTrue(SmartText.marketing("Msg&data rates may apply."));
        assertTrue(SmartText.marketing("Msg & data rates may apply. Msg freq varies."));
        assertTrue(SmartText.marketing("Reply HELP for help"));
        assertTrue(SmartText.marketing("text “STOP” to unsubscribe"));
    }

    @Test public void peopleArentMarketing() {
        assertFalse(SmartText.marketing("can you text stop by the store on the way"));
        assertFalse(SmartText.marketing("Stop it lol"));
        assertFalse(SmartText.marketing("I'll reply help when I get home"));
        assertFalse(SmartText.marketing("STOP. I can't believe that"));
        assertFalse(SmartText.marketing("What are the dates"));
        assertFalse(SmartText.marketing(""));
    }
}
