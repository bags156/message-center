package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

public class PhotoBurstsTest {
    private static JSONObject photo(String id, String from, long ms, String text) throws Exception {
        JSONArray info = new JSONArray().put(new JSONObject().put("actionMessageID", id + "-part").put("mediaContent", new JSONObject().put("mimeType", "image/jpeg").put("mediaName", id + ".jpg")));
        if (!text.isEmpty()) info.put(new JSONObject().put("messageContent", new JSONObject().put("content", text)));
        return new JSONObject().put("messageID", id).put("conversationID", "c").put("participantID", from).put("timestamp", ms * 1000)
            .put("messageStatus", new JSONObject().put("status", "INCOMING_COMPLETE")).put("messageInfo", info);
    }
    @Test public void photosFromOnePersonCloseTogetherJoin() throws Exception {
        long t = 1_700_000_000_000L;
        JSONObject a = photo("a", "peyton", t, ""), b = photo("b", "peyton", t + 2_000, ""), c = photo("c", "peyton", t + 5_000, "");
        assertTrue(PhotoBursts.continues(a, b, null));
        JSONObject ab = PhotoBursts.join(a, b);
        assertEquals(2, PhotoBursts.size(ab));
        assertTrue(PhotoBursts.continues(ab, c, null));
        JSONObject abc = PhotoBursts.join(ab, c);
        assertEquals(3, PhotoBursts.size(abc));
        assertEquals("3 photos", PhotoBursts.summary(PhotoBursts.labels(abc)));
        assertEquals("c", abc.optString("messageID"));
    }
    @Test public void otherPeopleTextAndGapsDont() throws Exception {
        long t = 1_700_000_000_000L;
        JSONObject a = photo("a", "peyton", t, "");
        assertFalse(PhotoBursts.continues(a, photo("b", "kyle", t + 1_000, ""), null));          // someone else
        assertFalse(PhotoBursts.continues(a, photo("b", "peyton", t + 1_000, "Look!"), null));   // something typed with it
        assertFalse(PhotoBursts.continues(a, photo("b", "peyton", t + 10 * 60_000L, ""), null)); // much later
        assertEquals(1, PhotoBursts.size(a));
    }
    @Test public void summaries() {
        assertEquals("Photo", PhotoBursts.summary(Arrays.asList("Photo")));
        assertEquals("5 photos", PhotoBursts.summary(Arrays.asList("Photo", "Photo", "Photo", "Photo", "Photo")));
        assertEquals("3 photos and a video", PhotoBursts.summary(Arrays.asList("Photo", "Video", "Photo", "Photo")));
        assertEquals("2 videos", PhotoBursts.summary(Arrays.asList("Video", "Video")));
        assertEquals("4 attachments", PhotoBursts.summary(Arrays.asList("Photo", "Video", "Voice message", "report.pdf")));
    }
}
