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
    private TextView qualityHint;
    /** Speed and picture size, opened with OK over a shared screen or from this menu. */
    private QualityPanel quality;
    private TextView speedBadge;
    private long hintUntil;
    private boolean settingsKeyDown;
    private final Runnable speedTick = new Runnable() {
        @Override public void run() {
            showSpeed();
            root.postDelayed(this, 1000);
        }
    };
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
        View qualityRow = addRow(rows, R.drawable.ic_picture, "AirPlay сапасы", this::openQuality);
        qualityRow.findViewById(R.id.toggle).setVisibility(View.GONE);
        qualityHint = qualityRow.findViewById(R.id.status);
        root.addView(panel, new FrameLayout.LayoutParams(dp(300), -2, Gravity.TOP | Gravity.LEFT));
        quality = new QualityPanel(this, this::applyQuality);
        quality.view().setVisibility(View.GONE);
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(dp(360), -2, Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        right.rightMargin = lightInset() + dp(28);
        root.addView(quality.view(), right);
        speedBadge = new TextView(this);
        speedBadge.setTextColor(Color.WHITE);
        speedBadge.setTextSize(13);
        speedBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        android.graphics.drawable.GradientDrawable dark = new android.graphics.drawable.GradientDrawable();
        dark.setColor(0xB3000000);
        dark.setCornerRadius(dp(9));
        speedBadge.setBackground(dark);
        speedBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        corner.topMargin = corner.rightMargin = lightInset() + dp(18);
        root.addView(speedBadge, corner);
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

    private void openQuality() {
        if (service == null) return;
        quality.open(service.quality(), service.mirroring());
        panel.setVisibility(View.GONE);
        quality.view().setVisibility(View.VISIBLE);
        quality.focus();
        showSpeed();
    }
    private boolean qualityOpen() { return quality.view().getVisibility() == View.VISIBLE; }
    private void closeQuality() {
        if (!qualityOpen()) return;
        quality.view().setVisibility(View.GONE);
        if (!videoRequested) {
            panel.setVisibility(View.VISIBLE);
            miracastRow.requestFocus();
        }
        showSpeed();
    }
    private void applyQuality(Quality chosen) {
        closeQuality();
        if (service != null) service.quality(chosen); // a shared screen ends here, which closes this viewer
        showQuality();
    }
    private void showQuality() {
        if (service != null) qualityHint.setText(service.quality().toString());
    }
    private void showSpeed() {
        boolean live = decoder != null && service != null && service.mirroring();
        if (live) decoder.speed().tick(android.os.SystemClock.elapsedRealtime());
        if (qualityOpen()) quality.speed(live ? decoder.speedLine() : null, live ? decoder.speed().peak() : 0);
        boolean show = live && mirroring && !qualityOpen() && Quality.showSpeed(this);
        speedBadge.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) speedBadge.setText(decoder.speedLine()
                + (android.os.SystemClock.uptimeMillis() < hintUntil ? "   OK: баптау" : ""));
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        int key = event.getKeyCode();
        if (qualityOpen() && key == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) closeQuality();
            return true;
        }
        if (mirroring && !qualityOpen() && (key == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                || key == android.view.KeyEvent.KEYCODE_ENTER || key == android.view.KeyEvent.KEYCODE_MENU)) {
            // On release, so that the same press does not also choose the first row. The press must have begun here:
            // the viewer can open under a finger that is still on Home's button.
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) settingsKeyDown = true;
            } else if (settingsKeyDown) {
                settingsKeyDown = false;
                if (!event.isCanceled()) openQuality();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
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
            quality.view().setVisibility(View.GONE);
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
    private int lightInset() { return com.gathin.tvhome.EdgeLight.get(this).inset(); }
    private void fitVideo() {
        // Inside the lit frame, so that it does not cover the sender's menu bar.
        int light = 2 * lightInset(), roomW = root.getWidth() - light, roomH = root.getHeight() - light;
        int w = Math.min(roomW, Math.round(roomH * aspect));
        int h = Math.min(roomH, Math.round(w / aspect));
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
        root.removeCallbacks(speedTick);
        root.post(speedTick);
    }
    private void attach() {
        service.attach(this);
        showQuality();
        if (!videoRequested) return;
        // Reopened from Home in the middle of a session: the first-frame event that shows the picture is long past.
        if (service.mirroring()) picture(true, service.aspect());
        else finish(); // the sender left meanwhile
    }
    @Override protected void onPause() {
        resumed = false;
        root.removeCallbacks(speedTick);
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
        if (!mirroring) quality.view().setVisibility(View.GONE);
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
        if (visible && !mirroring) hintUntil = android.os.SystemClock.uptimeMillis() + 10_000;
        mirroring = visible;
        aspect = ratio;
        fitVideo();
        root.setBackgroundColor(visible ? Color.BLACK : Color.TRANSPARENT);
        video.setVisibility(visible ? View.VISIBLE : View.GONE);
        panel.setVisibility(visible || qualityOpen() ? View.GONE : View.VISIBLE);
        showSpeed();
        if (panel.getVisibility() == View.VISIBLE) miracastRow.requestFocus();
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
