package io.github.bags156.messagecenter;

import android.content.Context;
import android.os.Handler;

import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android Auto reads messages aloud. One in another language is translated first, into the language
 * you read in, so it's read out in that language. The translations are kept here by message for the
 * notification (and saved with the chat's other translations, so the chat shows them too).
 */
final class CarReading {
    private CarReading() {}

    /** How long a message waits for its translation before it's read out as written. */
    static final long WAIT_MS = 20_000;

    private static final Map<String, String[]> said = Collections.synchronizedMap(new LinkedHashMap<String, String[]>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String[]> e) { return size() > 100; }
    });

    /** The words a message is translated from: what was said, without a quoted reply around it. */
    static String words(JSONObject m) {
        String words = PairedProtocol.text(m), fallback = ChatText.replyFallbackBody(words);
        return fallback == null ? words : fallback;
    }

    static void keep(String message, String words, String text) {
        if (message != null && !message.isEmpty()) said.put(message, new String[]{words, text});
    }

    /** This message's translation, or null if it has none (or was edited since). */
    static String text(JSONObject m) {
        String[] t = said.get(m.optString("messageID"));
        return t != null && t[0].equals(words(m)) ? t[1] : null;
    }

    /** What the notification says for this message: its translation in place of what was written, keeping a reply's ↩. */
    static String readOut(String written, String translation) {
        if (translation == null) return written;
        return written != null && written.startsWith("↩ ") ? "↩ " + translation : translation;
    }

    /**
     * In the car, starts translating a message in another language before it's read out. post runs once,
     * on the main thread: when the translation is ready, or after WAIT_MS if it isn't (read as written);
     * update runs if the translation comes after that. False, and neither runs, when the message isn't
     * one to translate: not in the car, no reading language, kept off the car, words hidden, or not one
     * the chat would translate on its own.
     */
    static boolean start(Context c, String chatId, JSONObject m, JSONObject chat, Handler main, Runnable post, Runnable update) {
        ChatSettings settings = new ChatSettings(c);
        String target = settings.readLanguage();
        if (target.isEmpty() || !CarLink.connected(c) || settings.hiddenFromCar(chatId) || !NotificationPrivacy.showText(c, chatId)) return false;
        String words = words(m), mid = m.optString("messageID"), hint = settings.sendLanguage(chatId);
        if (mid.isEmpty() || Effects.INK.equals(PairedProtocol.effect(m))
            || !TranslationPlan.automatic(words, PairedProtocol.outgoing(m, chat), PairedProtocol.notice(m))) return false;
        Context app = c.getApplicationContext();
        AtomicBoolean posted = new AtomicBoolean();
        Runnable asWritten = () -> { if (posted.compareAndSet(false, true)) post.run(); };
        main.postDelayed(asWritten, WAIT_MS);
        Translation.worker.urgent(() -> {
            String text = null, from = "";
            try {
                from = Translation.readFrom(app, words, hint, target);
                if (!from.isEmpty() && !from.equals(target)) {
                    Translation.Result r = Translation.translate(app, words, from, target, step -> {}, () -> false);
                    if (!TranslationPlan.unchanged(words, r.text)) text = r.text;
                }
            } catch (Exception e) { Diagnostics.note("Car read-out kept as written: " + e.getClass().getSimpleName()); }
            if (text != null) {
                keep(mid, words, text);
                SavedTranslations.save(app, chatId, mid, target, Translation.engineKey(app), true, words, text, Translation.label(from));
            }
            boolean translated = text != null;
            main.post(() -> {
                main.removeCallbacks(asWritten);
                if (posted.compareAndSet(false, true)) post.run();
                else if (translated) update.run();
            });
        });
        return true;
    }

    static void clear() { said.clear(); }
}
