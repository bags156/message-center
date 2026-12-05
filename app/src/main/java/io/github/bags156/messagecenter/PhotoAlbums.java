package io.github.bags156.messagecenter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Photos sent together arrive as one message each. In a chat they're one album, like an iPhone
 * shows them: photos and videos with nothing typed, from the same person, each within a few
 * minutes of the one before, join into one grid you tap to open and swipe through.
 */
final class PhotoAlbums {
    private PhotoAlbums() {}
    static final long GAP_MS = 3 * 60_000L;
    /** On an album: the messages in it, oldest first. The album otherwise is its newest message. */
    static final String MEMBERS = "_album";
    /** On an album: its first message's id (so it keeps its place, and doesn't slide in again, as photos join it). */
    static final String FIRST = "_albumFirst";

    /** Photos or videos and nothing else: no text, place, effect, or reply. */
    static boolean visualOnly(JSONObject m) {
        if (m == null || !PairedProtocol.text(m).trim().isEmpty() || PairedProtocol.location(m) != null || !PairedProtocol.effect(m).isEmpty() || ReplyReferences.isReply(m)) return false;
        List<JSONObject> media = PairedProtocol.media(m);
        if (media.isEmpty()) return false;
        for (JSONObject a : media) { String k = PairedProtocol.mediaKind(a); if (!(k.equals("image") || k.equals("video")) || PairedProtocol.contactCard(a)) return false; }
        return true;
    }
    /** Whether next joins an album that ends with before. */
    static boolean together(JSONObject before, JSONObject next, JSONObject chat) {
        if (!visualOnly(before) || !visualOnly(next)) return false;
        boolean out = PairedProtocol.outgoing(before, chat);
        if (out != PairedProtocol.outgoing(next, chat)) return false;
        if (!out) { String a = before.optString("participantID"); if (a.isEmpty() || !a.equals(next.optString("participantID"))) return false; }
        long gap = PairedProtocol.time(next) - PairedProtocol.time(before);
        return gap >= 0 && gap <= GAP_MS;
    }
    /**
     * The chat's messages with each run of photos sent together as one album. A message that has to be
     * shown on its own (reacted to, or failed to send) ends the album it's in.
     */
    static List<JSONObject> join(List<JSONObject> messages, JSONObject chat, Predicate<JSONObject> endsAlbum) {
        List<JSONObject> out = new ArrayList<>(); int n = messages.size();
        for (int i = 0; i < n; ) {
            int j = i;
            while (j + 1 < n && !endsAlbum.test(messages.get(j)) && together(messages.get(j), messages.get(j + 1), chat)) j++;
            if (j == i) { out.add(messages.get(i)); i++; continue; }
            JSONObject last = messages.get(j), album = new JSONObject();
            try {
                for (Iterator<String> k = last.keys(); k.hasNext(); ) { String key = k.next(); album.put(key, last.opt(key)); }
                JSONArray members = new JSONArray(); for (int k = i; k <= j; k++) members.put(messages.get(k));
                album.put(MEMBERS, members).put(FIRST, messages.get(i).optString("messageID"));
                out.add(album);
            } catch (Exception e) { for (int k = i; k <= j; k++) out.add(messages.get(k)); }
            i = j + 1;
        }
        return out;
    }
    /** The messages an album holds (just m for any other message). */
    static List<JSONObject> members(JSONObject m) {
        List<JSONObject> out = new ArrayList<>(); JSONArray a = m.optJSONArray(MEMBERS);
        if (a == null) { out.add(m); return out; }
        for (int i = 0; i < a.length(); i++) { JSONObject x = a.optJSONObject(i); if (x != null) out.add(x); }
        return out;
    }
}
