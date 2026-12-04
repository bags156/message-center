package io.github.bags156.messagecenter;

import android.content.Context;

import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * A message in another language is translated as soon as it arrives (behind anything you're
 * waiting on), so the chat, its notification and the side panel already show it in the language
 * you read in. Saved with the chat's other translations, so opening the chat doesn't translate it again.
 */
final class ArrivalTranslation {
    private ArrivalTranslation() {}

    /** Messages sent longer ago than this (catching up after a long time offline) are left for the chat to translate. */
    static final long RECENT_MS = 2L * 24 * 60 * 60 * 1000;
    /** Times a translation steps aside for something you're waiting on before it's left for the chat. */
    private static final int STEP_ASIDE = 3;

    private static final Set<String> tried = Collections.newSetFromMap(Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(64, .75f, false) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 500; }
    }));

    /**
     * Starts translating a message that just arrived, if it's one the chat would translate on its own.
     * translated runs (on the translation thread) once it's saved. False when there's nothing to do.
     */
    static boolean start(Context c, String chatId, JSONObject m, JSONObject chat, Runnable translated) {
        ChatSettings settings = new ChatSettings(c);
        String target = settings.readLanguage();
        if (target.isEmpty()) return false;
        String words = CarReading.words(m), mid = m.optString("messageID");
        if (mid.isEmpty() || Effects.INK.equals(PairedProtocol.effect(m)) || PairedProtocol.time(m) < System.currentTimeMillis() - RECENT_MS
            || !TranslationPlan.automatic(words, PairedProtocol.outgoing(m, chat), PairedProtocol.notice(m))) return false;
        Context app = c.getApplicationContext();
        String engine = Translation.engineKey(app), key = mid + '\u0000' + target + '\u0000' + engine;
        if (!tried.add(key)) return false;
        Translation.worker.execute(new Runnable() {
            int asides;
            @Override public void run() {
                try {
                    SavedTranslations.Saved saved = SavedTranslations.one(app, mid);
                    if (saved != null && SavedTranslations.applies(saved, words, target, engine)) return; // the car or the chat got there first
                    String from = Translation.readFrom(app, words, settings.sendLanguage(chatId), target);
                    if (from.isEmpty() || from.equals(target)) return;
                    Translation.Result r = Translation.translate(app, words, from, target, step -> {}, Translation.worker::urgentWaiting);
                    if (TranslationPlan.unchanged(words, r.text)) return;
                    CarReading.keep(mid, words, r.text);
                    SavedTranslations.save(app, chatId, mid, target, engine, true, words, r.text, Translation.label(from));
                    translated.run();
                } catch (java.util.concurrent.CancellationException e) {
                    // Something you're waiting on came first: back of the line, a few times; then the chat translates it when opened.
                    if (++asides <= STEP_ASIDE) Translation.worker.execute(this); else tried.remove(key);
                } catch (Translation.NeedsData e) {
                    tried.remove(key); // a language download waiting for Wi-Fi: the chat asks
                } catch (Exception e) {
                    Diagnostics.note("Arriving message left untranslated: " + e.getClass().getSimpleName());
                }
            }
        });
        return true;
    }
}
