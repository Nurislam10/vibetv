package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EdgeLightTest {
    @Test public void strengthDarkensTheTintButStaysOpaque() {
        assertEquals(0xFFFFFFFF, EdgeLight.color(0xFFFFFFFF, 100));
        assertEquals(0xFF804D1A, EdgeLight.color(0xFFFF9933, 50));
        assertEquals(EdgeLight.MIN_STRENGTH, EdgeLight.clampStrength(0));
        assertEquals(EdgeLight.MAX_STRENGTH, EdgeLight.clampStrength(110));
    }

    @Test public void everyChoiceHasAName() {
        assertEquals(EdgeLight.TINTS.length, EdgeLight.TINT_NAMES.length);
        assertEquals(EdgeLight.WIDTHS.length, EdgeLight.WIDTH_NAMES.length);
        assertEquals(0, EdgeLight.clampIndex(-1, 3));
        assertEquals(2, EdgeLight.clampIndex(3, 3));
    }

    @Test public void theFrameLeavesMostOfThePicture() {
        for (int i = 0; i < EdgeLight.WIDTHS.length; i++) {
            int band = EdgeLight.band(1080, i);
            assertTrue((1920 - 2 * band) * (1080 - 2 * band) > 1920 * 1080 / 2);
        }
    }

    @Test public void theOutlineStaysInsideAndIsSymmetric() {
        float[] p = EdgeRing.outline(10, 10, 1910, 1070, 160);
        assertEquals(80, p.length);
        for (int i = 0; i < p.length; i += 2) {
            assertTrue(p[i] >= 10 && p[i] <= 1910 && p[i + 1] >= 10 && p[i + 1] <= 1070);
            // Turned by half a circle, the outline is the same.
            assertEquals(1920 - p[i], p[(i + 40) % 80], 0.01f);
            assertEquals(1080 - p[i + 1], p[(i + 40) % 80 + 1], 0.01f);
        }
    }

    @Test public void theTubeIsWhiteInTheMiddleAndTintedAtItsBorders() {
        assertEquals(0xFFEBF2FF, EdgeRing.shade(0xFFEBF2FF, 0xFFFFFFFF, 0));
        assertEquals(0xFFFFFFFF, EdgeRing.shade(0xFFEBF2FF, 0xFFFFFFFF, 1));
        assertEquals(EdgeLight.TINTS.length, EdgeLight.BORDERS.length);
        for (float width : EdgeLight.WIDTHS) assertTrue(EdgeRing.outerRadius(1080, width * 1080) > width * 1080);
    }
}
