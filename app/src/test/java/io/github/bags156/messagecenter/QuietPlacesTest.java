package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

public class QuietPlacesTest {
    private static JSONObject place(String name, double lat, double lng, double radius) throws Exception {
        return new JSONObject().put("name", name).put("lat", lat).put("lng", lng).put("radius", radius);
    }

    @Test public void atAPlaceWithinItsSize() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Work", 36.3729, -94.2088, 150));
        assertEquals("Work", QuietPlaces.at(places, 36.3735, -94.2090, 20)); // about 70 m away
    }

    @Test public void notThereWhenWellAway() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Work", 36.3729, -94.2088, 150));
        assertNull(QuietPlaces.at(places, 36.3820, -94.2088, 20)); // about 1 km north
    }

    @Test public void aRoughLocationDoesNotCount() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Work", 36.3729, -94.2088, 150));
        assertNull(QuietPlaces.at(places, 36.3729, -94.2088, 1500));
    }

    @Test public void aWholeTownIsAllowedARougherLocation() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Town", 36.3729, -94.2088, 3000));
        assertEquals("Town", QuietPlaces.at(places, 36.3800, -94.2088, 1500));
    }

    @Test public void theFirstMatchingPlaceWins() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Office", 36.3729, -94.2088, 150), place("Town", 36.3729, -94.2088, 3000));
        assertEquals("Office", QuietPlaces.at(places, 36.3729, -94.2088, 10));
    }
    @Test public void receiptVerdictSaysWhy() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Work", 10, 12, 150));
        org.junit.Assert.assertEquals("place", QuietPlaces.receiptVerdict(places, 10, 12, 10));
        org.junit.Assert.assertEquals("place", QuietPlaces.receiptVerdict(places, 10.0015, 12, 40));
        org.junit.Assert.assertEquals("unknown", QuietPlaces.receiptVerdict(places, 11, 12, 300));
        org.junit.Assert.assertEquals("unknown", QuietPlaces.receiptVerdict(places, Double.NaN, 12, 10));
        org.junit.Assert.assertEquals("send", QuietPlaces.receiptVerdict(places, 11, 12, 10));
    }
    @Test public void receiptRequiresAnAccurateLocationClearOfTheSavedArea() throws Exception {
        List<JSONObject> places = Arrays.asList(place("Work", 10, 12, 150));
        org.junit.Assert.assertFalse(QuietPlaces.allowsReceipts(places, 10, 12, 10));
        org.junit.Assert.assertFalse(QuietPlaces.allowsReceipts(places, 10.0015, 12, 40));
        org.junit.Assert.assertFalse(QuietPlaces.allowsReceipts(places, 11, 12, 300));
        org.junit.Assert.assertTrue(QuietPlaces.allowsReceipts(places, 11, 12, 10));
    }

    @Test public void decidesWithoutWaitingWhenItCan() throws Exception {
        List<JSONObject> work = Arrays.asList(place("Work", 10, 12, 100));
        long recent = 60_000L, old = 3 * 60 * 60_000L;
        // A clear, recent location decides either way.
        assertEquals(Boolean.TRUE, QuietPlaces.quietNow(work, true, 10.0003, 12, 30, recent, false));
        assertEquals(Boolean.FALSE, QuietPlaces.quietNow(work, true, 11, 12, 30, recent, true));
        // At work for hours with no new fix: the old location still says work, so no wait.
        assertEquals(Boolean.TRUE, QuietPlaces.quietNow(work, true, 10.0003, 12, 30, old, false));
        // Android said you arrived: hidden at once, even with no clear location.
        assertEquals(Boolean.TRUE, QuietPlaces.quietNow(work, true, 10, 12, 900, recent, true));
        assertEquals(Boolean.TRUE, QuietPlaces.quietNow(work, false, 0, 0, 0, 0, true));
        // Old and elsewhere, or too rough to tell, and no arrival: it has to look.
        assertNull(QuietPlaces.quietNow(work, true, 11, 12, 30, old, false));
        assertNull(QuietPlaces.quietNow(work, true, 10, 12, 900, recent, false));
        assertNull(QuietPlaces.quietNow(work, false, 0, 0, 0, 0, false));
    }
}
