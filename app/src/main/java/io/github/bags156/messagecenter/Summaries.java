package io.github.bags156.messagecenter;

import android.content.Context;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Catch-me-up: a few bullet points on what was said in a chat, written on this phone by the summary
 * model. The messages are turned into a plain transcript ("Name: words", "You: …"), newest kept when
 * there are too many, and the model is asked for 2 to 5 bullets with what concerns you first.
 */
final class Summaries {
    private Summaries() {}
    /** Characters of transcript the model reads at most (its window is small): about 1,100 words' worth. */
    static final int BUDGET = 4200;
    /** A message's words beyond this are cut (a long one shouldn't crowd out the rest). */
    static final int EACH = 280;

    /** What a summary covers: the transcript, and how many messages it has out of how many there were. */
    static final class Transcript {
        final String text; final int used, total;
        Transcript(String text, int used, int total) { this.text = text; this.used = used; this.total = total; }
    }

    /**
     * The messages as lines the model reads, oldest first: "You: …" for yours, the sender's first name
     * otherwise, attachments as "[photo]" and the like. Reactions, notices and empty messages are left
     * out. When they don't all fit in budget characters, the newest are kept.
     */
    static Transcript transcript(List<JSONObject> messages, JSONObject chat, int budget) {
        List<String> lines = new ArrayList<>(); int total = 0;
        boolean group = chat != null && PairedProtocol.other(chat) == null;
        JSONObject other = chat == null ? null : PairedProtocol.other(chat);
        String them = other == null ? "Them" : PairedProtocol.firstName(other);
        for (JSONObject m : messages) {
            String line = line(m, chat, group, them);
            if (line == null) continue;
            total++; lines.add(line);
        }
        List<String> kept = new ArrayList<>(); int used = 0;
        for (int i = lines.size() - 1; i >= 0; i--) {
            String l = lines.get(i);
            if (used + l.length() + 1 > budget && !kept.isEmpty()) break;
            kept.add(l); used += l.length() + 1;
        }
        Collections.reverse(kept);
        return new Transcript(String.join("\n", kept), kept.size(), total);
    }
    private static String line(JSONObject m, JSONObject chat, boolean group, String them) {
        try {
            if (m == null || PairedProtocol.notice(m) || CallLines.isCall(m)) return null;
            String words = PairedProtocol.text(m).trim();
            if (ChatText.tapback(words) != null) return null; // a reaction, not something said
            List<String> labels = new ArrayList<>();
            for (JSONObject a : PairedProtocol.media(m)) labels.add(PairedProtocol.mediaLabel(a));
            String what = words.replaceAll("\\s*\\n+\\s*", " / ");
            if (what.length() > EACH) what = what.substring(0, EACH).trim() + "…";
            String attached = labels.isEmpty() ? "" : "[" + PhotoBursts.summary(labels).toLowerCase(java.util.Locale.ROOT) + "]";
            String said = what.isEmpty() ? attached : attached.isEmpty() ? what : attached + " " + what;
            if (said.isEmpty()) return null;
            String who;
            if (PairedProtocol.outgoing(m, chat)) who = "You";
            else if (group) { who = PairedProtocol.personFirst(chat, m.optString("participantID"), m.optJSONObject("senderParticipant")).trim(); if (who.isEmpty()) who = "Someone"; }
            else who = them == null || them.trim().isEmpty() ? "Them" : them.trim();
            return who + ": " + said;
        } catch (RuntimeException e) { return null; }
    }

    /**
     * The instruction before the transcript (Gemma's chat format; the model adds nothing of its own before it).
     * reader: your first name when the chat knows it, so "Will, can you…" is understood as asked of you.
     */
    static String prefix(String chatTitle, boolean group, String reader) {
        String me = clean(reader);
        return "<start_of_turn>user\n"
            + "Below are recent text messages from " + (group ? "the group chat \"" + clean(chatTitle) + "\"" : "a conversation with " + clean(chatTitle)) + ". "
            + "I'm the reader" + (me.isEmpty() ? "" : ", " + me) + ": my own messages are the lines starting with \"You:\".\n"
            + "Summarize for me what was said, in 2 to 5 short bullet points, each starting with \"• \" and written as a plain sentence. "
            + "Say who said what by first name, and call me \"you\". Put first anything someone asked me or needs from me, then any plan, time or place I should know. "
            + "Use only what is in the messages. Don't add an introduction or a closing line.\n\nMessages:\n";
    }
    static String prefix(String chatTitle, boolean group) { return prefix(chatTitle, group, ""); }
    /** Your first name as this chat has it (Google sends it for you in some chats), or "". */
    static String reader(JSONObject chat) {
        if (chat == null) return "";
        org.json.JSONArray people = chat.optJSONArray("participants");
        if (people != null) for (int i = 0; i < people.length(); i++) {
            JSONObject p = people.optJSONObject(i); if (p == null || !p.optBoolean("isMe")) continue;
            String name = p.optString("firstName", "").trim(); if (name.isEmpty()) name = p.optString("fullName", "").trim();
            if (name.isEmpty() || !Character.isLetter(name.charAt(0))) return "";
            return name.split("\\s+")[0];
        }
        return "";
    }
    static final String SUFFIX = "<end_of_turn>\n<start_of_turn>model\n";
    private static String clean(String s) { return s == null ? "" : s.replaceAll("[\\r\\n\"<>]", " ").trim(); }

    /** The model's answer as bullets ("• …" a line), at most six; an answer without bullets comes back as it was said. */
    static String tidy(String answer) {
        if (answer == null) return "";
        List<String> bullets = new ArrayList<>(), other = new ArrayList<>();
        for (String raw : answer.replace("\r", "").split("\n")) {
            String l = raw.trim().replace("**", "");
            if (l.isEmpty()) continue;
            java.util.regex.Matcher b = java.util.regex.Pattern.compile("^(?:[•\\-*·]|\\d+[.)])\\s+(.*)$").matcher(l);
            // A bullet that copied the transcript's "You:" label: just the sentence.
            if (b.matches()) { String t = b.group(1).trim().replaceFirst("^(?i)(you|me)\\s*:\\s*", ""); if (!t.isEmpty()) bullets.add("• " + Character.toUpperCase(t.charAt(0)) + t.substring(1)); }
            else other.add(l);
        }
        if (bullets.isEmpty()) return String.join("\n", other).trim();
        return String.join("\n", bullets.subList(0, Math.min(6, bullets.size())));
    }

    /** A summary that couldn't be made, said for people. */
    static final class Problem extends Exception { Problem(String m) { super(m); } }

    /**
     * Summarizes on Translation.worker (the engine's thread). Fewer messages are tried when the model's
     * window is too small for what's given. Message text never leaves the phone.
     */
    static String summarize(Context c, List<JSONObject> messages, JSONObject chat, BooleanSupplier cancelled) throws Exception {
        if (!SummaryModel.ready(c)) throw new Problem("Download the summary model first.");
        boolean group = chat != null && PairedProtocol.other(chat) == null;
        String title = chat == null ? "this chat" : PairedProtocol.title(chat);
        long began = System.currentTimeMillis();
        for (int budget = BUDGET; budget >= 600; budget = budget * 2 / 3) {
            Transcript t = transcript(messages, chat, budget);
            if (t.used == 0) throw new Problem("There's nothing here to summarize yet.");
            byte[] answer;
            try { answer = QualityNative.translate(utf8(prefix(title, group, reader(chat))), utf8(t.text), utf8(SUFFIX), utf8(SummaryModel.file(c).getAbsolutePath()), cancelled); }
            catch (IllegalStateException e) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                String why = String.valueOf(e.getMessage());
                if (why.contains("took too long")) throw new Problem("Summarizing took too long. Try again in a moment.");
                if (why.contains("too long")) continue;                       // the transcript didn't fit: fewer messages
                throw new Problem("The summary couldn't be finished. Try again.");
            }
            catch (LinkageError e) { throw new Problem("The summary engine couldn't start on this phone."); }
            if (cancelled.getAsBoolean()) throw new CancellationException();
            if (answer == null) throw new Problem("The summary couldn't be finished. Try again.");
            String said = tidy(new String(answer, StandardCharsets.UTF_8));
            if (said.isEmpty()) throw new Problem("The summary came back empty. Try again.");
            try { long[] n = QualityNative.timing(); Diagnostics.note("Summary " + (System.currentTimeMillis() - began) + " ms: read " + n[1] + " tokens in " + n[3] + " ms, wrote " + n[2] + " in " + n[4] + " ms"); } catch (LinkageError ignored) {}
            lastCovered = t.used; lastTotal = t.total;
            return said;
        }
        throw new Problem("Those messages are too long to summarize.");
    }
    /** How many messages the last summary covered, of how many (for "Covers the latest 60 of 140"). */
    static volatile int lastCovered, lastTotal;
    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
