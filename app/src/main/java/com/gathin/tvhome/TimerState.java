package com.gathin.tvhome;

/**
 * The timer's arithmetic. Times are milliseconds since the TV started (elapsedRealtime), so a clock that network time
 * corrects does not move the end.
 */
final class TimerState {
    enum Phase { IDLE, RUNNING, PAUSED, DONE }

    static final long MAX_MS = 9 * 3_600_000L;

    private Phase phase = Phase.IDLE;
    /** What the full ring stands for. */
    private long total;
    /** RUNNING: when it ends. PAUSED: what is left. */
    private long value;

    Phase phase() {
        return phase;
    }

    long total() {
        return total;
    }

    long endsAt() {
        return value;
    }

    void start(long length, long now) {
        total = Math.min(length, MAX_MS);
        value = now + total;
        phase = Phase.RUNNING;
    }

    void pause(long now) {
        if (phase != Phase.RUNNING) return;
        value = left(now);
        phase = Phase.PAUSED;
    }

    void resume(long now) {
        if (phase != Phase.PAUSED) return;
        value += now;
        phase = Phase.RUNNING;
    }

    /** More time while it runs or is paused; the ring then stands for at least what is left. */
    void add(long more, long now) {
        if (phase != Phase.RUNNING && phase != Phase.PAUSED) return;
        long left = Math.min(left(now) + more, MAX_MS);
        value = phase == Phase.RUNNING ? now + left : left;
        total = Math.max(total, left);
    }

    void reset() {
        phase = Phase.IDLE;
        total = value = 0;
    }

    long left(long now) {
        if (phase == Phase.RUNNING) return Math.max(0, value - now);
        return phase == Phase.PAUSED ? value : 0;
    }

    /** True once, when the time has run out. */
    boolean finish(long now) {
        if (phase != Phase.RUNNING || now < value) return false;
        phase = Phase.DONE;
        return true;
    }

    /** A second is shown until it is over, so a new timer starts at its full time and 00:00 means the end. */
    static String text(long left) {
        long s = (left + 999) / 1000;
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    /** @param boot which start of the TV the times belong to */
    String encode(int boot) {
        return boot + " " + phase + " " + total + " " + value;
    }

    /** The saved timer, or an idle one when there is none; a restart of the TV ends a running one. */
    static TimerState decode(String text, int boot) {
        TimerState state = new TimerState();
        if (text == null) return state;
        String[] parts = text.split(" ");
        try {
            Phase phase = Phase.valueOf(parts[1]);
            long total = Long.parseLong(parts[2]), value = Long.parseLong(parts[3]);
            if (phase == Phase.DONE || (phase == Phase.RUNNING && Integer.parseInt(parts[0]) != boot)) return state;
            state.phase = phase;
            state.total = total;
            state.value = value;
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException damaged) {
            return new TimerState();
        }
        return state;
    }
}
