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
    /** How long an answer holds; how old a known location may be; how long to wait for a fresh one. */
    static final long REUSE_MS = 120_000L, FRESH_MS = 10 * 60_000L, WAIT_MS = 4_000L;
    /** For the device checks: the answer to give instead of looking (null: look). */
    static volatile Boolean forChecks;
    private static volatile long answeredAt;
    private static volatile boolean lastAnswer;

    private QuietPlaces() {}

    /** The names of your quiet places. */
    static List<String> chosen(Context c) {
        List<String> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); } catch (Exception ignored) {}
        return out;
    }
    static void set(Context c, List<String> names) {
        JSONArray a = new JSONArray(); for (String n : names) a.put(n);
        prefs(c).edit().putString(KEY, a.toString()).apply(); answeredAt = 0;
    }
    /** Quiet places that are still saved places (one you deleted stops counting). */
    static List<JSONObject> places(Context c) {
        List<String> names = chosen(c); List<JSONObject> out = new ArrayList<>();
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

    private static Location latest(LocationManager lm) {
        Location best = null;
        try { for (String p : lm.getProviders(true)) { Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } }
        catch (SecurityException ignored) {}
        return best;
    }
}
