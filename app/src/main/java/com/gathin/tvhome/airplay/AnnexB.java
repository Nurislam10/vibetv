/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

/** H.264/H.265 access-unit parsing; AirPlay supplies Annex B start codes. */
final class AnnexB {
    private AnnexB() {}
    private static final long AVC_PARAMS = 1L << 7 | 1L << 8;
    private static final long HEVC_PARAMS = 1L << 32 | 1L << 33 | 1L << 34;
    private static final long HEVC_KEY = 0x3FL << 16; // BLA, IDR and CRA: types 16-21
    private static final long HEVC_PICTURE = 0xFFFFFFFFL; // types 0-31

    /** Bit n is set when the packet holds a NAL unit of type n. */
    static long types(byte[] b, boolean h265) {
        long found = 0;
        for (int i = 0; i + 3 < b.length; i++) {
            if (b[i + 2] > 1 || b[i + 2] < 0) { i += 2; continue; } // no start code can begin at i..i+2
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) {
                found |= 1L << (h265 ? (b[i + 3] >> 1) & 63 : b[i + 3] & 31);
                i += 2;
            }
        }
        return found;
    }
    static boolean key(long t, boolean h265) { return (t & (h265 ? HEVC_KEY : 1L << 5)) != 0; }
    static boolean sps(long t, boolean h265) { return (t & (h265 ? 1L << 32 | 1L << 33 : 1L << 7)) != 0; }
    static boolean startsDecoder(long t, boolean h265) { return key(t, h265) || sps(t, h265); }
    static boolean configOnly(long t, boolean h265) {
        return h265 ? (t & HEVC_PARAMS) != 0 && (t & HEVC_PICTURE) == 0
                : (t & AVC_PARAMS) != 0 && (t & (1L << 1 | 1L << 5)) == 0;
    }
}
