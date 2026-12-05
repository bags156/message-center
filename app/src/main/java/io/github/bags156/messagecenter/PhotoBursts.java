package io.github.bags156.messagecenter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Several photos sent together arrive as one message each. In a notification they're one line
 * ("5 photos") that alerts once, like an iPhone shows them: each that follows within a few minutes
 * of the last, from the same person with nothing typed, joins it.
 */
final class PhotoBursts {
    private PhotoBursts() {}
    /** How long after the last one the next still counts as part of the same batch. */
    static final long GAP_MS = 3 * 60_000L;
    /** The attachment labels a joined line holds ("Photo", "Photo", "Video"). */
    static final String KEY = "_burst";

    /** A message with attachments and nothing typed. */
    static boolean attachmentsOnly(JSONObject m) {
        return m != null && PairedProtocol.text(m).trim().isEmpty() && !PairedProtocol.media(m).isEmpty();
    }
    /** Whether m, just arrived, joins the line before it: both theirs, from the same person, attachments only, close together. */
    static boolean continues(JSONObject before, JSONObject m, JSONObject chat) {
        if (before == null || m == null || PairedProtocol.outgoing(before, chat) || PairedProtocol.outgoing(m, chat)) return false;
        if (!attachmentsOnly(before) || !attachmentsOnly(m)) return false;
        String a = before.optString("participantID"), b = m.optString("participantID");
        if (a.isEmpty() || !a.equals(b)) return false;
        long gap = PairedProtocol.time(m) - PairedProtocol.time(before);
        return gap >= -GAP_MS && gap <= GAP_MS;
    }
    /** m, standing for the whole batch so far: a copy carrying every attachment's label. */
    static JSONObject join(JSONObject before, JSONObject m) {
        try {
            JSONObject joined = new JSONObject(m.toString()); JSONArray labels = new JSONArray();
            for (String l : labels(before)) labels.put(l);
            for (String l : labels(m)) labels.put(l);
            return joined.put(KEY, labels);
        } catch (Exception e) { return m; }
    }
    /** How many attachments a line stands for (1 for an ordinary message). */
    static int size(JSONObject m) { JSONArray a = m == null ? null : m.optJSONArray(KEY); return a == null ? 1 : Math.max(1, a.length()); }
    static List<String> labels(JSONObject m) {
        List<String> out = new ArrayList<>(); JSONArray a = m.optJSONArray(KEY);
        if (a != null) { for (int i = 0; i < a.length(); i++) out.add(a.optString(i)); return out; }
        for (JSONObject media : PairedProtocol.media(m)) out.add(PairedProtocol.mediaLabel(media));
        return out;
    }
    /** "5 photos", "3 photos and a video", "Photo": what a batch holds. */
    static String summary(List<String> labels) {
        if (labels.isEmpty()) return "";
        if (labels.size() == 1) return labels.get(0);
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (String l : labels) kinds.merge(kind(l), 1, Integer::sum);
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Integer> k : kinds.entrySet()) parts.add(count(k.getValue(), k.getKey()));
        if (parts.size() > 2) return labels.size() + " attachments";
        return String.join(" and ", parts);
    }
    private static String kind(String label) {
        return switch (label) { case "Photo", "GIF", "Video", "Voice message", "Contact", "Location" -> label; default -> "File"; };
    }
    private static String count(int n, String kind) {
        String one = switch (kind) { case "Photo" -> "photo"; case "GIF" -> "GIF"; case "Video" -> "video"; case "Voice message" -> "voice message"; case "Contact" -> "contact"; case "Location" -> "location"; default -> "file"; };
        if (n == 1) return (one.equals("GIF") ? "a " : one.matches("[aeiou].*") ? "an " : "a ") + one;
        return n + " " + one + "s";
    }
}
