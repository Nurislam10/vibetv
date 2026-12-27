/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.net.ConnectivityManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import io.github.jqssun.airplay.bridge.NativeBridge;
import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Receiver exists only while its built-in screen is in front. Never starts at boot or from Home. */
public final class AirPlayController {
    public interface Listener {
        void state(String message, boolean running);
        void pin(String value);
        void picture(boolean visible, float aspect);
        default void incomingVideo() {}
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<NsdManager.RegistrationListener> registrations = new ArrayList<>();
    private final MirrorDecoder video;
    private final AudioManager audio;
    private volatile long handle;
    private volatile boolean desired;
    private volatile boolean closed;
    private volatile float aspect = 16f / 9f;
    private WifiManager.MulticastLock multicast;
    private NsdManager nsd;
    private int acknowledged;
    private AudioFocusRequest focus;
    private final java.util.concurrent.atomic.AtomicBoolean videoSession = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean requirePin = false;
    private volatile Quality quality;
    /** What the running receiver announced; only the worker thread touches it. */
    private Quality announced;

    public static String receiverName(boolean requirePin) {
        return requirePin ? "314 TV PIN" : "314 TV";
    }

    public AirPlayController(Context context, MirrorDecoder video, Listener listener) {
        this.context = context.getApplicationContext();
        this.video = video;
        this.listener = listener;
        quality = Quality.load(this.context);
        audio = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        video.onFrame(() -> picture(true));
        video.onLost(this::frozen);
    }

    public void start() {
        start(false);
    }

    public Quality quality() { return quality; }
    /**
     * Remembers the picture to ask for. Senders read it only while connecting, so a running receiver is replaced,
     * which ends a session: the sender has to connect again.
     */
    public void quality(Quality value) {
        value.save(context);
        quality = value;
        if (desired) start(requirePin);
    }

    /** Changing authentication always replaces the complete listener and discovery records. */
    public void start(boolean pinRequired) {
        if (closed) return;
        desired = true;
        worker.execute(() -> {
            if (!desired) return;
            if (handle != 0) {
                if (requirePin == pinRequired && quality.equals(announced)) return;
                stopNative();
            }
            requirePin = pinRequired;
            state("AirPlay іске қосылуда…", false);
            try {
                ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
                if (connectivity == null || connectivity.getActiveNetwork() == null)
                    throw new IllegalStateException("Теледидарды Wi-Fi немесе Ethernet желісіне қосыңыз.");
                nsd = context.getSystemService(NsdManager.class);
                if (nsd == null) throw new IllegalStateException("Бұл YaOS нұсқасында желілік анықтау қолжетімсіз.");
                WifiManager wifi = context.getSystemService(WifiManager.class);
                if (wifi != null) {
                    multicast = wifi.createMulticastLock("neo-airplay-mdns");
                    multicast.setReferenceCounted(false);
                    multicast.acquire();
                }
                NativeBridge.nativeSetDefaultStreamValues(
                        property(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE),
                        property(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
                handle = NativeBridge.nativeInit(this, identity(pinRequired), receiverName(pinRequired),
                        new File(context.getFilesDir(), pinRequired ? "neo-airplay.pem" : "neo-airplay-open.pem")
                                .getAbsolutePath(), false, pinRequired);
                if (handle == 0) throw new IllegalStateException("AirPlay қабылдағышы іске қосылмады.");
                announced = quality;
                video.smooth(announced.smooth());
                // The sound waits as long as the picture does.
                NativeBridge.nativeServerAudioConfigure(handle, announced.smooth() ? MirrorDecoder.SMOOTH_MS : 0, 95, 0, false, false, true, true, false);
                NativeBridge.nativeSetH265Enabled(handle, true); // without HEVC, Macs and iPhones stay at 1080p
                NativeBridge.nativeSetCodecs(handle, true, true);
                NativeBridge.nativeSetHlsEnabled(handle, false);
                NativeBridge.nativeSetFeature(handle, 7, true);
                NativeBridge.nativeSetFeature(handle, 9, true);
                Log.i("NeoAirPlay", "Asking senders for " + announced.width() + "x" + announced.height()
                        + " at " + announced.fps() + (announced.smooth() ? ", smooth" : ""));
                NativeBridge.nativeSetDisplaySize(handle, announced.width(), announced.height(), announced.fps());
                NativeBridge.nativeSetPlist(handle, "maxFPS", announced.fps());
                NativeBridge.nativeSetPlist(handle, "overscanned", 0);
                NativeBridge.nativeSetLang(handle, "kk:ru:en");
                // A discovered port need not be 7000; avoid competing with a preinstalled cast receiver.
                int port = NativeBridge.nativeStart(handle, 7107);
                if (port <= 0) throw new IllegalStateException("AirPlay желілік портын ашу сәтсіз (7107).");
                if (!desired) { stopNative(); return; }
                acknowledged = 0;
                register(handle, NativeBridge.nativeGetRaopServiceName(handle), "_raop._tcp.", port,
                        NativeBridge.nativeGetRaopTxtRecords(handle));
                register(handle, NativeBridge.nativeGetServerName(handle), "_airplay._tcp.", port,
                        NativeBridge.nativeGetAirplayTxtRecords(handle));
            } catch (RuntimeException | LinkageError e) {
                Log.e("NeoAirPlay", "Receiver startup failed", e);
                desired = false;
                stopNative();
                String message = e.getMessage();
                state("AirPlay қатесі: " + (message == null ? e.getClass().getSimpleName() : message), false);
            }
        });
    }

    private int property(String key) {
        try { return Integer.parseInt(audio.getProperty(key)); }
        catch (RuntimeException e) { return 0; }
    }

    /** A stable private random identity, not the TV's MAC address or Android identifier. */
    private byte[] identity(boolean pinRequired) {
        SharedPreferences prefs = context.getSharedPreferences("neo_airplay", Context.MODE_PRIVATE);
        // Separate identities prevent senders reusing a rejected PIN pairing in open mode.
        String key = pinRequired ? "identity" : "identity_open";
        String value = prefs.getString(key, null);
        byte[] address = new byte[6];
        if (value == null || !value.matches("[0-9a-f]{12}")) {
            new SecureRandom().nextBytes(address);
            address[0] = (byte) ((address[0] | 2) & 0xfe);
            StringBuilder hex = new StringBuilder();
            for (byte b : address) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            prefs.edit().putString(key, hex.toString()).apply();
        } else {
            for (int i = 0; i < 6; i++) address[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return address;
    }

    private void register(long instance, String name, String type, int port, Map<String, String> txt) {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(name);
        info.setServiceType(type);
        info.setPort(port);
        if (txt != null) txt.forEach(info::setAttribute);
        NsdManager.RegistrationListener registration = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo registered) {
                dispatch(() -> {
                    if (handle == instance && desired && ++acknowledged == 2)
                        state("Дайын · «Повтор экрана» → " + receiverName(requirePin) + " таңдаңыз.", true);
                });
            }
            @Override public void onRegistrationFailed(NsdServiceInfo failed, int code) {
                dispatch(() -> {
                    if (handle != instance) return;
                    desired = false;
                    stopNative();
                    state("Желіде жариялау сәтсіз (" + code + "). AirPlay-ді қайта қосыңыз.", false);
                });
            }
            @Override public void onServiceUnregistered(NsdServiceInfo ignored) {}
            @Override public void onUnregistrationFailed(NsdServiceInfo ignored, int code) {}
        };
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
        registrations.add(registration);
    }

    public void stop() {
        desired = false;
        dispatch(() -> {
            stopNative();
            state("AirPlay өшірулі", false);
        });
    }

    /**
     * Never disconnect an open viewer: a still picture during a presentation beats a dropped one. With the viewer
     * closed there is no picture to keep, and Home's way back would lead to a black screen, so end the sharing.
     * Seen when another app's film takes the TV's video decoder.
     */
    private void frozen() {
        if (!desired || closed) return;
        if (video.away()) {
            Log.w("NeoAirPlay", "Mirror lost its key frame with no viewer: ending the session");
            dispatch(() -> {
                if (!desired || !video.away()) return;
                stopNative();
                start(requirePin);
            });
            return;
        }
        Log.w("NeoAirPlay", "Mirror lost its key frame: picture is frozen until the sender reconnects");
        main.post(() -> android.widget.Toast.makeText(context,
                "Сурет жаңармай тұр. Телефоннан экранды қайта қосыңыз.", android.widget.Toast.LENGTH_LONG).show());
    }

    private void stopNative() {
        videoSession.set(false);
        // Do not hold a Java monitor while nativeStop waits for native callback threads.
        long current = handle;
        handle = 0;
        for (NsdManager.RegistrationListener registration : registrations) {
            try { nsd.unregisterService(registration); } catch (RuntimeException ignored) {}
        }
        registrations.clear();
        if (current != 0) {
            try { NativeBridge.nativeStop(current); }
            finally { NativeBridge.nativeDestroy(current); }
        }
        video.reset();
        if (focus != null) {
            audio.abandonAudioFocusRequest(focus);
            focus = null;
        }
        if (multicast != null) {
            if (multicast.isHeld()) multicast.release();
            multicast = null;
        }
        picture(false);
        main.post(() -> listener.pin(""));
    }

    public void close() {
        closed = true;
        desired = false;
        dispatch(() -> {
            stopNative();
            video.close();
            worker.shutdown();
        });
    }

    private void dispatch(Runnable task) {
        try { worker.execute(task); }
        catch (java.util.concurrent.RejectedExecutionException finished) {
            if (!closed) throw finished;
        }
    }

    private void state(String message, boolean running) {
        main.post(() -> listener.state(message, running));
    }
    private void picture(boolean visible) {
        main.post(() -> listener.picture(visible, aspect));
    }

    // JNI callback contract from android-airplay-server v0.0.33. Called on native pthreads.
    public void onVideoData(byte[] data, long time, boolean h265) {
        if (desired) {
            if (videoSession.compareAndSet(false, true)) {
                main.post(listener::incomingVideo);
            }
            video.speed().received(data.length);
            video.feed(data, time, h265);
        }
    }
    public void onAudioFormat(int ct, int spf, boolean screen) {
        long current = handle;
        if (current != 0 && desired) {
            // Idle discovery must not take audio focus away from other TV apps.
            if (focus == null) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                        .setOnAudioFocusChangeListener(change -> {
                            long active = handle;
                            if (change < 0 && active != 0) NativeBridge.nativeServerAudioStop(active);
                        }, main).build();
                audio.requestAudioFocus(focus);
            }
            boolean started = NativeBridge.nativeServerAudioStart(current);
            NativeBridge.nativeServerAudioFormat(current, ct, spf);
            main.post(() -> listener.pin(""));
            if (!started) state("Дыбыс құрылғысын ашу сәтсіз. Қайта қосылып көріңіз.", true);
        }
    }
    public void onVideoSize(float srcW, float srcH, float w, float h) {
        if (w > 0 && h > 0 && w <= 4096 && h <= 4096) {
            aspect = w / h;
            video.resolution(Math.round(w), Math.round(h));
            main.post(() -> listener.pin(""));
        }
    }
    public void onVolumeChange(float db) {
        // Keep the owner's TV volume; the remote controls it normally.
    }
    public float onClientVolume() {
        int maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        return current == 0 || maximum == 0 ? -144 : -30f + 30f * current / maximum;
    }
    public void onAudioTeardown() {
        long current = handle;
        if (current != 0) NativeBridge.nativeServerAudioStop(current);
        if (focus != null) { audio.abandonAudioFocusRequest(focus); focus = null; }
    }
    public void onConnectionInit() {}
    public void onConnectionDestroy() {}
    public void onConnectionReset(int reason) { sessionEnded(); }
    /**
     * Must return at once. When the sender leaves, the library's video thread calls this and then uses its session once
     * more, while another thread frees that session without waiting for it. Releasing the codec here gave it the time to:
     * the receiver crashed in logger_log on 2026-12-28.
     */
    private void sessionEnded() {
        videoSession.set(false);
        video.end();
        dispatch(video::finishEnd);
        picture(false);
    }
    public void onDisplayPin(String value) {
        main.post(() -> { if (requirePin && desired) listener.pin(value); });
    }
    public void onMetadata(byte[] data) {}
    public void onCoverArt(byte[] data) {}
    public void onProgress(long start, long current, long end) {}
    public void onDacpId(String id, String remote) {}
    public void onMirrorRunning(boolean running) {
        if (running && desired && videoSession.compareAndSet(false, true))
            main.post(listener::incomingVideo);
        if (!running) sessionEnded();
    }
    // Direct HLS/video URL mode is not advertised: this build implements screen mirroring + audio.
    public void onVideoPlay(String url, float position) {}
    public void onVideoScrub(float position) {}
    public void onVideoRate(float rate) {}
    public void onVideoStop() {}
    public void onVideoSessionPoll() {}
    public void onLog(String message) { Log.d("NeoAirPlay", message); }
}
