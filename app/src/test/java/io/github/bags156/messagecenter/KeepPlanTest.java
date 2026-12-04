package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class KeepPlanTest {
    private static final long DAY = 24L * 60 * 60 * 1000, NOW = 100 * DAY, MB = 1L << 20;

    @Test public void downloadsAreRecognizedByName() {
        assertTrue(KeepPlan.full("0123456789abcdef0123456789abcdef.jpg"));
        assertTrue(KeepPlan.download("0123456789abcdef0123456789abcdef-thumb.jpg"));
        assertFalse(KeepPlan.full("0123456789abcdef0123456789abcdef-thumb.jpg"));   // Google's preview stays
        assertFalse(KeepPlan.download("0123456789abcdef.jpg.kept.jpg"));             // the preview kept in its place
        assertFalse(KeepPlan.download("0123456789abcdef.mp4.part"));                 // still downloading
        assertFalse(KeepPlan.download("message-center-report-20261204-1200.zip"));
        assertFalse(KeepPlan.download("clip-abc.png"));
    }

    @Test public void lettingGoAfterThirtyDays() {
        List<KeepPlan.Item> items = Arrays.asList(
            new KeepPlan.Item("aaaaaa.jpg", 3 * MB, NOW - 31 * DAY),       // old: goes
            new KeepPlan.Item("bbbbbb.jpg", 3 * MB, NOW - 29 * DAY),       // recent: stays
            new KeepPlan.Item("cccccc.png", 40 * 1024, NOW - 90 * DAY),    // a sticker: too small to bother
            new KeepPlan.Item("dddddd-thumb.jpg", 30 * 1024, NOW - 90 * DAY));
        assertEquals(Arrays.asList("aaaaaa.jpg"), KeepPlan.toOffload(items, NOW, KeepPlan.KEEP_MS, KeepPlan.CAP_BYTES, KeepPlan.DOWN_TO_BYTES, KeepPlan.SMALL_BYTES));
    }

    @Test public void tooMuchRoomLetsTheOldestGoFirst() {
        List<KeepPlan.Item> items = Arrays.asList(
            new KeepPlan.Item("aaaaaa.mp4", 900 * MB, NOW - 3 * DAY),
            new KeepPlan.Item("bbbbbb.mp4", 900 * MB, NOW - 2 * DAY),
            new KeepPlan.Item("cccccc.mp4", 900 * MB, NOW - DAY));
        // 2.7 GB is over 2 GB: the oldest goes, leaving 1.8 GB, still over 1.5 GB: the next goes too.
        assertEquals(Arrays.asList("aaaaaa.mp4", "bbbbbb.mp4"), KeepPlan.toOffload(items, NOW, KeepPlan.KEEP_MS, KeepPlan.CAP_BYTES, KeepPlan.DOWN_TO_BYTES, KeepPlan.SMALL_BYTES));
        assertTrue(KeepPlan.toOffload(items.subList(0, 2), NOW, KeepPlan.KEEP_MS, KeepPlan.CAP_BYTES, KeepPlan.DOWN_TO_BYTES, KeepPlan.SMALL_BYTES).isEmpty());
    }
}
