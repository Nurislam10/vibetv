/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.gathin.tvhome.R;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The AirPlay settings list. Choices take effect only with "Қолдану", because that ends a shared screen. */
final class QualityPanel {
    private final Activity activity;
    private final View root;
    private final LinearLayout rows;
    private final SwitchView speedSwitch;
    private final View sizeRow;
    private final TextView sizeText;
    private final TextView rateText;
    private final SwitchView smoothSwitch;
    private final TextView bitrateText;
    private final View applyRow;
    private final TextView applyText;
    private Quality current = Quality.BEST;
    private Quality chosen = Quality.BEST;

    QualityPanel(Activity activity, Consumer<Quality> apply) {
        this.activity = activity;
        root = activity.getLayoutInflater().inflate(R.layout.popup_inputs, null, false);
        root.setClickable(true);
        rows = root.findViewById(R.id.rows);

        View speedRow = row(R.drawable.ic_wifi, "Жылдамдықты көрсету");
        speedSwitch = speedRow.findViewById(R.id.toggle);
        speedSwitch.setVisibility(View.VISIBLE);
        speedSwitch.setChecked(Quality.showSpeed(activity), false);
        text(speedRow).setText("Экранның бұрышында тұрады");
        speedRow.setOnClickListener(v -> {
            boolean show = !Quality.showSpeed(activity);
            Quality.showSpeed(activity, show);
            speedSwitch.setChecked(show, true);
        });

        sizeRow = row(R.drawable.ic_picture, "Разрешение");
        sizeText = text(sizeRow);
        choice(sizeRow, by -> chosen = chosen.stepSize(by));
        View rateRow = row(R.drawable.ic_timer, "Кадр жиілігі");
        rateText = text(rateRow);
        choice(rateRow, by -> chosen = chosen.stepRate(by));

        View smoothRow = row(R.drawable.ic_livetv, "Тегіс көрсету");
        smoothSwitch = smoothRow.findViewById(R.id.toggle);
        smoothSwitch.setVisibility(View.VISIBLE);
        text(smoothRow).setText("Жұлқуды жасырады, бірақ сурет 0,15 с кешігеді");
        smoothRow.setOnClickListener(v -> { chosen = chosen.smooth(!chosen.smooth()); show(); });

        // Information, not a control: AirPlay gives the receiver no say in the bitrate.
        View bitrateRow = row(R.drawable.ic_chart, "Битрейт");
        bitrateRow.setFocusable(false);
        bitrateRow.setClickable(false);
        bitrateRow.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
        bitrateRow.setPadding(bitrateRow.getPaddingLeft(), dp(8), bitrateRow.getPaddingRight(), dp(8));
        bitrateText = text(bitrateRow);
        bitrateText.setMaxLines(5);

        applyRow = row(R.drawable.ic_check, "Қолдану");
        applyText = text(applyRow);
        applyRow.setOnClickListener(v -> apply.accept(chosen));
    }

    View view() { return root; }
    void focus() { sizeRow.requestFocus(); }
    void open(Quality now, boolean shared) {
        current = chosen = now;
        applyText.setText(shared ? "Экран үзіледі, құрылғыдан қайта қосыңыз" : "Келесі қосылудан бастап");
        speed(null, 0);
        show();
    }
    /** The line is null when nobody is sharing a screen. */
    void speed(String line, float peak) {
        String why = "Битрейтті Mac не iPhone өзі таңдайды. Азайту үшін разрешениені не кадр жиілігін түсіріңіз.";
        bitrateText.setText(line == null ? why
                : line + "\nЕң көбі " + StreamSpeed.number(peak) + " Мбит/с\n" + why);
    }
    private void show() {
        sizeText.setText("‹  " + chosen.sizeName() + " · " + chosen.width() + "×" + chosen.height() + "  ›");
        rateText.setText("‹  " + chosen.fps() + " кадр/с  ›");
        smoothSwitch.setChecked(chosen.smooth(), true);
        applyRow.setVisibility(chosen.equals(current) ? View.GONE : View.VISIBLE);
    }

    private void choice(View row, IntConsumer step) {
        row.setOnClickListener(v -> { step.accept(1); show(); });
        row.setOnKeyListener((v, key, event) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                step.accept(key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                show();
            }
            return true;
        });
    }
    private View row(int icon, String title) {
        View row = activity.getLayoutInflater().inflate(R.layout.item_switch, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.findViewById(R.id.toggle).setVisibility(View.GONE);
        rows.addView(row);
        return row;
    }
    private static TextView text(View row) { return row.findViewById(R.id.status); }
    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }
}
