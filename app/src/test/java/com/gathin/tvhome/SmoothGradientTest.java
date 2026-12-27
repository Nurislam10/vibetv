package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SmoothGradientTest {
    private static final int W = 960, H = 540, BLUE = 0xFF2F6BFF;

    private static int[] glow() {
        return SmoothGradient.glow(W, H, W * 0.32f, H * 0.42f, W * 0.62f, 0.36f, BLUE, 0xFF000000);
    }

    private static double mean(int[] pixels, int x, int y, int shift, int step) {
        double sum = 0;
        for (int j = 0; j < 16; j++) for (int i = 0; i < 16; i++) sum += (pixels[(y + j) * W + x + i] >> shift & 255) / step * step;
        return sum / 256;
    }

    /** The average brightness goes down evenly, also on a panel that shows only every fourth level. */
    @Test public void fadesWithoutSteps() {
        int[] pixels = glow();
        for (int step : new int[]{1, 4}) {
            for (int shift : new int[]{0, 8, 16}) {
                double before = mean(pixels, 400, 220, shift, step), first = before;
                double most = 0;
                for (int x = 416; x < 700; x += 16) {
                    double now = mean(pixels, x, 220, shift, step);
                    most = Math.max(most, before - now);
                    assertTrue("rises at " + x, now < before + 0.6);
                    before = now;
                }
                double even = (first - before) / 18;
                assertTrue("step of " + most + " where " + even + " is even", most < even * 1.6 + 0.8);
            }
        }
    }

    /** No stripe: a level never fills a wide run of a row. */
    @Test public void levelsAreMixed() {
        int[] pixels = glow();
        int run = 0, longest = 0;
        for (int x = 1; x < 800; x++) {
            run = (pixels[226 * W + x] >> 16 & 255) == (pixels[226 * W + x - 1] >> 16 & 255) ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        assertTrue("run of " + longest, longest < 12);
    }

    @Test public void blackStaysBlack() {
        int[] pixels = glow();
        assertEquals(0xFF000000, pixels[H * W - 1]);
        for (int p : SmoothGradient.linear(64, 64, 0, 1, 0xFF000000, 0xFF000000)) assertEquals(0xFF000000, p);
    }

    @Test public void linearRunsFromOneColourToTheOther() {
        int[] pixels = SmoothGradient.linear(W, H, 0, 1, 0xFF131A33, 0xFF07090F);
        assertEquals(0x33, mean(pixels, 300, 0, 0, 1), 1);
        assertEquals(0x0F, mean(pixels, 300, H - 16, 0, 1), 1);
    }
}
