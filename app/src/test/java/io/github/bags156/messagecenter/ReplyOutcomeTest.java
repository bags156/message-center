package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.Test;

public class ReplyOutcomeTest {
    @Test public void sentAddsNothingToTheReply() {
        assertNull(ReplyOutcome.note(ReplyOutcome.SENT));
        assertEquals("sent 3 s after it arrived", ReplyOutcome.journal(ReplyOutcome.SENT, 3, ""));
    }

    @Test public void onlyAFailureShowsOnADismissedNotification() {
        assertTrue(ReplyOutcome.always(ReplyOutcome.FAILED));
        for (String kind : new String[]{ReplyOutcome.SENT, ReplyOutcome.WAITING, ReplyOutcome.RETRY, ReplyOutcome.UNSURE})
            assertFalse(kind, ReplyOutcome.always(kind));
        assertEquals("not sent, open the chat to retry", ReplyOutcome.note(ReplyOutcome.FAILED));
        assertEquals("will send when the signal's back", ReplyOutcome.note(ReplyOutcome.RETRY));
    }

    @Test public void failureReasonIsShortAndOneLine() {
        String reason = ReplyOutcome.journal(ReplyOutcome.FAILED, 1, "Bad\nthing " + "x".repeat(200));
        assertTrue(reason, reason.startsWith("not sent (Bad thing "));
        assertTrue(reason, reason.length() < 100);
        assertEquals("not sent (no reason given)", ReplyOutcome.journal(ReplyOutcome.FAILED, 1, ""));
    }

    @Test public void emptyReplySaysWhichFieldsCame() {
        assertEquals("no reply in it", ReplyOutcome.empty(null, "reply"));
        assertEquals("an empty reply", ReplyOutcome.empty(Set.of("reply"), "reply"));
        assertEquals("an empty reply", ReplyOutcome.empty(Set.of(), "reply"));
        Set<String> other = new LinkedHashSet<>(Arrays.asList("text", "a", "b", "c"));
        assertEquals("no text under \"reply\" (came as: text, a, b, …)", ReplyOutcome.empty(other, "reply"));
    }
}
