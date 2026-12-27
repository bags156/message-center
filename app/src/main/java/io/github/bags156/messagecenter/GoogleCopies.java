package io.github.bags156.messagecenter;

import android.app.Notification;
import android.content.Context;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Google Messages stays the phone's texting app, so a text shows two notifications: its and this app's. Once
 * this app has the same text, Google Messages' copy is cleared. Its newest line is compared in memory with
 * texts that reached this app in the last ten minutes, and nothing from it is kept. A copy that doesn't match
 * (this app hasn't got the text, the connection's down) stays, so a text is never left without a
 * notification. While Android Auto is connected, Google's copy stays too: the car may read that one.
 */
final class GoogleCopies {
    private GoogleCopies() {}
    static final long WINDOW_MS = 10 * 60_000L;
    private static final String KEY = "hide_google_copies";

    static boolean on(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE).getBoolean(KEY, true); }
    static void set(Context c, boolean on) { c.getSharedPreferences("paired", Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply(); }

    /** Texts that reached this app lately (in words for matching only; ten minutes, then forgotten). */
    private static final ArrayDeque<Seen> recent = new ArrayDeque<>();
    /** Google Messages' notifications not matched yet: their key, newest line and when. */
    private static final Map<String, Seen> waiting = new LinkedHashMap<>();
    static volatile int cleared;

    private static final class Seen {
        final String words; final boolean media; final long at;
        Seen(String words, boolean media, long at) { this.words = words; this.media = media; this.at = at; }
    }

    /** A new text reached this app: clear Google's copy if it's already showing. */
    static void arrived(Context c, JSONObject m) {
        if (m == null) return;
        String text = PairedProtocol.text(m);
        boolean media = text.isEmpty() && !PairedProtocol.body(m).isEmpty();
        if (text.isEmpty() && !media) return;
        long now = System.currentTimeMillis();
        String key = null;
        synchronized (GoogleCopies.class) {
            forget(now);
            recent.addLast(new Seen(words(text), media, now));
            while (recent.size() > 200) recent.removeFirst();
            for (Map.Entry<String, Seen> e : waiting.entrySet()) if (matches(e.getValue().words, words(text), media)) { key = e.getKey(); break; }
            if (key != null) waiting.remove(key);
        }
        if (key != null) clear(c, key);
    }

    /** From notification access: Google Messages posted a text's notification. */
    static void posted(Context c, StatusBarNotification sbn) {
        if (sbn == null || !MessageListener.GOOGLE_MESSAGES.equals(sbn.getPackageName()) || sbn.isOngoing()) return;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        if (!Notification.CATEGORY_MESSAGE.equals(n.category) && !n.extras.containsKey(Notification.EXTRA_MESSAGES)) return;
        String newest = words(newest(n));
        if (newest.isEmpty()) return;
        long now = System.currentTimeMillis(); boolean match = false;
        synchronized (GoogleCopies.class) {
            forget(now);
            for (Seen s : recent) if (matches(newest, s.words, s.media)) { match = true; break; }
            if (!match) waiting.put(sbn.getKey(), new Seen(newest, false, now));
            else waiting.remove(sbn.getKey());
        }
        if (match) clear(c, sbn.getKey());
    }

    private static void clear(Context c, String key) {
        if (!on(c) || CarLink.connected(c)) return;
        NotificationListenerService access = NowPlayingAccess.live;
        if (access == null) return;
        try { access.cancelNotification(key); cleared++; } catch (RuntimeException ignored) {}
    }

    private static void forget(long now) {
        while (!recent.isEmpty() && now - recent.peekFirst().at > WINDOW_MS) recent.removeFirst();
        for (Iterator<Seen> it = waiting.values().iterator(); it.hasNext(); ) if (now - it.next().at > WINDOW_MS) it.remove();
    }

    /** The newest line of a conversation notification. */
    private static String newest(Notification n) {
        Parcelable[] lines = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (lines != null && lines.length > 0) {
            java.util.List<Notification.MessagingStyle.Message> all = Notification.MessagingStyle.Message.getMessagesFromBundleArray(lines);
            for (int i = all.size() - 1; i >= 0; i--) { CharSequence t = all.get(i).getText(); if (t != null && t.length() > 0) return t.toString(); }
        }
        CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        return t == null ? "" : t.toString();
    }

    private static final Pattern MEDIA_WORDS = Pattern.compile("\\b(photo|photos|picture|pictures|image|images|video|videos|gif|sticker|voice|audio|attachment|file|contact|location)\\b");

    /** Lowercase, one space between words, no invisible characters. Plain Java. */
    static String words(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200F\\u2060\\uFEFF]", "");
        return t.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /**
     * Whether Google's newest line is the text this app got. A long text Google cut short still matches by its
     * start; a photo with nothing typed matches Google's "Photo" (or similar short label). Plain Java.
     */
    static boolean matches(String google, String ours, boolean oursIsMedia) {
        if (google.isEmpty()) return false;
        if (oursIsMedia) return google.split(" ").length <= 4 && MEDIA_WORDS.matcher(google).find();
        if (ours.isEmpty()) return false;
        if (google.equals(ours)) return true;
        String g = google.replaceAll("(\\.\\.\\.|…)$", "").trim(); // cut short (words() turns "…" into "...")
        return g.length() >= 20 && ours.startsWith(g) || ours.length() >= 20 && g.startsWith(ours);
    }
}
