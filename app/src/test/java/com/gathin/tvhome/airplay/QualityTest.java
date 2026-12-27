package com.gathin.tvhome.airplay;

import org.junit.Test;
import static org.junit.Assert.*;

public final class QualityTest {
    @Test public void startsAtTheBestPicture() {
        assertEquals("4K · 60 кадр/с · тегіс", Quality.BEST.toString());
        assertEquals(3840, Quality.BEST.width());
    }
    @Test public void stepsRoundBothWays() {
        assertEquals(1440, Quality.BEST.stepSize(1).height());
        assertEquals(720, Quality.BEST.stepSize(-1).height());
        assertEquals(Quality.BEST, Quality.BEST.stepSize(1).stepSize(-1));
        assertEquals(30, Quality.BEST.stepRate(1).fps());
        assertEquals(Quality.BEST, Quality.BEST.stepRate(1).stepRate(1));
    }
    @Test public void readsBackWhatWasSaved() {
        Quality chosen = Quality.BEST.stepSize(2).stepRate(1).smooth(false);
        assertEquals(chosen, Quality.of(chosen.height(), chosen.fps(), chosen.smooth()));
        assertNotEquals(chosen, chosen.smooth(true));
        assertEquals("1080p · 30 кадр/с", chosen.toString());
    }
    @Test public void unknownValuesFallBackToTheBest() { assertEquals(Quality.BEST, Quality.of(1, 1, true)); }
}
