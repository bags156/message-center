package io.github.bags156.messagecenter;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The optional on-device model for catch-me-up summaries: Gemma 3 4B (Google, under the Gemma Terms of
 * Use), quantized to Q4_K_M by Unsloth. Pinned to one file by its size and SHA-256; Android downloads it,
 * on Wi-Fi only. It runs with the same source-built llama.cpp as the stronger translator. No message text
 * ever leaves the phone for a summary.
 */
final class SummaryModel {
    private SummaryModel() {}
    static final long SIZE = 2489894016L;
    static final String SHA = "04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19";
    static final String NAME = "gemma-3-4b-it-q4km-" + SHA.substring(0, 12) + ".gguf";
    static final String URL = "https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/resolve/5a3566e716d80f709ed7b79817eaf7733d2a1fce/gemma-3-4b-it-Q4_K_M.gguf?download=true";
    /** "2.5 GB", for what people read. */
    static final String SIZE_LABEL = "2.5 GB";
    private static final java.util.concurrent.ExecutorService checks = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "summary-model-check"); t.setDaemon(true); return t; });
    private static final AtomicBoolean verifying = new AtomicBoolean();
    private static final AtomicInteger generation = new AtomicInteger();

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("summary-model", Context.MODE_PRIVATE); }
    static File file(Context c) { File root = c.getExternalFilesDir(null); return root == null ? null : new File(new File(root, "quality-models"), NAME); }
    private static File marker(Context c) { return new File(c.getFilesDir(), "summary-model-verified"); }
    /** Downloaded and checked. */
    static boolean ready(Context c) {
        File f = file(c); if (f == null || f.length() != SIZE) return false;
        try { return (SHA + ":" + f.lastModified()).equals(new String(java.nio.file.Files.readAllBytes(marker(c).toPath()), StandardCharsets.UTF_8)); } catch (Exception ignored) { return false; }
    }
    /** The same processors as the stronger translator (the engine is shared). */
    static boolean supported() { return QualityTranslation.supported(); }
    private static long id(Context c) { return prefs(c).getLong("download", 0); }
    private static DownloadManager manager(Context c) { return c.getSystemService(DownloadManager.class); }
    static int state(Context c) {
        long id = id(c); if (id == 0) return 0;
        try (Cursor q = manager(c).query(new DownloadManager.Query().setFilterById(id))) { return q != null && q.moveToFirst() ? q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) : 0; } catch (Exception ignored) { return 0; }
    }
    static boolean pending(Context c) { int s = state(c); return verifying.get() || s == DownloadManager.STATUS_PENDING || s == DownloadManager.STATUS_RUNNING || s == DownloadManager.STATUS_PAUSED; }
    static boolean stored(Context c) { File f = file(c); return id(c) != 0 || f != null && f.exists(); }
    /** Where it is, said for people (and, once Android has finished downloading it, checks it). */
    static String status(Context c) {
        if (!supported()) return "This phone's processor can't run summaries.";
        if (ready(c)) return "Ready · on this phone (" + SIZE_LABEL + ")";
        if (verifying.get()) return "Checking the download…";
        String failed = prefs(c).getString("error", ""); if (!failed.isEmpty()) return failed;
        long id = id(c);
        if (id != 0) try (Cursor q = manager(c).query(new DownloadManager.Query().setFilterById(id))) {
            if (q != null && q.moveToFirst()) {
                int s = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (s == DownloadManager.STATUS_SUCCESSFUL) { check(c); return "Checking the download…"; }
                if (s == DownloadManager.STATUS_RUNNING) { long bytes = q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)); return "Downloading · " + Math.min(100, bytes * 100 / SIZE) + "%"; }
                if (s == DownloadManager.STATUS_PENDING || s == DownloadManager.STATUS_PAUSED) return "Waiting for Wi-Fi";
                if (s == DownloadManager.STATUS_FAILED) return "Download stopped · tap to try again";
            }
        } catch (Exception ignored) {}
        return "Not downloaded · " + SIZE_LABEL + " on Wi-Fi";
    }
    /** Starts Android's download (Wi-Fi only). */
    static void start(Context c) throws Exception {
        Context app = c.getApplicationContext();
        if (!supported()) throw new IOException("This phone's processor can't run summaries.");
        if (ready(app) || pending(app)) return;
        File f = file(app); if (f == null) throw new IOException("Phone storage is unavailable.");
        File dir = f.getParentFile(); if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not create the model folder.");
        long previous = id(app); if (previous != 0) manager(app).remove(previous);
        generation.incrementAndGet();
        prefs(app).edit().remove("download").putString("error", "").apply();
        if (f.exists() && !f.delete()) throw new IOException("The previous download could not be removed. Try again.");
        marker(app).delete();
        if (dir.getUsableSpace() < SIZE + 512_000_000L) throw new IOException("Free at least 3 GB to download the summary model.");
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(URL)).setTitle("Catch-me-up summaries").setDescription(SIZE_LABEL + " · stays on this phone")
            .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI).setAllowedOverMetered(false).setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationUri(Uri.fromFile(f));
        prefs(app).edit().putLong("download", manager(app).enqueue(request)).putString("error", "").apply();
    }
    /** Deletes it (and stops a download). */
    static void remove(Context c) {
        generation.incrementAndGet(); long id = id(c); if (id != 0) manager(c).remove(id);
        File f = file(c); if (f != null) { f.delete(); new File(f.getParentFile(), "gemma-3-notice.txt").delete(); }
        marker(c).delete(); prefs(c).edit().clear().apply();
        Translation.worker.execute(() -> { try { if (QualityNative.loaded()) QualityNative.unload(); } catch (LinkageError ignored) {} });
    }
    /** Checks a finished download in the background (only the file's identity is written down). */
    static void check(Context c) {
        if (!prefs(c).getString("error", "").isEmpty() || ready(c) || state(c) != DownloadManager.STATUS_SUCCESSFUL || !verifying.compareAndSet(false, true)) return;
        Context app = c.getApplicationContext(); int gen = generation.get();
        checks.execute(() -> {
            try { verify(app, () -> generation.get() != gen); prefs(app).edit().putString("error", "").apply(); }
            catch (CancellationException ignored) {}
            catch (Exception e) { prefs(app).edit().putString("error", "The download didn't check out · tap to download again").apply(); }
            finally { verifying.set(false); }
        });
    }
    static void verify(Context c, BooleanSupplier cancelled) throws Exception {
        File f = file(c);
        if (f == null || f.length() != SIZE) throw new IOException("The model download is incomplete (" + (f == null ? "storage unavailable" : f.length() + " of " + SIZE + " bytes") + ").");
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) { byte[] buf = new byte[1024 * 1024]; int n; while ((n = in.read(buf)) != -1) { if (cancelled.getAsBoolean()) throw new CancellationException(); hash.update(buf, 0, n); } }
        StringBuilder digest = new StringBuilder(); for (byte b : hash.digest()) digest.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        if (!SHA.equals(digest.toString())) throw new IOException("The model failed its integrity check.");
        if (cancelled.getAsBoolean()) throw new CancellationException();
        try (InputStream in = c.getAssets().open("gemma-3-notice.txt"); OutputStream out = new FileOutputStream(new File(f.getParentFile(), "gemma-3-notice.txt"))) { in.transferTo(out); }
        try (FileOutputStream out = new FileOutputStream(marker(c))) { out.write((SHA + ":" + f.lastModified()).getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
    }
}
