/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import com.gathin.tvhome.R;

/** Owns the receiver independently of the popup. Both run in the APK's :airplay process. */
public final class AirPlayService extends Service implements AirPlayController.Listener {
    public static final String STATUS = "com.gathin.tvhome.airplay.STATUS";
    public static final String REQUEST_STATUS = "com.gathin.tvhome.airplay.REQUEST_STATUS";
    private final android.content.BroadcastReceiver statusRequests = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { publishStatus(); }
    };
    private static final String CHANNEL = "neo_airplay_receiver";
    private static final int NOTICE = 7107;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IBinder binder = new LocalBinder();
    private AirPlayController controller;
    private SpeakerReconnect speaker;
    private MirrorDecoder decoder;
    private AirPlayController.Listener screen;
    private boolean enabled;
    private boolean ready;
    private float aspect = 16f / 9f;
    private String message = "Запуск…";
    private ConnectivityManager connectivity;
    private final java.util.concurrent.ExecutorService miracastIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService helperIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    private int helperTries;
    private boolean miracastShowing;
    private boolean destroyed;
    private String miracastState = "UNAVAILABLE";
    private long miracastIdleSince;
    private boolean mirroring;
    public String miracastState() { return miracastState; }
    /** The popup's own command just returned this; do not show an older poll result over it. */
    public void miracastState(String state) { miracastState = state; }
    /** A sender is sharing its screen, whether or not the viewer is open. */
    public boolean mirroring() { return mirroring; }
    public float aspect() { return aspect; }
    private final Runnable miracastPoll = new Runnable() {
        @Override public void run() {
            miracastIo.execute(() -> {
                String state = com.gathin.tvhome.miracast.MiracastClient.command("STATUS");
                long now = android.os.SystemClock.elapsedRealtime();
                if (!MiracastState.idle(state)) miracastIdleSince = 0;
                else if (miracastIdleSince == 0) miracastIdleSince = now;
                else if (now - miracastIdleSince > MiracastState.IDLE_LIMIT_MS) {
                    miracastIdleSince = 0;
                    Log.i("NeoMiracast", "Nobody connected: switching reception off");
                    state = com.gathin.tvhome.miracast.MiracastClient.command("STOP");
                }
                final String current = state;
                main.post(() -> {
                    if (destroyed) return;
                    miracastState = current;
                    if (screen != null) screen.state(message, ready);
                    boolean playing = current.equals("PLAYING");
                    if (playing && !miracastShowing && Settings.canDrawOverlays(AirPlayService.this)) {
                        try {
                            startActivity(new Intent(AirPlayService.this, com.gathin.tvhome.miracast.MiracastActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                        } catch (RuntimeException error) { Log.w("NeoMiracast", "Cannot open video", error); }
                    }
                    if (miracastShowing != playing) {
                        miracastShowing = playing;
                        publishStatus();
                    }
                    main.postDelayed(this, 1000);
                });
            });
        }
    };
    /**
     * After a power loss nothing runs the Miracast helper. Start it through the TV's own ADB: a few tries while
     * adbd comes up, and none after the TV said no, so a declined prompt does not come back at every boot.
     * Reception itself stays off until someone switches Android / Windows on (it costs Wi-Fi speed).
     */
    private final Runnable helperStart = new Runnable() {
        @Override public void run() {
            helperIo.execute(() -> {
                com.gathin.tvhome.miracast.HelperStarter.Outcome outcome =
                        com.gathin.tvhome.miracast.HelperStarter.ensureRunning(AirPlayService.this, 90_000);
                Log.i("NeoMiracast", "Helper at service start: " + outcome);
                main.post(() -> {
                    if (!destroyed && outcome != com.gathin.tvhome.miracast.HelperStarter.Outcome.RUNNING
                            && outcome != com.gathin.tvhome.miracast.HelperStarter.Outcome.NOT_ALLOWED
                            && ++helperTries < 6) main.postDelayed(this, 20_000);
                });
            });
        }
    };
    private final Runnable helperKeepAlive = new Runnable() {
        @Override public void run() {
            helperIo.execute(() -> com.gathin.tvhome.miracast.HelperStarter.keepAlive(AirPlayService.this));
            main.postDelayed(this, 24 * 60 * 60_000L);
        }
    };
    private final Runnable retry = new Runnable() {
        @Override public void run() {
            if (enabled && !ready) controller.start(false);
            main.postDelayed(this, 15000);
        }
    };
    private final ConnectivityManager.NetworkCallback networks = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { main.postDelayed(() -> {
            if (enabled && !ready) controller.start(false);
        }, 1500); }
    };

    public static void ensureStarted(Context context) {
        try { context.startForegroundService(new Intent(context, AirPlayService.class)); }
        catch (RuntimeException unavailable) { Log.w("NeoAirPlay", "Cannot start receiver service", unavailable); }
    }
    public final class LocalBinder extends Binder {
        public AirPlayService service() { return AirPlayService.this; }
    }
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Pre-33 branch; newer devices use NOT_EXPORTED.
    @Override public void onCreate() {
        super.onCreate();
        enabled = getSharedPreferences("airplay_background", MODE_PRIVATE).getBoolean("enabled", true);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "AirPlay", NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTICE, notification());
        decoder = new MirrorDecoder();
        controller = new AirPlayController(this, decoder, this);
        android.content.IntentFilter filter = new android.content.IntentFilter(REQUEST_STATUS);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            registerReceiver(statusRequests, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(statusRequests, filter);
        com.gathin.tvhome.EdgeLight light = com.gathin.tvhome.EdgeLight.get(this);
        light.listen(this::publishStatus);
        light.apply(); // back on after a restart, if it was on
        speaker = new SpeakerReconnect(this, main);
        speaker.start();
        connectivity = getSystemService(ConnectivityManager.class);
        try { if (connectivity != null) connectivity.registerDefaultNetworkCallback(networks); }
        catch (RuntimeException unavailable) { Log.w("NeoAirPlay", "Network callback unavailable", unavailable); }
        main.postDelayed(retry, 15000);
        main.post(miracastPoll);
        main.postDelayed(helperStart, 8000);
        main.postDelayed(helperKeepAlive, 24 * 60 * 60_000L);
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (enabled) controller.start(false);
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return binder; }
    public MirrorDecoder decoder() { return decoder; }
    public boolean enabled() { return enabled; }
    public Quality quality() { return controller.quality(); }
    /** Ends a running session, because a sender reads the size only while connecting. */
    public void quality(Quality value) {
        boolean shared = mirroring;
        controller.quality(value);
        android.widget.Toast.makeText(this, "AirPlay сапасы: " + value
                + (shared ? ". Құрылғыдан «" + AirPlayController.receiverName(false) + "»-ні қайта таңдаңыз." : ""),
                android.widget.Toast.LENGTH_LONG).show();
    }
    public void attach(AirPlayController.Listener listener) {
        screen = listener;
        listener.state(message, ready);
        // Wait for a real frame/session event. A synthetic disconnect here would close
        // an incoming viewer before its first frame arrives.
    }
    public void detach(AirPlayController.Listener listener) { if (screen == listener) screen = null; }
    public void setEnabled(boolean value) {
        enabled = value;
        if (!value) { ready = false; mirroring = false; }
        publishStatus();
        getSharedPreferences("airplay_background", MODE_PRIVATE).edit().putBoolean("enabled", value).apply();
        if (value) controller.start(false); else controller.stop();
        updateNotification();
    }
    private Notification notification() {
        Intent open = new Intent(this, AirPlayPopupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_wifi)
                .setContentTitle(AirPlayController.receiverName(false))
                .setContentText(enabled ? (ready ? "Без пароля · готов к подключению" : "Запуск AirPlay…")
                        : "AirPlay выключен")
                .setContentIntent(pending).setOngoing(true).setShowWhen(false).build();
    }
    private void updateNotification() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        getSystemService(NotificationManager.class).notify(NOTICE, notification());
    }
    @Override public void state(String text, boolean running) {
        message = text;
        ready = running;
        publishStatus();
        updateNotification();
        if (screen != null) screen.state(text, running);
    }
    @Override public void pin(String ignored) {}
    private void publishStatus() {
        sendBroadcast(new Intent(STATUS).setPackage(getPackageName()).putExtra("ready", enabled && ready)
                .putExtra("airplay_screen", mirroring).putExtra("miracast_screen", miracastShowing)
                .putExtra("light", com.gathin.tvhome.EdgeLight.get(this).insetPart()));
    }
    @Override public void picture(boolean visible, float ratio) {
        aspect = ratio;
        mirroring(visible);
        if (screen != null) screen.picture(visible, ratio);
    }
    private void mirroring(boolean value) {
        if (mirroring == value) return;
        mirroring = value;
        publishStatus();
    }
    @Override public void incomingVideo() {
        if (!enabled) return;
        mirroring(true); // before the viewer opens: it closes itself when nobody is sharing
        if (screen != null) { screen.incomingVideo(); return; }
        Log.i("NeoAirPlay", "Incoming mirror: opening viewer before video frames");
        if (!Settings.canDrawOverlays(this)) {
            // Android restricts background activity launches without this user-granted permission.
            updateNotification();
            return;
        }
        try { startActivity(new Intent(this, AirPlayPopupActivity.class).putExtra("show_video", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
        catch (RuntimeException unavailable) { Log.w("NeoAirPlay", "Cannot open incoming video", unavailable); }
    }
    @Override public void onDestroy() {
        destroyed = true;
        ready = false;
        publishStatus();
        unregisterReceiver(statusRequests);
        com.gathin.tvhome.EdgeLight.get(this).listen(() -> {});
        speaker.stop();
        main.removeCallbacksAndMessages(null);
        miracastIo.shutdownNow();
        helperIo.shutdownNow();
        try { if (connectivity != null) connectivity.unregisterNetworkCallback(networks); }
        catch (RuntimeException ignored) {}
        screen = null;
        controller.close();
        super.onDestroy();
    }
}
