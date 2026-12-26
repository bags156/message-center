package io.github.bags156.messagecenter;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What each stretch with the screen off cost (numbers only): the phone's battery, and this app's processor
 * time (by part), data and updates from Google. It goes in the journal and in Report a problem, so battery
 * work can aim at what actually costs. Stretches on the charger or shorter than 10 minutes aren't kept.
 */
final class BatteryWatch {
    private BatteryWatch() {}
    static final long MIN_MS = 10 * 60_000L;
    static final int KEEP = 10;
    private static final String START = "battery_watch_start", SEEN = "battery_watch_seen";
    /** Updates from Google (every event the bridge passes on) and reconnects, since the app started. */
    static volatile int updates, reconnects;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }

    static void screenOff(Context c) {
        try {
            JSONObject s = new JSONObject().put("at", SystemClock.elapsedRealtime()).put("wall", System.currentTimeMillis())
                .put("pid", android.os.Process.myPid()).put("level", level(c)).put("charge", charge(c)).put("plugged", plugged(c))
                .put("rx", TrafficStats.getUidRxBytes(android.os.Process.myUid())).put("tx", TrafficStats.getUidTxBytes(android.os.Process.myUid()))
                .put("updates", updates).put("reconnects", reconnects).put("cpu", new JSONObject(CpuUse.byPart()));
            prefs(c).edit().putString(START, s.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void screenOn(Context c) {
        String saved = prefs(c).getString(START, null);
        if (saved == null) return;
        prefs(c).edit().remove(START).apply();
        try {
            JSONObject s = new JSONObject(saved);
            long ms = SystemClock.elapsedRealtime() - s.getLong("at");
            if (ms < MIN_MS || ms < 0) return;
            if (s.optBoolean("plugged") || plugged(c)) return;
            boolean sameRun = s.optInt("pid") == android.os.Process.myPid();
            int usedPct = s.optInt("level", -1) - level(c);
            long chargeStart = s.optLong("charge", Long.MIN_VALUE), chargeNow = charge(c);
            long usedMah = chargeStart > 0 && chargeNow > 0 ? (chargeStart - chargeNow) / 1000 : -1;
            long rx = TrafficStats.getUidRxBytes(android.os.Process.myUid()) - s.optLong("rx"), tx = TrafficStats.getUidTxBytes(android.os.Process.myUid()) - s.optLong("tx");
            List<String[]> parts = new ArrayList<>(); long cpu = -1;
            if (sameRun) {
                JSONObject before = s.optJSONObject("cpu"); Map<String, Long> now = CpuUse.byPart();
                cpu = now.getOrDefault("", 0L) - (before == null ? 0 : before.optLong(""));
                for (Map.Entry<String, Long> e : now.entrySet()) {
                    if (e.getKey().isEmpty()) continue;
                    long d = e.getValue() - (before == null ? 0 : before.optLong(e.getKey()));
                    if (d >= 100) parts.add(new String[]{e.getKey(), String.valueOf(d)});
                }
                parts.sort((a, b) -> Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
            }
            String line = line(s.optLong("wall"), ms, usedPct, usedMah, sameRun ? cpu : -1, parts, rx, tx,
                sameRun ? updates - s.optInt("updates") : -1, sameRun ? reconnects - s.optInt("reconnects") : -1, Rest.on(c));
            Diagnostics.note(line);
            JSONArray kept = new JSONArray(prefs(c).getString(SEEN, "[]")), out = new JSONArray().put(line);
            for (int i = 0; i < kept.length() && out.length() < KEEP; i++) out.put(kept.getString(i));
            prefs(c).edit().putString(SEEN, out.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** One stretch, in words. Plain Java (tested without a phone). */
    static String line(long startedWall, long ms, int usedPct, long usedMah, long cpuMs, List<String[]> parts, long rx, long tx, int updates, int reconnects, boolean rest) {
        double hours = ms / 3_600_000.0;
        StringBuilder b = new StringBuilder("Screen off ").append(CpuUse.duration(ms));
        if (startedWall > 0) b.append(" from ").append(new java.text.SimpleDateFormat("MMM d HH:mm", Locale.US).format(new java.util.Date(startedWall)));
        b.append(": phone battery ");
        if (usedPct >= 0) b.append(usedPct).append("%").append(String.format(Locale.US, " (%.1f%%/h", usedPct / hours));
        else b.append("unknown (");
        if (usedMah >= 0) b.append(String.format(Locale.US, ", about %d mA", Math.round(usedMah / hours)));
        b.append(")");
        b.append(". Message Center: ");
        if (cpuMs >= 0) {
            b.append(CpuUse.duration(cpuMs)).append(" processor");
            if (!parts.isEmpty()) {
                b.append(" (");
                for (int i = 0; i < Math.min(3, parts.size()); i++) b.append(i == 0 ? "" : ", ").append(parts.get(i)[0]).append(' ').append(CpuUse.duration(Long.parseLong(parts.get(i)[1])));
                b.append(")");
            }
            b.append(", ");
        } else b.append("restarted meanwhile, ");
        b.append(size(rx)).append(" in, ").append(size(tx)).append(" out");
        if (updates >= 0) b.append(", ").append(updates).append(updates == 1 ? " update" : " updates").append(" from Google");
        if (reconnects > 0) b.append(", ").append(reconnects).append(reconnects == 1 ? " reconnect" : " reconnects");
        b.append(rest ? ". Rest on." : ".");
        return b.toString();
    }

    static String size(long bytes) {
        if (bytes < 0) return "?";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
    }

    /** For Report a problem: the latest stretches, newest first. */
    static String report(Context c) {
        try {
            JSONArray kept = new JSONArray(prefs(c).getString(SEEN, "[]"));
            if (kept.length() == 0) return "Battery: no stretch of 10+ minutes with the screen off (off the charger) yet.";
            StringBuilder b = new StringBuilder("Battery while the screen was off (newest first):");
            for (int i = 0; i < kept.length(); i++) b.append("\n- ").append(kept.getString(i));
            return b.toString();
        } catch (Exception e) { return "Battery: " + e.getClass().getSimpleName(); }
    }

    private static int level(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }
    /** Remaining charge in microamp-hours, or ≤ 0 where the phone doesn't say. */
    private static long charge(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        if (bm == null) return -1;
        int v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        return v == Integer.MIN_VALUE ? -1 : v;
    }
    private static boolean plugged(Context c) {
        Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return i != null && i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }
}
