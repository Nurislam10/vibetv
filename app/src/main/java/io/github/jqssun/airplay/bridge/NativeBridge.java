/* SPDX-License-Identifier: GPL-3.0-or-later
 * Java binding for android-airplay-server v0.0.33 by jqssun.
 * Method names and signatures match the unmodified upstream JNI library.
 */
package io.github.jqssun.airplay.bridge;

import java.util.Map;

public final class NativeBridge {
    static { System.loadLibrary("airplay_native"); }
    private NativeBridge() {}
    public static native long nativeInit(Object callback, byte[] address, String name,
            String keyFile, boolean nohold, boolean requirePin);
    public static native int nativeStart(long handle, int port);
    public static native void nativeStop(long handle);
    public static native void nativeDestroy(long handle);
    public static native void nativeSetDisplaySize(long handle, int w, int h, int fps);
    public static native void nativeSetPlist(long handle, String key, int value);
    public static native void nativeSetH265Enabled(long handle, boolean enabled);
    public static native void nativeSetCodecs(long handle, boolean alac, boolean aac);
    public static native void nativeSetHlsEnabled(long handle, boolean enabled);
    public static native void nativeSetLang(long handle, String language);
    public static native void nativeSetFeature(long handle, int bit, boolean enabled);
    public static native Map<String, String> nativeGetRaopTxtRecords(long handle);
    public static native Map<String, String> nativeGetAirplayTxtRecords(long handle);
    public static native String nativeGetRaopServiceName(long handle);
    public static native String nativeGetServerName(long handle);
    public static native void nativeSetDefaultStreamValues(int sampleRate, int framesPerBurst);
    public static native boolean nativeServerAudioConfigure(long handle, int cushionMs,
            int percentile, int bufferFrames, boolean softwareAlac, boolean softwareAac,
            boolean realtime, boolean lowLatency, boolean benchmarkLog);
    public static native boolean nativeServerAudioStart(long handle);
    public static native void nativeServerAudioStop(long handle);
    public static native void nativeServerAudioFormat(long handle, int ct, int spf);
}
