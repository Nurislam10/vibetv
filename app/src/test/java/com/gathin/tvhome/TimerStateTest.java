package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TimerStateTest {
    private final TimerState timer = new TimerState();

    @Test public void runsPausesAndEnds() {
        timer.start(60_000, 1_000);
        assertEquals(50_000, timer.left(11_000));
        timer.pause(11_000);
        assertEquals(50_000, timer.left(500_000));
        assertFalse(timer.finish(500_000));
        timer.resume(500_000);
        assertEquals(550_000, timer.endsAt());
        assertFalse(timer.finish(549_999));
        assertTrue(timer.finish(550_000));
        assertEquals(TimerState.Phase.DONE, timer.phase());
        assertFalse(timer.finish(550_001));
    }

    @Test public void moreTimeKeepsTheRingWithinItsCircle() {
        timer.start(60_000, 0);
        timer.add(60_000, 30_000);
        assertEquals(90_000, timer.left(30_000));
        assertEquals(90_000, timer.total());
        timer.pause(40_000);
        timer.add(60_000, 40_000);
        assertEquals(140_000, timer.left(0));
        for (int i = 0; i < 1000; i++) timer.add(60_000, 40_000);
        assertEquals(TimerState.MAX_MS, timer.left(0));
        timer.reset();
        timer.add(60_000, 0);
        assertEquals(TimerState.Phase.IDLE, timer.phase());
    }

    @Test public void showsWholeSeconds() {
        assertEquals("10:00", TimerState.text(600_000));
        assertEquals("00:01", TimerState.text(1));
        assertEquals("00:00", TimerState.text(0));
        assertEquals("1:00:00", TimerState.text(3_600_000));
    }

    @Test public void survivesItsProcessButNotARestartOfTheTv() {
        timer.start(60_000, 5_000);
        TimerState back = TimerState.decode(timer.encode(7), 7);
        assertEquals(TimerState.Phase.RUNNING, back.phase());
        assertEquals(65_000, back.endsAt());
        assertEquals(TimerState.Phase.IDLE, TimerState.decode(timer.encode(7), 8).phase());
        timer.pause(15_000);
        assertEquals(50_000, TimerState.decode(timer.encode(7), 8).left(0));
        for (String bad : new String[]{null, "", "7", "7 RUNNING x y", "7 WHAT 1 2"})
            assertEquals(TimerState.Phase.IDLE, TimerState.decode(bad, 7).phase());
    }
}
