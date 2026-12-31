package com.gathin.tvhome;

/** The shape and shading of the light: an even tube with smooth corners, a white core and faintly coloured borders. */
final class EdgeRing {
    /** Free space between the light and the screen's border, as a part of the screen's height. */
    static final float GAP = 0.006f;
    private static final float OUTER_RADIUS = 0.19f, LEAST_INNER_RADIUS = 0.05f;
    static final int SHADES = 32;

    private EdgeRing() {
    }

    static float outerRadius(int height, float band) {
        return Math.max(height * OUTER_RADIUS, band + height * LEAST_INNER_RADIUS);
    }

    /**
     * A rectangle whose corners bend gradually, like Apple's, instead of a straight line meeting an arc.
     *
     * @return four corners of 10 points (x, y) each: a start, then three curves of two control points and an end;
     *         straight lines join the corners
     */
    static float[] outline(float left, float top, float right, float bottom, float radius) {
        // The upper right corner for radius 1: how far each point is from the corner, along x and y.
        float[][] corner = {{1.52866f, 0}, {1.08849f, 0}, {0.86841f, 0}, {0.63149f, 0.07491f}, {0.37282f, 0.16906f},
                {0.16906f, 0.37282f}, {0.07491f, 0.63149f}, {0, 0.86841f}, {0, 1.08849f}, {0, 1.52866f}};
        // The long bends of two corners must not meet on a short side.
        float r = Math.min(radius, Math.min(right - left, bottom - top) / 2 / 1.52866f);
        float[] out = new float[4 * 20];
        int n = 0;
        for (int side = 0; side < 4; side++) {
            for (float[] point : corner) {
                // Each corner is the one before it, turned by a quarter, so the outline goes round clockwise.
                float before = point[0] * r, after = point[1] * r;
                switch (side) {
                    case 0: out[n++] = right - before; out[n++] = top + after; break;
                    case 1: out[n++] = right - after; out[n++] = bottom - before; break;
                    case 2: out[n++] = left + before; out[n++] = bottom - after; break;
                    default: out[n++] = left + after; out[n++] = top + before; break;
                }
            }
        }
        return out;
    }

    /** From the border colour (depth 0) to the core's (depth 1, the middle of the tube). */
    static int shade(int border, int core, float depth) {
        float t = 1 - (1 - depth) * (1 - depth);
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int from = border >> shift & 0xFF, to = core >> shift & 0xFF;
            out = out << 8 | Math.round(from + (to - from) * t);
        }
        return out;
    }
}
