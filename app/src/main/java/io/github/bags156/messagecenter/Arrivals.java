package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * "Text them when I get there": Android's own proximity alerts (no Google Play services needed)
 * watch a saved place, and on arrival the text goes through the outbox like any message, so it's
 * sent even if the connection is down at that moment. Rules in ArrivalPlan. Alerts don't survive a
 * restart or an update, so PairedBootReceiver and PairedService set them again (registerAll).
 */
public final class Arrivals extends BroadcastReceiver {
    static final String FIRE = "io.github.bags156.messagecenter.ARRIVAL", LATE = "io.github.bags156.messagecenter.ARRIVAL_LATE", CHANNEL = "arrivals";
    private static final Object LOCK = new Object();

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("arrivals", Context.MODE_PRIVATE); }
    private static List<JSONObject> list(Context c, String key) {
        List<JSONObject> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs(c).getString(key, "[]")); for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i)); } catch (Exception ignored) {}
        return out;
    }
    private static void store(Context c, String key, List<JSONObject> items) {
        JSONArray a = new JSONArray(); for (JSONObject o : items) a.put(o);
        prefs(c).edit().putString(key, a.toString()).commit();
    }

    static List<JSONObject> all(Context c) { synchronized (LOCK) { return list(c, "watching"); } }
    static List<JSONObject> forChat(Context c, String chat) { List<JSONObject> out = all(c); out.removeIf(o -> !chat.equals(o.optString("chat"))); return out; }

    /** Places you've saved (name, latitude, longitude), newest first. */
    static List<JSONObject> places(Context c) { synchronized (LOCK) { return list(c, "places"); } }
    static JSONObject savePlace(Context c, String name, double lat, double lng) { return savePlace(c, name, lat, lng, ArrivalPlan.RADIUS_M); }
    /** radius: how close counts as there (a spot, nearby, or a whole town). */
    static JSONObject savePlace(Context c, String name, double lat, double lng, double radius) {
        JSONObject p = new JSONObject();
        synchronized (LOCK) {
            List<JSONObject> places = list(c, "places");
            places.removeIf(o -> o.optString("name").equalsIgnoreCase(name.trim()));
            try { p.put("name", name.trim()).put("lat", lat).put("lng", lng).put("radius", radius); } catch (Exception ignored) {}
            places.add(0, p); store(c, "places", places);
        }
        QuietPlaces.watchAll(c); // a quiet place that moved or changed size
        return p;
    }
    static void removePlace(Context c, String name) { synchronized (LOCK) { List<JSONObject> places = list(c, "places"); places.removeIf(p -> p.optString("name").equals(name)); store(c, "places", places); } QuietPlaces.watchAll(c); }

    /** Location access that works with the screen off: precise location, allowed all the time. */
    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Starts watching a place for a chat. state: from ArrivalPlan.startState. */
    static JSONObject add(Context context, String chat, JSONObject place, String text, boolean everyTime, String state) {
        return add(context, chat, place, text, everyTime, state, false, 0, "");
    }
    /** leave: text when you leave instead. deadline/lateText: a check-in (arrivals only), or 0 and "". */
    static JSONObject add(Context context, String chat, JSONObject place, String text, boolean everyTime, String state, boolean leave, long deadline, String lateText) {
        Context c = context.getApplicationContext(); long now = System.currentTimeMillis();
        boolean checkIn = !leave && !everyTime && deadline > now && lateText != null && !lateText.trim().isEmpty();
        JSONObject a = new JSONObject();
        try {
            a.put("id", UUID.randomUUID().toString()).put("chat", chat).put("place", place.optString("name")).put("lat", place.optDouble("lat")).put("lng", place.optDouble("lng"))
                    .put("radius", place.optDouble("radius", ArrivalPlan.RADIUS_M)).put("text", text).put("everyTime", everyTime).put("state", state).put("created", now)
                    .put("on", leave ? ArrivalPlan.LEAVE : ArrivalPlan.ARRIVE).put("deadline", checkIn ? deadline : 0).put("lateText", checkIn ? lateText.trim() : "")
                    .put("expires", ArrivalPlan.expires(now, everyTime, checkIn ? deadline : 0));
        } catch (Exception ignored) {}
        // One per chat, place and direction: setting another replaces the earlier one (instead of sending twice).
        List<String> replaced = new ArrayList<>();
        synchronized (LOCK) {
            List<JSONObject> items = list(c, "watching");
            for (JSONObject o : items) if (ArrivalPlan.same(o, a)) replaced.add(o.optString("id"));
            items.removeIf(o -> ArrivalPlan.same(o, a)); items.add(a); store(c, "watching", items);
        }
        for (String id : replaced) { unwatch(c, id); unremind(c, id); }
        watch(c, a); remind(c, a); backstopAndFollow(c);
        return a;
    }
    static boolean leaving(JSONObject a) { return ArrivalPlan.LEAVE.equals(a.optString("on")); }

    static void cancel(Context context, String id) {
        Context c = context.getApplicationContext();
        synchronized (LOCK) { List<JSONObject> items = list(c, "watching"); items.removeIf(o -> id.equals(o.optString("id"))); store(c, "watching", items); }
        unwatch(c, id); unremind(c, id); backstopAndFollow(c);
    }

    /** Sets every alert again and drops ones that ran out; safe to call any time. */
    static void registerAll(Context context) {
        Context c = context.getApplicationContext(); long now = System.currentTimeMillis();
        // Copies from before one replaced the other (they'd each send the same text).
        for (String id : ArrivalPlan.repeats(all(c))) cancel(c, id);
        for (JSONObject a : all(c)) {
            if (ArrivalPlan.expired(a.optLong("expires"), now)) { cancel(c, a.optString("id")); continue; }
            watch(c, a);
            // A check-in whose time passed while the phone was off is checked now.
            if (a.optLong("deadline") > 0 && a.optLong("deadline") <= now) late(c, a.optString("id")); else remind(c, a);
        }
        backstopAndFollow(c);
    }

    /** Check-ins whose time has come and whose late text hasn't been dealt with: handled now. Safe to call any time. */
    static void checkDue(Context context) {
        Context c = context.getApplicationContext(); long now = System.currentTimeMillis();
        for (JSONObject a : all(c)) if (due(a, now)) late(c, a.optString("id"));
        // Already there by the phone's latest good fix, though the system never said so: the arrival text goes.
        for (JSONObject a : all(c)) if (!leaving(a) && ArrivalPlan.ARMED.equals(a.optString("state", ArrivalPlan.ARMED)) && hereNow(c, a)) { Diagnostics.note("Arrival found from the latest location"); arrived(c, a.optString("id"), true); }
        backstopAndFollow(c);
    }
    /** The latest fix is recent, good enough for this place's size, and inside it. */
    private static boolean hereNow(Context c, JSONObject a) {
        android.location.Location l = latestFix(c); float radius = (float) a.optDouble("radius", ArrivalPlan.RADIUS_M);
        if (l == null || System.currentTimeMillis() - l.getTime() > 15 * 60_000L || l.hasAccuracy() && l.getAccuracy() > Math.max(100f, radius)) return false;
        return ArrivalPlan.there(ArrivalPlan.meters(l.getLatitude(), l.getLongitude(), a.optDouble("lat"), a.optDouble("lng")), radius);
    }
    private static android.location.Location latestFix(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class); android.location.Location best = null;
        try { for (String p : lm.getProviders(true)) { android.location.Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } }
        catch (SecurityException ignored) {}
        return best;
    }
    /** Sends a one-time arrival text now (you're there, or close enough) and stops waiting for it. */
    static boolean sendNow(Context context, String id) {
        Context c = context.getApplicationContext(); JSONObject sent = null;
        synchronized (LOCK) {
            List<JSONObject> items = list(c, "watching");
            for (JSONObject o : items) if (id.equals(o.optString("id"))) sent = o;
            if (sent == null || sent.optBoolean("everyTime")) return false;
            items.remove(sent); store(c, "watching", items);
        }
        unwatch(c, id); unremind(c, id); backstopAndFollow(c);
        new Outbox(c).add(sent.optString("chat"), sent.optString("text"), "");
        Diagnostics.note("Arrival text sent by hand");
        if (new SessionVault(c).exists()) PairedService.flushOutboxNow(c);
        return true;
    }
    private static boolean due(JSONObject a, long now) {
        long at = a.optLong("deadline");
        return at > 0 && at - 60_000 <= now && a.optLong("arrivedAt") <= 0 && !a.optBoolean("lateSent") && !a.optBoolean("lateMissed");
    }
    /**
     * A second timer in the app itself for the next check-in, in case the system holds the alarm
     * back (some phones delay apps' alarms to save battery). Whichever comes first sends it; the
     * other finds it already sent.
     */
    private static final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private static Context timerContext;
    private static final Runnable timerFired = () -> { if (timerContext != null) { Diagnostics.note("Check-in timer went off"); checkDue(timerContext); } };
    private static void backstop(Context c) {
        timer.removeCallbacks(timerFired); timerContext = c.getApplicationContext();
        long next = Long.MAX_VALUE, now = System.currentTimeMillis();
        for (JSONObject a : all(c)) if (a.optLong("deadline") > 0 && !a.optBoolean("lateSent") && !a.optBoolean("lateMissed") && a.optLong("arrivedAt") <= 0) next = Math.min(next, a.optLong("deadline"));
        if (next == Long.MAX_VALUE) return;
        timer.postDelayed(timerFired, Math.max(0, next - now) + 2_000);
    }
    private static void backstopAndFollow(Context c) { backstop(c); follow(c); }

    // The app's own watch while a text waits. Android's place alerts alone check where you are only
    // about every 30 minutes in the background, so an arrival could go unnoticed for a long time.
    private static android.location.LocationListener follower;
    private static long followingEvery; private static boolean followingPrecisely;
    private static final java.util.Map<String, Boolean> sides = new java.util.HashMap<>();
    private static android.location.Location lastFix; private static boolean movingNow = true; private static long stillSince;
    // While the phone sits still, its low-power motion sensor wakes the app when it moves again.
    private static android.hardware.TriggerEventListener motionWake;
    /** Starts, retunes or stops following, for the texts waiting now. Safe to call any time. */
    static void follow(Context context) {
        Context c = context.getApplicationContext(); LocationManager lm = c.getSystemService(LocationManager.class);
        List<JSONObject> items = all(c);
        if (items.isEmpty() || !allowed(c)) { unfollow(c, lm); return; }
        android.location.Location at = lastFix != null ? lastFix : latestFix(c);
        double edge = Double.MAX_VALUE, edgeRadius = ArrivalPlan.RADIUS_M; boolean urgent = false;
        for (JSONObject a : items) {
            // Only texts waiting to go matter here: an arrival on its way, or a leave text while you're there.
            if (!ArrivalPlan.ARMED.equals(a.optString("state", ArrivalPlan.ARMED))) continue;
            urgent = true; double r = a.optDouble("radius", ArrivalPlan.RADIUS_M);
            if (at == null) { if (edge > 0) edgeRadius = r; else edgeRadius = Math.min(edgeRadius, r); edge = 0; continue; }
            double e = Math.abs(ArrivalPlan.meters(at.getLatitude(), at.getLongitude(), a.optDouble("lat"), a.optDouble("lng")) - r);
            if (e < edge) { edge = e; edgeRadius = r; }
        }
        // In the car (Android Auto) counts as moving, whatever the fixes say.
        boolean moving = movingNow || CarLink.connected(c), sensor = motionSensor(c) != null;
        if (moving) stopMotionWake(c); else startMotionWake(c);
        long every = urgent ? ArrivalPlan.followEvery(edge, moving, sensor) : ArrivalPlan.idleEvery(moving, sensor); boolean precise = urgent && ArrivalPlan.followPrecisely(edge, moving, edgeRadius);
        if (follower != null && every == followingEvery && precise == followingPrecisely) return;
        // Retuning keeps what it knows (which side of each place, whether you are moving).
        if (follower != null) { lm.removeUpdates(follower); follower = null; }
        android.location.LocationListener l = fix -> onFix(c, fix);
        try {
            String provider = lm.hasProvider(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER : precise ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            lm.requestLocationUpdates(provider, new android.location.LocationRequest.Builder(every)
                    .setQuality(precise ? android.location.LocationRequest.QUALITY_HIGH_ACCURACY : android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setMinUpdateIntervalMillis(Math.min(every, 15_000L)).build(), c.getMainExecutor(), l);
            // Fixes other apps get anyway (navigation, say) are used too, at no cost.
            lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, new android.location.LocationRequest.Builder(android.location.LocationRequest.PASSIVE_INTERVAL)
                    .setMinUpdateIntervalMillis(15_000L).build(), c.getMainExecutor(), l);
            follower = l; followingEvery = every; followingPrecisely = precise;
            Diagnostics.note("Following location every " + every / 1000 + " s (" + (precise ? "precise" : "low power") + ")");
        } catch (SecurityException | IllegalArgumentException e) { lm.removeUpdates(l); Diagnostics.note("Couldn't follow location: " + e.getClass().getSimpleName()); }
    }
    private static void unfollow(Context c0, LocationManager lm) {
        if (follower == null) return;
        if (motionWake != null) { android.hardware.SensorManager sm = c0.getSystemService(android.hardware.SensorManager.class); android.hardware.Sensor s = sm.getDefaultSensor(android.hardware.Sensor.TYPE_SIGNIFICANT_MOTION); if (s != null) sm.cancelTriggerSensor(motionWake, s); motionWake = null; }
        lm.removeUpdates(follower); follower = null; sides.clear(); lastFix = null; movingNow = true; stillSince = 0; Diagnostics.note("Stopped following location");
    }
    private static android.hardware.Sensor motionSensor(Context c) {
        android.hardware.SensorManager sm = c.getSystemService(android.hardware.SensorManager.class);
        return sm == null ? null : sm.getDefaultSensor(android.hardware.Sensor.TYPE_SIGNIFICANT_MOTION);
    }
    /** Walking, biking or riding in a car wakes it (the sensor is made to tell those from a bumped table). */
    private static void startMotionWake(Context c) {
        android.hardware.Sensor s = motionSensor(c); if (s == null || motionWake != null) return;
        android.hardware.TriggerEventListener l = new android.hardware.TriggerEventListener() {
            @Override public void onTrigger(android.hardware.TriggerEvent e) {
                if (motionWake != this) return;
                motionWake = null; movingNow = true; stillSince = 0; Diagnostics.note("Moving again: following location closely");
                follow(c);
            }};
        if (c.getSystemService(android.hardware.SensorManager.class).requestTriggerSensor(l, s)) { motionWake = l; Diagnostics.note("Still: waiting for the phone to move"); }
    }
    private static void stopMotionWake(Context c) {
        if (motionWake == null) return;
        android.hardware.Sensor s = motionSensor(c); if (s != null) c.getSystemService(android.hardware.SensorManager.class).cancelTriggerSensor(motionWake, s);
        motionWake = null;
    }
    /** Checks only: the app's follower is on. */
    static boolean followingForTests() { return follower != null; }
    /** A new fix: any place it puts you into or out of counts as arriving or leaving. */
    static void onFix(Context context, android.location.Location fix) {
        Context c = context.getApplicationContext(); if (fix == null) return;
        if (lastFix != null && fix.getTime() > lastFix.getTime()) {
            double blur = (fix.hasAccuracy() ? fix.getAccuracy() : 50) + (lastFix.hasAccuracy() ? lastFix.getAccuracy() : 50);
            boolean m = fix.hasSpeed() && fix.getSpeed() > 2f && (!fix.hasSpeedAccuracy() || fix.getSpeedAccuracyMetersPerSecond() < fix.getSpeed())
                    || ArrivalPlan.moving(fix.distanceTo(lastFix), fix.getTime() - lastFix.getTime(), blur);
            if (m) { movingNow = true; stillSince = 0; }
            else { if (stillSince == 0) stillSince = lastFix.getTime(); if (fix.getTime() - stillSince >= ArrivalPlan.STILL_AFTER_MS) movingNow = false; }
        }
        if (lastFix == null || fix.getTime() >= lastFix.getTime()) lastFix = fix;
        float accuracy = fix.hasAccuracy() ? fix.getAccuracy() : 50f;
        java.util.Set<String> waiting = new java.util.HashSet<>();
        for (JSONObject a : all(c)) {
            String id = a.optString("id"); waiting.add(id);
            double m = ArrivalPlan.meters(fix.getLatitude(), fix.getLongitude(), a.optDouble("lat"), a.optDouble("lng"));
            Boolean was = sides.get(id), now = ArrivalPlan.side(m, (float) a.optDouble("radius", ArrivalPlan.RADIUS_M), accuracy, was);
            if (now == null || now.equals(was)) continue;
            sides.put(id, now);
            Diagnostics.note("Location puts you " + (now ? "inside" : "outside") + " a place (" + Math.round(m) + " m, \u00b1" + Math.round(accuracy) + " m)");
            arrived(c, id, now);
        }
        sides.keySet().retainAll(waiting);
        follow(c);
    }

    /** The check-in alarm (exact, so it isn't late itself). */
    private static PendingIntent pendingLate(Context c, String id) {
        Intent i = new Intent(c, Arrivals.class).setAction(LATE).setData(Uri.parse("messagecenter://arrival-late/" + id)).putExtra("id", id);
        return PendingIntent.getBroadcast(c, 8, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static void remind(Context c, JSONObject a) {
        long at = a.optLong("deadline");
        if (at <= System.currentTimeMillis() || a.optLong("arrivedAt") > 0 || a.optBoolean("lateSent")) return;
        android.app.AlarmManager am = c.getSystemService(android.app.AlarmManager.class); PendingIntent p = pendingLate(c, a.optString("id"));
        boolean exact = am.canScheduleExactAlarms();
        try { if (exact) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, p); else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, p); }
        catch (SecurityException e) { exact = false; am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, p); }
        Diagnostics.note("Check-in alarm set (" + (exact ? "exact" : "inexact") + "), " + Math.round((at - System.currentTimeMillis()) / 60_000.0) + " min ahead");
    }
    private static void unremind(Context c, String id) { PendingIntent p = pendingLate(c, id); c.getSystemService(android.app.AlarmManager.class).cancel(p); p.cancel(); }

    /** Check-in time: unless you've arrived or are there now, the late text goes (the arrival text still waits for you). */
    static boolean late(Context context, String id) {
        Context c = context.getApplicationContext(); JSONObject a = null;
        for (JSONObject o : all(c)) if (id.equals(o.optString("id"))) a = o;
        if (a == null) return false;
        boolean thereNow = ArrivalPlan.there(metersFromLastKnown(c, a), (float) a.optDouble("radius", ArrivalPlan.RADIUS_M));
        boolean send;
        synchronized (LOCK) {
            List<JSONObject> items = list(c, "watching"); JSONObject current = null;
            for (JSONObject o : items) if (id.equals(o.optString("id"))) current = o;
            if (current == null) return false;
            long now = System.currentTimeMillis(), deadline = current.optLong("deadline");
            send = ArrivalPlan.late(deadline, now, current.optLong("arrivedAt"), current.optBoolean("lateSent"), thereNow);
            if (send) MediaOutbox.put(current, "lateSent", true); else if (thereNow && current.optLong("arrivedAt") <= 0) MediaOutbox.put(current, "arrivedAt", now);
            // Too long after the time to say "running late": the chat says it didn't go instead.
            else if (!current.optBoolean("lateSent") && current.optLong("arrivedAt") <= 0 && ArrivalPlan.missed(deadline, now)) {
                MediaOutbox.put(current, "lateMissed", true); Diagnostics.note("Check-in late text skipped: its time was " + (now - deadline) / 60_000 + " min ago");
            }
            if (!send) Diagnostics.note("Check-in: no late text (" + (current.optBoolean("lateSent") ? "already sent" : current.optLong("arrivedAt") > 0 ? "arrived" : thereNow ? "there now" : current.optBoolean("lateMissed") ? "too late" : "not time yet") + ")");
            store(c, "watching", items); a = current;
        }
        backstopAndFollow(c);
        if (!send) return false;
        new Outbox(c).add(a.optString("chat"), a.optString("lateText"), "");
        Diagnostics.note("Check-in text queued");
        if (new SessionVault(c).exists()) PairedService.flushOutboxNow(c);
        confirm(c, a, a.optString("lateText"), "You're not at " + a.optString("place") + " yet");
        return true;
    }

    /** How far the last location Android knows is from the place, or -1 if none (or no permission). */
    private static double metersFromLastKnown(Context c, JSONObject a) {
        LocationManager lm = c.getSystemService(LocationManager.class); android.location.Location best = null;
        try { for (String p : lm.getProviders(true)) { android.location.Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } }
        catch (SecurityException ignored) {}
        // A fix more than 15 minutes old says nothing about now.
        if (best == null || System.currentTimeMillis() - best.getTime() > 15 * 60_000L) return -1;
        return ArrivalPlan.meters(best.getLatitude(), best.getLongitude(), a.optDouble("lat"), a.optDouble("lng"));
    }

    private static PendingIntent pending(Context c, String id) {
        Intent i = new Intent(c, Arrivals.class).setAction(FIRE).setData(Uri.parse("messagecenter://arrival/" + id)).putExtra("id", id);
        // Mutable: Android adds whether you're arriving or leaving to the intent.
        return PendingIntent.getBroadcast(c, 7, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }
    private static void watch(Context c, JSONObject a) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        long left = a.optLong("expires") > 0 ? Math.max(1, a.optLong("expires") - System.currentTimeMillis()) : -1;
        try { lm.addProximityAlert(a.optDouble("lat"), a.optDouble("lng"), (float) a.optDouble("radius", ArrivalPlan.RADIUS_M), left, pending(c, a.optString("id"))); }
        catch (SecurityException | IllegalArgumentException e) { Diagnostics.note("Arrival text couldn't watch its place: " + e.getClass().getSimpleName()); }
    }
    private static void unwatch(Context c, String id) {
        try { c.getSystemService(LocationManager.class).removeProximityAlert(pending(c, id)); } catch (SecurityException | IllegalArgumentException ignored) {}
        pending(c, id).cancel();
    }

    @Override public void onReceive(Context context, Intent intent) {
        String id = intent.getStringExtra("id");
        if (id == null) return;
        if (FIRE.equals(intent.getAction())) arrived(context.getApplicationContext(), id, intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false));
        else if (LATE.equals(intent.getAction())) {
            for (JSONObject a : all(context)) if (id.equals(a.optString("id"))) Diagnostics.note("Check-in alarm went off " + (System.currentTimeMillis() - a.optLong("deadline")) / 1000 + " s after its time");
            late(context.getApplicationContext(), id);
        }
    }

    /** An arrival (entering) or departure at the place. Returns whether a text went into the outbox. */
    static boolean arrived(Context c, String id, boolean entering) {
        JSONObject sent = null;
        synchronized (LOCK) {
            List<JSONObject> items = list(c, "watching"); JSONObject a = null;
            for (JSONObject o : items) if (id.equals(o.optString("id"))) a = o;
            if (a == null) { unwatch(c, id); return false; }
            if (ArrivalPlan.expired(a.optLong("expires"), System.currentTimeMillis())) { items.remove(a); store(c, "watching", items); unwatch(c, id); return false; }
            String state = a.optString("state", ArrivalPlan.ARMED);boolean leave = leaving(a);
            // Being there counts for a check-in even when the arrival text itself waits.
            if (entering && !leave && a.optLong("arrivedAt") <= 0) { MediaOutbox.put(a, "arrivedAt", System.currentTimeMillis()); unremind(c, id); Diagnostics.note("Arrival noticed"); }
            if (ArrivalPlan.sends(state, entering, leave)) {
                sent = a;
                if (a.optBoolean("everyTime")) MediaOutbox.put(a, "state", ArrivalPlan.AWAY_FIRST); else items.remove(a);
            } else MediaOutbox.put(a, "state", ArrivalPlan.after(state, entering, leave));
            store(c, "watching", items);
        }
        follow(c);
        if (sent == null) return false;
        if (!sent.optBoolean("everyTime")) { unwatch(c, id); unremind(c, id); }
        new Outbox(c).add(sent.optString("chat"), sent.optString("text"), "");
        Diagnostics.note("Arrival text queued (" + (sent.optBoolean("everyTime") ? "every time" : "once") + ")");
        if (new SessionVault(c).exists()) PairedService.flushOutboxNow(c);
        confirm(c, sent, sent.optString("text"), leaving(sent) ? "You left " + sent.optString("place") : "You arrived at " + sent.optString("place"));
        return true;
    }

    /** "Texted Hannah: Made it home!", as your notification privacy for that chat allows (what happened, if text is hidden). */
    private static void confirm(Context c, JSONObject a, String said, String happened) {
        NotificationManager nm = c.getSystemService(NotificationManager.class); String chat = a.optString("chat"), title = "";
        try (PairedStore store = new PairedStore(c)) { JSONObject conversation = store.chat(chat); if (conversation != null) title = PairedProtocol.title(conversation); } catch (Exception ignored) {}
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Arrival texts", NotificationManager.IMPORTANCE_DEFAULT));
        boolean name = NotificationPrivacy.showName(c, chat) && !title.isEmpty(), text = NotificationPrivacy.showText(c, chat);
        Intent open = new Intent(c, PairedActivity.class).setAction(PairedActivity.OPEN_CHAT).setData(Uri.parse("messagecenter://chat/" + chat)).putExtra("chat", chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(name ? "Texted " + title : "Location text sent").setContentText(text ? said : happened)
                .setContentIntent(PendingIntent.getActivity(c, chat.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build();
        try { nm.notify("arrival:" + a.optString("id") + ":" + said.hashCode(), 1, n); } catch (SecurityException ignored) {}
    }
}
