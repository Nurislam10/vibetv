/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import java.util.Locale;

/** Counts what a sender really delivers. Fed by the receiver's threads, read once a second by the viewer. */
public final class StreamSpeed {
    /** A sender repeats nothing while its screen is still, so a low rate then says nothing about the network. */
    private static final int STILL_FPS = 5;
    /** After a longer pause between two readings the average would be misleading: start again. */
    private static final long MAX_GAP_MS = 3000;

    private long bytes;
    private int received;
    private int drawn;
    private long since;
    private float mbps;
    private float peak;
    private int fps;
    private int drawnFps;
    private boolean measured;

    public synchronized void received(int size) { bytes += size; received++; }
    public synchronized void drawn() { drawn++; }
    public synchronized void reset() {
        since = 0;
        peak = 0;
        restart(0);
    }
    private void restart(long now) {
        bytes = 0;
        received = drawn = 0;
        since = now;
        mbps = 0;
        fps = drawnFps = 0;
        measured = false;
    }

    /** Closes the period since the last call. */
    public synchronized void tick(long nowMs) {
        long elapsed = nowMs - since;
        if (since == 0 || elapsed > MAX_GAP_MS) { restart(nowMs); return; }
        if (elapsed < 200) return; // too short to divide by
        mbps = bytes * 8f / 1000f / elapsed;
        fps = Math.round(received * 1000f / elapsed);
        drawnFps = Math.round(drawn * 1000f / elapsed);
        peak = Math.max(peak, mbps);
        measured = true;
        bytes = 0;
        received = drawn = 0;
        since = nowMs;
    }

    public synchronized float mbps() { return mbps; }
    public synchronized float peak() { return peak; }
    public synchronized int fps() { return fps; }

    /** The corner readout: "23,4 Мбит/с · 58 кадр/с · 3840×2160 HEVC". */
    public synchronized String line(int width, int height, boolean h265) {
        String picture = width + "×" + height + (h265 ? " HEVC" : " H.264");
        if (!measured) return picture;
        String motion;
        if (fps < STILL_FPS) motion = "сурет қозғалмай тұр";
        // The TV leaves out pictures it has no time to show; say so only when it is more than rounding.
        else if (fps - drawnFps > Math.max(3, fps / 10)) motion = drawnFps + "/" + fps + " кадр/с";
        else motion = fps + " кадр/с";
        return number(mbps) + " Мбит/с · " + motion + " · " + picture;
    }

    static String number(float value) {
        return String.format(Locale.ROOT, value < 100 ? "%.1f" : "%.0f", value).replace('.', ',');
    }
}
