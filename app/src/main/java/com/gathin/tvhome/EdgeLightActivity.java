package com.gathin.tvhome;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.gathin.tvhome.airplay.AirPlayService;
import com.gathin.tvhome.airplay.SwitchView;
import com.gathin.tvhome.miracast.HelperStarter;

import java.util.function.IntConsumer;

/** The light's menu over Home. In the :airplay process, next to the light itself, so every change shows at once. */
public final class EdgeLightActivity extends Activity {
    private EdgeLight light;
    private LinearLayout rows;
    private SwitchView toggle;
    private TextView strength, tint, width, backlight;
    private boolean busy;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        light = EdgeLight.get(this);
        AirPlayService.ensureStarted(this); // keeps the light's process alive once another app is in front
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(v -> finish());
        root.setFocusable(false); // a click listener makes it focusable, and it would take the remote from the rows
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        panel.setClickable(true);
        panel.setFocusable(false); // else, after a mouse was used, the arrows stop at the panel and never reach a row
        rows = panel.findViewById(R.id.rows);

        View main = row(R.drawable.ic_edge_light, "Жарық жиек");
        text(main).setText("Экранның шеті шам болып жанады");
        toggle = main.findViewById(R.id.toggle);
        toggle.setVisibility(View.VISIBLE);
        toggle.setChecked(light.on(), false);
        main.setOnClickListener(v -> {
            if (light.on()) {
                light.turn(false);
                show();
            } else whenAllowed(() -> light.turn(true));
        });
        strength = choice(R.drawable.ic_brightness, "Жарық күші", by -> whenAllowed(() ->
                light.change(light.strength() + by * EdgeLight.STRENGTH_STEP, light.tint(), light.width())));
        tint = choice(R.drawable.ic_picture, "Реңкі", by -> whenAllowed(() ->
                light.change(light.strength(), light.tint() + by, light.width())));
        width = choice(R.drawable.ic_fullscreen, "Қалыңдығы", by -> whenAllowed(() ->
                light.change(light.strength(), light.tint(), light.width() + by)));
        // The same value as Home's brightness button: the frame can not be brighter than the panel's own lamps.
        if (Backlight.supported(this)) backlight = choice(R.drawable.ic_livetv, "Экранның жалпы жарығы", this::stepBacklight);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(330), -2, Gravity.CENTER);
        root.addView(panel, lp);
        setContentView(root);
        show();
        main.requestFocus();
    }

    /** Drawing over other apps needs a permission that this TV has no screen for; its own ADB can give it. */
    private void whenAllowed(Runnable action) {
        if (light.allowed()) {
            action.run();
            show();
            return;
        }
        inBackground(() -> HelperStarter.grantOverlay(getApplicationContext(), 60_000) && light.allowed(), action,
                "Теледидар басқа қолданбалардың үстіне шығаруға рұқсат бермеді");
    }

    private void stepBacklight(int by) {
        Runnable step = () -> Backlight.set(this, Backlight.get(this) + by * Backlight.STEP);
        if (Backlight.allowed(this)) {
            step.run();
            show();
        } else inBackground(() -> Backlight.ensureAllowed(getApplicationContext()), step, getString(R.string.brightness_unavailable));
    }

    private void inBackground(java.util.function.BooleanSupplier permission, Runnable then, String refused) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            boolean allowed = permission.getAsBoolean();
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                if (allowed) then.run();
                else Toast.makeText(this, refused, Toast.LENGTH_LONG).show();
                show();
            });
        }, "EdgeLightPermission").start();
    }

    private void show() {
        toggle.setChecked(light.on(), true);
        strength.setText("‹  " + light.strength() + " %  ›");
        tint.setText("‹  " + EdgeLight.TINT_NAMES[light.tint()] + "  ›");
        width.setText("‹  " + EdgeLight.WIDTH_NAMES[light.width()] + "  ›");
        if (backlight != null) backlight.setText("‹  " + Backlight.get(this) + " %  ›");
    }

    /** Left and Right step and stop at the ends. */
    private TextView choice(int icon, String title, IntConsumer step) {
        View row = row(icon, title);
        row.setOnKeyListener((v, key, event) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) step.accept(key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            return true;
        });
        return text(row);
    }

    private View row(int icon, String title) {
        View row = getLayoutInflater().inflate(R.layout.item_switch, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.findViewById(R.id.toggle).setVisibility(View.GONE);
        rows.addView(row);
        return row;
    }

    private static TextView text(View row) {
        return row.findViewById(R.id.status);
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
}
