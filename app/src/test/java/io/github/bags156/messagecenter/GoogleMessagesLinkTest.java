package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public class GoogleMessagesLinkTest {
    @Test public void listsEachNumberOnceWithoutFormatting() {
        assertEquals("smsto:+15551230001,+15551230002,15551230003",
            GoogleMessagesLink.smsto(Arrays.asList("+1 (555) 123-0001", "+15551230002", "+1 555 123 0001", "1-555-123-0003")));
    }
    @Test public void skipsPeopleWithoutANumber() {
        assertEquals("smsto:+15551230001", GoogleMessagesLink.smsto(Arrays.asList("", null, "Peyton", "+15551230001")));
        assertNull(GoogleMessagesLink.smsto(Arrays.asList("", "Kyle")));
    }
}
