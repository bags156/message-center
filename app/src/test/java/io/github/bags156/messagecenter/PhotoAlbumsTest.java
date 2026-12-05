package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class PhotoAlbumsTest {
    private static JSONObject msg(String id, String from, long ms, String text, String mime) throws Exception {
        JSONArray info = new JSONArray();
        if (mime != null) info.put(new JSONObject().put("actionMessageID", id + "-part").put("mediaContent", new JSONObject().put("mimeType", mime).put("mediaName", id)));
        if (!text.isEmpty()) info.put(new JSONObject().put("messageContent", new JSONObject().put("content", text)));
        return new JSONObject().put("messageID", id).put("conversationID", "c").put("participantID", from).put("timestamp", ms * 1000)
            .put("messageStatus", new JSONObject().put("status", from.equals("me") ? "OUTGOING_COMPLETE" : "INCOMING_COMPLETE")).put("messageInfo", info);
    }
    private static final long T = 1_700_000_000_000L;

    @Test public void photosSentTogetherAreOneAlbum() throws Exception {
        List<JSONObject> in = Arrays.asList(
            msg("hi", "peyton", T, "Look at these", null),
            msg("p1", "peyton", T + 1_000, "", "image/jpeg"), msg("p2", "peyton", T + 2_000, "", "image/jpeg"),
            msg("v3", "peyton", T + 3_000, "", "video/mp4"), msg("p4", "peyton", T + 60_000, "", "image/heic"),
            msg("bye", "peyton", T + 70_000, "So fun", null));
        List<JSONObject> out = PhotoAlbums.join(in, null, m -> false);
        assertEquals(3, out.size());
        JSONObject album = out.get(1);
        assertEquals("p4", album.optString("messageID"));          // the album is its newest message
        assertEquals("p1", album.optString(PhotoAlbums.FIRST));
        assertEquals(4, PhotoAlbums.members(album).size());
        assertNull(out.get(0).optJSONArray(PhotoAlbums.MEMBERS));
        assertEquals(1, PhotoAlbums.members(out.get(2)).size());
    }
    @Test public void whatKeepsPhotosApart() throws Exception {
        assertFalse(PhotoAlbums.together(msg("a", "peyton", T, "", "image/jpeg"), msg("b", "kyle", T + 1_000, "", "image/jpeg"), null));       // someone else
        assertFalse(PhotoAlbums.together(msg("a", "peyton", T, "", "image/jpeg"), msg("b", "peyton", T + 10 * 60_000L, "", "image/jpeg"), null)); // much later
        assertFalse(PhotoAlbums.together(msg("a", "peyton", T, "", "image/jpeg"), msg("b", "peyton", T + 1_000, "Caption", "image/jpeg"), null)); // something typed
        assertFalse(PhotoAlbums.together(msg("a", "peyton", T, "", "image/jpeg"), msg("b", "peyton", T + 1_000, "", "application/pdf"), null)); // a file
        assertFalse(PhotoAlbums.together(msg("a", "me", T, "", "image/jpeg"), msg("b", "peyton", T + 1_000, "", "image/jpeg"), null));         // yours, then theirs
        assertTrue(PhotoAlbums.together(msg("a", "me", T, "", "image/jpeg"), msg("b", "me", T + 1_000, "", "image/jpeg"), null));             // yours too
    }
    @Test public void aReactedPhotoEndsItsAlbum() throws Exception {
        List<JSONObject> in = Arrays.asList(msg("p1", "peyton", T, "", "image/jpeg"), msg("p2", "peyton", T + 1_000, "", "image/jpeg"),
            msg("p3", "peyton", T + 2_000, "", "image/jpeg"), msg("p4", "peyton", T + 3_000, "", "image/jpeg"));
        List<JSONObject> out = PhotoAlbums.join(in, null, m -> m.optString("messageID").equals("p2"));
        assertEquals(2, out.size());
        assertEquals("p2", out.get(0).optString("messageID")); // p1–p2, with p2's reaction under it
        assertEquals("p4", out.get(1).optString("messageID")); // p3–p4
    }
}
