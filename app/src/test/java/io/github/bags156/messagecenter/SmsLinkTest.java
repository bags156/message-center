package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class SmsLinkTest {
    @Test public void numbersAndWords() {
        SmsLink l = SmsLink.parse("sms:+15551234567?body=Running%20late%2C%20sorry!", null);
        assertEquals(Collections.singletonList("+15551234567"), l.numbers);
        assertEquals("Running late, sorry!", l.body);
    }
    @Test public void severalPeopleAndOtherForms() {
        assertEquals(Arrays.asList("5551234567", "+15559876543"), SmsLink.parse("smsto:(555)%20123-4567,+1%20555%20987%206543", null).numbers);
        assertEquals(Arrays.asList("5551112222", "5553334444"), SmsLink.parse("sms://555-111-2222;555-333-4444", null).numbers);
        assertEquals("Hi", SmsLink.parse("mmsto:5551112222", "Hi").body);          // the app's sms_body extra
        assertEquals("From the link", SmsLink.parse("sms:5551112222?body=From%20the%20link", "Extra").body);
        assertEquals("1+1=2", SmsLink.parse("sms:5551112222?body=1%2B1%3D2", null).body);
    }
    @Test public void noNumber() {
        SmsLink l = SmsLink.parse("sms:?body=Hello", null);
        assertTrue(l.numbers.isEmpty()); assertEquals("Hello", l.body);
    }
    @Test public void schemes() {
        assertTrue(SmsLink.texting("SMSTO")); assertTrue(SmsLink.texting("mms"));
        assertFalse(SmsLink.texting("tel")); assertFalse(SmsLink.texting(null));
    }
}
