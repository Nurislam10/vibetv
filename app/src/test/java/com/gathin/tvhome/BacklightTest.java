package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BacklightTest {
    @Test public void neverDarkerThanTheMenuCanBeReadAt() {
        assertEquals(Backlight.MIN, Backlight.clamp(0));
        assertEquals(Backlight.MIN, Backlight.clamp(-1));
        assertEquals(55, Backlight.clamp(55));
        assertEquals(Backlight.MAX, Backlight.clamp(130));
    }

    @Test public void aTvWithoutTheSettingIsNotSupported() {
        assertEquals(-1, Backlight.parse(null));
        assertEquals(-1, Backlight.parse("auto"));
        assertEquals(100, Backlight.parse("100"));
    }
}
