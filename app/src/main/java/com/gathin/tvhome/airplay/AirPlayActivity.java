/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One remote-friendly screen inside the launcher APK; Back/Home releases all receiver resources. */
public final class AirPlayActivity extends Activity implements AirPlayController.Listener, SurfaceHolder.Callback {
    private AirPlayController controller;
    private MirrorDecoder decoder;
    private FrameLayout root;
    private LinearLayout panel;
    private ScrollView controls;
    private SurfaceView surface;
    private TextView status;
    private TextView pin;
    private Button toggle;
    private Button mode;
    private TextView receiver;
    private TextView access;
    private boolean requirePin = true;
    private boolean listening;
    private boolean resumed;
    private float aspect = 16f / 9f;

    @Override public void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        surface.getHolder().addCallback(this);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitSurface());

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(40), dp(18), dp(40), dp(18));
        panel.setBackgroundColor(0xf5101725);
        controls = new ScrollView(this);
        controls.setFillViewport(true);
        controls.addView(panel, new ScrollView.LayoutParams(-1, -2));
        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        label("AirPlay", 36, Color.WHITE);
        receiver = label("NEO AirPlay", 24, 0xffa1dfff);
        status = label("Іске қосылуда…", 18, 0xffd5dfed);
        label("iPhone / iPad: Басқару орталығы → Экранды қайталау\n"
                + "Mac: Control Center → Screen Mirroring\n"
                + "Екі құрылғы бір Wi-Fi желісінде болсын.", 16, 0xffaebccf);
        pin = label("", 28, Color.WHITE);
        access = label("Қосылу үшін TV көрсеткен PIN қажет.", 14, 0xffaebccf);
        toggle = new Button(this);
        toggle.setText("AirPlay-ді өшіру");
        toggle.setOnClickListener(v -> {
            if (listening) {
                listening = false;
                toggle.setText("AirPlay-ді қосу");
                controller.stop();
            } else start();
        });
        panel.addView(toggle, new LinearLayout.LayoutParams(dp(280), dp(52)));
        mode = new Button(this);
        mode.setText("PIN-сіз қосылу");
        mode.setOnClickListener(v -> {
            requirePin = !requirePin;
            receiver.setText(AirPlayController.receiverName(requirePin));
            access.setText(requirePin ? "Қосылу үшін TV көрсеткен PIN қажет."
                    : "PIN өшірулі: осы Wi-Fi желісіндегі құрылғылар қосыла алады.");
            mode.setText(requirePin ? "PIN-сіз қосылу" : "PIN қорғауын қосу");
            pin.setText("");
            start();
        });
        panel.addView(mode, new LinearLayout.LayoutParams(dp(280), dp(44)));
        Button about = new Button(this);
        about.setText("Ақпарат / лицензиялар");
        about.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("NEO Launcher + AirPlay")
                .setMessage("Бір APK: CleanYourTV launcher және кіріктірілген AirPlay.\n\n"
                        + "Экран мен дыбыс: H.264, 1080p/60 fps дейін, AAC/ALAC.\n"
                        + "AirPlay бетінен шыққанда қабылдау тоқтайды.\n"
                        + "DRM және тікелей HLS видео қолдау таппайды.\n\n"
                        + "CleanYourTV © Gathin23 және авторлар — MIT.\n"
                        + "android-airplay-server © jqssun — GPLv3. UxPlay, FFmpeg, OpenSSL, libplist, Oboe.\n"
                        + "Біріктірілген нұсқа — GPLv3; бастапқы код пен лицензиялар APK-мен бірге берілген.")
                .setPositiveButton("OK", null).show());
        panel.addView(about, new LinearLayout.LayoutParams(dp(280), dp(48)));
        label("Артқа / Home — launcher-ге оралу және AirPlay-ді тоқтату", 13, 0xff9ba8ba);
        setContentView(root);
        decoder = new MirrorDecoder();
        controller = new AirPlayController(this, decoder, this);
        toggle.requestFocus();
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        panel.addView(view, lp);
        return view;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private void start() {
        listening = true;
        toggle.setText("AirPlay-ді өшіру");
        controller.start(requirePin);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        start();
    }
    @Override protected void onPause() {
        resumed = false;
        listening = false;
        controller.stop();
        super.onPause();
    }
    @Override protected void onDestroy() {
        controller.close();
        super.onDestroy();
    }
    @Override public void state(String message, boolean running) {
        if (isFinishing() || isDestroyed() || !resumed) return;
        status.setText(message);
        if (running) {
            listening = true;
            toggle.setText("AirPlay-ді өшіру");
        } else if (!message.contains("қосылуда")) {
            listening = false;
            toggle.setText("AirPlay-ді қосу");
        }
    }
    @Override public void pin(String value) {
        if (!isDestroyed()) pin.setText(value.isEmpty() ? "" : "PIN: " + value);
    }
    @Override public void picture(boolean visible, float ratio) {
        if (!resumed) return;
        aspect = ratio;
        fitSurface();
        controls.setVisibility(visible ? View.GONE : View.VISIBLE);
        if (!visible) toggle.requestFocus();
    }
    private void fitSurface() {
        int width = root.getWidth(), height = root.getHeight();
        if (width == 0 || height == 0) return;
        int w = Math.min(width, Math.round(height * aspect));
        int h = Math.min(height, Math.round(w / aspect));
        ViewGroup.LayoutParams current = surface.getLayoutParams();
        if (current.width != w || current.height != h)
            surface.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }
    @Override public void surfaceCreated(SurfaceHolder holder) { if (decoder != null) decoder.surface(holder.getSurface()); }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) { if (decoder != null) decoder.surface(holder.getSurface()); }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { if (decoder != null) decoder.surface(null); }
    @Override public boolean onKeyDown(int key, KeyEvent event) {
        if (key == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        return super.onKeyDown(key, event);
    }
}
