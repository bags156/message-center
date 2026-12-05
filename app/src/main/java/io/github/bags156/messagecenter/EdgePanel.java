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
    private static final ExecutorService reads = Executors.newSingleThreadExecutor();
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
    /** Chats with a reminder set, for the bell on their rows. */
    private static java.util.Set<String> bells = new java.util.HashSet<>();
    /** A reminder menu open over the panel, and the dimming behind it. */
    private static View menu, menuScrim;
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
    static int insetShare(Context c) { return Math.max(0, Math.min(500, prefs(c).getInt(IN, 0))); }
    /** Whether the handle shows the number of unread chats. */
    static boolean showsCount(Context c) { return prefs(c).getBoolean(COUNT, true); }
    /** Whether new messages stop popping up as banners while the panel's on (the handle shows them). Off unless you turn it on. */
    static final String HIDE_BANNERS = "edge_hide_banners";
    static boolean hidesBanners(Context c) { return prefs(c).getBoolean(HIDE_BANNERS, false); }
    static boolean overlayAllowed(Context c) { return Settings.canDrawOverlays(c); }
    static boolean showing() { return handle != null; }
    static boolean panelOpen() { return panel != null; }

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
        if (handle == null && panel == null) return;
        reads.execute(() -> {
            List<JSONObject> chats = new ArrayList<>(); int loud = 0, all = 0;
            Map<String, Bitmap> f = new HashMap<>(); Map<String, Preview> l = new HashMap<>(); List<String[]> todo = new ArrayList<>();
            List<EdgePanelPlan.Missed> missing = new ArrayList<>(); Map<String, JSONObject> missingChats = new HashMap<>();
            Map<String, Long> reminders = EdgeReminders.reminders(c), dismissed = EdgeReminders.dismissed(c), wasMissed = EdgeReminders.missedAt(c);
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
                        List<JSONObject> newest = store.messages(id, 1); JSONObject m = newest.isEmpty() ? null : newest.get(0);
                        long at = m == null ? PairedProtocol.time(chat) : Math.max(PairedProtocol.time(m), 1);
                        boolean incoming = m != null && !PairedProtocol.outgoing(m, chat);
                        // Automated senders (short codes like your carrier's) and groups that aren't talking to you don't count as missed.
                        boolean leftOut = quiet || automated(chat, settings) || (incoming && Avatars.isGroup(chat) && !toYou(c, store, chat, m));
                        facts.add(new EdgePanelPlan.Facts(id, isUnread, leftOut, incoming, at, m == null ? "" : CarReading.words(m),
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
                    if (NotificationPrivacy.showName(c, id)) { Bitmap b = face(c, chat, px); if (b != null) f.put(id, b); }
                    if (NotificationPrivacy.showText(c, id)) l.put(id, preview(c, store, settings, chat, target, i < TRANSLATE_ROWS ? todo : null));
                    i++;
                }
            } catch (Exception e) { Diagnostics.note("Side panel couldn't list chats: " + e.getClass().getSimpleName()); return; }
            finally { if (own != null) own.close(); }
            if (shown && !todo.isEmpty()) translate(c, todo, target);
            int counted = loud, total = all;
            StringBuilder missedKey = new StringBuilder(); for (EdgePanelPlan.Missed x : missing) missedKey.append(x.id).append(':').append(x.why).append(',');
            String next = key(c, chats, l, f) + reminded + "|" + missedKey;
            main.post(() -> {
                boolean changed = !next.equals(drawn);
                conversations = chats; faces = f; lines = l; count = counted; unread = total; bells = reminded;
                missedList = missing; missedChats = missingChats; showCount();
                if (peek != null && peeking != null) updatePeek();
                if (panel != null && changed) redraw(c);
            });
        });
    }

    private static String key(Context c, List<JSONObject> chats, Map<String, Preview> l, Map<String, Bitmap> f) {
        ChatSettings settings = new ChatSettings(c);
        StringBuilder k = new StringBuilder();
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
    /** A text from an automated sender (a short code like your carrier's 456) that isn't in your contacts or pinned. */
    private static boolean automated(JSONObject chat, ChatSettings settings) {
        if (settings.pinned(chat) || Avatars.isGroup(chat)) return false;
        JSONObject other = PairedProtocol.other(chat);
        return other != null && !PairedProtocol.known(other) && SmartText.shortCodeSender(PairedProtocol.number(other));
    }
    /** A group message for you: it mentions you, or replies to something you said. */
    private static boolean toYou(Context c, PairedStore store, JSONObject chat, JSONObject m) {
        try {
            if (ChatText.mentions(PairedProtocol.text(m), PairedService.mentionNames(c, chat))) return true;
            String target = ReplyReferences.primary(m);
            JSONObject said = target.isEmpty() ? null : store.message(target);
            return said != null && PairedProtocol.outgoing(said, chat);
        } catch (Exception e) { return false; }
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
     * What a row's second line says: the newest message, in the language you read in when it's been
     * translated (and, for one you sent translated, what you wrote). One that hasn't been translated
     * yet is added to todo (chat, message, words, the chat's language) when todo isn't null.
     */
    private static Preview preview(Context c, PairedStore store, ChatSettings settings, JSONObject chat, String target, List<String[]> todo) {
        String id = chat.optString("conversationID");
        String said = Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"), "displayContent")));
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
        int inset = EdgePanelPlan.inset(insetShare(c), w, screenW);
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
        root.setContentDescription("Side panel. Swipe in or tap to open; drag to move it.");
        root.setOnTouchListener(new Gesture(c, right));
        // Keep this stretch of the edge for the panel, not Android's Back swipe.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, r - l, b - t))));
        WindowManager.LayoutParams p = overlay(w, h);
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = inset;
        p.y = EdgePanelPlan.top(screenH, safe.top, safe.bottom, h, spot(c));
        p.setTitle("Message Center unread side panel handle");
        try { windows.addView(root, p); handle = root; showCount(); }
        catch (RuntimeException e) { handle = null; Diagnostics.note("Side panel handle unavailable: " + e.getClass().getSimpleName()); }
    }

    private static void detachHandle() {
        if (handle != null && windows != null) try { windows.removeView(handle); } catch (RuntimeException ignored) { /* already gone */ }
        handle = null; bar = null; badge = null; closePeek();
    }

    /** Green while something's missed (unread from the past week, a question waiting for your reply, a reminder that's due). */
    static final int MISSED_GREEN = 0xff22c55e;
    /** The handle: a slim bar with the unread count, green while something's missed, brighter while something is unread. */
    private static void showCount() {
        if (handle == null || app == null) return;
        boolean missed = !missedList.isEmpty();
        GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(app, 3));
        look.setColor(missed ? MISSED_GREEN : count > 0 ? 0xcc8eb8ff : 0x66a8b0bc); bar.setBackground(look); bar.setTag(missed ? "missed" : "plain");
        GradientDrawable dot = new GradientDrawable(); dot.setShape(GradientDrawable.OVAL); dot.setColor(missed ? 0xff16a34a : 0xff3b82f6); badge.setBackground(dot);
        badge.setVisibility(count > 0 && showsCount(app) ? View.VISIBLE : View.GONE); badge.setText(count > 99 ? "99+" : String.valueOf(count));
        handle.setContentDescription((missed ? missedList.size() + " missed in the past week. " : "")
            + (count == 0 ? "No unread conversations" : count + (count == 1 ? " unread conversation" : " unread conversations")) + ". Side panel: swipe in or tap to open.");
    }

    /**
     * A text just arrived in a chat (not a muted or snoozed one, nor one you're looking at): the
     * handle turns green (it's missed until you read it), and, if you've turned peeking on, slides
     * out its name and first words for a few seconds. Any thread.
     */
    static void arrived(Context context, String chat, JSONObject m) {
        Context c = context.getApplicationContext();
        if (chat == null || chat.isEmpty() || chat.equals(ChatBubbles.onScreen())) return;
        refresh(c);
        if (m != null && EdgeReminders.peek(c)) peekAt(c, chat, m);
    }

    /** How long a peek stays out untouched. */
    static long peekMs = 6000;
    private static final Runnable peekAway = EdgePanel::closePeek;
    /** Slides out a new text's sender and first words beside the handle (as far as notification privacy allows). */
    static void peekAt(Context context, String chat, JSONObject m) {
        Context c = context.getApplicationContext();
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
    private static void showPeek(Context c, String chat, JSONObject m, String name, Bitmap b) {
        if (handle == null || panel != null || windows == null) return;
        closePeek();
        boolean right = onRight(c);
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        int screenW = metrics.getBounds().width(), width = Math.min(dp(c, 300), screenW - dp(c, 32));
        LinearLayout card = new LinearLayout(c); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 12));
        float r = dp(c, 22); GradientDrawable look = new GradientDrawable(); look.setColor(0xff161a21); look.setStroke(1, 0x1affffff);
        look.setCornerRadii(right ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{0, 0, r, r, r, r, 0, 0}); card.setBackground(look); card.setElevation(dp(c, 10));
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL);
        View face;
        if (b != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(b); face = pic; }
        else { face = text(c, name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT), 16, Color.WHITE, true); ((TextView) face).setGravity(Gravity.CENTER);
            GradientDrawable round = new GradientDrawable(); round.setShape(GradientDrawable.OVAL); round.setColor(0xff32466c); face.setBackground(round); }
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(face, new LinearLayout.LayoutParams(dp(c, 42), dp(c, 42)));
        LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(c, 12), 0, 0, 0);
        LinearLayout first = new LinearLayout(c); first.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(c, name, 15, Color.WHITE, true); who.setSingleLine(true); who.setEllipsize(android.text.TextUtils.TruncateAt.END);
        first.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        TextView now = text(c, "now", 12, 0xff9cc2ff, true); now.setPadding(dp(c, 8), 0, 0, 0); first.addView(now);
        words.addView(first);
        LinearLayout second = new LinearLayout(c); second.setGravity(Gravity.TOP); second.setPadding(0, dp(c, 3), 0, 0);
        peekMark = new ImageView(c); peekMark.setImageResource(R.drawable.ic_translate); peekMark.setColorFilter(0xff8d97a8); peekMark.setContentDescription("Translated");
        LinearLayout.LayoutParams markAt = new LinearLayout.LayoutParams(dp(c, 13), dp(c, 13)); markAt.setMarginEnd(dp(c, 5)); markAt.topMargin = dp(c, 3);
        second.addView(peekMark, markAt);
        peekWords = text(c, "", 14, 0xffd5deeb, false); peekWords.setMaxLines(3); peekWords.setEllipsize(android.text.TextUtils.TruncateAt.END);
        second.addView(peekWords, new LinearLayout.LayoutParams(0, -2, 1));
        words.addView(second);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);
        LinearLayout buttons = new LinearLayout(c); buttons.setPadding(dp(c, 54), dp(c, 10), 0, 0);
        TextView reply = pill(c, "Reply", true), later = pill(c, "Later", false);
        reply.setOnClickListener(v -> { closePeek(); try { c.startActivity(FloatingChatActivity.quickIntent(c, chat)); } catch (Exception e) { Toast.makeText(c, "Conversation couldn't be opened.", Toast.LENGTH_SHORT).show(); } });
        later.setOnClickListener(v -> closePeek());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(c, 40), 1); buttons.addView(reply, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(c, 40), 1); half2.setMarginStart(dp(c, 8)); buttons.addView(later, half2);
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
        try {
            windows.addView(card, p); peek = card; card.setTag("peek:" + chat);
            if (ValueAnimator.areAnimatorsEnabled()) { card.setTranslationX(right ? width : -width); card.animate().translationX(0).setDuration(180).start(); }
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
        boolean was = peek != null; peek = null; peeking = null; peekWords = null; peekMark = null;
        if (was && handle != null && panel == null) handle.setVisibility(View.VISIBLE);
    }
    static boolean peeking() { return peek != null; }
    private static TextView pill(Context c, String label, boolean strong) {
        TextView t = text(c, label, 14, strong ? Color.WHITE : 0xff9cc2ff, true); t.setGravity(Gravity.CENTER);
        GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(c, 20)); look.setColor(strong ? 0xff3b82f6 : 0x293b82f6);
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff), look, null));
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
        }
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downX = e.getRawX(); downY = e.getRawY(); opened = false; moving = false;
                    WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams(); startX = p.x; startY = p.y;
                    main.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout());
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!moving && !opened) {
                        int what = EdgePanelPlan.drag(right, dx, dy, dp(c, 16), dp(c, 12));
                        if (what == EdgePanelPlan.OPEN) { opened = true; main.removeCallbacks(hold); openPanel(c, right, true); }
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
                        EdgePanelPlan.Across at = EdgePanelPlan.across(left, v.getWidth(), screen.width(), dp(c, 28));
                        prefs(c).edit().putString(SIDE, at.right ? "right" : "left").putInt(IN, EdgePanelPlan.insetShare(at.inset, screen.width()))
                            .putInt(SPOT, EdgePanelPlan.spotFor(p.y, v.getHeight(), screen.height())).apply();
                        show(c);
                    } else if (!opened && e.getActionMasked() == MotionEvent.ACTION_UP
                            && Math.abs(e.getRawX() - downX) < dp(c, 12) && Math.abs(e.getRawY() - downY) < dp(c, 12)) {
                        openPanel(c, right, true);
                    }
                }
                default -> { }
            }
            return true;
        }
    }

    // ---- The panel ----

    /** Opens the panel by the handle (Checks call this directly; people swipe or tap). */
    static void open(Context context) { Context c = context.getApplicationContext(); main.post(() -> { if (handle != null && panel == null) openPanel(c, onRight(c), true); }); }
    static void close() { main.post(EdgePanel::closePanel); }

    private static void openPanel(Context c, boolean right, boolean slide) {
        if (panel != null || windows == null) return;
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int screenW = metrics.getBounds().width();
        int width = Math.min(dp(c, 336), screenW - safe.left - safe.right - dp(c, 32));
        if (width < dp(c, 180)) return;
        int handleInset = handle == null ? 0 : ((WindowManager.LayoutParams) handle.getLayoutParams()).x;
        // On the edge, the panel slides out of it: flush with that edge, rounded only on the inside. Moved off the edge, it's a card.
        boolean flush = handleInset == 0;
        boolean blur = windows.isCrossWindowBlurEnabled();
        LinearLayout card = new LinearLayout(c); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 6));
        float r = dp(c, 24); GradientDrawable bg = new GradientDrawable(); bg.setColor(blur ? 0xe6161a21 : 0xff161a21); bg.setStroke(1, 0x1affffff);
        bg.setCornerRadii(!flush ? new float[]{r, r, r, r, r, r, r, r} : right ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{0, 0, r, r, r, r, 0, 0});
        card.setBackground(bg); card.setElevation(dp(c, 10));
        // Header: the two tabs (Missed, with how many in green, and All chats) and close. With Missed turned off, just "Messages".
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(c, 6), 0, 0, 0); top.setMinimumHeight(dp(c, 52));
        boolean tabbed = EdgeReminders.missed(c);
        if (tabbed) {
            String missedNow = missedKey();
            if (missedList.isEmpty()) tabShown = "all"; else if (!missedNow.equals(seenMissed)) tabShown = "missed";
            seenMissed = missedNow;
            missedTab = tab(c, "missed"); allTab = tab(c, "all");
            top.addView(missedTab, new LinearLayout.LayoutParams(-2, dp(c, 48)));
            top.addView(allTab, new LinearLayout.LayoutParams(-2, dp(c, 48)));
            title = (TextView) missedTab.getChildAt(0);
        } else {
            tabShown = "all";
            title = text(c, "Messages", 18, Color.WHITE, true); title.setPadding(dp(c, 8), 0, 0, 0); title.setAccessibilityHeading(true); Fonts.area(title, "titles");
            top.addView(title, new LinearLayout.LayoutParams(-2, -2));
        }
        top.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(control(c, R.drawable.ic_close, "Close side panel", EdgePanel::closePanel), new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        card.addView(top);
        View rule = new View(c); rule.setBackgroundColor(0x14ffffff);
        LinearLayout.LayoutParams ruleAt = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1) / 2)); ruleAt.setMargins(dp(c, 10), 0, dp(c, 10), 0); card.addView(rule, ruleAt);
        showTabs(c);
        ScrollView list = new ScrollView(c); list.setVerticalScrollBarEnabled(false); items = new LinearLayout(c); items.setOrientation(LinearLayout.VERTICAL); list.addView(items);
        card.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        // The foot: Dismiss all on the left (on Missed), and a plain link into the app on the right.
        bottom = new LinearLayout(c); bottom.setGravity(Gravity.CENTER_VERTICAL); bottom.setMinimumHeight(dp(c, 46));
        TextView all = text(c, "Dismiss all", 14, 0xffaeb8c9, true); all.setGravity(Gravity.CENTER_VERTICAL); all.setPadding(dp(c, 12), 0, dp(c, 12), 0); all.setMinHeight(dp(c, 44));
        all.setBackground(selectable(c)); all.setTag("dismiss-all");
        all.setOnClickListener(v -> { long now = System.currentTimeMillis(); for (EdgePanelPlan.Missed x : new ArrayList<>(missedList)) EdgeReminders.dismiss(c, x.id, now); refresh(c); });
        bottom.addView(all);
        bottom.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        TextView open = text(c, "Open Message Center \u203a", 14, 0xff9cc2ff, true); open.setGravity(Gravity.CENTER_VERTICAL); open.setPadding(dp(c, 12), 0, dp(c, 12), 0); open.setMinHeight(dp(c, 44));
        open.setBackground(selectable(c)); open.setTag("open-app");
        open.setOnClickListener(v -> { boolean anyUnread = unread > 0; closePanel(); try { c.startActivity(anyUnread ? openIntent(c) : appIntent(c)); } catch (Exception e) { Toast.makeText(c, "Message Center couldn't be opened.", Toast.LENGTH_SHORT).show(); } });
        bottom.addView(open);
        card.addView(bottom);
        fill(c);
        // The card sits in a frame, so a reminder menu can open over it in the same window.
        FrameLayout frame = new FrameLayout(c); frame.addView(card, new FrameLayout.LayoutParams(-1, -1));
        // A tap anywhere else closes it; so does the screen turning off.
        frame.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { closePanel(); return true; } return false; });
        // Your fonts: titles for the tabs, the chat list's for the rest.
        Fonts.follow(c, frame, "list");
        WindowManager.LayoutParams p = overlay(width, dp(c, 200));
        p.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        // A light blur of what's behind, where the phone does window blurs (not in battery saver, say).
        if (blur) { p.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND; p.setBlurBehindRadius(dp(c, 6)); }
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = flush ? 0 : EdgePanelPlan.panelInset(handleInset, width, screenW, dp(c, 10));
        p.setTitle("Message Center side panel");
        place(c, p);
        try {
            closePeek();
            windows.addView(frame, p); panel = frame; shown = true; refresh(c);
            if (slide && ValueAnimator.areAnimatorsEnabled()) { frame.setTranslationX(right ? width : -width); frame.setAlpha(0f); frame.animate().translationX(0).alpha(1f).setDuration(180).start(); }
            if (handle != null) handle.setVisibility(View.INVISIBLE);
        } catch (RuntimeException e) { panel = null; Diagnostics.note("Side panel unavailable: " + e.getClass().getSimpleName()); }
    }

    /**
     * The panel's height fits what the chosen tab shows (one missed chat makes a short panel; up to about
     * eight rows, then it scrolls), placed beside the handle and kept clear of the system bars.
     */
    private static void place(Context c, WindowManager.LayoutParams p) {
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int screenH = metrics.getBounds().height();
        int rows, headings = 0;
        if ("missed".equals(tabShown)) rows = Math.max(1, Math.min(8, missedList.size()));
        else {
            rows = Math.max(1, Math.min(8, conversations.size()));
            ChatSettings settings = new ChatSettings(c); boolean pinned = false, other = false;
            for (int i = 0; i < Math.min(8, conversations.size()); i++) if (settings.pinned(conversations.get(i))) pinned = true; else other = true;
            headings = (pinned ? 1 : 0) + (pinned && other ? 1 : 0);
        }
        int height = Math.min(dp(c, 52 + 1 + rows * 56 + headings * 32 + 46 + 14), screenH - safe.top - safe.bottom - dp(c, 32));
        int handleY = handle == null ? screenH / 3 : ((WindowManager.LayoutParams) handle.getLayoutParams()).y;
        p.height = height;
        p.y = EdgePanelPlan.panelTop(screenH, safe.top + dp(c, 8), safe.bottom + dp(c, 8), height, handleY + dp(c, EdgePanelPlan.HEIGHT_DP) / 2);
    }
    /** Fits the open panel to what it now shows, growing or shrinking at the bottom (the tabs stay put under your finger). */
    private static void refit(Context c) {
        if (panel == null || windows == null) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) panel.getLayoutParams();
        int was = p.height, wasY = p.y; place(c, p);
        android.view.WindowMetrics metrics = windows.getCurrentWindowMetrics();
        int floor = metrics.getBounds().height() - metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()).bottom - dp(c, 8);
        p.y = Math.max(0, Math.min(wasY, floor - p.height));
        if (p.height != was || p.y != wasY) try { windows.updateViewLayout(panel, p); } catch (RuntimeException ignored) { /* detached */ }
    }

    private static void closePanel() {
        if (panel != null && windows != null) try { windows.removeView(panel); } catch (RuntimeException ignored) { /* already gone */ }
        panel = null; items = null; title = null; shown = false; menu = null; menuScrim = null; missedTab = null; allTab = null; bottom = null;
        if (handle != null) handle.setVisibility(View.VISIBLE);
    }

    private static LinearLayout missedTab, allTab, bottom;
    /** A section's label, like the app's settings headings. */
    private static TextView section(Context c, String label) {
        TextView t = text(c, label.toUpperCase(java.util.Locale.getDefault()), 11, 0xff8d97a8, true);
        t.setLetterSpacing(0.08f); t.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 4)); t.setAccessibilityHeading(true);
        return t;
    }
    private static String missedKey() { StringBuilder k = new StringBuilder(); for (EdgePanelPlan.Missed x : missedList) k.append(x.id).append(':').append(x.at).append(','); return k.toString(); }
    /** A tab in the header: its label over a short line that shows when it's chosen. */
    private static LinearLayout tab(Context c, String which) {
        LinearLayout t = new LinearLayout(c); t.setOrientation(LinearLayout.VERTICAL); t.setGravity(Gravity.CENTER); t.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), 0);
        t.setTag("tab:" + which); t.setBackground(selectable(c)); t.setClickable(true);
        TextView label = text(c, "", 16, Color.WHITE, true); label.setSingleLine(true); Fonts.area(label, "titles");
        t.addView(label, new LinearLayout.LayoutParams(-2, 0, 1));
        View line = new View(c); LinearLayout.LayoutParams lineAt = new LinearLayout.LayoutParams(dp(c, 24), dp(c, 3)); lineAt.bottomMargin = dp(c, 4); t.addView(line, lineAt);
        t.setOnClickListener(v -> { tabShown = which; showTabs(c); fill(c); refit(c); });
        return t;
    }
    /** The tabs' labels (Missed with how many, in green) and which is chosen. */
    private static void showTabs(Context c) {
        if (bottom != null) bottom.findViewWithTag("dismiss-all").setVisibility("missed".equals(tabShown) && !missedList.isEmpty() ? View.VISIBLE : View.GONE);
        if (missedTab == null || allTab == null) return;
        int n = missedList.size();
        for (LinearLayout t : new LinearLayout[]{missedTab, allTab}) {
            boolean on = ("tab:" + tabShown).equals(t.getTag()), missed = t == missedTab;
            TextView label = (TextView) t.getChildAt(0); View line = t.getChildAt(1);
            int ink = on ? Color.WHITE : 0xff8d97a8;
            if (missed && n > 0) {
                android.text.SpannableString words = new android.text.SpannableString("Missed " + n);
                words.setSpan(new android.text.style.ForegroundColorSpan(ink), 0, 6, 0);
                words.setSpan(new android.text.style.ForegroundColorSpan(0xff4ade80), 7, words.length(), 0);
                label.setText(words);
            } else { label.setText(missed ? "Missed" : "All chats"); label.setTextColor(ink); }
            GradientDrawable mark = new GradientDrawable(); mark.setCornerRadius(dp(c, 2)); mark.setColor(missed && n > 0 ? 0xff4ade80 : 0xff8eb8ff);
            line.setBackground(mark); line.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            t.setSelected(on);
            t.setContentDescription((missed ? (n > 0 ? "Missed, " + n : "Missed") : "All chats") + (on ? ", chosen" : "") + ", tab");
        }
    }
    /** The rows, from what refresh last worked out: on Missed, what you missed with a way to dismiss each; on All chats, pinned chats under their own heading, then the rest. */
    private static void fill(Context c) {
        if (items == null) return;
        items.removeAllViews();
        ChatSettings settings = new ChatSettings(c); Stamps stamps = new Stamps(c);
        if ("missed".equals(tabShown)) {
            if (missedList.isEmpty()) {
                TextView empty = text(c, "Nothing missed in the past week.", 14, 0xffaeb8c9, false); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(c, 12), dp(c, 18), dp(c, 12), dp(c, 18)); items.addView(empty);
            } else for (EdgePanelPlan.Missed x : missedList) { JSONObject chat = missedChats.get(x.id); if (chat != null) items.addView(chatRow(c, chat, settings, stamps, x.why)); }
        } else {
            if (conversations.isEmpty()) {
                TextView empty = text(c, "No conversations yet.", 14, 0xffaeb8c9, false); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(c, 12), dp(c, 18), dp(c, 12), dp(c, 18)); items.addView(empty);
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
        drawn = key(c, conversations, lines, faces) + bells + "|" + missedKeyWhy();
    }
    private static String missedKeyWhy() { StringBuilder k = new StringBuilder(); for (EdgePanelPlan.Missed x : missedList) k.append(x.id).append(':').append(x.why).append(','); return k.toString(); }
    /** Shows what changed, in place (keeping your place in the list), and fits the panel to it. */
    private static void redraw(Context c) {
        if (panel == null) return;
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
        LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(dp(c, 56)); row.setTag("chat:" + id);
        row.setPadding(dp(c, 10), dp(c, 6), why >= 0 ? dp(c, 2) : dp(c, 12), dp(c, 6)); row.setBackground(selectable(c));
        Bitmap photo = showName ? faces.get(id) : null;
        View face;
        if (photo != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(photo); face = pic; }
        else {
            String initial = !showName ? "•" : name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
            TextView letter = text(c, initial, 15, Color.WHITE, true); letter.setGravity(Gravity.CENTER);
            GradientDrawable round = new GradientDrawable(); round.setShape(GradientDrawable.OVAL); round.setColor(0xff32466c); letter.setBackground(round); face = letter;
        }
        face.setTag("face"); face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(face, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));
        LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(c, 12), 0, 0, 0);
        LinearLayout first = new LinearLayout(c); first.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(c, name, 15, isUnread ? Color.WHITE : 0xffe3e8ef, isUnread); who.setSingleLine(true); who.setEllipsize(android.text.TextUtils.TruncateAt.END); who.setTag("name");
        first.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        if (quietChat(c, chat)) { TextView q = text(c, "🔕", 11, 0xffaeb8c9, false); q.setContentDescription("Muted or snoozed"); q.setPadding(dp(c, 4), 0, 0, 0); first.addView(q); }
        if (bells.contains(id)) {
            ImageView bell = new ImageView(c); bell.setImageResource(R.drawable.ic_bell); bell.setColorFilter(0xfffbbf24); bell.setContentDescription("Reminding you"); bell.setTag("bell");
            LinearLayout.LayoutParams bellAt = new LinearLayout.LayoutParams(dp(c, 14), dp(c, 14)); bellAt.setMarginStart(dp(c, 6)); first.addView(bell, bellAt);
        }
        // On Missed, why it's there (if not plain unread), as a small label by the time, so the message line is the message.
        if (why == EdgePanelPlan.QUESTION || why == EdgePanelPlan.REMINDER || why == EdgePanelPlan.UNANSWERED) {
            TextView reason = text(c, why == EdgePanelPlan.QUESTION ? "No reply yet" : why == EdgePanelPlan.UNANSWERED ? "Read, not answered" : "Reminder", 11, 0xfffbbf24, true); reason.setTag("why");
            reason.setSingleLine(true); reason.setPadding(dp(c, 6), 0, 0, 0); first.addView(reason);
        }
        String when = stamps.of(PairedProtocol.time(chat));
        TextView at = text(c, when, 12, isUnread ? 0xff9cc2ff : 0xff8d97a8, isUnread); at.setTag("time"); at.setPadding(dp(c, 8), 0, 0, 0); first.addView(at);
        words.addView(first);
        Preview worked = showText ? lines.get(id) : null;
        String preview = !showText ? (isUnread ? "New message" : "Message hidden")
            : worked != null ? worked.text : Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"), "displayContent")));
        boolean translated = worked != null && worked.translated;
        LinearLayout second = new LinearLayout(c); second.setGravity(Gravity.CENTER_VERTICAL); second.setPadding(0, dp(c, 2), 0, 0);
        TextView line = text(c, preview, 13, isUnread ? 0xffd5deeb : 0xff8d97a8, false); line.setTag("preview");
        line.setSingleLine(true); line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (translated) {
            // A small mark that this is a translation (it may not be word for word what they said).
            android.graphics.drawable.Drawable mark = c.getDrawable(R.drawable.ic_translate);
            if (mark != null) { mark = mark.mutate(); mark.setTint(0xff8d97a8); mark.setAlpha(190); mark.setBounds(0, 0, dp(c, 11), dp(c, 11)); line.setCompoundDrawablesRelative(mark, null, null, null); line.setCompoundDrawablePadding(dp(c, 4)); }
        }
        second.addView(line, new LinearLayout.LayoutParams(0, -2, 1));
        if (isUnread) { View dot = new View(c); GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL); d.setColor(0xff3b82f6); dot.setBackground(d);
            LinearLayout.LayoutParams dotAt = new LinearLayout.LayoutParams(dp(c, 9), dp(c, 9)); dotAt.setMarginStart(dp(c, 8)); second.addView(dot, dotAt); }
        // Nothing to show yet (no message loaded): just the name, rather than a line that reads like an error.
        if (preview.isEmpty() && !isUnread) second.setVisibility(View.GONE);
        words.addView(second);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (why >= 0) {
            ImageView away = new ImageView(c); away.setImageResource(R.drawable.ic_close); away.setColorFilter(0xff8d97a8); away.setScaleType(ImageView.ScaleType.FIT_CENTER); away.setPadding(dp(c, 13), dp(c, 13), dp(c, 13), dp(c, 13));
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
        return row;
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
        GradientDrawable look = new GradientDrawable(); look.setColor(0xff232a36); look.setCornerRadius(dp(c, 18)); m.setBackground(look); m.setElevation(dp(c, 14));
        TextView head = text(c, name, 13, 0xffaeb8c9, true); head.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 6)); head.setSingleLine(true); head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        m.addView(head);
        if (on) m.addView(option(c, R.drawable.ic_close, "Stop reminding", () -> { EdgeReminders.stop(c, id); said(c, "No more reminders about " + name + "."); }));
        m.addView(option(c, R.drawable.ic_bell, "Keep on the handle until I reply", () -> { EdgeReminders.remind(c, id, 0, System.currentTimeMillis()); said(c, name + " stays on the handle until you reply."); }));
        m.addView(option(c, R.drawable.ic_clock, "Remind me in 1 hour", () -> { EdgeReminders.remind(c, id, System.currentTimeMillis() + 3_600_000L, System.currentTimeMillis()); said(c, name + " comes back on the handle in an hour."); }));
        m.addView(option(c, R.drawable.ic_clock, tomorrow ? "Remind me tomorrow morning" : "Remind me this evening", () -> {
            EdgeReminders.remind(c, id, EdgePanelPlan.evening(System.currentTimeMillis(), java.util.TimeZone.getDefault()), System.currentTimeMillis());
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
        if (mark != null) { mark = mark.mutate(); mark.setTint(0xff9cc2ff); mark.setBounds(0, 0, dp(c, 20), dp(c, 20)); t.setCompoundDrawablesRelative(mark, null, null, null); t.setCompoundDrawablePadding(dp(c, 14)); }
        t.setBackground(selectable(c)); t.setOnClickListener(v -> { closeMenu(); pick.run(); refresh(c); });
        return t;
    }
    private static void closeMenu() {
        if (panel != null) { if (menu != null) panel.removeView(menu); if (menuScrim != null) panel.removeView(menuScrim); }
        menu = null; menuScrim = null;
    }
    private static void said(Context c, String words) { Toast.makeText(c, words, Toast.LENGTH_SHORT).show(); }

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
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) closePanel(); else show(c);
        }};
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF); f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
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
        ImageView v = new ImageView(c); v.setImageResource(drawable); v.setColorFilter(0xffb4bdca); v.setPadding(dp(c, 15), dp(c, 15), dp(c, 15), dp(c, 15));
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
