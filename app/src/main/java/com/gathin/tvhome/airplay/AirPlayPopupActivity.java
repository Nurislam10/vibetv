/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.gathin.tvhome.R;

/** Compact receiver controls over Home; video fills the screen only after a sender connects. */
public final class AirPlayPopupActivity extends Activity
        implements AirPlayController.Listener, SurfaceHolder.Callback {
    private FrameLayout root;
    private View panel;
    private SurfaceView video; // own hardware layer: a TextureView would be limited to the 1080p UI
    private Surface output;
    private MirrorDecoder decoder;
    private AirPlayService service;
    private boolean bound;
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((AirPlayService.LocalBinder) binder).service();
            decoder = service.decoder();
            if (output != null) decoder.surface(output);
            if (resumed) decoder.visible(true);
            if (resumed) attach();
        }
        @Override public void onServiceDisconnected(ComponentName name) { service = null; decoder = null; }
    };
    private TextView airplayHint;
    private SwitchView airplaySwitch;
    private View miracastRow;
    private TextView miracastHint;
    private SwitchView miracastSwitch;
    private long confirmOffUntil;
    private boolean miracastBusy;
    private boolean resumed;
    private boolean listening;
    private String message = "Қосылуда…";
    private boolean mirroring;
    private boolean videoRequested;
    private boolean menuAnimationPending;
    private float aspect = 16f / 9f;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        videoRequested = getIntent().getBooleanExtra("show_video", false);
        menuAnimationPending = !videoRequested;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(v -> { if (!mirroring) finish(); });
        video = new SurfaceView(this);
        video.setVisibility(videoRequested ? View.VISIBLE : View.GONE);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        panel.setVisibility(videoRequested ? View.GONE : View.VISIBLE);
        if (menuAnimationPending) panel.setAlpha(0f);
        panel.setClickable(true);
        LinearLayout rows = panel.findViewById(R.id.rows);
        View airplayRow = addRow(rows, R.drawable.ic_airplay, "AirPlay", this::toggleAirPlay);
        airplayHint = airplayRow.findViewById(R.id.status);
        airplaySwitch = airplayRow.findViewById(R.id.toggle);
        airplayHint.setText("Қосылуда…");
        miracastRow = addRow(rows, R.drawable.ic_cast, "Android / Windows", this::toggleMiracast);
        miracastHint = miracastRow.findViewById(R.id.status);
        miracastSwitch = miracastRow.findViewById(R.id.toggle);
        showMiracast("OFF", false);
        root.addView(panel, new FrameLayout.LayoutParams(dp(300), -2, Gravity.TOP | Gravity.LEFT));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            layoutPanel();
            animateMenu();
        });
        setContentView(root);
        video.getHolder().addCallback(this);
        AirPlayService.ensureStarted(this);
        bound = bindService(new Intent(this, AirPlayService.class), connection, BIND_AUTO_CREATE);
        miracastRow.requestFocus(); // a stray second OK must not switch AirPlay off
    }

    private void toggleAirPlay() {
        if (service == null) return;
        boolean on = service.enabled();
        long now = android.os.SystemClock.uptimeMillis();
        if (on && service.mirroring() && now > confirmOffUntil) {
            // Someone is presenting: the first OK only warns.
            confirmOffUntil = now + 4000;
            airplayHint.setText("Өшіру үшін тағы басыңыз");
            airplayHint.postDelayed(this::showAirPlay, 4100);
            return;
        }
        confirmOffUntil = 0;
        airplaySwitch.setChecked(!on, true);
        service.setEnabled(!on);
        showAirPlay();
    }
    private void showAirPlay() {
        if (service == null || android.os.SystemClock.uptimeMillis() < confirmOffUntil) return;
        boolean on = service.enabled();
        airplaySwitch.setChecked(on, true);
        airplayHint.setText(!on ? "Өшірулі" : listening
                ? "iPhone, Mac-та: «" + AirPlayController.receiverName(false) + "»" : message);
    }

    private void toggleMiracast() {
        if (miracastBusy) return;
        miracastBusy = true;
        new Thread(() -> {
            String status = com.gathin.tvhome.miracast.MiracastClient.command("STATUS");
            boolean on = MiracastState.on(status);
            runOnUiThread(() -> showMiracast(on ? "OFF" : "STARTING", true));
            com.gathin.tvhome.miracast.HelperStarter.Outcome helper = com.gathin.tvhome.miracast.HelperStarter.Outcome.RUNNING;
            if (!on && status.equals("UNAVAILABLE")) {
                // No helper yet (power loss, or the boot start was declined): start it now. The TV may ask once.
                runOnUiThread(() -> miracastHint.setText("Көмекші іске қосылуда…"));
                helper = com.gathin.tvhome.miracast.HelperStarter.ensureRunning(this, 60_000);
            }
            final boolean notAllowed = helper == com.gathin.tvhome.miracast.HelperStarter.Outcome.NOT_ALLOWED;
            String result = com.gathin.tvhome.miracast.MiracastClient.command(on ? "STOP" : "START");
            runOnUiThread(() -> {
                miracastBusy = false;
                if (isFinishing() || isDestroyed()) return;
                if (service != null) service.miracastState(result);
                showMiracast(result, true);
                if (result.equals("UNAVAILABLE")) android.widget.Toast.makeText(this, notAllowed
                        ? "Отладкаға рұқсат жоқ: теледидар сұрағанда «Всегда разрешать» белгілеп, OK басыңыз"
                        : "Қабылдағыш қолжетімсіз: көмекшіні ADB арқылы іске қосу керек", android.widget.Toast.LENGTH_LONG).show();
            });
        }, "NeoMiracastToggle").start();
    }
    private void showMiracast(String state, boolean animate) {
        miracastSwitch.setChecked(MiracastState.on(state), animate);
        miracastHint.setText(MiracastState.hint(state, AirPlayController.receiverName(false)));
    }

    private View addRow(LinearLayout rows, int icon, String text, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_switch, rows, false);
        ((android.widget.ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(text);
        row.setOnClickListener(v -> action.run());
        rows.addView(row);
        return row;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        videoRequested = intent.getBooleanExtra("show_video", false);
        if (videoRequested) {
            incomingVideo();
        } else {
            picture(false, aspect);
            menuAnimationPending = true;
            panel.post(() -> { layoutPanel(); animateMenu(); });
        }
    }
    /** Same fade, top-edge unfold and easing used by Home's Wi-Fi/Inputs dropIn popup. */
    private void animateMenu() {
        if (!menuAnimationPending || panel.getHeight() == 0) return;
        menuAnimationPending = false;
        panel.animate().cancel();
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-dp(8));
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }
    private void layoutPanel() {
        if (root.getWidth() == 0 || root.getHeight() == 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        int x = getIntent().getIntExtra("anchor_x", dp(60));
        int y = getIntent().getIntExtra("anchor_bottom", dp(100)) + dp(10);
        int left = Math.max(dp(8), Math.min(x, root.getWidth() - lp.width - dp(8)));
        int top = Math.max(dp(8), Math.min(y, root.getHeight() - panel.getHeight() - dp(8)));
        if (lp.leftMargin != left || lp.topMargin != top) {
            lp.leftMargin = left;
            lp.topMargin = top;
            panel.setLayoutParams(lp);
        }
        fitVideo();
    }
    private void fitVideo() {
        int w = Math.min(root.getWidth(), Math.round(root.getHeight() * aspect));
        int h = Math.min(root.getHeight(), Math.round(w / aspect));
        if (w <= 0 || h <= 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) video.getLayoutParams();
        if (lp.width != w || lp.height != h)
            video.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (decoder != null) {
            decoder.visible(true);
            if (output != null && output.isValid()) decoder.surface(output);
        }
        if (service != null) attach();
    }
    private void attach() {
        service.attach(this);
        if (!videoRequested) return;
        // Reopened from Home in the middle of a session: the first-frame event that shows the picture is long past.
        if (service.mirroring()) picture(true, service.aspect());
        else finish(); // the sender left meanwhile
    }
    @Override protected void onPause() {
        resumed = false;
        if (service != null) service.detach(this);
        if (decoder != null) decoder.visible(false);
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (service != null) service.detach(this);
        if (decoder != null) decoder.detach(output);
        if (bound) unbindService(connection);
        service = null;
        decoder = null;
        super.onDestroy();
    }
    @Override public void state(String text, boolean running) {
        if (!resumed || isFinishing()) return;
        message = text;
        listening = running;
        showAirPlay();
        if (service != null && !miracastBusy) showMiracast(service.miracastState(), true);
    }
    @Override public void pin(String value) { /* This receiver always advertises and uses no PIN. */ }
    @Override public void incomingVideo() {
        videoRequested = true;
        menuAnimationPending = false;
        panel.animate().cancel();
        panel.setVisibility(View.GONE);
        root.setBackgroundColor(Color.BLACK);
        video.setVisibility(View.VISIBLE);
    }
    @Override public void picture(boolean visible, float ratio) {
        if (!resumed || isFinishing()) return;
        // An incoming viewer is not a menu: return to the previous screen on disconnect.
        if (!visible && videoRequested) {
            finish();
            return;
        }
        visible = visible && videoRequested;
        mirroring = visible;
        aspect = ratio;
        fitVideo();
        root.setBackgroundColor(visible ? Color.BLACK : Color.TRANSPARENT);
        video.setVisibility(visible ? View.VISIBLE : View.GONE);
        panel.setVisibility(visible ? View.GONE : View.VISIBLE);
        if (!visible) miracastRow.requestFocus();
    }
    @Override public void surfaceCreated(SurfaceHolder holder) {
        output = holder.getSurface();
        if (decoder != null) decoder.surface(output);
    }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (decoder != null) decoder.detach(output);
        output = null;
    }
}
