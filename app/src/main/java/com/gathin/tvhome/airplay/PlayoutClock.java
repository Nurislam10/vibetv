/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

/**
 * Turns the sender's own picture times into times to show them here, a fixed delay behind the quickest delivery.
 * A picture that the network held up for less than the delay still comes out on time. All times are nanoseconds.
 */
final class PlayoutClock {
    /** The sender's clock drifts against ours, so the quickest delivery is looked for only this far back. */
    private static final long WINDOW = 10_000_000_000L;
    /** A picture this far off belongs to a new timeline. */
    private static final long JUMP = 1_000_000_000L;

    private final long delay;
    private boolean started;
    private long quickest;       // smallest arrival minus sender time, in this window
    private long quickestBefore; // and in the one before
    private long windowStart;
    private long last;

    PlayoutClock(long delay) { this.delay = delay; }

    void reset() { started = false; last = Long.MIN_VALUE; }

    /** Never earlier than the one before, nor later than the delay after arrival. */
    long due(long sent, long arrival) {
        long offset = arrival - sent;
        if (!started || Math.abs(offset - Math.min(quickest, quickestBefore)) > JUMP) {
            if (!started) last = Long.MIN_VALUE;
            started = true;
            quickest = quickestBefore = offset;
            windowStart = arrival;
        } else if (arrival - windowStart > WINDOW) {
            quickestBefore = quickest;
            quickest = offset;
            windowStart = arrival;
        } else quickest = Math.min(quickest, offset);
        long due = Math.min(sent + Math.min(quickest, quickestBefore), arrival) + delay;
        last = Math.max(last, due);
        return last;
    }
}
