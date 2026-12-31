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

    @Test public void theSoftEdgeOnlyGetsBrighterAndEndsOpaque() {
        for (int count : new int[] {1, 13, 20, 32}) {
            float covered = 0;
            for (int alpha : EdgeLight.rings(count)) {
                assertTrue(alpha >= 0 && alpha <= 255);
                covered += (1 - covered) * alpha / 255f;
            }
            assertEquals(1f, covered, 0.0001f);
        }
    }
}
