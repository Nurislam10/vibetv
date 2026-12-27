package com.gathin.tvhome.airplay;

import org.junit.Test;
import static org.junit.Assert.*;

public final class StreamSpeedTest {
    private static void second(StreamSpeed s, int pictures, int drawn, int size) {
        for (int i = 0; i < pictures; i++) s.received(size);
        for (int i = 0; i < drawn; i++) s.drawn();
    }
    @Test public void measuresRateAndFrames() {
        StreamSpeed s = new StreamSpeed();
        s.tick(1000);
        second(s, 60, 60, 50_000); // 3 MB in a second
        s.tick(2000);
        assertEquals(24f, s.mbps(), 0.01f);
        assertEquals("24,0 Мбит/с · 60 кадр/с · 3840×2160 HEVC", s.line(3840, 2160, true));
    }
    @Test public void saysWhenThePictureIsStill() {
        StreamSpeed s = new StreamSpeed();
        s.tick(1000);
        second(s, 1, 1, 25_000);
        s.tick(2000);
        assertEquals("0,2 Мбит/с · сурет қозғалмай тұр · 1920×1080 H.264", s.line(1920, 1080, false));
    }
    @Test public void showsPicturesTheTvLeftOut() {
        StreamSpeed s = new StreamSpeed();
        s.tick(1000);
        second(s, 60, 40, 1000);
        s.tick(2000);
        assertTrue(s.line(1920, 1080, true).contains("40/60 кадр/с"));
    }
    @Test public void keepsThePeakButNotAcrossSessions() {
        StreamSpeed s = new StreamSpeed();
        s.tick(1000);
        second(s, 60, 60, 50_000);
        s.tick(2000);
        s.tick(3000);
        assertEquals(0f, s.mbps(), 0f);
        assertEquals(24f, s.peak(), 0.01f);
        s.reset();
        assertEquals(0f, s.peak(), 0f);
    }
    @Test public void aViewerOpenedLaterDoesNotAverageThePause() {
        StreamSpeed s = new StreamSpeed();
        s.tick(1000);
        second(s, 6000, 0, 50_000);
        s.tick(101_000);
        assertEquals(0f, s.mbps(), 0f);
        assertEquals("1920×1080 HEVC", s.line(1920, 1080, true));
        second(s, 30, 30, 50_000);
        s.tick(102_000);
        assertEquals(12f, s.mbps(), 0.01f);
    }
}
