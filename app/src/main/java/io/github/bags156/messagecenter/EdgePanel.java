package io.github.bags156.messagecenter;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The side panel: a slim handle on the screen, over any app. Swipe in from it (or tap it) and a
 * panel slides out with your conversations, pinned ones first and the rest newest first, unread
 * ones highlighted, with contact photos and previews in the language you read in; tap one to reply
 * in a small floating window, or open the app. The handle can show how many are unread, and you can
 * drag it anywhere: let go near an edge and it sits flush with it. In place of bubbles, the handle
 * shows the faces of who's waiting for a reply (a new text, or a reminder you set from the panel),
 * fading in the same steps as chat heads, and can peek at a new text for a few seconds. Off until turned on; needs
 * "display over other apps" (as chat heads do). Its short stretch of the edge is kept from Android's
 * Back gesture, which works as usual everywhere else.
 */
final class EdgePanel {
    private EdgePanel() {}
    /** Opens the inbox showing unread conversations only (PairedActivity). */
    static final String OPEN = "io.github.bags156.messagecenter.OPEN_UNREAD";
    static final String KEY = "edge_panel", SIDE = "edge_side", SPOT = "edge_y", IN = "edge_in", COUNT = "edge_count";
    /** Set once the panel has been put back to off (1.5.106 turned it on for people who'd had the pill). */
    private static final String DEFAULT_OFF = "edge_default_off";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService reads = CpuUse.one("panel");
    private static Context app;
    private static WindowManager windows;
    private static FrameLayout handle;
    private static View bar;
    private static TextView badge;
    private static FrameLayout panel;
    /** The peek at a new text. */
    private static View peek;
    private static JSONObject peeking;
    /** Missed (newest first) and their chats; the panel's tab ("missed" or "all"); and the Missed set last shown, so a new one opens on Missed. */
    private static List<EdgePanelPlan.Missed> missedList = new ArrayList<>();
    private static Map<String, JSONObject> missedChats = new HashMap<>();
    private static String tabShown = "all", seenMissed = "";
    private static TextView missedChip, allChip;
    /** Chats with a reminder set, for the bell on their rows. */
    private static java.util.Set<String> bells = new java.util.HashSet<>();
    /** A reminder menu open over the panel, and the dimming behind it. */
    private static View menu, menuScrim;
    /** Behind the open panel, over everything else: a tap there only closes the panel (it doesn't also reach the app underneath). */
    private static View backdrop;
    private static BroadcastReceiver watcher;
    private static List<JSONObject> conversations = new ArrayList<>();
    /** Unread chats on the handle (not muted or snoozed ones), and all unread for the panel's title. */
    private static int count, unread;
    /** Conversations listed besides the pinned ones. */
    static final int LIMIT = 50;
    /** Previews in another language are translated for this many rows from the top, while the panel's open. */
    static final int TRANSLATE_ROWS = 12;
    /** Worked out off the main thread for the listed chats: photos (or initials) and preview lines. */
    private static Map<String, Bitmap> faces = new HashMap<>();
    private static Map<String, Preview> lines = new HashMap<>();
    private static String drawn = "";
    private static LinearLayout items;
    private static TextView title;
    /** Whether the panel is open (read by background translations, which stop when it closes). */
    private static volatile boolean shown;
    private static final Set<String> tried = Collections.synchronizedSet(new HashSet<>());

    /** A row's second line, and whether it's a translation (or, for one you sent translated, what you wrote). */
    static final class Preview {
        final String text; final boolean translated;
        Preview(String text, boolean translated) { this.text = text; this.translated = translated; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }
    static boolean enabled(Context c) { return prefs(c).getBoolean(KEY, false); }
    static boolean onRight(Context c) { return !"left".equals(prefs(c).getString(SIDE, "right")); }
    /** How far down the edge the handle sits, as a percent of the screen's height. */
    static int spot(Context c) { return EdgePanelPlan.clampSpot(prefs(c).getInt(SPOT, EdgePanelPlan.DEFAULT_SPOT)); }
    /** How far in from its edge, in thousandths of the screen's width; 0 is flush with the edge. */
    /** Whether the handle shows the number of unread chats. */
    static boolean showsCount(Context c) { return prefs(c).getBoolean(COUNT, true); }
    /** Whether new messages stop popping up as banners while the panel's on (the handle shows them). Off unless you turn it on. */
    static final String HIDE_BANNERS = "edge_hide_banners";
    /** While the panel is on, new messages don't pop up as banners: the panel (and its peek) shows them instead. (There's no setting for it any more.) */
    static boolean hidesBanners(Context c) { return true; }
    static boolean overlayAllowed(Context c) { return Settings.canDrawOverlays(c); }
    static boolean showing() { return handle != null; }
    static boolean panelOpen() { return panel != null && !warming; }

    static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean(KEY, on).apply(); show(c); }
    static void setSide(Context c, boolean right) { prefs(c).edit().putString(SIDE, right ? "right" : "left").remove(IN).apply(); show(c); }
    static void resetSpot(Context c) { prefs(c).edit().remove(SPOT).remove(IN).remove(SIDE).apply(); show(c); }
    static void setShowsCount(Context c, boolean on) { prefs(c).edit().putBoolean(COUNT, on).apply(); main.post(EdgePanel::showCount); }

    /**
     * The panel is off until you turn it on: once, it's put back to off for people 1.5.106 turned it
     * on for because they'd had the hourly unread pill. What the pill left behind is cleared: its
     * settings, its notification category and any alarm still set.
     */
    static void migrate(Context context) {
        Context c = context.getApplicationContext(); SharedPreferences p = prefs(c);
        if (!p.getBoolean(DEFAULT_OFF, false)) { p.edit().putBoolean(KEY, false).putBoolean(DEFAULT_OFF, true).apply(); hide(); }
        if (!p.contains("hourly_unread") && !p.contains("hourly_width")) return;
        SharedPreferences.Editor edit = p.edit();
        for (String k : new String[]{"hourly_unread", "hourly_camera", "hourly_width", "hourly_height", "hourly_x", "hourly_y", "hourly_radius", "hourly_opacity"}) edit.remove(k);
        edit.apply();
        c.getSharedPreferences("hourly-unread", Context.MODE_PRIVATE).edit().clear().apply();
        try { c.getSystemService(android.app.NotificationManager.class).deleteNotificationChannel("hourly-unread"); } catch (Exception ignored) { /* never made */ }
        android.app.AlarmManager alarms = c.getSystemService(android.app.AlarmManager.class);
        ComponentName gone = new ComponentName(c.getPackageName(), c.getPackageName() + ".HourlyUnread");
        int[] codes = {0x4873, 0x4874}; String[] actions = {"io.github.bags156.messagecenter.HOURLY_UNREAD", "io.github.bags156.messagecenter.EXPIRE_HOURLY_UNREAD"};
        for (int i = 0; i < codes.length; i++) {
            android.app.PendingIntent old = android.app.PendingIntent.getBroadcast(c, codes[i], new Intent().setComponent(gone).setAction(actions[i]),
                android.app.PendingIntent.FLAG_NO_CREATE | android.app.PendingIntent.FLAG_IMMUTABLE);
            if (old != null) { alarms.cancel(old); old.cancel(); }
        }
        Diagnostics.note("Hourly unread pill removed");
    }

    /** Puts the handle up, or takes it down, to match the setting and permission. Any thread. */
    static void show(Context context) {
        Context c = context.getApplicationContext();
        Runnable apply = () -> {
            if (!enabled(c) || !overlayAllowed(c) || !new SessionVault(c).exists()) { hide(); return; }
            closePanel(); detachHandle(); attachHandle(c); watch(c); refresh(c);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run(); else main.post(apply);
    }

    /** Takes the handle and panel down (turned off, permission withdrawn, or the connection stopped). */
    static void hide() {
        Runnable apply = () -> {
            closePanel(); detachHandle();
            if (watcher != null && app != null) { try { app.unregisterReceiver(watcher); } catch (Exception ignored) { /* already gone */ } watcher = null; }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run(); else main.post(apply);
    }

    /** Counts again (and redraws an open panel). Cheap; called when chats change. Any thread. */
    static void refresh(Context context) {
        Context c = context.getApplicationContext();
        if (handle == null && !panelOpen()) { reattach(c); return; }
        reads.execute(() -> {
            List<JSONObject> chats = new ArrayList<>(); int loud = 0, all = 0;
            Map<String, Bitmap> f = new HashMap<>(); Map<String, Preview> l = new HashMap<>(); List<String[]> todo = new ArrayList<>(); List<String> unknown = new ArrayList<>(); Map<String, Long> unknownAt = new HashMap<>();
            List<EdgePanelPlan.Missed> missing = new ArrayList<>(); Map<String, JSONObject> missingChats = new HashMap<>();
            Map<String, Long> reminders = EdgeReminders.reminders(c), dismissed = EdgeReminders.dismissed(c), wasMissed = EdgeReminders.missedAt(c);
            Outbox outbox = new Outbox(c);
            java.util.Set<String> reminded = new java.util.HashSet<>(reminders.keySet());
            ChatSettings settings = new ChatSettings(c); String target = settings.readLanguage();
            PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
            PairedStore store = shared == null ? own : shared;
            long now = System.currentTimeMillis();
            try {
                int others = 0;
                List<EdgePanelPlan.Facts> facts = new ArrayList<>(); java.util.Set<String> known = new java.util.HashSet<>();
                boolean lookBack = EdgeReminders.missed(c);
                for (JSONObject chat : panelChats(store, settings)) {
                    boolean pinned = settings.pinned(chat), isUnread = settings.unread(chat), quiet = quietChat(c, chat);
                    String id = chat.optString("conversationID");
                    if (isUnread) { all++; if (!quiet) loud++; }
                    if (pinned || others++ < LIMIT) chats.add(chat);
                    // Missed looks back a week: what this chat's newest message is, and whether it's yours.
                    if (lookBack && (PairedProtocol.time(chat) >= now - EdgePanelPlan.MISSED_DAYS_MS || reminders.containsKey(id))) {
                        List<JSONObject> recent = store.messages(id, 8);
                        JSONObject m = lastWord(recent, chat);
                        long at = m == null ? PairedProtocol.time(chat) : Math.max(PairedProtocol.time(m), 1);
                        boolean incoming = m != null && !PairedProtocol.outgoing(m, chat) && !answered(chat, m, outbox);
                        // Automated senders and promotions (short codes, toll-free numbers, businesses, "Reply STOP to opt out")
                        // don't count as missed: they don't need an answer.
                        boolean leftOut = quiet || automated(chat, settings, recent);
                        // Unread only counts when they have the last word: not for a reaction to your message, or one you've answered.
                        facts.add(new EdgePanelPlan.Facts(id, isUnread && (m == null || incoming), leftOut, incoming, at, m == null ? "" : CarReading.words(m),
                            dismissed.getOrDefault(id, 0L), reminders.getOrDefault(id, 0L), wasMissed.getOrDefault(id, 0L)));
                        known.add(id); missingChats.put(id, chat);
                    }
                }
                // A reminder on a chat that isn't listed (archived since, say) still comes up.
                if (lookBack) for (Map.Entry<String, Long> r : reminders.entrySet()) if (!known.contains(r.getKey())) {
                    JSONObject chat = store.chat(r.getKey()); if (chat == null) continue;
                    facts.add(new EdgePanelPlan.Facts(r.getKey(), false, false, false, PairedProtocol.time(chat), "", 0, r.getValue())); missingChats.put(r.getKey(), chat);
                }
                if (lookBack) {
                    missing.addAll(EdgePanelPlan.missed(facts, now));
                    // Remembered, so one that's read since stays under Missed until you answer (or dismiss it).
                    Map<String, Long> under = new HashMap<>();
                    for (EdgePanelPlan.Missed x : missing) if (x.why == EdgePanelPlan.UNREAD || x.why == EdgePanelPlan.UNANSWERED) under.put(x.id, x.at);
                    EdgeReminders.setMissedAt(c, under);
                }
                int px = dp(c, 36);
                java.util.LinkedHashMap<String, JSONObject> drawnChats = new java.util.LinkedHashMap<>();
                for (JSONObject chat : chats) drawnChats.put(chat.optString("conversationID"), chat);
                for (EdgePanelPlan.Missed x : missing) drawnChats.putIfAbsent(x.id, missingChats.get(x.id));
                int i = 0;
                for (JSONObject chat : drawnChats.values()) {
                    String id = chat.optString("conversationID");
                    // Worked out even while the phone's locked (each row still shows only what privacy allows as
                    // it's drawn), so unlocking has them ready rather than loading as the panel comes out.
                    if (!NotificationPrivacy.NONE.equals(NotificationPrivacy.chosen(c, id))) { Bitmap b = face(c, chat, px); if (b != null) f.put(id, b); }
                    if (NotificationPrivacy.ALL.equals(NotificationPrivacy.chosen(c, id))) l.put(id, preview(c, store, settings, chat, target, i < TRANSLATE_ROWS ? todo : null, i < TRANSLATE_ROWS ? unknown : null));
                    if (unknown.contains(id)) unknownAt.put(id, PairedProtocol.time(chat));
                    i++;
                }
            } catch (Exception e) { Diagnostics.note("Side panel couldn't list chats: " + e.getClass().getSimpleName()); return; }
            finally { if (own != null) own.close(); }
            if (shown && !warming && !NotificationPrivacy.locked(c) && !todo.isEmpty()) translate(c, todo, target); // not for the hidden standby panel
            if (shown) for (String id : unknown) loadNewest(c, id, unknownAt.getOrDefault(id, 0L));
            int counted = loud, total = all;
            StringBuilder missedKey = new StringBuilder(); for (EdgePanelPlan.Missed x : missing) missedKey.append(x.id).append(':').append(x.why).append(',');
            String next = key(c, chats, l, f) + reminded + "|" + missedKey + "|" + loading;
            main.post(() -> {
                boolean changed = !next.equals(drawn);
                conversations = chats; faces = f; lines = l; count = counted; unread = total; bells = reminded;
                missedList = missing; missedChats = missingChats; showCount(); heal();
                if (peek != null && peeking != null) updatePeek();
                if (panel != null && changed) redraw(c);
            });
        });
    }

    private static String key(Context c, List<JSONObject> chats, Map<String, Preview> l, Map<String, Bitmap> f) {
        ChatSettings settings = new ChatSettings(c);
        // Locking or unlocking changes what rows may show, so it's a change to draw.
        StringBuilder k = new StringBuilder(NotificationPrivacy.locked(c) ? "locked\n" : "");
        for (JSONObject chat : chats) {
            String id = chat.optString("conversationID"); Preview p = l.get(id); Bitmap b = f.get(id);
            k.append(id).append('@').append(PairedProtocol.time(chat)).append(settings.unread(chat) ? 'u' : '-').append(settings.pinned(chat) ? 'p' : '-')
                .append(p == null ? "" : p.text).append('|').append(b == null ? 0 : b.getGenerationId()).append('\n');
        }
        return k.toString();
    }
    /**
     * Your conversations, as the inbox has them: pinned first, then the rest newest first. A chat
     * snoozed privately (visitors around, say) is left out entirely.
     */
    private static List<JSONObject> panelChats(PairedStore store, ChatSettings settings) {
        List<JSONObject> result = new ArrayList<>();
        for (JSONObject chat : store.chats("", 1)) if (!settings.snoozedPrivately(chat.optString("conversationID"))) result.add(chat);
        return InboxOrder.sort(result, settings::pinned);
    }

    /** Round photos already made, by what they were made from (so the same photo isn't redrawn, or the panel redrawn for it). */
    private static final android.util.LruCache<String, Bitmap> round = new android.util.LruCache<>(90);
    /**
     * The message that has the last word in a chat, for Missed: a reaction ("Laughed at “…”", shown as
     * 😂 to “…”) isn't something to answer, so it's passed over for what came before it.
     */
    private static JSONObject lastWord(List<JSONObject> recent, JSONObject chat) { // recent: oldest first
        for (int i = recent.size() - 1; i >= 0; i--) {
            JSONObject m = recent.get(i);
            if (PairedProtocol.outgoing(m, chat)) return m;
            if (PairedProtocol.notice(m) || ChatText.tapback(PairedProtocol.text(m)) != null) continue;
            return m;
        }
        return recent.isEmpty() ? null : recent.get(recent.size() - 1);
    }
    /** Answered without a message after it: you reacted to it, or your reply is still on its way (sending, held for undo, translating). */
    private static boolean answered(JSONObject chat, JSONObject m, Outbox outbox) {
        for (String[] r : PairedProtocol.reactors(m)) { JSONObject p = PairedProtocol.participant(chat, r[1]); if (p != null && p.optBoolean("isMe")) return true; }
        long at = PairedProtocol.time(m);
        for (JSONObject o : outbox.forChat(chat.optString("conversationID")))
            if (!Outbox.FAILED.equals(o.optString("state")) && o.optLong("created", Long.MAX_VALUE) >= at) return true;
        return false;
    }

    /** A text from an automated sender (a short code like your carrier's 456) that isn't in your contacts or pinned. */
    private static boolean automated(JSONObject chat, ChatSettings settings, List<JSONObject> recent) {
        if (settings.pinned(chat) || Avatars.isGroup(chat)) return false;
        JSONObject other = PairedProtocol.other(chat);
        if (other != null && !PairedProtocol.known(other) && SmartText.businessSender(PairedProtocol.number(other))) return true;
        return PairedProtocol.promotional(recent, chat);
    }

    /** The chat's photo as the inbox shows it (a group's own photo or its members'), or a colored initial; round. */
    private static Bitmap face(Context c, JSONObject chat, int px) {
        try {
            Bitmap source; String key;
            JSONObject other = PairedProtocol.other(chat);
            if (Avatars.isGroup(chat)) source = Avatars.group(c, chat, px);
            else source = Avatars.face(c, PairedProtocol.participantID(other), px);
            if (source != null) key = "p" + System.identityHashCode(source) + ":" + source.getGenerationId() + ":" + px;
            else {
                String title = PairedProtocol.title(chat), hex = other != null ? other.optString("avatarHexColor", "") : "";
                if (hex.isEmpty()) hex = chat.optString("avatarHexColor", "");
                String letter = PairedProtocol.initial(title); int color = PairedProtocol.color(hex, Avatars.fallbackColor(title));
                key = "i" + letter + ":" + color + ":" + px;
                Bitmap hit = round.get(key); if (hit != null) return hit;
                Bitmap made = Avatars.initial(letter, color, px); round.put(key, made); return made;
            }
            Bitmap hit = round.get(key); if (hit != null) return hit;
            Bitmap made = Avatars.circle(source, px); round.put(key, made); return made;
        } catch (Exception e) { return null; }
    }

    /**
     * What a row's second line says: who sent the newest message (You, or in a group their first name),
     * then the message, in the language you read in when it's been translated (and, for one you sent
     * translated, what you wrote). Google leaves its preview empty for some messages (a photo on its own,
     * say): then it's the newest message saved here ("Photo"), and if that isn't the newest, its id goes in
     * unknown to be fetched. One that hasn't been translated yet is added to todo (chat, message, words,
     * the chat's language) when todo isn't null.
     */
    private static Preview preview(Context c, PairedStore store, ChatSettings settings, JSONObject chat, String target, List<String[]> todo, List<String> unknown) {
        String id = chat.optString("conversationID");
        JSONObject latest = chat.optJSONObject("latestMessage");
        String said = Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(latest, "displayContent")));
        JSONObject newest = null;
        List<JSONObject> recent = store.messages(id, 5);
        for (int k = recent.size() - 1; k >= 0 && newest == null; k--) { JSONObject m = recent.get(k); if (!PairedProtocol.notice(m) && !PairedProtocol.body(m).trim().isEmpty()) newest = m; }
        if (said.isEmpty()) {
            if (newest == null || PairedProtocol.time(newest) < PairedProtocol.time(chat) - 120_000L) { if (unknown != null) unknown.add(id); return new Preview("", false); }
            return new Preview(sender(chat, newest, latest) + shortBody(newest), false);
        }
        Preview p = inYourLanguage(c, store, settings, chat, said, target, todo);
        // Whose it is: the saved message's sender when it's the one previewed, else what Google's preview says.
        String core = newest == null ? "" : CarReading.words(newest).trim();
        boolean same = newest != null && ChatText.tapback(said) == null && !core.isEmpty() && said.contains(core);
        String who = sender(chat, same ? newest : null, latest);
        if (!who.isEmpty() && p.text.startsWith(who.trim())) who = ""; // already says who
        return new Preview(who + p.text, p.translated);
    }
    /** "You: ", or in a group the sender's first name ("Peyton: "); "" in a one-to-one chat with them. */
    static String sender(JSONObject chat, JSONObject m, JSONObject latest) {
        if (m != null ? PairedProtocol.outgoing(m, chat) : PairedProtocol.latestFromMe(chat)) return "You: ";
        if (!Avatars.isGroup(chat)) return "";
        String name = m == null ? "" : PairedProtocol.personFirst(chat, m.optString("participantID"), m.optJSONObject("senderParticipant")).trim();
        if (name.isEmpty()) { String n = PairedProtocol.string(latest, "displayName").trim(); name = n.isEmpty() ? "" : n.split("\\s+")[0]; }
        return name.isEmpty() ? "" : name + ": ";
    }
    /** A message in a few words: its text, else what it has ("Photo", "3 photos", "Photo, Video"). */
    static String shortBody(JSONObject m) {
        String text = Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.text(m))).trim();
        if (!text.isEmpty()) return text.replace('\n', ' ');
        List<String> labels = new ArrayList<>(); for (JSONObject media : PairedProtocol.media(m)) labels.add(PairedProtocol.mediaLabel(media));
        if (labels.isEmpty()) return Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.body(m))).trim().replace('\n', ' ');
        if (labels.size() > 1 && new HashSet<>(labels).size() == 1) {
            String one = labels.get(0);
            return labels.size() + " " + (one.equals("GIF") ? "GIFs" : one.equals("Photo") ? "photos" : one.equals("Video") ? "videos" : one.equals("Voice message") ? "voice messages" : one.equals("Contact") ? "contacts" : "files");
        }
        return String.join(", ", labels);
    }
    private static Preview inYourLanguage(Context c, PairedStore store, ChatSettings settings, JSONObject chat, String said, String target, List<String[]> todo) {
        String id = chat.optString("conversationID");
        Preview plain = new Preview(said, false);
        if (target.isEmpty() || said.isEmpty()) return plain;
        List<JSONObject> last = store.messages(id, 1);
        if (last.isEmpty()) return plain;
        JSONObject m = last.get(0);
        String words = CarReading.words(m), core = words.trim();
        if (core.isEmpty() || PairedProtocol.notice(m) || !said.contains(core)) return plain; // the preview is about something else (a reaction, say)
        if (PairedProtocol.outgoing(m, chat)) {
            SentOriginals.Original o = SentOriginals.find(c, id, PairedProtocol.text(m));
            return o == null || o.text.trim().isEmpty() ? plain : new Preview(said.replace(core, o.text.trim()), true);
        }
        String mid = m.optString("messageID");
        SavedTranslations.Saved saved = SavedTranslations.one(c, mid);
        if (saved != null && SavedTranslations.applies(saved, words, target, Translation.engineKey(c)))
            return saved.original ? plain : new Preview(said.replace(core, saved.text.trim()), true);
        if (todo != null && !mid.isEmpty() && TranslationPlan.automatic(words, false, false)) todo.add(new String[]{id, mid, words, settings.sendLanguage(id)});
        return plain;
    }

    /** Chats whose newest message is being fetched for the panel, and the chat's time when each was asked for. */
    private static final Set<String> loading = Collections.synchronizedSet(new HashSet<>());
    private static final Map<String, Long> askedAt = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Fetches a chat's newest messages (Google left its preview empty and the newest isn't saved here), then shows it.
     * Each fetch wakes Google Messages on the phone, so: once per new activity in the chat (a chat whose newest thing
     * isn't a message stays unknown, and was asked about every ten minutes, standby panel and all), and not while
     * the screen's off (it comes on → the panel's redrawn → asked then).
     */
    private static void loadNewest(Context c, String id, long chatTime) {
        Long before = askedAt.get(id);
        if (!PairedService.ready() || (before != null && before == chatTime)) return;
        if (!c.getSystemService(android.os.PowerManager.class).isInteractive()) return;
        askedAt.put(id, chatTime); loading.add(id);
        try { PairedService.loadMessages(id, "", (v, err) -> { loading.remove(id); refresh(c); }); }
        catch (RuntimeException e) { loading.remove(id); }
    }

    /**
     * Translates previews in another language, a message at a time behind anything you're waiting on,
     * while the panel's open. Each is saved with the chat's other translations, so the chat shows it too.
     */
    private static void translate(Context c, List<String[]> todo, String target) {
        String engine = Translation.engineKey(c);
        for (String[] t : todo) {
            String key = t[1] + '\u0000' + target + '\u0000' + engine;
            if (!tried.add(key)) continue;
            Translation.worker.execute(() -> {
                if (!shown) { tried.remove(key); return; }
                try {
                    String from = Translation.readFrom(c, t[2], t[3], target);
                    if (from.isEmpty() || from.equals(target)) return;
                    Translation.Result r = Translation.translate(c, t[2], from, target, step -> {}, () -> !shown || Translation.worker.urgentWaiting());
                    if (TranslationPlan.unchanged(t[2], r.text)) return;
                    SavedTranslations.save(c, t[0], t[1], target, engine, true, t[2], r.text, Translation.label(from));
                    refresh(c);
                } catch (java.util.concurrent.CancellationException | Translation.NeedsData e) { tried.remove(key); }
                catch (Exception e) { Diagnostics.note("Side panel preview left untranslated: " + e.getClass().getSimpleName()); }
            });
        }
    }
    /** Muted or snoozed: listed in the panel, but not counted on the handle (it shouldn't nag about them). */
    private static boolean quietChat(Context c, JSONObject chat) {
        ChatSettings s = new ChatSettings(c); String id = chat.optString("conversationID");
        return s.muted(id) || s.snoozed(id);
    }

    // ---- The handle ----

    private static void attachHandle(Context c) {
        app = c; windows = c.getSystemService(WindowManager.class);
        boolean right = onRight(c);
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int screenW = metrics.getBounds().width(), screenH = metrics.getBounds().height(), w = dp(c, EdgePanelPlan.TOUCH_DP), h = dp(c, EdgePanelPlan.HEIGHT_DP);
        int inset = 0; // always on an edge
        FrameLayout root = new FrameLayout(c);
        bar = new View(c);
        // On the edge, the bar hugs it; placed elsewhere, it's in the middle of its touch area.
        FrameLayout.LayoutParams barAt = new FrameLayout.LayoutParams(dp(c, 5), dp(c, 64), Gravity.CENTER_VERTICAL | (inset > 0 ? Gravity.CENTER_HORIZONTAL : right ? Gravity.END : Gravity.START));
        if (inset == 0) { barAt.setMarginEnd(right ? dp(c, 2) : 0); barAt.setMarginStart(right ? 0 : dp(c, 2)); }
        root.addView(bar, barAt);
        badge = new TextView(c); badge.setTextColor(Color.WHITE); badge.setTextSize(10); badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD); badge.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable(); dot.setShape(GradientDrawable.OVAL); dot.setColor(0xff3b82f6); badge.setBackground(dot);
        FrameLayout.LayoutParams badgeAt = new FrameLayout.LayoutParams(dp(c, 18), dp(c, 18), Gravity.TOP | (right ? Gravity.END : Gravity.START));
        badgeAt.topMargin = dp(c, 10); root.addView(badge, badgeAt);
        root.setContentDescription("Side panel. Swipe in to open; hold and drag to move it.");
        // TalkBack's double tap (an accessibility click, not a touch): opens it.
        root.setOnClickListener(v -> openNow(c));
        root.setOnTouchListener(new Gesture(c, right));
        // Keep this stretch of the edge for the panel, not Android's Back swipe.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.setSystemGestureExclusionRects(fullScreen ? Collections.emptyList() : Collections.singletonList(new Rect(0, 0, r - l, b - t))));
        // Full screen (a video, a game: the status bar is hidden): the handle steps aside, untouchable, until the bars are back.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            boolean full = !insets.isVisible(WindowInsets.Type.statusBars());
            if (full != fullScreen) { fullScreen = full; main.post(EdgePanel::followFullScreen); }
            return insets;
        });
        WindowManager.LayoutParams p = overlay(w, h);
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = inset;
        p.y = EdgePanelPlan.top(screenH, safe.top, safe.bottom, h, spot(c));
        p.setTitle("Message Center unread side panel handle");
        try { windows.addView(root, p); handle = root; showCount(); }
        catch (RuntimeException e) {
            handle = null; Diagnostics.note("Side panel handle unavailable: " + e.getClass().getSimpleName());
            // Android can refuse it for a moment (while another app hides overlays, say): try again shortly, a few times.
            if (attachTries++ < 5) main.postDelayed(() -> { if (handle == null && watcher != null) show(c); }, 3000L * attachTries);
            return;
        }
        attachTries = 0;
        if (fullScreen) main.post(EdgePanel::followFullScreen); // put back while a video was playing: stays out of the way
    }

    /** A tap on the handle: the bar moves in a little and back, to show it opens with a swipe. */
    private static void nudge(Context c, boolean right) {
        if (bar == null || !ValueAnimator.areAnimatorsEnabled()) return;
        View b = bar; float by = (right ? -1 : 1) * dp(c, 8);
        b.animate().cancel(); b.setTranslationX(0);
        b.animate().translationX(by).setDuration(110).withEndAction(() -> b.animate().translationX(0).setDuration(220).start()).start();
    }
    /** Another app is full screen (the status bar is hidden): the handle is out of the way. */
    static volatile boolean fullScreen;
    /** Hides the handle (and lets touches through it) while full screen; brings it back after. Main thread. */
    private static void followFullScreen() {
        if (handle == null || windows == null) return;
        try {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) handle.getLayoutParams();
            int flags = fullScreen ? p.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : p.flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            if (flags != p.flags) { p.flags = flags; windows.updateViewLayout(handle, p); }
        } catch (RuntimeException ignored) { /* detached */ }
        handle.setSystemGestureExclusionRects(fullScreen ? Collections.emptyList() : Collections.singletonList(new Rect(0, 0, handle.getWidth(), handle.getHeight())));
        // See-through rather than hidden: a hidden window stops hearing when the status bar comes back.
        if (fullScreen) { closePeek(); handle.setAlpha(0f); }
        else { handle.setAlpha(1f); if (!panelOpen() && peek == null) handle.setVisibility(View.VISIBLE); }
    }
    private static int attachTries;
    private static long reattachedAt;
    /** The handle should be up (the panel's on) but isn't: put it back, at most every half minute. */
    private static void reattach(Context c) {
        if (watcher == null) return; // turned off or taken down on purpose
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - reattachedAt < 30_000L) return;
        reattachedAt = now; attachTries = 0; show(c);
    }
    /**
     * The handle hides while the panel or a peek is out. If either went away without closing (Android
     * removed its window, say), the handle would stay hidden; this brings it back. Main thread.
     */
    private static void heal() {
        if (panel != null && !panel.isAttachedToWindow()) closePanel();
        if (peek != null && !peek.isAttachedToWindow()) closePeek();
        if (handle != null && !panelOpen() && peek == null && !fullScreen && handle.getVisibility() != View.VISIBLE) handle.setVisibility(View.VISIBLE);
        if (handle != null && panel == null && !main.hasCallbacks(standbyBuild)) main.postDelayed(standbyBuild, 700);
    }

    private static void detachHandle() {
        if (handle != null && windows != null) try { windows.removeView(handle); } catch (RuntimeException ignored) { /* already gone */ }
        handle = null; bar = null; badge = null; closePeek(); stopPulse();
    }

    /** Green while something's missed (unread from the past week, a question waiting for your reply, a reminder that's due). */
    static final int MISSED_GREEN = 0xff22c55e, UNREAD_BLUE = 0xff3b82f6, IDLE_GRAY = 0xffa8b0bc;

    /**
     * The panel's and peeks' colors: the app's own dark palette, pure black with its Black theme, so
     * they match its windows (the floating chat above all). Picked up as each is built.
     */
    private static int BG = 0xff000000, MENU = 0xff1c1c1e, INK = 0xfff2f2f4, TEXT = 0xffd2d2d7, MUTED = 0xff98989f,
        ACCENT = 0xffa8c7fa, EDGE = 0x33ffffff, FACE = 0xff3b4766;
    private static void palette(Context c) {
        boolean black = "black".equals(c.getSharedPreferences("paired", Context.MODE_PRIVATE).getString("theme", "system"));
        int[] p = PairedActivity.palette(true, black);
        BG = p[0]; MENU = p[2]; INK = p[3]; MUTED = p[4]; TEXT = mix(INK, MUTED, 0.35f, 0xff);
        EDGE = black ? 0x33ffffff : 0x1fffffff; ACCENT = ChatTheme.of("default").accent(true); FACE = ChatTheme.of("default").bubble(true);
    }
    /** Your colors for the handle and the panel's marks: when something's missed, when something's unread, and when there's nothing new. */
    static final String MISSED_COLOR = "edge_color_missed", UNREAD_COLOR = "edge_color_unread", IDLE_COLOR = "edge_color_idle";
    static int color(Context c, String which) {
        int fallback = MISSED_COLOR.equals(which) ? MISSED_GREEN : UNREAD_COLOR.equals(which) ? UNREAD_BLUE : IDLE_GRAY;
        return c == null ? fallback : prefs(c).getInt(which, fallback);
    }
    /** Sets one of your colors (null: back to the usual one) and repaints the handle. */
    static void setColor(Context context, String which, Integer color) {
        Context c = context.getApplicationContext();
        if (color == null) prefs(c).edit().remove(which).apply(); else prefs(c).edit().putInt(which, color | 0xff000000).apply();
        main.post(EdgePanel::showCount);
    }
    /** A color moved part way toward another (white to lighten, black to darken), with this opacity. */
    static int mix(int color, int toward, float share, int alpha) {
        int r = Math.round(Color.red(color) + (Color.red(toward) - Color.red(color)) * share), g = Math.round(Color.green(color) + (Color.green(toward) - Color.green(color)) * share);
        int b = Math.round(Color.blue(color) + (Color.blue(toward) - Color.blue(color)) * share);
        return Color.argb(alpha, r, g, b);
    }
    /** The handle: a slim bar with the unread count, green while something's missed, brighter while something is unread. */
    private static void showCount() {
        if (handle == null || app == null) return;
        boolean missed = !missedList.isEmpty();
        long freshAt = prefs(app).getLong(FRESH, 0);
        // All caught up some other way (read in the chat): no stripes. The few seconds' wait lets the count catch up first.
        if (freshAt > 0 && !missed && count == 0 && System.currentTimeMillis() - freshAt > 15_000) { prefs(app).edit().remove(FRESH).apply(); freshAt = 0; }
        boolean fresh = freshAt > 0;
        GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(app, 3));
        int missedColor = color(app, MISSED_COLOR), unreadColor = color(app, UNREAD_COLOR);
        int base = missed ? missedColor : count > 0 ? mix(unreadColor, Color.WHITE, 0.4f, 0xcc) : missedColor;
        look.setColor(missed ? missedColor : count > 0 ? mix(unreadColor, Color.WHITE, 0.4f, 0xcc) : mix(color(app, IDLE_COLOR), Color.WHITE, 0f, 0x66));
        bar.setBackground(fresh ? new Stripes(base, mix(base, Color.WHITE, 0.6f, 0xff), dp(app, 3), dp(app, 7)) : look);
        bar.setTag(fresh ? "fresh" : missed ? "missed" : "plain");
        GradientDrawable dot = new GradientDrawable(); dot.setShape(GradientDrawable.OVAL); dot.setColor(missed ? mix(missedColor, Color.BLACK, 0.15f, 0xff) : unreadColor); badge.setBackground(dot);
        badge.setVisibility(count > 0 && showsCount(app) ? View.VISIBLE : View.GONE); badge.setText(count > 99 ? "99+" : String.valueOf(count));
        handle.setContentDescription((typingNow.isEmpty() ? "" : typingNow + ". ") + (fresh ? "New since you last looked. " : "") + (missed ? missedList.size() + " missed in the past week. " : "")
            + (count == 0 ? "No unread conversations" : count + (count == 1 ? " unread conversation" : " unread conversations")) + ". Side panel: swipe in to open.");
    }

    /** Whether that chat's open in front of you: in the app, or in its floating chat window (or bubble). */
    static boolean lookingAt(String chat) { return chat.equals(ChatBubbles.onScreen()) || chat.equals(ChatHeads.floatingChat()); }
    /** You opened (or left) a chat: a peek about it goes, and the handle stops pulsing for its typing. Any thread. */
    static void lookingChanged(Context context) {
        Context c = context.getApplicationContext();
        main.post(() -> {
            if (peek != null && peek.getTag() instanceof String && ((String) peek.getTag()).startsWith("peek:") && lookingAt(((String) peek.getTag()).substring(5))) closePeek();
            typingChanged(c);
        });
    }

    /**
     * A text just arrived in a chat (not a muted or snoozed one, nor one you're looking at): the
     * handle turns green (it's missed until you read it), and, if you've turned peeking on, slides
     * out its name and first words for a few seconds. Any thread.
     */
    static void arrived(Context context, String chat, JSONObject m) {
        Context c = context.getApplicationContext();
        if (chat == null || chat.isEmpty() || lookingAt(chat)) return;
        refresh(c);
        if (m == null) return;
        boolean peeking = EdgeReminders.peek(c);
        if (!QuietPlaces.any(c) && QuietPlaces.forChecks == null) { if (peeking) peekNow(c, chat, m); return; }
        // At a quiet place there's no pop-up, and the handle may already be green: it turns striped until you
        // open the panel, so a text you didn't see come in isn't lost in the green.
        QuietPlaces.check(c, quiet -> { if (quiet) { markFresh(c); if (peeking) flash(); } else if (peeking) peekNow(c, chat, m); });
    }

    private static final String FRESH = "edge_fresh";
    private static void markFresh(Context c) { prefs(c).edit().putLong(FRESH, System.currentTimeMillis()).apply(); main.post(EdgePanel::showCount); }
    private static void clearFresh(Context c) { if (prefs(c).getLong(FRESH, 0) > 0) { prefs(c).edit().remove(FRESH).apply(); main.post(EdgePanel::showCount); } }

    /** Diagonal stripes in two colors, rounded like the handle. */
    private static final class Stripes extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float radius;
        Stripes(int a, int b, float radius, float period) {
            this.radius = radius;
            paint.setShader(new android.graphics.LinearGradient(0, 0, period, period, new int[]{a, a, b, b}, new float[]{0f, 0.5f, 0.5f, 1f}, android.graphics.Shader.TileMode.REPEAT));
        }
        @Override public void draw(android.graphics.Canvas canvas) { canvas.drawRoundRect(new android.graphics.RectF(getBounds()), radius, radius, paint); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** How long a peek stays out untouched. */
    static long peekMs = 6000;
    private static final Runnable peekAway = EdgePanel::closePeek;
    /**
     * Slides out a new text's sender and first words beside the handle (as far as notification privacy
     * allows). At one of your quiet places, the handle flashes instead.
     */
    static void peekAt(Context context, String chat, JSONObject m) {
        Context c = context.getApplicationContext();
        if (!QuietPlaces.any(c) && QuietPlaces.forChecks == null) { peekNow(c, chat, m); return; }
        QuietPlaces.check(c, quiet -> { if (quiet) flash(); else peekNow(c, chat, m); });
    }
    private static void peekNow(Context c, String chat, JSONObject m) {
        reads.execute(() -> {
            if (!NotificationPrivacy.showName(c, chat) || !NotificationPrivacy.showText(c, chat) || NotificationPrivacy.locked(c)) return;
            PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
            PairedStore store = shared == null ? own : shared;
            JSONObject info; Bitmap b;
            try { info = store.chat(chat); b = info == null ? null : face(c, info, dp(c, 42)); }
            finally { if (own != null) own.close(); }
            if (info == null) return;
            String name = PairedProtocol.title(info);
            main.post(() -> showPeek(c, chat, m, name, b));
        });
    }
    private static TextView peekWords;
    private static ImageView peekMark;
    private static void showPeek(Context c, String chat, JSONObject m, String name, Bitmap b) { showPeek(c, chat, m, name, b, null); }
    /** typing: instead of a message, who's typing (it gives way to their message when it comes). */
    private static void showPeek(Context c, String chat, JSONObject m, String name, Bitmap b, String typing) {
        if (handle == null || panelOpen() || windows == null || fullScreen) return; // not over a video or a game
        closePeek();
        boolean right = onRight(c);
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        int screenW = metrics.getBounds().width(), width = Math.min(dp(c, 300), screenW - dp(c, 32));
        palette(c);
        LinearLayout card = new PeekCard(c, right); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 12));
        float r = dp(c, 22); GradientDrawable look = new GradientDrawable(); look.setColor(BG); look.setStroke(Math.max(1, dp(c, 1) / 2), EDGE);
        look.setCornerRadii(right ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{0, 0, r, r, r, r, 0, 0}); card.setBackground(look); card.setElevation(dp(c, 10));
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL);
        View face;
        if (b != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(b); face = pic; }
        else { face = text(c, name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT), 16, Color.WHITE, true); ((TextView) face).setGravity(Gravity.CENTER);
            GradientDrawable round = new GradientDrawable(); round.setShape(GradientDrawable.OVAL); round.setColor(FACE); face.setBackground(round); }
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(face, new LinearLayout.LayoutParams(dp(c, 42), dp(c, 42)));
        LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(c, 12), 0, 0, 0);
        LinearLayout first = new LinearLayout(c); first.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(c, name, 15, Color.WHITE, true); who.setSingleLine(true); who.setEllipsize(android.text.TextUtils.TruncateAt.END);
        first.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        TextView now = text(c, "now", 12, MUTED, false); now.setPadding(dp(c, 8), 0, 0, 0); first.addView(now);
        words.addView(first);
        LinearLayout second = new LinearLayout(c); second.setGravity(Gravity.TOP); second.setPadding(0, dp(c, 3), 0, 0);
        peekMark = new ImageView(c); peekMark.setImageResource(R.drawable.ic_translate); peekMark.setColorFilter(MUTED); peekMark.setContentDescription("Translated");
        LinearLayout.LayoutParams markAt = new LinearLayout.LayoutParams(dp(c, 13), dp(c, 13)); markAt.setMarginEnd(dp(c, 5)); markAt.topMargin = dp(c, 3);
        second.addView(peekMark, markAt);
        peekWords = text(c, "", 14, TEXT, false); peekWords.setMaxLines(3); peekWords.setEllipsize(android.text.TextUtils.TruncateAt.END);
        second.addView(peekWords, new LinearLayout.LayoutParams(0, -2, 1));
        words.addView(second);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);
        LinearLayout buttons = new LinearLayout(c); buttons.setGravity(Gravity.CENTER_VERTICAL); buttons.setPadding(dp(c, 54), dp(c, 10), 0, 0);
        // Reply in the chat's own color (its sent bubbles'), Later as plain text: the message is what matters.
        ChatTheme theme = new ChatSettings(c).theme(chat);
        TextView reply = pill(c, "Reply", theme.bubble(true), theme.onBubble(true)), later = pill(c, "Later", 0, MUTED);
        reply.setOnClickListener(v -> { closePeek(); try { c.startActivity(FloatingChatActivity.quickIntent(c, chat)); } catch (Exception e) { Toast.makeText(c, "Conversation couldn't be opened.", Toast.LENGTH_SHORT).show(); } });
        later.setOnClickListener(v -> closePeek());
        buttons.addView(reply, new LinearLayout.LayoutParams(-2, dp(c, 34)));
        LinearLayout.LayoutParams after = new LinearLayout.LayoutParams(-2, dp(c, 34)); after.setMarginStart(dp(c, 4)); buttons.addView(later, after);
        card.addView(buttons);
        card.setOnClickListener(v -> reply.performClick());
        card.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { main.removeCallbacks(peekAway); main.postDelayed(peekAway, peekMs); } return false; });
        Fonts.follow(c, card, "list");
        WindowManager.LayoutParams hp = (WindowManager.LayoutParams) handle.getLayoutParams();
        WindowManager.LayoutParams p = overlay(width, WindowManager.LayoutParams.WRAP_CONTENT);
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = hp.x; p.y = Math.max(0, hp.y - dp(c, 16));
        p.setTitle("Message Center new message peek");
        peeking = m;
        updatePeek();
        if (typing != null) { peekWords.setText(typing + "…"); peekWords.setTextColor(ACCENT); peekMark.setVisibility(View.GONE); }
        try {
            windows.addView(card, p); peek = card; card.setTag("peek:" + chat); typingPeek = typing != null ? chat : null;
            if (ValueAnimator.areAnimatorsEnabled()) { card.setTranslationX(right ? width : -width); card.animate().translationX(0).setInterpolator(EASE_OUT).setDuration(240).withLayer().start(); }
            handle.setVisibility(View.INVISIBLE);
            main.removeCallbacks(peekAway); main.postDelayed(peekAway, peekMs);
        } catch (RuntimeException e) { peek = null; peeking = null; Diagnostics.note("Peek unavailable: " + e.getClass().getSimpleName()); }
    }
    /** The peek's words: the translation once there is one (it may come while the peek is out). */
    private static void updatePeek() {
        if (peekWords == null || peeking == null) return;
        String said = Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.text(peeking)));
        String translated = CarReading.text(peeking);
        peekWords.setText(translated != null ? translated : said.isEmpty() ? "New message" : said);
        if (peekMark != null) peekMark.setVisibility(translated != null ? View.VISIBLE : View.GONE);
    }
    private static void closePeek() {
        main.removeCallbacks(peekAway);
        if (peek != null && windows != null) try { windows.removeView(peek); } catch (RuntimeException ignored) { /* already gone */ }
        boolean was = peek != null; peek = null; peeking = null; peekWords = null; peekMark = null; typingPeek = null;
        if (was && handle != null && !panelOpen() && !fullScreen) handle.setVisibility(View.VISIBLE);
    }
    static boolean peeking() { return peek != null; }

    /** The peek's card: swipe it toward the edge it's on to put it away, like a notification. Other ways it stays put. */
    private static final class PeekCard extends LinearLayout {
        private final boolean right; private final int slop; private final float fling;
        private float downX, downY; private boolean dragging; private android.view.VelocityTracker speed;
        PeekCard(Context c, boolean right) {
            super(c); this.right = right;
            slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop(); fling = dp(c, 500);
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return follow(e) || super.onInterceptTouchEvent(e); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            boolean was = dragging;
            if (follow(e)) {
                if (!was && dragging) { MotionEvent stop = MotionEvent.obtain(e); stop.setAction(MotionEvent.ACTION_CANCEL); super.onTouchEvent(stop); stop.recycle(); } // no tap after a swipe
                return true;
            }
            return super.onTouchEvent(e);
        }
        /** True while (or as) the touch is a swipe toward the edge. */
        private boolean follow(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = e.getRawX(); downY = e.getRawY(); dragging = false;
                if (speed != null) speed.recycle();
                speed = android.view.VelocityTracker.obtain();
            }
            if (speed != null) { MotionEvent at = MotionEvent.obtain(e); at.setLocation(e.getRawX(), e.getRawY()); speed.addMovement(at); at.recycle(); }
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY, out = right ? dx : -dx;
                if (!dragging && out > slop && Math.abs(dx) > Math.abs(dy)) {
                    dragging = true; main.removeCallbacks(peekAway); cancelLongPress();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) setTranslationX(right ? Math.max(0, dx) : Math.min(0, dx));
                return dragging;
            }
            if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return dragging;
            if (!dragging) return false;
            dragging = false;
            float moved = Math.abs(getTranslationX()), going = 0;
            if (speed != null) { speed.computeCurrentVelocity(1000); going = right ? speed.getXVelocity() : -speed.getXVelocity(); speed.recycle(); speed = null; }
            if (action == MotionEvent.ACTION_UP && (moved > getWidth() * 0.35f || going > fling)) {
                if (!ValueAnimator.areAnimatorsEnabled()) closePeek();
                else animate().translationX(right ? getWidth() : -getWidth()).setDuration(140).withEndAction(() -> { if (peek == this) closePeek(); }).start();
            } else {
                animate().translationX(0).setDuration(160).start();
                main.removeCallbacks(peekAway); main.postDelayed(peekAway, peekMs);
            }
            return true;
        }
    }

    // ---- Typing ----

    /** The bar's pulse while someone types to you; what the handle says about it (for TalkBack); the chat a typing peek is for. */
    private static android.animation.ObjectAnimator pulse;
    static String typingNow = "";
    private static String typingPeek;
    /** Chats still typing that have had their peek (one per stretch of typing). */
    private static final java.util.Set<String> typingPeeked = new java.util.HashSet<>();
    private static final Runnable typingTick = () -> { if (app != null) typingChanged(app); };

    /**
     * Someone started or stopped typing (or their message came): the handle pulses while anyone you
     * haven't muted or snoozed types to you (not in the chat you're looking at), and, if you've turned
     * peeking on, a peek says who. Checked each second while it lasts, as typing runs out by itself. Any thread.
     */
    static void typingChanged(Context context) {
        Context c = context.getApplicationContext();
        reads.execute(() -> {
            List<String[]> who = new ArrayList<>(); // chat, what to say, and whether a peek may name them
            List<String> chats = PairedService.typingChats();
            if (!chats.isEmpty()) {
                PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
                PairedStore store = shared == null ? own : shared;
                try {
                    for (String id : chats) {
                        if (lookingAt(id)) continue;
                        JSONObject chat = store.chat(id); if (chat == null || quietChat(c, chat)) continue;
                        List<String> names = PairedProtocol.typingNames(chat, PairedService.typing(id)); if (names.isEmpty()) continue;
                        boolean named = NotificationPrivacy.showName(c, id) && !NotificationPrivacy.locked(c);
                        who.add(new String[]{id, named ? ChatText.typingLabel(names) : "Someone is typing", named ? "yes" : ""});
                    }
                } catch (Exception e) { Diagnostics.note("Side panel couldn't follow typing: " + e.getClass().getSimpleName()); }
                finally { if (own != null) own.close(); }
            }
            main.post(() -> followTyping(c, who));
        });
    }
    private static void followTyping(Context c, List<String[]> who) {
        main.removeCallbacks(typingTick);
        if (!who.isEmpty()) main.postDelayed(typingTick, 1000);
        String now = who.isEmpty() ? "" : who.get(0)[1];
        if (!now.equals(typingNow)) { typingNow = now; showCount(); }
        if (who.isEmpty() || bar == null || !ValueAnimator.areAnimatorsEnabled()) stopPulse();
        else if (pulse == null || pulse.getTarget() != bar) {
            stopPulse();
            pulse = android.animation.ObjectAnimator.ofFloat(bar, "alpha", 1f, 0.3f); pulse.setDuration(650);
            pulse.setRepeatCount(ValueAnimator.INFINITE); pulse.setRepeatMode(ValueAnimator.REVERSE); pulse.start();
        }
        java.util.Set<String> ids = new java.util.HashSet<>(); for (String[] w : who) ids.add(w[0]);
        typingPeeked.retainAll(ids);
        // Stopped without sending anything: their typing peek goes.
        if (typingPeek != null && !ids.contains(typingPeek)) closePeek();
        // No peek for typing (you asked): the handle's pulse is enough, and a peek comes with the message itself.
    }
    /** When the handle last flashed for a new text (at a quiet place, in place of a peek). */
    static volatile long flashedAt;
    private static android.animation.ObjectAnimator flashing;
    /** At a quiet place, in place of a peek: the handle blinks three times. Main thread. */
    static void flash() {
        if (handle == null || bar == null || fullScreen || panelOpen() || peek != null) return;
        flashedAt = System.currentTimeMillis();
        if (pulse != null || !ValueAnimator.areAnimatorsEnabled()) return; // typing's pulse already says something's up
        if (flashing != null) flashing.cancel();
        flashing = android.animation.ObjectAnimator.ofFloat(bar, "alpha", 1f, 0.15f, 1f, 0.15f, 1f, 0.15f, 1f);
        flashing.setDuration(1400); flashing.start();
    }
    private static void stopPulse() {
        if (pulse != null) { pulse.cancel(); pulse = null; }
        if (bar != null) bar.setAlpha(1f);
    }
    private static void peekTyping(Context c, String chat, String label) {
        // At a quiet place the pulse is enough.
        if (QuietPlaces.any(c) || QuietPlaces.forChecks != null) { QuietPlaces.check(c, quiet -> { if (!quiet) peekTypingNow(c, chat, label); }); return; }
        peekTypingNow(c, chat, label);
    }
    private static void peekTypingNow(Context c, String chat, String label) {
        reads.execute(() -> {
            PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
            PairedStore store = shared == null ? own : shared;
            JSONObject info; Bitmap b;
            try { info = store.chat(chat); b = info == null ? null : face(c, info, dp(c, 42)); }
            finally { if (own != null) own.close(); }
            if (info == null) return;
            String name = PairedProtocol.title(info);
            main.post(() -> { if (peek == null && PairedService.typingChats().contains(chat)) showPeek(c, chat, null, name, b, label); });
        });
    }
    /** A slim button: filled (fill) or just text (fill 0). */
    private static TextView pill(Context c, String label, int fill, int ink) {
        TextView t = text(c, label, 13, ink, true); t.setGravity(Gravity.CENTER); t.setPadding(dp(c, 16), 0, dp(c, 16), 0); t.setMinWidth(dp(c, 64));
        GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(c, 17)); look.setColor(fill);
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff), look, fill == 0 ? null : look));
        return t;
    }

    /**
     * Swipe inward or tap: open. Drag any other way (or hold, then drag): move it anywhere. Let go near
     * an edge and it sits flush with it; anywhere else, it stays where it was dropped.
     */
    private static final class Gesture implements View.OnTouchListener {
        private final Context c; private final boolean right;
        private float downX, downY; private int startX, startY; private boolean opened, moving;
        private final Runnable hold = () -> startMoving();
        Gesture(Context c, boolean right) { this.c = c; this.right = right; }
        private void startMoving() {
            if (moving || opened) return;
            moving = true; main.removeCallbacks(hold);
            if (handle != null) handle.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            // Held: it's moving now (it won't open), and looks it: the bar widens until you let go.
            if (bar != null) bar.animate().scaleX(2.2f).scaleY(1.15f).setDuration(120).start();
        }
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downX = e.getRawX(); downY = e.getRawY(); opened = false; moving = false;
                    // The panel's built and waiting hidden (built now if not), so a swipe only has to show it.
                    if (!fullScreen) ready(c, right);
                    WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams(); startX = p.x; startY = p.y;
                    main.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout());
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moving && !opened) {
                        int what = EdgePanelPlan.drag(right, dx, dy, dp(c, 16), dp(c, 12));
                        // Swiped in: it slides out by itself (Android animates the window), however the swipe goes on.
                        if (what == EdgePanelPlan.OPEN) { opened = true; main.removeCallbacks(hold); openNow(c); }
                        else if (what == EdgePanelPlan.MOVE) startMoving();
                    }
                    if (moving) {
                        WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams();
                        android.graphics.Rect screen = windows.getCurrentWindowMetrics().getBounds();
                        // x counts in from the handle's own edge, so a drag toward the middle adds to it on either side.
                        p.x = Math.max(0, Math.min(screen.width() - v.getWidth(), startX + Math.round(right ? -dx : dx)));
                        p.y = Math.max(0, Math.min(screen.height() - v.getHeight(), startY + Math.round(dy)));
                        try { windows.updateViewLayout(v, p); } catch (RuntimeException ignored) { /* detached */ }
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold);
                    if (moving) {
                        moving = false;
                        android.graphics.Rect screen = windows.getCurrentWindowMetrics().getBounds();
                        WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams();
                        int left = right ? screen.width() - v.getWidth() - p.x : p.x;
                        boolean toRight = EdgePanelPlan.landsOnRight(right, left, v.getWidth(), screen.width());
                        // It always lands on an edge: its own, or the other one if it was taken most of the way there.
                        prefs(c).edit().putString(SIDE, toRight ? "right" : "left").remove(IN)
                            .putInt(SPOT, EdgePanelPlan.spotFor(p.y, v.getHeight(), screen.height())).apply();
                        show(c);
                    } else if (!opened && e.getActionMasked() == MotionEvent.ACTION_UP
                            && Math.abs(e.getRawX() - downX) < dp(c, 12) && Math.abs(e.getRawY() - downY) < dp(c, 12)) {
                        // A tap doesn't open it (only a swipe in does): the bar nudges inward, as a hint to swipe.
                        nudge(c, right);
                    }
                }
                default -> { }
            }
            return true;
        }
    }

    // ---- The panel ----

    /** Opens the panel by the handle (Checks call this directly; people swipe or tap). */
    static void open(Context context) { Context c = context.getApplicationContext(); main.post(() -> openNow(c)); }
    /** Opens it without a swipe (TalkBack, Checks): the standby panel slides out, or one is built. */
    private static void openNow(Context c) {
        if (handle == null || panelOpen()) return;
        clearFresh(c); // you've looked: no more stripes
        if (panel != null && !standbyFits(c, onRight(c))) discard();
        if (panel == null) { openPanel(c, onRight(c), false); return; }
        // The standby panel, shown: Android slides it in from the edge (and fades in the backdrop) as it
        // appears, on its own, so nothing the app is busy with can make the slide stutter.
        warming = false; shown = true; lookedAt(c);
        if (backdrop != null) backdrop.setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE); cameOut(panel);
        handle.setVisibility(View.INVISIBLE);
        main.postDelayed(() -> refresh(c), 450); // once it's in: previews to translate, now it's seen
    }
    static void close() { main.post(EdgePanel::closePanel); }

    /** Builds the panel: open now, or (warm) as the hidden standby panel a swipe will show. */
    private static void openPanel(Context c, boolean right, boolean warm) {
        palette(c);
        if (panel != null || windows == null) return;
        panelRight = right;
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int screenW = metrics.getBounds().width(), screenH = metrics.getBounds().height();
        int width = Math.min(dp(c, 336), screenW - safe.left - safe.right - dp(c, 32));
        int limit = screenH - safe.top - safe.bottom - dp(c, 32);
        if (width < dp(c, 180) || limit < dp(c, 150)) return;
        LinearLayout card = new LinearLayout(c); EdgePanel.card = card; card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 8));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(BG); bg.setCornerRadius(dp(c, 24)); bg.setStroke(Math.max(1, dp(c, 1) / 2), EDGE); card.setBackground(bg); card.setElevation(dp(c, 10));
        // Header: the title, a chip with how many are unread, and close.
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(c, 14), dp(c, 4), 0, dp(c, 2));
        title = text(c, "Messages", 20, Color.WHITE, true); title.setAccessibilityHeading(true); Fonts.area(title, "titles");
        top.addView(title, new LinearLayout.LayoutParams(-2, -2));
        int unreadColor = color(c, UNREAD_COLOR);
        chip = text(c, "", 12, mix(unreadColor, Color.WHITE, 0.5f, 0xff), true); chip.setPadding(dp(c, 9), dp(c, 3), dp(c, 9), dp(c, 3));
        GradientDrawable pill = new GradientDrawable(); pill.setColor(mix(unreadColor, Color.WHITE, 0f, 0x2e)); pill.setCornerRadius(dp(c, 12)); chip.setBackground(pill);
        LinearLayout.LayoutParams chipAt = new LinearLayout.LayoutParams(-2, -2); chipAt.setMarginStart(dp(c, 10)); top.addView(chip, chipAt);
        top.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(control(c, R.drawable.ic_close, "Close side panel", EdgePanel::closePanel), new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        card.addView(top);
        View rule = new View(c); rule.setBackgroundColor(0x14ffffff);
        LinearLayout.LayoutParams ruleAt = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1) / 2)); ruleAt.setMargins(dp(c, 14), dp(c, 2), dp(c, 14), 0); card.addView(rule, ruleAt);
        showHeading();
        // Two tabs: Missed (the past week) and All chats. It opens on Missed when there's something new there.
        tabShown = tabFor();
        if (!warm) seenMissed = missedKey();
        LinearLayout tabs = new LinearLayout(c); tabs.setPadding(dp(c, 10), dp(c, 6), dp(c, 10), 0);
        missedChip = tabChip(c, "missed"); allChip = tabChip(c, "all");
        LinearLayout.LayoutParams missedAt = new LinearLayout.LayoutParams(-2, dp(c, 32)); tabs.addView(missedChip, missedAt);
        LinearLayout.LayoutParams allAt = new LinearLayout.LayoutParams(-2, dp(c, 32)); allAt.setMarginStart(dp(c, 8)); tabs.addView(allChip, allAt);
        card.addView(tabs);
        showTabs(c);
        ScrollView list = new ScrollView(c); list.setVerticalScrollBarEnabled(false); items = new LinearLayout(c); items.setOrientation(LinearLayout.VERTICAL); list.addView(items);
        fill(c);
        card.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean anyUnread = unread > 0;
        // The bottom row: open the app (its unread inbox when there's something unread), search, and a new conversation.
        LinearLayout bottom = new LinearLayout(c); bottom.setGravity(Gravity.CENTER_VERTICAL);
        TextView inbox = text(c, anyUnread ? "Open unread inbox" : "Open Message Center", 14, ACCENT, true); inbox.setGravity(Gravity.CENTER);
        inbox.setBackground(tonal(c));
        inbox.setOnClickListener(v -> { closePanel(); launch(c, anyUnread ? openIntent(c) : appIntent(c)); });
        bottom.addView(inbox, new LinearLayout.LayoutParams(0, dp(c, 40), 1));
        View search = roundButton(c, R.drawable.ic_search, "Search messages", () -> { closePanel(); launch(c, searchIntent(c)); });
        LinearLayout.LayoutParams searchAt = new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)); searchAt.setMarginStart(dp(c, 6)); bottom.addView(search, searchAt);
        View write = roundButton(c, R.drawable.ic_edit, "New conversation", () -> { closePanel(); launch(c, FloatingChatActivity.newChatIntent(c)); });
        LinearLayout.LayoutParams writeAt = new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)); writeAt.setMarginStart(dp(c, 6)); bottom.addView(write, writeAt);
        LinearLayout.LayoutParams bottomAt = new LinearLayout.LayoutParams(-1, -2); bottomAt.setMargins(dp(c, 8), dp(c, 6), dp(c, 8), 0); card.addView(bottom, bottomAt);
        // The card sits in a frame, so a reminder menu can open over it in the same window.
        FrameLayout frame = new FrameLayout(c); frame.addView(card, new FrameLayout.LayoutParams(-1, -1));
        // A tap anywhere else closes it; so does the screen turning off.
        frame.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { closePanel(); return true; } return false; });
        // Your fonts: titles for the header, the chat list's for the rest.
        Fonts.follow(c, frame, "list");
        // As tall as what it shows: short with one missed chat, up to about four and a half rows, then it scrolls.
        int height = fittedHeight(c, width, limit);
        WindowManager.LayoutParams p = overlay(width, height);
        p.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        int handleInset = handle == null ? 0 : ((WindowManager.LayoutParams) handle.getLayoutParams()).x;
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = EdgePanelPlan.panelInset(handleInset, width, screenW, dp(c, 10));
        int handleY = handle == null ? screenH / 3 : ((WindowManager.LayoutParams) handle.getLayoutParams()).y;
        p.y = EdgePanelPlan.panelTop(screenH, safe.top + dp(c, 8), safe.bottom + dp(c, 8), height, handleY + dp(c, EdgePanelPlan.HEIGHT_DP) / 2);
        p.setTitle("Message Center side panel");
        // Android slides it in from its edge as it appears, and back out as it goes.
        p.windowAnimations = right ? R.style.EdgePanelRight : R.style.EdgePanelLeft;
        try {
            if (!warm) closePeek(); // a standby panel, built hidden, leaves a peek be
            addBackdrop(c, warm);
            if (warm) frame.setVisibility(View.INVISIBLE); // hidden windows hold no picture and take no touches
            windows.addView(frame, p); panel = frame; shown = true; warming = warm; refresh(c);
            if (warm) standbyFor = standbyKey(c, right);
            frame.post(() -> refit(c)); // once your fonts are on, which can change the height a little
            if (!warm) { cameOut(frame); if (handle != null) handle.setVisibility(View.INVISIBLE); }
        } catch (RuntimeException e) { panel = null; closePanel(); Diagnostics.note("Side panel unavailable: " + e.getClass().getSimpleName()); }
    }

    /** Which edge the open panel is on. */
    private static boolean panelRight;
    /**
     * The standby panel: built ahead of time and kept hidden (with its backdrop) whenever the handle's up
     * and the panel isn't open, so a swipe has nothing to build. Kept current by refresh like an open one;
     * built again for a new edge, spot, screen size or text size (standbyFor), and after it closes.
     */
    private static volatile boolean warming;
    private static String standbyFor = "";
    private static final Runnable standbyBuild = () -> { if (app != null) ensureStandby(app); };
    private static String standbyKey(Context c, boolean right) {
        Rect screen = windows == null ? new Rect() : windows.getCurrentWindowMetrics().getBounds();
        int y = handle == null ? -1 : ((WindowManager.LayoutParams) handle.getLayoutParams()).y;
        android.content.res.Configuration conf = c.getResources().getConfiguration();
        return right + ":" + y + ":" + screen.width() + "x" + screen.height() + ":" + conf.densityDpi + ":" + conf.fontScale
            + ":" + c.getSharedPreferences("paired", Context.MODE_PRIVATE).getString("theme", "system"); // its colors follow the app's theme
    }
    private static boolean standbyFits(Context c, boolean right) { return panel != null && warming && standbyKey(c, right).equals(standbyFor); }
    private static void ensureStandby(Context c) {
        if (handle == null || panel != null || windows == null || !enabled(c)) return;
        openPanel(c, onRight(c), true);
    }
    /** Throws the standby panel away (it no longer fits), without building another yet. */
    private static void discard() { if (warming) closePanel(); main.removeCallbacks(standbyBuild); }
    /** A finger on the handle: the standby panel's there for a swipe (built now, if there isn't one that fits). */
    private static void ready(Context c, boolean right) {
        touchedAt = android.os.SystemClock.uptimeMillis(); cameOutMs = 0; long t = System.nanoTime();
        if (panel != null && warming && !standbyFits(c, right)) discard();
        wokeCold = panel == null;
        if (panel == null) openPanel(c, right, true);
        wakeMs = (System.nanoTime() - t) / 1_000_000;
    }
    /** For Checks: the main thread's time spent on a touch on the handle, and whether there was no standby panel ready. */
    static volatile long wakeMs; static volatile boolean wokeCold;
    /** For Checks: when the finger touched the handle, and how long after that the panel was first on screen. */
    static volatile long touchedAt, cameOutMs;
    private static void cameOut(View f) {
        if (f == null) return;
        f.getViewTreeObserver().registerFrameCommitCallback(() -> { if (touchedAt > 0 && cameOutMs == 0) cameOutMs = android.os.SystemClock.uptimeMillis() - touchedAt; });
    }
    /** Missed when there's something new there since you last looked; otherwise the tab you left it on. */
    private static String tabFor() { if (missedList.isEmpty()) return "all"; return !missedKey().equals(seenMissed) ? "missed" : tabShown; }
    /** Now it's seen: Missed counts as looked at, and it switches tabs if something new came since it was built. */
    private static void lookedAt(Context c) {
        String tab = tabFor(); seenMissed = missedKey();
        if (tab.equals(tabShown)) return;
        tabShown = tab; showTabs(c); fill(c); refit(c);
    }
    /** Out of the way at first, then gently into place: how a peek comes out. */
    private static final android.view.animation.Interpolator EASE_OUT = new android.view.animation.DecelerateInterpolator(1.5f);

    /** A see-through layer over the screen, under the panel, that takes the tap that closes it. */
    /** asleep: there but hidden (holding no picture, taking no touches) until the panel comes out. */
    private static void addBackdrop(Context c, boolean asleep) {
        if (backdrop != null || windows == null) return;
        View b = new View(c); b.setBackgroundColor(0x1f000000); b.setTag("panel-backdrop");
        b.setContentDescription("Close side panel");
        b.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) closePanel(); return true; });
        b.setOnClickListener(v -> closePanel()); // for TalkBack
        WindowManager.LayoutParams p = overlay(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        p.setTitle("Message Center side panel backdrop"); p.windowAnimations = R.style.EdgePanelBackdrop; // fades in and out
        if (asleep) b.setVisibility(View.INVISIBLE);
        try { windows.addView(b, p); backdrop = b; }
        catch (RuntimeException e) { backdrop = null; } // without it, a tap outside still closes the panel (and goes through)
    }

    private static void closePanel() {
        if (backdrop != null && windows != null) try { windows.removeView(backdrop); } catch (RuntimeException ignored) { /* already gone */ }
        backdrop = null;
        if (panel != null && windows != null) try { windows.removeView(panel); } catch (RuntimeException ignored) { /* already gone */ }
        panel = null; warming = false; items = null; title = null; chip = null; shown = false; menu = null; menuScrim = null; missedChip = null; allChip = null; card = null;
        if (handle != null && !fullScreen) { handle.setVisibility(View.VISIBLE); handle.setAlpha(1f); }
        // A fresh standby panel once things settle, ready for the next swipe.
        main.removeCallbacks(standbyBuild); if (handle != null) main.postDelayed(standbyBuild, 700);
    }

    private static LinearLayout card;
    /** The list's most: a heading and four and a half rows, so the half row shows there's more. */
    static final int LIST_MAX_DP = 36 + 62 * 3 + 31;
    /** How tall the panel is for what it shows: header, tabs and button, plus the list up to about three and a half rows (then it scrolls). */
    private static int fittedHeight(Context c, int width, int limit) {
        if (card == null || items == null) return limit;
        int inner = width - card.getPaddingLeft() - card.getPaddingRight(), any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int total = card.getPaddingTop() + card.getPaddingBottom();
        for (int i = 0; i < card.getChildCount(); i++) {
            View v = card.getChildAt(i); boolean list = v instanceof ScrollView;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
            View measured = list ? items : v;
            measured.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, inner - lp.leftMargin - lp.rightMargin), View.MeasureSpec.EXACTLY),
                !list && lp.height > 0 ? View.MeasureSpec.makeMeasureSpec(lp.height, View.MeasureSpec.EXACTLY) : any);
            int h = measured.getMeasuredHeight();
            if (list) h = Math.min(h, dp(c, LIST_MAX_DP));
            total += h + lp.topMargin + lp.bottomMargin;
        }
        return Math.min(total, limit);
    }
    /** Fits the open panel to what it now shows, growing or shrinking at the bottom (its top, and the tabs, stay put). */
    private static void refit(Context c) {
        if (panel == null || windows == null) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) panel.getLayoutParams();
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int screenH = metrics.getBounds().height(), floor = screenH - safe.bottom - dp(c, 8);
        int h = fittedHeight(c, p.width, screenH - safe.top - safe.bottom - dp(c, 32));
        int y = Math.max(safe.top + dp(c, 8), Math.min(p.y, floor - h));
        if (h != p.height || y != p.y) { p.height = h; p.y = y; try { windows.updateViewLayout(panel, p); } catch (RuntimeException ignored) { /* detached */ } }
    }
    private static TextView chip;
    /** The header's chip: how many are unread, or that everything's read. */
    private static void showHeading() {
        if (chip == null) return;
        chip.setText(unread == 0 ? "All read" : unread > 999 ? "999+ unread" : unread + " unread");
        chip.setContentDescription(unread == 0 ? "No unread conversations" : unread + (unread == 1 ? " unread conversation" : " unread conversations"));
    }
    /** A section's label, like the app's settings headings. */
    private static TextView section(Context c, String label) {
        TextView t = text(c, label.toUpperCase(java.util.Locale.getDefault()), 11, MUTED, true);
        t.setLetterSpacing(0.08f); t.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 4)); t.setAccessibilityHeading(true);
        return t;
    }
    private static String missedKey() { StringBuilder k = new StringBuilder(); for (EdgePanelPlan.Missed x : missedList) k.append(x.id).append(':').append(x.at).append(','); return k.toString(); }
    private static TextView tabChip(Context c, String which) {
        TextView t = text(c, "", 14, Color.WHITE, true); t.setGravity(Gravity.CENTER); t.setPadding(dp(c, 14), 0, dp(c, 14), 0); t.setTag("tab:" + which);
        t.setOnClickListener(v -> { tabShown = which; showTabs(c); fill(c); refit(c); });
        return t;
    }
    /** The tabs' labels (with how many are missed) and which is chosen. */
    private static void showTabs(Context c) {
        if (missedChip == null || allChip == null) return;
        int n = missedList.size();
        missedChip.setText(n == 0 ? "Missed" : "Missed · " + n); allChip.setText("All chats");
        for (TextView t : new TextView[]{missedChip, allChip}) {
            boolean on = ("tab:" + tabShown).equals(t.getTag());
            GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(c, 18));
            boolean green = t == missedChip && n > 0;
            int mine = color(c, MISSED_COLOR);
            look.setColor(on ? (green ? mix(mine, Color.WHITE, 0f, 0x33) : mix(ACCENT, Color.WHITE, 0f, 0x2e)) : 0x00000000); if (!on) look.setStroke(Math.max(1, dp(c, 1)), 0x26ffffff);
            t.setBackground(look); t.setTextColor(on ? (green ? mix(mine, Color.WHITE, 0.5f, 0xff) : ACCENT) : MUTED); t.setSelected(on);
            t.setContentDescription(t.getText() + (on ? ", chosen" : ""));
        }
    }
    /** The rows, from what refresh last worked out: on Missed, what you missed with a way to dismiss each; on All chats, pinned chats under their own heading, then the rest. */
    private static void fill(Context c) {
        if (items == null) return;
        items.removeAllViews();
        ChatSettings settings = new ChatSettings(c); Stamps stamps = new Stamps(c);
        if ("missed".equals(tabShown)) {
            if (missedList.isEmpty()) {
                TextView empty = text(c, "Nothing missed in the past week.", 14, MUTED, false); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(c, 12), dp(c, 24), dp(c, 12), dp(c, 24)); items.addView(empty);
            } else {
                LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(section(c, "Past week"), new LinearLayout.LayoutParams(0, -2, 1));
                TextView all = text(c, "Dismiss all", 13, ACCENT, true); all.setGravity(Gravity.CENTER); all.setPadding(dp(c, 12), dp(c, 8), dp(c, 14), dp(c, 2)); all.setMinHeight(dp(c, 40));
                all.setBackground(selectable(c)); all.setTag("dismiss-all");
                all.setOnClickListener(v -> { long now = System.currentTimeMillis(); for (EdgePanelPlan.Missed x : new ArrayList<>(missedList)) EdgeReminders.dismiss(c, x.id, now); refresh(c); });
                top.addView(all);
                items.addView(top);
                for (EdgePanelPlan.Missed x : missedList) { JSONObject chat = missedChats.get(x.id); if (chat != null) items.addView(chatRow(c, chat, settings, stamps, x.why)); }
            }
        } else {
            if (conversations.isEmpty()) {
                TextView empty = text(c, "No conversations yet.", 14, MUTED, false); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(c, 12), dp(c, 24), dp(c, 12), dp(c, 24)); items.addView(empty);
            }
            boolean anyPinned = false, others = false;
            for (JSONObject chat : conversations) {
                boolean pinned = settings.pinned(chat);
                if (pinned && !anyPinned) { items.addView(section(c, "Pinned")); anyPinned = true; }
                if (!pinned && anyPinned && !others) items.addView(section(c, "Recent"));
                if (!pinned) others = true;
                items.addView(chatRow(c, chat, settings, stamps, -1));
            }
        }
        drawn = key(c, conversations, lines, faces) + bells + "|" + missedKeyWhy() + "|" + loading;
    }
    private static String missedKeyWhy() { StringBuilder k = new StringBuilder(); for (EdgePanelPlan.Missed x : missedList) k.append(x.id).append(':').append(x.why).append(','); return k.toString(); }
    /** Shows what changed, in place (keeping your place in the list), and fits the panel to it. */
    private static void redraw(Context c) {
        if (panel == null) return;
        showHeading();
        if (missedList.isEmpty() && "missed".equals(tabShown)) tabShown = "all";
        showTabs(c);
        fill(c);
        refit(c);
    }

    /** When a chat's newest message came, as the inbox shows it: a time today, then a weekday, a date. Formats made once per redraw. */
    private static final class Stamps {
        final Context c; java.text.DateFormat time, weekday, monthDay, date;
        Stamps(Context c) { this.c = c; }
        String of(long t) {
            if (t <= 0) return "";
            java.util.Locale here = java.util.Locale.getDefault(); java.util.Date at = new java.util.Date(t);
            switch (InboxOrder.stamp(t, System.currentTimeMillis(), java.util.TimeZone.getDefault())) {
                case TIME: if (time == null) time = android.text.format.DateFormat.getTimeFormat(c); return time.format(at);
                case WEEKDAY: if (weekday == null) weekday = new java.text.SimpleDateFormat("EEE", here); return weekday.format(at);
                case MONTH_DAY: if (monthDay == null) monthDay = new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(here, "MMMd"), here); return monthDay.format(at);
                default: if (date == null) date = android.text.format.DateFormat.getDateFormat(c); return date.format(at);
            }
        }
    }

    /** One chat: photo, name and when, then its newest words as far as its notification privacy allows; bold with a dot if unread. */
    private static View chatRow(Context c, JSONObject chat, ChatSettings settings, Stamps stamps, int why) {
        String id = chat.optString("conversationID");
        boolean showName = NotificationPrivacy.showName(c, id), showText = NotificationPrivacy.showText(c, id);
        String name = showName ? PairedProtocol.title(chat) : "Conversation";
        boolean isUnread = settings.unread(chat), pinned = settings.pinned(chat);
        LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(dp(c, 62)); row.setTag("chat:" + id);
        row.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8)); row.setBackground(rowLook(c));
        Bitmap photo = showName ? faces.get(id) : null;
        View face;
        if (photo != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(photo); face = pic; }
        else {
            String initial = !showName ? "•" : name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
            TextView letter = text(c, initial, 15, Color.WHITE, true); letter.setGravity(Gravity.CENTER);
            GradientDrawable round = new GradientDrawable(); round.setShape(GradientDrawable.OVAL); round.setColor(FACE); letter.setBackground(round); face = letter;
        }
        face.setTag("face"); face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(face, new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)));
        LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(c, 12), 0, 0, 0);
        LinearLayout first = new LinearLayout(c); first.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(c, name, 15, isUnread ? Color.WHITE : INK, isUnread); who.setSingleLine(true); who.setEllipsize(android.text.TextUtils.TruncateAt.END); who.setTag("name");
        first.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        if (quietChat(c, chat)) { TextView q = text(c, "🔕", 11, MUTED, false); q.setContentDescription("Muted or snoozed"); q.setPadding(dp(c, 4), 0, 0, 0); first.addView(q); }
        if (bells.contains(id)) {
            ImageView bell = new ImageView(c); bell.setImageResource(R.drawable.ic_bell); bell.setColorFilter(0xfffbbf24); bell.setContentDescription("Reminding you"); bell.setTag("bell");
            LinearLayout.LayoutParams bellAt = new LinearLayout.LayoutParams(dp(c, 14), dp(c, 14)); bellAt.setMarginStart(dp(c, 6)); first.addView(bell, bellAt);
        }
        String when = stamps.of(PairedProtocol.time(chat));
        int unreadColor = color(c, UNREAD_COLOR);
        TextView at = text(c, when, 12, isUnread ? mix(unreadColor, Color.WHITE, 0.5f, 0xff) : MUTED, isUnread); at.setTag("time"); at.setPadding(dp(c, 8), 0, 0, 0); first.addView(at);
        words.addView(first);
        Preview worked = showText ? lines.get(id) : null;
        String preview = !showText ? (isUnread ? "New message" : "Message hidden")
            : worked != null ? worked.text : Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"), "displayContent")));
        boolean translated = worked != null && worked.translated;
        LinearLayout second = new LinearLayout(c); second.setGravity(Gravity.CENTER_VERTICAL); second.setPadding(0, dp(c, 2), 0, 0);
        if (preview.isEmpty()) preview = loading.contains(id) ? "Loading…" : isUnread ? "New message" : "No preview";
        TextView line = text(c, preview, 13, isUnread ? TEXT : MUTED, false); line.setTag("preview");
        line.setSingleLine(true); line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (translated) {
            // A small mark that this is a translation (it may not be word for word what they said).
            android.graphics.drawable.Drawable mark = c.getDrawable(R.drawable.ic_translate);
            if (mark != null) { mark = mark.mutate(); mark.setTint(MUTED); mark.setBounds(0, 0, dp(c, 13), dp(c, 13)); line.setCompoundDrawablesRelative(mark, null, null, null); line.setCompoundDrawablePadding(dp(c, 4)); }
        }
        // On Missed, why it's there, if it isn't plain unread: a question still waiting for your reply, or your reminder.
        if (why == EdgePanelPlan.QUESTION || why == EdgePanelPlan.REMINDER || why == EdgePanelPlan.UNANSWERED) {
            TextView reason = text(c, why == EdgePanelPlan.QUESTION ? "No reply yet · " : why == EdgePanelPlan.UNANSWERED ? "Read, not answered · " : "Reminder · ", 13, 0xfffbbf24, true); reason.setTag("why");
            second.addView(reason);
        }
        second.addView(line, new LinearLayout.LayoutParams(0, -2, 1));
        if (isUnread) { View dot = new View(c); GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL); d.setColor(unreadColor); dot.setBackground(d);
            LinearLayout.LayoutParams dotAt = new LinearLayout.LayoutParams(dp(c, 9), dp(c, 9)); dotAt.setMarginStart(dp(c, 8)); second.addView(dot, dotAt); }
        words.addView(second);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (why >= 0) {
            ImageView away = new ImageView(c); away.setImageResource(R.drawable.ic_close); away.setColorFilter(MUTED); away.setScaleType(ImageView.ScaleType.CENTER);
            away.setContentDescription("Dismiss " + name); away.setTag("dismiss"); away.setBackground(selectable(c));
            away.setOnClickListener(v -> { EdgeReminders.dismiss(c, id, System.currentTimeMillis()); refresh(c); });
            LinearLayout.LayoutParams awayAt = new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)); awayAt.setMarginStart(dp(c, 4)); row.addView(away, awayAt);
        }
        row.setOnLongClickListener(v -> { remindMenu(c, id, name); return true; });
        if (why >= 0) row.setTag("missed:" + id);
        row.setContentDescription(name + (pinned ? ", pinned" : "") + (isUnread ? ", unread" : "") + (bells.contains(id) ? ", reminding you" : "") + (when.isEmpty() ? "" : ", " + when) + ". " + preview + (translated ? " (translated)" : "") + ". Tap to reply; hold for reminders.");
        row.setOnClickListener(v -> {
            closePanel();
            try { c.startActivity(FloatingChatActivity.quickIntent(c, id)); }
            catch (Exception e) { Toast.makeText(c, "Conversation couldn't be opened.", Toast.LENGTH_SHORT).show(); }
        });
        return swipeable(c, row, id, name, why, isUnread);
    }

    /** A row's own look: the panel's color (so what a swipe reveals stays behind it) with the usual press ripple. */
    private static android.graphics.drawable.Drawable rowLook(Context c) {
        GradientDrawable solid = new GradientDrawable(); solid.setColor(BG); solid.setCornerRadius(dp(c, 14));
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22ffffff), solid, null);
    }
    /**
     * Swipe a row, as in the inbox: right marks it read (on Missed it's cleared too, or just cleared
     * when it's read already); left brings it back on the handle in an hour, off Missed till then.
     * TalkBack has both as actions.
     */
    private static View swipeable(Context c, View row, String id, String name, int why, boolean unread) {
        boolean onMissed = why >= 0, canRead = unread || onMissed;
        String readLabel = unread ? "Mark read" : "Clear";
        SwipeRow s = new SwipeRow(c, row, canRead ? swipeHint(c, readLabel, 0xff3b6fd8, true) : null, swipeHint(c, "In 1 hour", 0xffb7791f, false), dp(c, 84), dp(c, 140));
        if (canRead) s.onSwipeRight(() -> done(c, id, unread, onMissed));
        s.onSwipeLeft(() -> later(c, id, name));
        s.setTag("swipe:" + id);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (canRead) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.panel_mark_read, unread ? "Mark read" : "Clear from Missed"));
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.panel_later, "Remind me in 1 hour"));
            }
            @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle args) {
                if (action == R.id.panel_mark_read && canRead) { done(c, id, unread, onMissed); return true; }
                if (action == R.id.panel_later) { later(c, id, name); return true; }
                return super.performAccessibilityAction(host, action, args);
            }
        });
        return s;
    }
    private static View swipeHint(Context c, String label, int color, boolean atStart) {
        FrameLayout f = new FrameLayout(c); GradientDrawable look = new GradientDrawable(); look.setColor(color); look.setCornerRadius(dp(c, 14)); f.setBackground(look);
        TextView t = text(c, label, 14, Color.WHITE, true); t.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        f.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | (atStart ? Gravity.START : Gravity.END)));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        return f;
    }
    /** Swiped right: read (a receipt goes only where receipts are on), and off Missed when it was there. */
    private static void done(Context c, String id, boolean unread, boolean onMissed) {
        if (onMissed) EdgeReminders.dismiss(c, id, System.currentTimeMillis());
        if (unread) PairedService.markReadFromNotification(c, id, () -> refresh(c)); else refresh(c);
    }
    /** Swiped left: out of the way now, back on the handle in an hour. */
    private static void later(Context c, String id, String name) {
        long now = System.currentTimeMillis();
        EdgeReminders.later(c, id, now + 3_600_000L, now);
        said(c, name + " comes back on the handle in an hour.");
        refresh(c);
    }

    /**
     * Held on a chat in the panel: keep its face on the handle until you reply, from now or from a
     * time (an hour from now, this evening or tomorrow morning), or stop reminding.
     */
    private static void remindMenu(Context c, String id, String name) {
        if (panel == null) return;
        closeMenu();
        long now = System.currentTimeMillis(); java.util.TimeZone zone = java.util.TimeZone.getDefault();
        boolean on = EdgeReminders.reminding(c, id), tomorrow = EdgePanelPlan.eveningIsTomorrow(now, zone);
        LinearLayout m = new LinearLayout(c); m.setOrientation(LinearLayout.VERTICAL); m.setPadding(0, dp(c, 8), 0, dp(c, 8));
        GradientDrawable look = new GradientDrawable(); look.setColor(MENU); look.setCornerRadius(dp(c, 18)); look.setStroke(Math.max(1, dp(c, 1) / 2), EDGE); m.setBackground(look); m.setElevation(dp(c, 14));
        TextView head = text(c, name, 13, MUTED, true); head.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 6)); head.setSingleLine(true); head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        m.addView(head);
        if (on) m.addView(option(c, R.drawable.ic_close, "Stop reminding", () -> { EdgeReminders.stop(c, id); said(c, "No more reminders about " + name + "."); }));
        m.addView(option(c, R.drawable.ic_bell, "Keep on the handle until I reply", () -> { EdgeReminders.remind(c, id, 0, System.currentTimeMillis()); said(c, name + " stays on the handle until you reply."); }));
        m.addView(option(c, R.drawable.ic_clock, "Remind me in 1 hour", () -> later(c, id, name)));
        m.addView(option(c, R.drawable.ic_clock, tomorrow ? "Remind me tomorrow morning" : "Remind me this evening", () -> {
            EdgeReminders.later(c, id, EdgePanelPlan.evening(System.currentTimeMillis(), java.util.TimeZone.getDefault()), System.currentTimeMillis());
            said(c, name + " comes back on the handle " + (tomorrow ? "tomorrow morning." : "this evening.")); }));
        View scrim = new View(c); scrim.setBackgroundColor(0x66000000); scrim.setOnClickListener(v -> closeMenu());
        scrim.setContentDescription("Close reminder menu");
        panel.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER); at.setMargins(dp(c, 22), 0, dp(c, 22), 0);
        panel.addView(m, at);
        Fonts.apply(c, m, "list");
        menu = m; menuScrim = scrim; m.setTag("remind-menu");
    }
    private static View option(Context c, int icon, String label, Runnable pick) {
        TextView t = text(c, label, 15, Color.WHITE, false); t.setGravity(Gravity.CENTER_VERTICAL); t.setMinHeight(dp(c, 50)); t.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        android.graphics.drawable.Drawable mark = c.getDrawable(icon);
        if (mark != null) { mark = mark.mutate(); mark.setTint(ACCENT); mark.setBounds(0, 0, dp(c, 20), dp(c, 20)); t.setCompoundDrawablesRelative(mark, null, null, null); t.setCompoundDrawablePadding(dp(c, 14)); }
        t.setBackground(selectable(c)); t.setOnClickListener(v -> { closeMenu(); pick.run(); refresh(c); });
        return t;
    }
    private static void closeMenu() {
        if (panel != null) { if (menu != null) panel.removeView(menu); if (menuScrim != null) panel.removeView(menuScrim); }
        menu = null; menuScrim = null;
    }
    private static void said(Context c, String words) { Toast.makeText(c, words, Toast.LENGTH_SHORT).show(); }

    /** The app, its search open and the keyboard up: chats and every message, as in its inbox. */
    static Intent searchIntent(Context c) {
        return new Intent(c, PairedActivity.class).setAction(SEARCH).setData(Uri.parse("messagecenter://search"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }
    static final String SEARCH = "io.github.bags156.messagecenter.SEARCH";
    private static void launch(Context c, Intent i) {
        try { c.startActivity(i); } catch (Exception e) { Toast.makeText(c, "Message Center couldn't be opened.", Toast.LENGTH_SHORT).show(); }
    }
    /** The bottom row's look: a soft tint of the accent, rounded. */
    private static android.graphics.drawable.Drawable tonal(Context c) {
        GradientDrawable look = new GradientDrawable(); look.setColor(mix(ACCENT, Color.WHITE, 0f, 0x1f)); look.setCornerRadius(dp(c, 22));
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(mix(ACCENT, Color.WHITE, 0f, 0x33)), look, null);
    }
    private static View roundButton(Context c, int icon, String label, Runnable action) {
        ImageView b = new ImageView(c); b.setImageResource(icon); b.setColorFilter(ACCENT); b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(tonal(c)); b.setContentDescription(label); b.setTooltipText(label); b.setOnClickListener(v -> action.run());
        return b;
    }
    static Intent appIntent(Context c) {
        Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        return (open == null ? new Intent(c, PairedActivity.class) : open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    static Intent openIntent(Context c) {
        return new Intent(c, PairedActivity.class).setAction(OPEN).setData(Uri.parse("messagecenter://unread"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    /** Screen off closes the panel; turning the phone puts the handle back on its edge. */
    private static void watch(Context c) {
        if (watcher != null) return;
        watcher = new BroadcastReceiver() { @Override public void onReceive(Context context, Intent intent) {
            String what = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(what)) closePanel();
            // Screen on or unlocked: the handle's back if anything had left it hidden or gone.
            else if (Intent.ACTION_SCREEN_ON.equals(what) || Intent.ACTION_USER_PRESENT.equals(what)) {
                if (handle == null && !panelOpen()) { attachTries = 0; show(c); } else heal();
                // What rows may show depends on the lock; the waiting panel's redrawn now, not as it comes out.
                refresh(c);
            }
            else show(c);
        }};
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF); f.addAction(Intent.ACTION_CONFIGURATION_CHANGED); f.addAction(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_USER_PRESENT);
        c.registerReceiver(watcher, f, Context.RECEIVER_NOT_EXPORTED);
    }

    private static WindowManager.LayoutParams overlay(int width, int height) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; p.setFitInsetsTypes(0);
        return p;
    }
    private static TextView text(Context c, String words, int size, int color, boolean bold) {
        TextView t = new TextView(c); t.setText(words); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    private static ImageView control(Context c, int drawable, String description, Runnable action) {
        ImageView v = new ImageView(c); v.setImageResource(drawable); v.setColorFilter(MUTED); v.setPadding(dp(c, 15), dp(c, 15), dp(c, 15), dp(c, 15));
        v.setContentDescription(description); v.setBackground(selectable(c)); v.setOnClickListener(x -> action.run());
        return v;
    }
    private static android.graphics.drawable.Drawable selectable(Context c) {
        android.util.TypedValue value = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return value.resourceId == 0 ? null : c.getDrawable(value.resourceId);
    }
    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
