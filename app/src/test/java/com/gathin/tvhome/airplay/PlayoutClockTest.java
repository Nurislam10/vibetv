package com.gathin.tvhome.airplay;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PlayoutClockTest {
    private static final long MS = 1_000_000L;
    private static final long DELAY = 150 * MS;

    /** What the owner's Mac does: every 0.52 s its Wi-Fi is away for 0.1 s and the pictures then come together. */
    @Test public void hidesTheMacsPauses() {
        PlayoutClock clock = new PlayoutClock(DELAY);
        long before = 0;
        for (int i = 0; i < 600; i++) {
            long sent = i * 1000 * MS / 60;
            long inCycle = sent % (520 * MS);
            long arrival = sent + 5 * MS + (inCycle > 420 * MS ? 520 * MS - inCycle : 0);
            long due = clock.due(sent, arrival);
            assertTrue("shown after it arrived", due >= arrival);
            if (i > 0) assertEquals("even steps", 1000 * MS / 60, due - before, 2);
            before = due;
        }
    }
    @Test public void aLongerPauseShowsAtOnceAndKeepsOrder() {
        PlayoutClock clock = new PlayoutClock(DELAY);
        clock.due(0, 0);
        long late = clock.due(16 * MS, 400 * MS);
        assertEquals(166 * MS, late);
        assertTrue(clock.due(10 * MS, 401 * MS) >= late);
    }
    @Test public void followsADriftingClock() {
        PlayoutClock clock = new PlayoutClock(DELAY);
        long due = 0, arrival = 0;
        for (int i = 0; i < 60 * 600; i++) { // 10 minutes, the sender's clock 100 ppm slow
            long sent = i * 1000 * MS / 60;
            arrival = sent + sent / 10_000;
            due = clock.due(sent, arrival);
        }
        assertEquals(DELAY, due - arrival, 3 * MS);
    }
    @Test public void aNewTimelineNeverWaitsLongerThanTheDelay() {
        PlayoutClock clock = new PlayoutClock(DELAY);
        clock.due(0, 0);
        long arrival = 20 * MS;
        assertEquals(arrival + DELAY, clock.due(5_000_000 * MS, arrival));
        clock.reset();
        assertEquals(DELAY, clock.due(0, 0));
    }
}
