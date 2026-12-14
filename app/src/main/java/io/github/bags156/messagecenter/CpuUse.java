package io.github.bags156.messagecenter;

import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Where this app's processor time goes, by part (each worker thread has a name: photo-text, translate,
 * decode…): read from Linux's own counters for this process, so it costs nothing until asked. Numbers
 * only, never anything from messages. For Settings › Processor use and problem reports.
 */
final class CpuUse {
    private CpuUse() {}

    /** A pool whose threads are named, so their processor time shows under that name ("photo-text"). Linux keeps 15 characters. */
    static ExecutorService pool(String name, int threads) {
        AtomicInteger n = new AtomicInteger();
        return Executors.newFixedThreadPool(threads, r -> { Thread t = new Thread(r, threads == 1 ? name : name + "-" + n.incrementAndGet()); t.setDaemon(true); return t; });
    }
    static ExecutorService one(String name) { return pool(name, 1); }

    /** Milliseconds of processor time per part, since the app started (finished threads under "ended"), and the total. */
    static Map<String, Long> byPart() {
        Map<String, Long> out = new HashMap<>();
        long hz = Math.max(1, Os.sysconf(OsConstants._SC_CLK_TCK)), live = 0;
        File[] tasks = new File("/proc/self/task").listFiles();
        String main = String.valueOf(android.os.Process.myPid());
        if (tasks != null) for (File t : tasks) {
            long[] used = ticks(new File(t, "stat")); if (used == null) continue;
            String name = t.getName().equals(main) ? "screen" : part(read(new File(t, "comm")).trim());
            long ms = used[0] * 1000 / hz; live += ms;
            out.merge(name, ms, Long::sum);
        }
        long[] all = ticks(new File("/proc/self/stat"));
        long total = all == null ? live : all[0] * 1000 / hz;
        if (total > live) out.merge("ended", total - live, Long::sum);
        out.put("", total);
        return out;
    }

    /**
     * "pool-3-thread-1" → "unnamed pool", "decode-2" → "decode", RenderThread → "drawing". The bridge's own
     * threads (Go) take the name of the thread that started it, "bridge".
     */
    static String part(String comm) {
        if (comm.isEmpty()) return "unknown";
        if (comm.startsWith("pool-")) return "unnamed pool";
        if (comm.equals("RenderThread")) return "drawing";
        if (comm.startsWith("hwuiTask") || comm.startsWith("HWUI")) return "drawing";
        String s = comm.replaceAll("[-:# ]?\\d+$", "");
        return s.isEmpty() ? comm : s;
    }

    /** One line per part, biggest first, with the share and the rate since the app started. */
    static String report() {
        Map<String, Long> parts = byPart();
        long total = parts.remove(""), up = Math.max(1, SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime());
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(parts.entrySet());
        sorted.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        StringBuilder s = new StringBuilder(String.format(Locale.US, "%s of processor time in the %s since the app started (%.1f%% of one core).\n",
            duration(total), duration(up), 100.0 * total / up));
        int shown = 0; long rest = 0;
        for (Map.Entry<String, Long> e : sorted) {
            if (shown < 14 && e.getValue() * 200 >= total) { s.append(String.format(Locale.US, "\n%s: %s (%d%%)", e.getKey(), duration(e.getValue()), Math.round(100.0 * e.getValue() / Math.max(1, total)))); shown++; }
            else rest += e.getValue();
        }
        if (rest > 0) s.append("\nOther: ").append(duration(rest));
        return s.toString();
    }

    static String duration(long ms) {
        if (ms < 60_000) return String.format(Locale.US, "%.1f s", ms / 1000.0);
        if (ms < 3_600_000) return String.format(Locale.US, "%.1f min", ms / 60_000.0);
        return String.format(Locale.US, "%.1f h", ms / 3_600_000.0);
    }

    /** utime + stime from a stat line (the fields after the name, which can hold spaces and brackets). */
    private static long[] ticks(File stat) {
        String s = read(stat); int close = s.lastIndexOf(')');
        if (close < 0) return null;
        String[] f = s.substring(close + 2).trim().split(" +");
        if (f.length < 13) return null;
        try { return new long[]{Long.parseLong(f[11]) + Long.parseLong(f[12])}; } catch (NumberFormatException e) { return null; }
    }
    private static String read(File f) {
        try { return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); } catch (Exception e) { return ""; }
    }
}
