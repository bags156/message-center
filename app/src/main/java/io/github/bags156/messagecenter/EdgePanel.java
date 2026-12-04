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
    /** The tab of faces the handle becomes while someone's waiting, and the peek at a new text. */
    private static LinearLayout tab;
    private static View peek;
    private static JSONObject peeking;
    /** Who's waiting (newest first, with their round photos; null where the name is hidden), how many, and since when the faces have been up. */
    private static List<String> waitingIds = new ArrayList<>();
    private static List<Bitmap> waitingFaces = new ArrayList<>();
    private static long facesSince;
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
            List<String> who = new ArrayList<>(); List<Bitmap> whoFaces = new ArrayList<>(); long[] since = new long[1];
            java.util.Set<String> reminded = new java.util.HashSet<>(EdgeReminders.reminders(c).keySet());
            ChatSettings settings = new ChatSettings(c); String target = settings.readLanguage();
            PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
            PairedStore store = shared == null ? own : shared;
            try {
                int others = 0;
                java.util.Set<String> unreadIds = new java.util.HashSet<>();
                for (JSONObject chat : panelChats(store, settings)) {
                    boolean pinned = settings.pinned(chat);
                    if (settings.unread(chat)) { all++; unreadIds.add(chat.optString("conversationID")); if (!quietChat(c, chat)) loud++; }
                    if (pinned || others++ < LIMIT) chats.add(chat);
                }
                // Who's waiting: a text that arrived and is still unread, or a reminder that's due. Read ones are let go of.
                EdgeReminders.keepOnly(c, unreadIds);
                if (EdgeReminders.faces(c)) {
                    int facePx = dp(c, 38);
                    for (String id : EdgePanelPlan.faces(EdgeReminders.waiting(c), EdgeReminders.reminders(c), unreadIds, System.currentTimeMillis(), since)) {
                        JSONObject chat = store.chat(id); if (chat == null) continue;
                        who.add(id); whoFaces.add(NotificationPrivacy.showName(c, id) ? face(c, chat, facePx) : null);
                    }
                }
                int px = dp(c, 36);
                for (int i = 0; i < chats.size(); i++) {
                    JSONObject chat = chats.get(i); String id = chat.optString("conversationID");
                    if (NotificationPrivacy.showName(c, id)) { Bitmap b = face(c, chat, px); if (b != null) f.put(id, b); }
                    if (NotificationPrivacy.showText(c, id)) l.put(id, preview(c, store, settings, chat, target, i < TRANSLATE_ROWS ? todo : null));
                }
            } catch (Exception e) { Diagnostics.note("Side panel couldn't list chats: " + e.getClass().getSimpleName()); return; }
            finally { if (own != null) own.close(); }
            if (shown && !todo.isEmpty()) translate(c, todo, target);
            int counted = loud, total = all; String next = key(c, chats, l, f) + reminded;
            main.post(() -> {
                boolean changed = !next.equals(drawn);
                boolean newFace = !who.isEmpty() && (waitingIds.isEmpty() || !waitingIds.get(0).equals(who.get(0)) || since[0] > facesSince);
                if (newFace) facesSince = Math.max(since[0], facesSince);
                conversations = chats; faces = f; lines = l; count = counted; unread = total; bells = reminded;
                waitingIds = who; waitingFaces = whoFaces; showCount();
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
        tab = new LinearLayout(c); tab.setOrientation(LinearLayout.VERTICAL); tab.setGravity(Gravity.CENTER_HORIZONTAL); tab.setVisibility(View.GONE);
        float curve = dp(c, 28); GradientDrawable tabLook = new GradientDrawable(); tabLook.setColor(0xff161a21);
        tabLook.setCornerRadii(inset > 0 ? new float[]{curve, curve, curve, curve, curve, curve, curve, curve} : right ? new float[]{curve, curve, 0, 0, 0, 0, curve, curve} : new float[]{0, 0, curve, curve, curve, curve, 0, 0});
        tab.setBackground(tabLook); tab.setElevation(dp(c, 6));
        root.addView(tab, new FrameLayout.LayoutParams(-1, -1));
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
        handle = null; bar = null; badge = null; tab = null; main.removeCallbacks(fade); closePeek();
    }

    /**
     * The handle: a slim bar with the unread count; or, while someone's waiting for a reply, a tab of
     * their faces (up to three, newest on top) with how many, fading in the chat heads' steps.
     */
    private static void showCount() {
        if (handle == null || app == null) return;
        Context c = app; boolean right = onRight(c), faced = !waitingIds.isEmpty();
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) handle.getLayoutParams();
        int w = dp(c, EdgePanelPlan.TOUCH_DP), h = dp(c, EdgePanelPlan.HEIGHT_DP);
        FrameLayout.LayoutParams badgeAt;
        if (faced) {
            tab.removeAllViews();
            int shown = Math.min(3, waitingIds.size());
            for (int i = 0; i < shown; i++) {
                Bitmap b = waitingFaces.get(i); View face;
                if (b != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(b); face = pic; }
                else { face = new View(c); GradientDrawable blank = new GradientDrawable(); blank.setShape(GradientDrawable.OVAL); blank.setColor(0xff32466c); face.setBackground(blank); }
                GradientDrawable ring = new GradientDrawable(); ring.setShape(GradientDrawable.OVAL); ring.setStroke(dp(c, 2), 0xff161a21); face.setForeground(ring);
                face.setTag("face:" + waitingIds.get(i));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(c, 38), dp(c, 38)); if (i > 0) at.topMargin = -dp(c, 10);
                tab.addView(face, at);
            }
            View line = new View(c); GradientDrawable lineLook = new GradientDrawable(); lineLook.setCornerRadius(dp(c, 2)); lineLook.setColor(0xff8eb8ff); line.setBackground(lineLook);
            LinearLayout.LayoutParams lineAt = new LinearLayout.LayoutParams(dp(c, 4), dp(c, 22)); lineAt.topMargin = dp(c, 8); tab.addView(line, lineAt);
            tab.setPadding(right ? dp(c, 8) : dp(c, 4), dp(c, 14), right ? dp(c, 4) : dp(c, 8), dp(c, 12));
            tab.setVisibility(View.VISIBLE); bar.setVisibility(View.GONE);
            w = dp(c, 56); h = dp(c, 14 + 38 + (shown - 1) * 28 + 8 + 22 + 12);
            badgeAt = new FrameLayout.LayoutParams(-2, dp(c, 20), Gravity.TOP | (right ? Gravity.START : Gravity.END));
            badge.setText(String.valueOf(Math.min(99, waitingIds.size())));
            badge.setVisibility(showsCount(c) ? View.VISIBLE : View.GONE);
        } else {
            tab.setVisibility(View.GONE); bar.setVisibility(View.VISIBLE);
            GradientDrawable look = new GradientDrawable(); look.setCornerRadius(dp(c, 3));
            look.setColor(count > 0 ? 0xcc8eb8ff : 0x66a8b0bc); bar.setBackground(look);
            badgeAt = new FrameLayout.LayoutParams(dp(c, 18), dp(c, 18), Gravity.TOP | (right ? Gravity.END : Gravity.START)); badgeAt.topMargin = dp(c, 10);
            badge.setVisibility(count > 0 && showsCount(c) ? View.VISIBLE : View.GONE); badge.setText(count > 99 ? "99+" : String.valueOf(count));
        }
        badge.setMinWidth(dp(c, faced ? 20 : 18)); badge.setPadding(faced ? dp(c, 5) : 0, 0, faced ? dp(c, 5) : 0, 0);
        GradientDrawable dot = new GradientDrawable(); dot.setCornerRadius(dp(c, 10)); dot.setColor(0xff3b82f6); badge.setBackground(dot);
        badge.setLayoutParams(badgeAt); badge.bringToFront();
        if (p.width != w || p.height != h) { p.width = w; p.height = h; try { windows.updateViewLayout(handle, p); } catch (RuntimeException ignored) { /* detached */ } }
        if (faced) {
            handle.setContentDescription(waitingIds.size() + (waitingIds.size() == 1 ? " conversation is" : " conversations are") + " waiting for a reply. Side panel: swipe in or tap to open.");
        } else handle.setContentDescription((count == 0 ? "No unread conversations" : count + (count == 1 ? " unread conversation" : " unread conversations"))
            + ". Side panel: swipe in or tap to open.");
        main.removeCallbacks(fade); fade.run();
    }

    /** The chat heads' steps: strong when someone starts waiting (or you let go of the handle), then settled, then faint. */
    private static long newMs(Context c) { return ChatHeads.testNewMs > 0 ? ChatHeads.testNewMs : ChatHeads.seconds(c, 0) * 1000L; }
    private static long settledMs(Context c) { return ChatHeads.testMidMs > 0 ? ChatHeads.testMidMs : ChatHeads.seconds(c, 1) * 1000L; }
    private static final Runnable fade = new Runnable() {
        @Override public void run() {
            if (handle == null || app == null) return;
            if (waitingIds.isEmpty()) { handle.setAlpha(1f); return; }
            long elapsed = Math.max(0, System.currentTimeMillis() - facesSince), n = newMs(app), m = settledMs(app);
            handle.setAlpha(ChatHeads.strength(app, EdgePanelPlan.stage(elapsed, n, m)) / 100f);
            long next = EdgePanelPlan.untilNextStage(elapsed, n, m);
            if (next >= 0) main.postDelayed(this, next + 50);
        }
    };
    /** Touched: the faces are strong again, and fade from when you let go. */
    private static void touched() { facesSince = System.currentTimeMillis(); if (handle != null) { handle.setAlpha(1f); main.removeCallbacks(fade); main.postDelayed(fade, 50); } }

    /**
     * A text just arrived in a chat (not a muted or snoozed one, nor one you're looking at): it waits
     * on the handle until you read it or reply, and, if you've turned peeking on, the handle slides
     * out its name and first words for a few seconds. Any thread.
     */
    static void arrived(Context context, String chat, JSONObject m) {
        Context c = context.getApplicationContext();
        if (chat == null || chat.isEmpty() || chat.equals(ChatBubbles.onScreen())) return;
        long now = System.currentTimeMillis();
        EdgeReminders.arrived(c, chat, now);
        main.post(() -> facesSince = now);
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
                    main.removeCallbacks(hold); touched();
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
        int screenW = metrics.getBounds().width(), screenH = metrics.getBounds().height();
        int width = Math.min(dp(c, 336), screenW - safe.left - safe.right - dp(c, 32));
        int rows = Math.max(1, Math.min(7, conversations.size()));
        int height = Math.min(dp(c, 150 + rows * 62), screenH - safe.top - safe.bottom - dp(c, 32));
        if (width < dp(c, 180) || height < dp(c, 150)) return;
        LinearLayout card = new LinearLayout(c); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 8));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xff161a21); bg.setCornerRadius(dp(c, 24)); bg.setStroke(1, 0x1affffff); card.setBackground(bg); card.setElevation(dp(c, 10));
        // Header: the title, a chip with how many are unread, and close.
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(c, 14), dp(c, 4), 0, dp(c, 2));
        title = text(c, "Messages", 20, Color.WHITE, true); title.setAccessibilityHeading(true); Fonts.area(title, "titles");
        top.addView(title, new LinearLayout.LayoutParams(-2, -2));
        chip = text(c, "", 12, 0xff9cc2ff, true); chip.setPadding(dp(c, 9), dp(c, 3), dp(c, 9), dp(c, 3));
        GradientDrawable pill = new GradientDrawable(); pill.setColor(0x2e3b82f6); pill.setCornerRadius(dp(c, 12)); chip.setBackground(pill);
        LinearLayout.LayoutParams chipAt = new LinearLayout.LayoutParams(-2, -2); chipAt.setMarginStart(dp(c, 10)); top.addView(chip, chipAt);
        top.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(control(c, R.drawable.ic_close, "Close side panel", EdgePanel::closePanel), new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        card.addView(top);
        View rule = new View(c); rule.setBackgroundColor(0x14ffffff);
        LinearLayout.LayoutParams ruleAt = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1) / 2)); ruleAt.setMargins(dp(c, 14), dp(c, 2), dp(c, 14), 0); card.addView(rule, ruleAt);
        showHeading();
        ScrollView list = new ScrollView(c); list.setVerticalScrollBarEnabled(false); items = new LinearLayout(c); items.setOrientation(LinearLayout.VERTICAL); list.addView(items);
        fill(c);
        card.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean anyUnread = unread > 0;
        TextView inbox = text(c, anyUnread ? "Open unread inbox" : "Open Message Center", 14, 0xff9cc2ff, true); inbox.setGravity(Gravity.CENTER);
        GradientDrawable button = new GradientDrawable(); button.setColor(0x1f3b82f6); button.setCornerRadius(dp(c, 22));
        inbox.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x333b82f6), button, null));
        inbox.setOnClickListener(v -> { closePanel(); try { c.startActivity(anyUnread ? openIntent(c) : appIntent(c)); } catch (Exception e) { Toast.makeText(c, "Message Center couldn't be opened.", Toast.LENGTH_SHORT).show(); } });
        LinearLayout.LayoutParams inboxAt = new LinearLayout.LayoutParams(-1, dp(c, 44)); inboxAt.setMargins(dp(c, 8), dp(c, 6), dp(c, 8), 0); card.addView(inbox, inboxAt);
        // The card sits in a frame, so a reminder menu can open over it in the same window.
        FrameLayout frame = new FrameLayout(c); frame.addView(card, new FrameLayout.LayoutParams(-1, -1));
        // A tap anywhere else closes it; so does the screen turning off.
        frame.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { closePanel(); return true; } return false; });
        // Your fonts: titles for the header, the chat list's for the rest.
        Fonts.follow(c, frame, "list");
        WindowManager.LayoutParams p = overlay(width, height);
        p.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        int handleInset = handle == null ? 0 : ((WindowManager.LayoutParams) handle.getLayoutParams()).x;
        p.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT); p.x = EdgePanelPlan.panelInset(handleInset, width, screenW, dp(c, 10));
        int handleY = handle == null ? screenH / 3 : ((WindowManager.LayoutParams) handle.getLayoutParams()).y;
        p.y = EdgePanelPlan.panelTop(screenH, safe.top + dp(c, 8), safe.bottom + dp(c, 8), height, handleY + dp(c, EdgePanelPlan.HEIGHT_DP) / 2);
        p.setTitle("Message Center side panel");
        try {
            closePeek();
            windows.addView(frame, p); panel = frame; shown = true; drawnRows = rows; refresh(c);
            if (slide && ValueAnimator.areAnimatorsEnabled()) { frame.setTranslationX(right ? width : -width); frame.setAlpha(0f); frame.animate().translationX(0).alpha(1f).setDuration(180).start(); }
            if (handle != null) handle.setVisibility(View.INVISIBLE);
        } catch (RuntimeException e) { panel = null; Diagnostics.note("Side panel unavailable: " + e.getClass().getSimpleName()); }
    }

    private static void closePanel() {
        if (panel != null && windows != null) try { windows.removeView(panel); } catch (RuntimeException ignored) { /* already gone */ }
        panel = null; items = null; title = null; chip = null; shown = false; menu = null; menuScrim = null;
        if (handle != null) handle.setVisibility(View.VISIBLE);
    }

    private static int drawnRows;
    private static TextView chip;
    /** The header's chip: how many are unread, or that everything's read. */
    private static void showHeading() {
        if (chip == null) return;
        chip.setText(unread == 0 ? "All read" : unread > 999 ? "999+ unread" : unread + " unread");
        chip.setContentDescription(unread == 0 ? "No unread conversations" : unread + (unread == 1 ? " unread conversation" : " unread conversations"));
    }
    /** A section's label, like the app's settings headings. */
    private static TextView section(Context c, String label) {
        TextView t = text(c, label.toUpperCase(java.util.Locale.getDefault()), 11, 0xff8d97a8, true);
        t.setLetterSpacing(0.08f); t.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 4)); t.setAccessibilityHeading(true);
        return t;
    }
    /** The rows, from what refresh last worked out: pinned chats under their own heading, then the rest. */
    private static void fill(Context c) {
        if (items == null) return;
        items.removeAllViews();
        if (conversations.isEmpty()) {
            TextView empty = text(c, "No conversations yet.", 14, 0xffaeb8c9, false); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(c, 12), dp(c, 24), dp(c, 12), dp(c, 24)); items.addView(empty);
        }
        ChatSettings settings = new ChatSettings(c); Stamps stamps = new Stamps(c);
        boolean anyPinned = false, others = false;
        for (JSONObject chat : conversations) {
            boolean pinned = settings.pinned(chat);
            if (pinned && !anyPinned) { items.addView(section(c, "Pinned")); anyPinned = true; }
            if (!pinned && anyPinned && !others) items.addView(section(c, "Recent"));
            if (!pinned) others = true;
            items.addView(chatRow(c, chat, settings, stamps));
        }
        drawn = key(c, conversations, lines, faces) + bells;
    }
    /** Shows what changed: in place (keeping your place in the list) unless the panel needs to be a different size. */
    private static void redraw(Context c) {
        if (panel == null) return;
        if (Math.max(1, Math.min(7, conversations.size())) != drawnRows) { closePanel(); openPanel(c, onRight(c), false); return; }
        showHeading();
        fill(c);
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
    private static View chatRow(Context c, JSONObject chat, ChatSettings settings, Stamps stamps) {
        String id = chat.optString("conversationID");
        boolean showName = NotificationPrivacy.showName(c, id), showText = NotificationPrivacy.showText(c, id);
        String name = showName ? PairedProtocol.title(chat) : "Conversation";
        boolean isUnread = settings.unread(chat), pinned = settings.pinned(chat);
        LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(dp(c, 62)); row.setTag("chat:" + id);
        row.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8)); row.setBackground(selectable(c));
        Bitmap photo = showName ? faces.get(id) : null;
        View face;
        if (photo != null) { ImageView pic = new ImageView(c); pic.setImageBitmap(photo); face = pic; }
        else {
            String initial = !showName ? "•" : name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
            TextView letter = text(c, initial, 15, Color.WHITE, true); letter.setGravity(Gravity.CENTER);
            GradientDrawable round = new GradientDrawable(); round.setShape(GradientDrawable.OVAL); round.setColor(0xff32466c); letter.setBackground(round); face = letter;
        }
        face.setTag("face"); face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(face, new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)));
        LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(c, 12), 0, 0, 0);
        LinearLayout first = new LinearLayout(c); first.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(c, name, 15, isUnread ? Color.WHITE : 0xffe3e8ef, isUnread); who.setSingleLine(true); who.setEllipsize(android.text.TextUtils.TruncateAt.END); who.setTag("name");
        first.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        if (quietChat(c, chat)) { TextView q = text(c, "🔕", 11, 0xffaeb8c9, false); q.setContentDescription("Muted or snoozed"); q.setPadding(dp(c, 4), 0, 0, 0); first.addView(q); }
        if (bells.contains(id)) {
            ImageView bell = new ImageView(c); bell.setImageResource(R.drawable.ic_bell); bell.setColorFilter(0xfffbbf24); bell.setContentDescription("Reminding you"); bell.setTag("bell");
            LinearLayout.LayoutParams bellAt = new LinearLayout.LayoutParams(dp(c, 14), dp(c, 14)); bellAt.setMarginStart(dp(c, 6)); first.addView(bell, bellAt);
        }
        String when = stamps.of(PairedProtocol.time(chat));
        TextView at = text(c, when, 12, isUnread ? 0xff9cc2ff : 0xff8d97a8, isUnread); at.setTag("time"); at.setPadding(dp(c, 8), 0, 0, 0); first.addView(at);
        words.addView(first);
        Preview worked = showText ? lines.get(id) : null;
        String preview = !showText ? (isUnread ? "New message" : "Message hidden")
            : worked != null ? worked.text : Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"), "displayContent")));
        boolean translated = worked != null && worked.translated;
        LinearLayout second = new LinearLayout(c); second.setGravity(Gravity.CENTER_VERTICAL); second.setPadding(0, dp(c, 2), 0, 0);
        TextView line = text(c, preview.isEmpty() ? "Open to load messages" : preview, 13, isUnread ? 0xffd5deeb : 0xff8d97a8, false); line.setTag("preview");
        line.setSingleLine(true); line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (translated) {
            // A small mark that this is a translation (it may not be word for word what they said).
            android.graphics.drawable.Drawable mark = c.getDrawable(R.drawable.ic_translate);
            if (mark != null) { mark = mark.mutate(); mark.setTint(0xff8d97a8); mark.setBounds(0, 0, dp(c, 13), dp(c, 13)); line.setCompoundDrawablesRelative(mark, null, null, null); line.setCompoundDrawablePadding(dp(c, 4)); }
        }
        second.addView(line, new LinearLayout.LayoutParams(0, -2, 1));
        if (isUnread) { View dot = new View(c); GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL); d.setColor(0xff3b82f6); dot.setBackground(d);
            LinearLayout.LayoutParams dotAt = new LinearLayout.LayoutParams(dp(c, 9), dp(c, 9)); dotAt.setMarginStart(dp(c, 8)); second.addView(dot, dotAt); }
        words.addView(second);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnLongClickListener(v -> { remindMenu(c, id, name); return true; });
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
