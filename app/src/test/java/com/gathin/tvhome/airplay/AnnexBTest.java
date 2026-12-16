package com.gathin.tvhome.airplay;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AnnexBTest {
    @Test public void acceptsBothStartCodeLengths() {
        assertTrue(AnnexB.startsDecoder(AnnexB.types(new byte[]{0, 0, 1, 0x67, 4}, false), false));
        assertTrue(AnnexB.startsDecoder(AnnexB.types(new byte[]{0, 0, 0, 1, 0x65, 4}, false), false));
    }
    @Test public void interFramesCannotStartADecoder() {
        assertFalse(AnnexB.startsDecoder(AnnexB.types(new byte[]{0, 0, 1, 0x41, 4}, false), false));
        assertFalse(AnnexB.startsDecoder(AnnexB.types(new byte[]{0, 0, 0, 1}, false), false));
    }
    @Test public void keyframeAndParameterSetsTogetherAreNotConfigOnly() {
        byte[] combined = {0, 0, 0, 1, 0x67, 4, 0, 0, 1, 0x68, 5, 0, 0, 0, 1, 0x65, 6};
        assertTrue(AnnexB.startsDecoder(AnnexB.types(combined, false), false));
        assertFalse(AnnexB.configOnly(AnnexB.types(combined, false), false));
    }
    @Test public void standaloneParameterSetsHaveCodecConfigFlag() {
        assertTrue(AnnexB.configOnly(AnnexB.types(new byte[]{0, 0, 1, 0x67, 4, 0, 0, 1, 0x68, 5}, false), false));
    }

    @Test public void hevcParametersAndKeyFrames() {
        byte[] config = {0, 0, 0, 1, 0x40, 1, 9, 0, 0, 0, 1, 0x42, 1, 9, 0, 0, 1, 0x44, 1};
        byte[] idr = {0, 0, 0, 1, 0x26, 1, 9, 9};
        byte[] picture = {0, 0, 0, 1, 0x02, 1, 9, 9};
        assertTrue(AnnexB.configOnly(AnnexB.types(config, true), true));
        assertTrue(AnnexB.startsDecoder(AnnexB.types(config, true), true));
        assertTrue(AnnexB.key(AnnexB.types(idr, true), true));
        assertFalse(AnnexB.configOnly(AnnexB.types(idr, true), true));
        assertFalse(AnnexB.startsDecoder(AnnexB.types(picture, true), true));
    }
    @Test public void startCodeFoundAtEveryOffset() {
        for (int pad = 0; pad < 9; pad++) for (int fill : new int[]{0, 1, 2, -1}) {
            byte[] b = new byte[pad + 5];
            java.util.Arrays.fill(b, 0, pad, (byte) fill);
            b[pad + 2] = 1; b[pad + 3] = 0x65;
            assertTrue("pad " + pad + " fill " + fill, AnnexB.key(AnnexB.types(b, false), false));
        }
    }
}
