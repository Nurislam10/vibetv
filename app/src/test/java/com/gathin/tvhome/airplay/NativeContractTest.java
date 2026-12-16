package com.gathin.tvhome.airplay;

import org.junit.Test;
import java.lang.reflect.Method;
import static org.junit.Assert.*;

/** Prevent JNI GetMethodID failures: a missing callback can abort the native receiver process. */
public final class NativeContractTest {
    private void callback(String name, Class<?> result, Class<?>... arguments) throws Exception {
        Method method = AirPlayController.class.getMethod(name, arguments);
        assertEquals(name, result, method.getReturnType());
    }
    @Test public void everyNativeCallbackHasTheRequiredSignature() throws Exception {
        callback("onVideoData", void.class, byte[].class, long.class, boolean.class);
        callback("onAudioFormat", void.class, int.class, int.class, boolean.class);
        callback("onVideoSize", void.class, float.class, float.class, float.class, float.class);
        callback("onVolumeChange", void.class, float.class);
        callback("onClientVolume", float.class);
        callback("onAudioTeardown", void.class);
        callback("onConnectionInit", void.class);
        callback("onConnectionDestroy", void.class);
        callback("onConnectionReset", void.class, int.class);
        callback("onDisplayPin", void.class, String.class);
        callback("onMetadata", void.class, byte[].class);
        callback("onCoverArt", void.class, byte[].class);
        callback("onProgress", void.class, long.class, long.class, long.class);
        callback("onDacpId", void.class, String.class, String.class);
        callback("onMirrorRunning", void.class, boolean.class);
        callback("onVideoPlay", void.class, String.class, float.class);
        callback("onVideoScrub", void.class, float.class);
        callback("onVideoRate", void.class, float.class);
        callback("onVideoStop", void.class);
        callback("onVideoSessionPoll", void.class);
        callback("onLog", void.class, String.class);
    }
}
