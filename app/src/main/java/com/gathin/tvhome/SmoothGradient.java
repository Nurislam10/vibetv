package com.gathin.tvhome;

/**
 * Gradients without visible steps. A dark gradient spread over a TV has only a few dozen brightness levels, so each
 * one becomes a broad stripe with an edge. Here the colours are worked out in full precision and rounded with a fine,
 * even noise: neighbouring levels mix over the whole width of a stripe and no edge is left. The noise spans four
 * levels, as many panels show only every fourth one.
 *
 * It must be the last rounding before the screen, so the results are opaque pictures in their final colours, drawn
 * without filtering.
 */
final class SmoothGradient {
    private static final int TILE = 128;
    private static final float SPAN = 4f;
    /** Interleaved gradient noise, -0.5 to 0.5: evenly spread at any small scale, so it does not clump into grain. */
    private static final float[] NOISE = new float[TILE * TILE];

    static {
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                double v = 52.9829189 * ((0.06711056 * x + 0.00583715 * y) % 1);
                NOISE[y * TILE + x] = (float) (v % 1) - 0.5f;
            }
        }
    }

    private SmoothGradient() {
    }

    /**
     * A round glow of colour over base, strongest in its middle and fading out softly at the radius.
     *
     * @param strength the colour's share in the middle, 0 to 1
     */
    static int[] glow(int w, int h, float cx, float cy, float radius, float strength, int color, int base) {
        int[] pixels = new int[w * h];
        int baseR = base >> 16 & 255, baseG = base >> 8 & 255, baseB = base & 255;
        int r = (color >> 16 & 255) - baseR, g = (color >> 8 & 255) - baseG, b = (color & 255) - baseB;
        for (int y = 0; y < h; y++) {
            float dy = y + 0.5f - cy;
            for (int x = 0; x < w; x++) {
                float dx = x + 0.5f - cx;
                float left = 1f - (float) Math.sqrt(dx * dx + dy * dy) / radius;
                float share = left <= 0f ? 0f : strength * left * (float) Math.sqrt(left);
                pixels[y * w + x] = pixel(x, y, baseR + r * share, baseG + g * share, baseB + b * share);
            }
        }
        return pixels;
    }

    /** From one colour to another; dx and dy say which way it runs: 0,1 is down, 1,1 is towards the lower right corner. */
    static int[] linear(int w, int h, int dx, int dy, int from, int to) {
        int[] pixels = new int[w * h];
        float r0 = from >> 16 & 255, g0 = from >> 8 & 255, b0 = from & 255;
        float r = (to >> 16 & 255) - r0, g = (to >> 8 & 255) - g0, b = (to & 255) - b0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float t = ((x + 0.5f) * dx / w + (y + 0.5f) * dy / h) / (dx + dy);
                pixels[y * w + x] = pixel(x, y, r0 + r * t, g0 + g * t, b0 + b * t);
            }
        }
        return pixels;
    }

    /** Each channel reads the noise at another place, so that it does not add up to brighter and darker dots. */
    private static int pixel(int x, int y, float r, float g, float b) {
        return 0xFF000000 | round(r, x, y) << 16 | round(g, x + 47, y + 17) << 8 | round(b, x + 89, y + 71);
    }

    private static int round(float value, int x, int y) {
        // Near black there is no room below: less noise, and none at all on black itself.
        float span = Math.min(SPAN, 2f * value + 0.98f);
        int level = (int) (value + span * NOISE[(y % TILE) * TILE + x % TILE] + 0.5f);
        return level < 0 ? 0 : Math.min(level, 255);
    }
}
