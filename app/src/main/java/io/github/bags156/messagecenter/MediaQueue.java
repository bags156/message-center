package io.github.bags156.messagecenter;

import java.util.concurrent.atomic.AtomicLong;

/**
 * The order downloads wait in: previews before full photos, photos on screen before ones fetched
 * in the background, and the newest request first, since that's what was just scrolled to or
 * just arrived (opening a chat asks for its oldest photos first, so first-come-first-served kept
 * the ones you're looking at, at the bottom, waiting longest). Pure Java for unit tests.
 */
final class MediaQueue {
    private MediaQueue() {}
    /** Small things (Google's previews): quick, and what a tile shows first. */
    static final int SMALL = 0;
    /** A full photo, video or voice message something on screen asked for. */
    static final int SHOWN = 1;
    /** Fetched ahead (photos arriving while the chat isn't open, group icons). */
    static final int BACKGROUND = 2;
    private static final AtomicLong order = new AtomicLong();

    static final class Task implements Runnable, Comparable<Task> {
        final Runnable work; volatile int priority; final long seq = order.incrementAndGet();
        Task(Runnable work, int priority) { this.work = work; this.priority = priority; }
        @Override public void run() { work.run(); }
        @Override public int compareTo(Task o) {
            return priority != o.priority ? Integer.compare(priority, o.priority) : Long.compare(o.seq, seq);
        }
    }
}
