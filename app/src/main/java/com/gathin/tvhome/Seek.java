package com.gathin.tvhome;

import java.util.Locale;

/** Left and Right over a film: single presses are 10 s, a held key runs faster and faster. */
final class Seek {
    private Seek() {
    }

    /** Seconds for this press; repeats is how long the key has been held (KeyEvent.getRepeatCount). */
    static int step(int repeats) {
        return repeats < 30 ? 10 : repeats < 80 ? 30 : 60;
    }

    /** The new place, inside the film; its very end is kept out of reach so that a slip does not finish it. */
    static double target(double from, int direction, int repeats, double length) {
        return Math.max(0, Math.min(from + direction * step(repeats), Math.max(0, length - 5)));
    }

    static String time(double seconds) {
        long s = Math.max(0, (long) seconds);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
