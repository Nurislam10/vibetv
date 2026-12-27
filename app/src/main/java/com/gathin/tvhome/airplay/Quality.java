/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The largest picture the TV asks a sender for. AirPlay reads this once, when a sender connects, and has no field for
 * a bitrate: the sender picks that itself to fit the size and frame rate.
 */
public final class Quality {
    private static final int[][] SIZES = {{3840, 2160}, {2560, 1440}, {1920, 1080}, {1280, 720}};
    private static final int[] RATES = {60, 30};
    public static final Quality BEST = new Quality(0, 0, true);

    private final int size;
    private final int rate;
    private final boolean smooth;

    private Quality(int size, int rate, boolean smooth) { this.size = size; this.rate = rate; this.smooth = smooth; }
    /** The nearest known choice; anything unknown falls back to the best one. */
    static Quality of(int height, int fps, boolean smooth) {
        int size = 0, rate = 0;
        for (int i = 0; i < SIZES.length; i++) if (SIZES[i][1] == height) size = i;
        for (int i = 0; i < RATES.length; i++) if (RATES[i] == fps) rate = i;
        return new Quality(size, rate, smooth);
    }

    public int width() { return SIZES[size][0]; }
    public int height() { return SIZES[size][1]; }
    public int fps() { return RATES[rate]; }
    /** The next choice to the right (1) or left (-1), going round at the ends. */
    public Quality stepSize(int by) { return new Quality(Math.floorMod(size + by, SIZES.length), rate, smooth); }
    public Quality stepRate(int by) { return new Quality(size, Math.floorMod(rate + by, RATES.length), smooth); }
    /** Hide short network pauses by showing everything a little later. */
    public boolean smooth() { return smooth; }
    public Quality smooth(boolean value) { return new Quality(size, rate, value); }
    public String sizeName() { return height() == 2160 ? "4K" : height() + "p"; }
    @Override public String toString() { return sizeName() + " · " + fps() + " кадр/с" + (smooth ? " · тегіс" : ""); }
    @Override public boolean equals(Object other) {
        return other instanceof Quality && ((Quality) other).size == size && ((Quality) other).rate == rate
                && ((Quality) other).smooth == smooth;
    }
    @Override public int hashCode() { return (size * 31 + rate) * 2 + (smooth ? 1 : 0); }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("airplay_quality", Context.MODE_PRIVATE);
    }
    static Quality load(Context context) {
        SharedPreferences prefs = prefs(context);
        return of(prefs.getInt("height", BEST.height()), prefs.getInt("fps", BEST.fps()),
                prefs.getBoolean("smooth", BEST.smooth()));
    }
    void save(Context context) { prefs(context).edit().putInt("height", height()).putInt("fps", fps())
            .putBoolean("smooth", smooth).apply(); }
    static boolean showSpeed(Context context) { return prefs(context).getBoolean("show_speed", true); }
    static void showSpeed(Context context, boolean show) { prefs(context).edit().putBoolean("show_speed", show).apply(); }
}
