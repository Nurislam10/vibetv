package com.gathin.tvhome.airplay;

import org.junit.Test;
import static org.junit.Assert.*;

public final class MiracastStateTest {
    @Test public void errorsStaySwitchedOnSoOkCanStopThem() {
        assertTrue(MiracastState.on("ERROR:RTSP"));
        assertTrue(MiracastState.on("READY"));
        assertFalse(MiracastState.on("OFF"));
        assertFalse(MiracastState.on("UNAVAILABLE"));
    }
    @Test public void aSessionIsNeverIdle() {
        assertFalse(MiracastState.idle("PLAYING"));
        assertFalse(MiracastState.idle("CONNECTING"));
        assertTrue(MiracastState.idle("READY"));
    }
    @Test public void readyHintNamesTheTv() {
        assertTrue(MiracastState.hint("READY", "314 TV").contains("314 TV"));
    }
}
