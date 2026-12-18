package io.github.bags156.messagecenter;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Quiet places: saved places (the same ones arrival texts use) where a new text doesn't peek out
 * beside the side panel's handle; the handle flashes instead. Where you are is looked at only when
 * a peek is due, on this phone, and an answer is reused for a couple of minutes.
 */
final class QuietPlaces {
    static final String KEY = "edge_quiet_places";
    static final String RECEIPTS = "receipt_quiet_places";
    /** How long an answer holds; how old a known location may be; how long to wait for a fresh one. */
    static final long REUSE_MS = 120_000L, FRESH_MS = 10 * 60_000L, WAIT_MS = 4_000L;
    /** For the device checks: the answer to give instead of looking (null: look). */
    static volatile Boolean forChecks;
    /** For the device checks: the receipt verdict to give instead of looking ("send", "place", "unknown"; null: look). */
    static volatile String receiptsForChecks;
    /**
     * Receipts: how old a location may be (a minute or two tells work from home), and how long an answer holds
     * (each viewed message used to start a fresh location fix of its own).
     */
    static final long RECEIPT_FIX_MS = 120_000L, RECEIPT_REUSE_MS = 60_000L;
    private static volatile long receiptAnsweredAt;
    private static volatile String receiptAnswer = "";
    private static volatile long answeredAt;
    private static volatile boolean lastAnswer;

    private QuietPlaces() {}

    /** The names of your quiet places. */
    static List<String> chosen(Context c) { return chosen(c, KEY); }
    static List<String> chosen(Context c, String key) {
        List<String> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString(key, "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); } catch (Exception ignored) {}
        return out;
    }
    static void set(Context c, List<String> names) { set(c, KEY, names); }
    static void set(Context c, String key, List<String> names) {
        JSONArray a = new JSONArray(); for (String n : names) a.put(n);
        prefs(c).edit().putString(key, a.toString()).apply(); answeredAt = 0; receiptAnsweredAt = 0;
    }
    /** The chosen places that are still saved places, by name (one you deleted no longer shows or counts). */
    static List<String> names(Context c, String key) {
        List<String> out = new ArrayList<>();
        for (JSONObject p : places(c, key)) out.add(p.optString("name"));
        return out;
    }
    /** Receipt places are set, but where you are can't be known (location off, or not allowed all the time): receipts are paused everywhere. */
    static boolean receiptsBlind(Context context) {
        Context c = context.getApplicationContext();
        if (places(c, RECEIPTS).isEmpty()) return false;
        LocationManager lm = c.getSystemService(LocationManager.class);
        return lm == null || !Arrivals.allowed(c) || !lm.isLocationEnabled();
    }
    /** Quiet places that are still saved places (one you deleted stops counting). */
    static List<JSONObject> places(Context c) { return places(c, KEY); }
    private static List<JSONObject> places(Context c, String key) {
        List<String> names = chosen(c, key); List<JSONObject> out = new ArrayList<>();
        if (names.isEmpty()) return out;
        for (JSONObject p : Arrivals.places(c)) if (names.contains(p.optString("name"))) out.add(p);
        return out;
    }
    static boolean any(Context c) { return !chosen(c).isEmpty(); }
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }

    /**
     * Which of these places a location is at, or null. Too rough a location (wider than about twice the
     * place, and over 150 m) doesn't count as being anywhere.
     */
    static String at(List<JSONObject> places, double lat, double lng, float accuracy) {
        for (JSONObject p : places) {
            float radius = (float) p.optDouble("radius", ArrivalPlan.RADIUS_M);
            if (accuracy > Math.max(150f, radius * 2)) continue;
            if (ArrivalPlan.there(ArrivalPlan.meters(lat, lng, p.optDouble("lat"), p.optDouble("lng")), radius)) return p.optString("name");
        }
        return null;
    }

    /**
     * Whether you're at a quiet place now, given back on the main thread. A location Android already
     * has from the last ten minutes is used as is; otherwise it asks for one and waits up to four
     * seconds. Not knowing (location off or not allowed) means no: the peek shows as usual.
     */
    static void check(Context context, Consumer<Boolean> then) {
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper()); // made here, so the place rules can be tested off a phone
        Boolean fixed = forChecks;
        if (fixed != null) { main.post(() -> then.accept(fixed)); return; }
        List<JSONObject> places = places(c);
        if (places.isEmpty() || !Arrivals.allowed(c)) { main.post(() -> then.accept(false)); return; }
        long now = System.currentTimeMillis();
        if (now - answeredAt < REUSE_MS) { boolean was = lastAnswer; main.post(() -> then.accept(was)); return; }
        AtomicBoolean done = new AtomicBoolean();
        Consumer<Location> decide = fix -> {
            if (!done.compareAndSet(false, true)) return;
            boolean quiet = fix != null && at(places, fix.getLatitude(), fix.getLongitude(), fix.hasAccuracy() ? fix.getAccuracy() : 0) != null;
            if (fix != null) { lastAnswer = quiet; answeredAt = System.currentTimeMillis(); }
            main.post(() -> then.accept(quiet));
        };
        LocationManager lm = c.getSystemService(LocationManager.class);
        Location known = latest(lm);
        if (known != null && now - known.getTime() < FRESH_MS) { decide.accept(known); return; }
        try {
            String provider = lm.hasProvider(LocationManager.FUSED_PROVIDER) && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER
                    : lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
            CancellationSignal stop = new CancellationSignal();
            main.postDelayed(() -> { if (!done.get()) { stop.cancel(); decide.accept(null); } }, WAIT_MS);
            lm.getCurrentLocation(provider, stop, c.getMainExecutor(), decide::accept);
        } catch (SecurityException | IllegalArgumentException e) { decide.accept(null); }
    }

    /**
     * What a position says for receipts, counting its whole accuracy circle: "send" (clear of every selected
     * place), "place" (at or near one), "unknown" (too vague to tell, which also blocks sending).
     */
    static String receiptVerdict(List<JSONObject> places, double lat, double lng, float accuracy) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng) || !Float.isFinite(accuracy)
                || accuracy < 0 || accuracy > 150) return "unknown";
        boolean near = false;
        for (JSONObject place : places) {
            double distance = ArrivalPlan.meters(lat, lng, place.optDouble("lat"), place.optDouble("lng"));
            if (!Double.isFinite(distance)) return "unknown";
            if (distance <= place.optDouble("radius", ArrivalPlan.RADIUS_M) + accuracy) near = true;
        }
        return near ? "place" : "send";
    }
    /** For receipts, an uncertain position blocks sending. Check the full accuracy circle. */
    static boolean allowsReceipts(List<JSONObject> places, double lat, double lng, float accuracy) {
        return "send".equals(receiptVerdict(places, lat, lng, accuracy));
    }

    /** Whether a read receipt may go now: "send", "place" (you're at a selected place) or "unknown" (can't tell). */
    static void checkReceipts(Context context, Consumer<String> verdict) {
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        String forced = receiptsForChecks;
        if (forced != null) { main.post(() -> verdict.accept(forced)); return; }
        if (places(c, RECEIPTS).isEmpty()) { verdict.accept("send"); return; }
        String recent = receiptAnswer;
        if (!recent.isEmpty() && android.os.SystemClock.elapsedRealtime() - receiptAnsweredAt < RECEIPT_REUSE_MS) { main.post(() -> verdict.accept(recent)); return; }
        AtomicBoolean done = new AtomicBoolean();
        Consumer<Location> decide = fix -> {
            if (!done.compareAndSet(false, true)) return;
            List<JSONObject> selected = places(c, RECEIPTS);
            String answer = selected.isEmpty() ? "send"
                    : fix == null || !Arrivals.allowed(c) || !fix.hasAccuracy() || !freshForReceipts(fix) ? "unknown"
                    : receiptVerdict(selected, fix.getLatitude(), fix.getLongitude(), fix.getAccuracy());
            receiptAnswer = answer; receiptAnsweredAt = android.os.SystemClock.elapsedRealtime();
            main.post(() -> verdict.accept(answer));
        };
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null || !Arrivals.allowed(c) || !lm.isLocationEnabled()) { decide.accept(null); return; }
        Location known = latest(lm);
        if (known != null && known.hasAccuracy() && freshForReceipts(known)) { decide.accept(known); return; }
        try {
            String provider = lm.hasProvider(LocationManager.FUSED_PROVIDER) && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)
                    ? LocationManager.FUSED_PROVIDER : lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                    ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
            CancellationSignal stop = new CancellationSignal();
            main.postDelayed(() -> { if (!done.get()) { stop.cancel(); decide.accept(null); } }, WAIT_MS);
            lm.getCurrentLocation(provider, stop, c.getMainExecutor(), decide::accept);
        } catch (SecurityException | IllegalArgumentException e) { decide.accept(null); }
    }

    private static boolean freshForReceipts(Location fix) {
        long age = android.os.SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos();
        return age >= 0 && age <= RECEIPT_FIX_MS * 1_000_000L;
    }

    private static Location latest(LocationManager lm) {
        Location best = null;
        try { for (String p : lm.getProviders(true)) { Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } }
        catch (SecurityException ignored) {}
        return best;
    }
}
