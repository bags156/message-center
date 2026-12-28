package io.github.bags156.messagecenter;

import java.util.Set;

/**
 * Words for how a reply from a notification went: the line its notification shows next to your
 * reply, and the journal's note (numbers and reasons only, never what you said).
 */
final class ReplyOutcome {
    static final String SENT = "sent", WAITING = "waiting", RETRY = "retry", UNSURE = "unsure", FAILED = "failed";

    private ReplyOutcome() {}

    /** What the notification adds after your reply; null when nothing needs adding (it went). */
    static String note(String kind) {
        switch (kind) {
            case SENT: return null;
            case WAITING: return "will send when connected";
            case RETRY: return "will send when the signal's back";
            case UNSURE: return "sent to Google, waiting to confirm delivery";
            default: return "not sent, open the chat to retry";
        }
    }

    /** A reply that didn't go is shown even if its notification was dismissed; the rest only update one still showing. */
    static boolean always(String kind) { return FAILED.equals(kind); }

    static String journal(String kind, long secs, String error) {
        switch (kind) {
            case SENT: return "sent " + secs + " s after it arrived";
            case WAITING: return "waiting for the connection";
            case RETRY: return "no signal, trying again";
            case UNSURE: return "Google didn't answer (" + secs + " s)";
            default: return "not sent (" + shortError(error) + ")";
        }
    }

    /** A reply action that came with no text: which fields came instead, so a mismatch shows. */
    static String empty(Set<String> fields, String key) {
        if (fields == null) return "no reply in it";
        if (fields.contains(key)) return "an empty reply";
        StringBuilder names = new StringBuilder();
        int n = 0;
        for (String f : fields) { if (n++ == 3) { names.append(", …"); break; } if (names.length() > 0) names.append(", "); names.append(f.length() > 30 ? f.substring(0, 30) : f); }
        return fields.isEmpty() ? "an empty reply" : "no text under \"" + key + "\" (came as: " + names + ")";
    }

    private static String shortError(String e) {
        if (e == null || e.trim().isEmpty()) return "no reason given";
        String one = e.trim().replace('\n', ' ');
        return one.length() > 80 ? one.substring(0, 80) + "…" : one;
    }
}
