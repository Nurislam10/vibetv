/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps the TV's sound on its Bluetooth speaker. Android connects a paired speaker once, when Bluetooth comes on
 * (every wake of this TV), and never again: a speaker that lost power stays silent until the TV is switched off
 * and on. This remembers each speaker that was connected and connects it again while it stays paired.
 * Unpairing it in the TV's settings ends that. Main thread only.
 *
 * Android also tells players to pause when the speaker goes, though the sound moves to the TV's own speakers. So
 * what paused at that moment is told to play on.
 */
@SuppressLint("MissingPermission") // BLUETOOTH and BLUETOOTH_ADMIN are granted at install up to Android 11.
final class SpeakerReconnect {
    private static final String TAG = "NeoSpeaker";
    private static final String KNOWN = "speakers";
    /** The TV needed 1.2 s to move its sound to its own speakers. */
    static final long RESUME_DELAY_MS = 2_500;
    /** How long before the loss was reported a pause may have come and still be caused by it. */
    private static final long PAUSE_LEAD_MS = 1_500;
    private final Context context;
    private final Handler main;
    private final SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private BluetoothA2dp a2dp;
    private int attempts;
    private boolean started;

    private AudioManager audio;
    private boolean playing;
    private long stoppedAt;
    private long lostAt;

    private final Runnable tick = this::tick;
    private final Runnable resume = this::resume;
    private final AudioManager.AudioPlaybackCallback players = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> active) {
            boolean now = media(active);
            if (playing && !now) stoppedAt = SystemClock.elapsedRealtime();
            playing = now;
        }
    };
    private final BluetoothProfile.ServiceListener proxy = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile service) {
            if (!started) { adapter.closeProfileProxy(BluetoothProfile.A2DP, service); return; }
            a2dp = (BluetoothA2dp) service;
            for (BluetoothDevice device : a2dp.getConnectedDevices()) remember(device);
            watch();
        }
        @Override public void onServiceDisconnected(int profile) { a2dp = null; }
    };
    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            String action = String.valueOf(intent.getAction());
            switch (action) {
                case BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED:
                    int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                    int before = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);
                    if (state == BluetoothProfile.STATE_CONNECTED && device != null) {
                        Log.i(TAG, "Speaker connected");
                        remember(device);
                        main.removeCallbacks(tick);
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED && lost(before)) {
                        Log.i(TAG, "Speaker lost");
                        lostAt = SystemClock.elapsedRealtime();
                        main.removeCallbacks(resume);
                        main.postDelayed(resume, RESUME_DELAY_MS);
                        watch();
                    }
                    break;
                case BluetoothDevice.ACTION_BOND_STATE_CHANGED:
                    if (device != null && intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                            == BluetoothDevice.BOND_NONE) forget(device);
                    break;
                default: // Bluetooth or the screen came on
                    watch();
            }
        }
    };

    SpeakerReconnect(Context context, Handler main) {
        this.context = context;
        this.main = main;
        prefs = context.getSharedPreferences("bluetooth_speaker", Context.MODE_PRIVATE);
    }

    void start() {
        // From Android 12 on, connecting an audio device takes a permission only system apps get.
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.R) return;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) return;
        started = true;
        IntentFilter filter = new IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(events, filter);
        audio = context.getSystemService(AudioManager.class);
        if (audio != null) {
            playing = media(audio.getActivePlaybackConfigurations());
            audio.registerAudioPlaybackCallback(players, main);
        }
        adapter.getProfileProxy(context, proxy, BluetoothProfile.A2DP);
    }

    void stop() {
        if (!started) return;
        started = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(resume);
        context.unregisterReceiver(events);
        if (audio != null) audio.unregisterAudioPlaybackCallback(players);
        if (a2dp != null) adapter.closeProfileProxy(BluetoothProfile.A2DP, a2dp);
        a2dp = null;
    }

    /** Starts over with quick tries. The first one waits, so Android's own connect after a wake goes first. */
    private void watch() {
        attempts = 0;
        main.removeCallbacks(tick);
        main.postDelayed(tick, delayMs(0));
    }

    private void tick() {
        // Each of these comes back through an event: the proxy, Bluetooth on, or the screen on.
        if (!started || a2dp == null || !adapter.isEnabled()) return;
        PowerManager power = context.getSystemService(PowerManager.class);
        if (power != null && !power.isInteractive()) return;
        // Something plays already, perhaps headphones someone chose. Losing it starts the watch again.
        if (!a2dp.getConnectedDevices().isEmpty()) return;
        List<BluetoothDevice> speakers = pairedSpeakers();
        if (speakers.isEmpty()) return;
        boolean connecting = false;
        for (BluetoothDevice speaker : speakers)
            connecting |= a2dp.getConnectionState(speaker) != BluetoothProfile.STATE_DISCONNECTED;
        if (!connecting) connect(speakers.get(attempts % speakers.size()));
        attempts++;
        main.postDelayed(tick, delayMs(attempts));
    }

    private void resume() {
        // Switching the TV off takes Bluetooth down too; nothing may start playing then.
        PowerManager power = context.getSystemService(PowerManager.class);
        if (!started || audio == null || power == null || !power.isInteractive()) return;
        if (!pausedByLoss(playing, stoppedAt, lostAt)) return;
        Log.i(TAG, "Resuming what the lost speaker paused");
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY));
    }

    /** Hidden from the SDK, open to apps on Android 11: this TV's Bluetooth asks only for BLUETOOTH_ADMIN. */
    @SuppressLint("DiscouragedPrivateApi")
    private void connect(BluetoothDevice speaker) {
        try {
            Object accepted = BluetoothA2dp.class.getMethod("connect", BluetoothDevice.class).invoke(a2dp, speaker);
            Log.i(TAG, "Reconnect try " + (attempts + 1) + ": " + accepted);
        } catch (ReflectiveOperationException | RuntimeException refused) {
            Log.w(TAG, "Reconnect refused", refused.getCause() == null ? refused : refused.getCause());
        }
    }

    private List<BluetoothDevice> pairedSpeakers() {
        Set<String> known = prefs.getStringSet(KNOWN, java.util.Collections.emptySet());
        List<BluetoothDevice> found = new ArrayList<>();
        Set<BluetoothDevice> paired = adapter.getBondedDevices();
        if (paired != null) for (BluetoothDevice device : paired) if (known.contains(device.getAddress())) found.add(device);
        return found;
    }

    private void remember(BluetoothDevice device) {
        BluetoothClass type = device.getBluetoothClass();
        if (type != null && personal(type.getDeviceClass())) return;
        Set<String> known = new LinkedHashSet<>(prefs.getStringSet(KNOWN, java.util.Collections.emptySet()));
        if (known.add(device.getAddress())) prefs.edit().putStringSet(KNOWN, known).apply();
    }

    private void forget(BluetoothDevice device) {
        Set<String> known = new LinkedHashSet<>(prefs.getStringSet(KNOWN, java.util.Collections.emptySet()));
        if (known.remove(device.getAddress())) prefs.edit().putStringSet(KNOWN, known).apply();
    }

    /** Only active players are listed. Clicks and voice prompts have other usages. */
    private static boolean media(List<AudioPlaybackConfiguration> active) {
        for (AudioPlaybackConfiguration player : active)
            if (player.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) return true;
        return false;
    }

    /**
     * True when sound stopped around the loss and nothing plays now. A film paused earlier stays paused, and while
     * something plays on (AirPlay does not pause) no other app is woken.
     */
    static boolean pausedByLoss(boolean playing, long stoppedAt, long lostAt) {
        return !playing && stoppedAt != 0 && stoppedAt >= lostAt - PAUSE_LEAD_MS;
    }

    /** A failed try also ends in "disconnected"; only a link that was up counts, or the waits would never grow. */
    static boolean lost(int before) {
        return before == BluetoothProfile.STATE_CONNECTED || before == BluetoothProfile.STATE_DISCONNECTING;
    }

    /** Headphones are often used with a phone too, so the TV must not pull them back. */
    static boolean personal(int deviceClass) {
        return deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES
                || deviceClass == BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET
                || deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
    }

    /** Every 10 s for 2 minutes, every 30 s up to 10 minutes, then every 2 minutes: each try takes radio time from Wi-Fi. */
    static long delayMs(int attempts) {
        return attempts < 12 ? 10_000 : attempts < 28 ? 30_000 : 120_000;
    }
}
