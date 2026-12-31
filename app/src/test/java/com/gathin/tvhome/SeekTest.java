package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SeekTest {
    @Test public void aHeldKeyRunsFaster() {
        assertEquals(10, Seek.step(0));
        assertEquals(30, Seek.step(30));
        assertEquals(60, Seek.step(80));
    }

    @Test public void staysInsideTheFilm() {
        assertEquals(0, Seek.target(4, -1, 0, 600), 0);
        assertEquals(110, Seek.target(100, 1, 0, 600), 0);
        assertEquals(595, Seek.target(590, 1, 0, 600), 0);
        assertEquals(0, Seek.target(1, 1, 0, 3), 0);
    }

    @Test public void time() {
        assertEquals("0:05", Seek.time(5.9));
        assertEquals("59:59", Seek.time(3599));
        assertEquals("1:02:03", Seek.time(3723));
    }
}
