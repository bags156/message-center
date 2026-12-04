package io.github.bags156.messagecenter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Downloaded photos and videos stay on the phone, full size, for 30 days after they're downloaded;
 * then they're let go of, keeping a small preview, and download again with a tap. If downloads take
 * more than 2 GB before then, the oldest go first. Small files (stickers, voice notes) aren't worth
 * letting go of and stay. Pure Java for unit tests; MediaCache does the files.
 */
final class KeepPlan {
    private KeepPlan() {}

    static final long KEEP_MS = 30L * 24 * 60 * 60 * 1000;
    static final long CAP_BYTES = 2L << 30, DOWN_TO_BYTES = 3L << 29;
    static final long SMALL_BYTES = 256L << 10;

    /** A download's file name (as MediaCache names them): the attachment's hash, "-thumb" for Google's preview, and a type. */
    private static final Pattern DOWNLOAD = Pattern.compile("[0-9a-f]{6,64}(-thumb)?\\.[A-Za-z0-9]{1,8}");
    static boolean download(String name) { return name != null && DOWNLOAD.matcher(name).matches(); }
    static boolean full(String name) { return download(name) && !name.contains("-thumb."); }

    static final class Item {
        final String name; final long size, modified;
        Item(String name, long size, long modified) { this.name = name; this.size = size; this.modified = modified; }
    }

    /** The full-size downloads to let go of now, among everything kept (previews count toward the room taken). */
    static List<String> toOffload(List<Item> items, long now, long keepMs, long capBytes, long downToBytes, long smallBytes) {
        List<String> out = new ArrayList<>();
        List<Item> left = new ArrayList<>();
        long total = 0;
        for (Item i : items) {
            if (full(i.name) && i.size >= smallBytes && i.modified < now - keepMs) { out.add(i.name); continue; }
            total += i.size;
            if (full(i.name) && i.size >= smallBytes) left.add(i);
        }
        if (total > capBytes) {
            left.sort(Comparator.comparingLong(i -> i.modified));
            for (Item i : left) {
                if (total <= downToBytes) break;
                out.add(i.name); total -= i.size;
            }
        }
        return out;
    }
}
