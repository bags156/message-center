package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SummariesTest {
    private static final long T = 1_700_000_000_000L;
    private static JSONObject chat() throws Exception {
        return new JSONObject().put("conversationID", "g").put("name", "Torta Tots").put("isGroupChat", true)
            .put("participants", new JSONArray()
                .put(new JSONObject().put("ID", new JSONObject().put("participantID", "me")).put("isMe", true))
                .put(new JSONObject().put("ID", new JSONObject().put("participantID", "p")).put("firstName", "Peyton").put("fullName", "Peyton Lane"))
                .put(new JSONObject().put("ID", new JSONObject().put("participantID", "k")).put("firstName", "Kyle").put("fullName", "Kyle Harrison")));
    }
    private static JSONObject msg(String id, String from, String text, String mime) throws Exception {
        JSONArray info = new JSONArray();
        if (mime != null) info.put(new JSONObject().put("actionMessageID", id + "-p").put("mediaContent", new JSONObject().put("mimeType", mime).put("mediaName", id)));
        if (!text.isEmpty()) info.put(new JSONObject().put("messageContent", new JSONObject().put("content", text)));
        return new JSONObject().put("messageID", id).put("conversationID", "g").put("participantID", from).put("timestamp", T * 1000)
            .put("messageStatus", new JSONObject().put("status", from.equals("me") ? "OUTGOING_COMPLETE" : "INCOMING_COMPLETE")).put("messageInfo", info);
    }

    @Test public void transcriptNamesPeopleAndYou() throws Exception {
        List<JSONObject> m = Arrays.asList(
            msg("1", "p", "Dinner at 7 at Tortas Ahogadas?", null),
            msg("2", "k", "", "image/jpeg"),
            msg("3", "me", "I'm in.\nBringing Hannah", null));
        Summaries.Transcript t = Summaries.transcript(m, chat(), Summaries.BUDGET);
        assertEquals("Peyton: Dinner at 7 at Tortas Ahogadas?\nKyle: [photo]\nYou: I'm in. / Bringing Hannah", t.text);
        assertEquals(3, t.used); assertEquals(3, t.total);
    }
    @Test public void tooManyKeepsTheNewest() throws Exception {
        List<JSONObject> m = new ArrayList<>();
        for (int i = 0; i < 50; i++) m.add(msg("m" + i, i % 2 == 0 ? "p" : "k", "Message number " + i + " about the trip", null));
        Summaries.Transcript t = Summaries.transcript(m, chat(), 300);
        assertTrue(t.used < 50); assertEquals(50, t.total);
        assertTrue(t.text.endsWith("Message number 49 about the trip"));
        assertTrue(t.text.length() <= 300);
    }
    @Test public void answersBecomeBullets() {
        assertEquals("• Peyton set dinner for 7.\n• Kyle sent a photo.",
            Summaries.tidy("Here's a summary:\n\n* **Peyton** set dinner for 7.\n- Kyle sent a photo.\n"));
        assertEquals("• One\n• Two", Summaries.tidy("1. One\n2) Two"));
        assertEquals("Nothing much happened.", Summaries.tidy("Nothing much happened."));
        assertEquals("• Peyton asked you to bring the cooler.", Summaries.tidy("• You: Peyton asked you to bring the cooler."));
    }
    @Test public void theInstructionUsesGemmasTurns() {
        String p = Summaries.prefix("Torta \"Tots\"", true);
        assertTrue(p.startsWith("<start_of_turn>user\n"));
        assertTrue(p.contains("the group chat \"Torta  Tots\""));
        assertTrue(Summaries.SUFFIX.endsWith("<start_of_turn>model\n"));
        assertTrue(Summaries.prefix("Lake", true, "Will").contains("I'm the reader, Will:"));
    }
}
