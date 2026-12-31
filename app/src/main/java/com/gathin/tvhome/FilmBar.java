package com.gathin.tvhome;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** What the browser shows over a full-screen film for a moment after a key: playing or not, and where it is. */
final class FilmBar extends LinearLayout {
    private static final int STEPS = 1000;
    private final ImageView state;
    private final TextView now, length;
    private final ProgressBar line;

    FilmBar(Context context) {
        super(context);
        float d = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setPadding(Math.round(48 * d), Math.round(48 * d), Math.round(48 * d), Math.round(28 * d));
        setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x00000000}));
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        state = new ImageView(context);
        row.addView(state, new LayoutParams(Math.round(34 * d), Math.round(34 * d)));
        now = text(context, 20, 0xFFFFFFFF);
        now.setPadding(Math.round(14 * d), 0, Math.round(14 * d), 0);
        row.addView(now);
        line = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        line.setMax(STEPS);
        row.addView(line, new LayoutParams(0, Math.round(10 * d), 1));
        length = text(context, 20, 0xFFFFFFFF);
        length.setPadding(Math.round(14 * d), 0, 0, 0);
        row.addView(length);
        addView(row, new LayoutParams(-1, -2));
        TextView hint = text(context, 14, 0xB3FFFFFF);
        hint.setText(R.string.browser_film_hint);
        hint.setPadding(0, Math.round(10 * d), 0, 0);
        addView(hint);
    }

    private static TextView text(Context context, int size, int color) {
        TextView text = new TextView(context);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setSingleLine(true);
        return text;
    }

    /** @param total 0 for a live broadcast */
    void show(boolean playing, double at, double total) {
        state.setImageResource(playing ? R.drawable.ic_play : R.drawable.ic_pause);
        now.setText(Seek.time(at));
        int known = total > 0 ? View.VISIBLE : View.INVISIBLE;
        line.setVisibility(known);
        length.setVisibility(known);
        length.setText(Seek.time(total));
        if (total > 0) line.setProgress((int) (at / total * STEPS));
    }
}
