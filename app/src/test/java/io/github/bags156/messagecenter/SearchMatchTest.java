package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.Collections;
import java.util.Set;
import java.util.TimeZone;
import org.junit.Test;

public class SearchMatchTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Chicago");
    private static long now() { Calendar c = Calendar.getInstance(ZONE); c.clear(); c.set(2026, Calendar.DECEMBER, 12, 16, 0); return c.getTimeInMillis(); }
    private static int score(String query, String text) { return SearchMatch.of(query).score(text, SearchMatch.kindsOf(text, now(), ZONE)); }

    @Test public void wordsInAnyOrderAndApart() {
        assertEquals(2, score("hawaii trip", "Did you book the trip to Hawaii yet?"));
    }

    @Test public void datesFindsAMessageThatMentionsADate() {
        assertEquals(2, score("hawaii dates", "Hawaii works for us June 3–10!"));
        assertEquals(2, score("hawaii dates", "What about 6/3 to 6/10 for Hawaii?"));
        assertEquals(1, score("hawaii dates", "Hawaii would be so fun"));
    }

    @Test public void theStartOfAWordIsEnough() { assertEquals(1, score("hawai", "Hawaii!!")); }
    @Test public void oneSlipIsForgiven() { assertEquals(1, score("hawaai", "Back from Hawaii")); assertEquals(1, score("resturant", "That restaurant was great")); }
    @Test public void pluralsAndEndings() { assertEquals(1, score("flights", "I booked the flight")); assertEquals(1, score("booking", "Already booked it")); }
    @Test public void accentsCapitalsAndApostrophes() { assertEquals(1, score("cafe", "Meet at the Café")); assertEquals(1, score("dont", "Don't forget")); }
    @Test public void numbersAreMatchedAsTyped() { assertEquals(1, score("2027", "Maybe in 2027")); assertEquals(0, score("2028", "Maybe in 2027")); }
    @Test public void quotedWordsAsWritten() { assertEquals(1, score("\"big island\"", "The Big Island was amazing")); assertEquals(0, score("\"big island\"", "The island was big")); }
    @Test public void kindsOfThings() {
        assertEquals(1, score("links", "check https://example.com/page"));
        assertEquals(1, score("address", "It's at 123 Main St, Bentonville"));
        assertEquals(1, score("number", "Call me at 479-555-0134"));
        assertEquals(1, score("price", "It was $40 a night"));
    }
    @Test public void shortWordsArentStretched() { assertEquals(0, score("hi", "Hawaii")); assertEquals(1, score("haw", "Hawaii")); }

    @Test public void slips() {
        assertTrue(SearchMatch.oneSlip("hawaai", "hawaii"));
        assertTrue(SearchMatch.oneSlip("hawiai", "hawaii"));
        assertTrue(SearchMatch.oneSlip("hawai", "hawaii"));
        assertFalse(SearchMatch.oneSlip("hawa", "hawaii"));
    }

    @Test public void stems() {
        assertEquals("date", SearchMatch.stem("dates"));
        assertEquals("address", SearchMatch.stem("addresses"));
        assertEquals("party", SearchMatch.stem("parties"));
        assertEquals("book", SearchMatch.stem("booking"));
        assertEquals("bus", SearchMatch.stem("bus"));
    }

    @Test public void chatNames() {
        assertTrue(SearchMatch.of("hawaii dates").chatMatches("Hawaii 2027 crew"));
        assertTrue(SearchMatch.of("hannah").chatMatches("Hannah Kay Bagley"));
        assertTrue(SearchMatch.of("kay hannah").chatMatches("Hannah Kay Bagley"));
        assertFalse(SearchMatch.of("hawaii").chatMatches("Mom"));
        assertFalse(SearchMatch.of("photos").chatMatches("Mom"));
    }

    @Test public void theDatabaseNarrowing() {
        assertEquals(java.util.Arrays.asList("hawa", "date"), SearchMatch.of("Hawaii dates").fragments());
    }

    @Test public void noKindsMeansWordsOnly() { assertEquals(1, SearchMatch.of("hawaii dates").score("Hawaii June 3", Collections.<String>emptySet())); }
}
