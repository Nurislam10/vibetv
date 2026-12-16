/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Wide iOS-style switch. Display only: the focused row around it takes the remote's OK. */
public final class SwitchView extends View {
    private static final int ON = 0xff34c759;
    private static final int OFF_ON_WHITE = 0xffc4c4c6;
    private static final int OFF_ON_DARK = 0xff6b6b70;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean checked;
    private float position; // 0 = off, knob left; 1 = on, knob right
    private ValueAnimator slide;

    public SwitchView(Context context, AttributeSet attrs) { super(context, attrs); }

    public void setChecked(boolean value, boolean animate) {
        if (checked == value) return;
        checked = value;
        if (slide != null) slide.cancel();
        float target = value ? 1f : 0f;
        if (!animate || !isLaidOut()) { position = target; invalidate(); return; }
        slide = ValueAnimator.ofFloat(position, target).setDuration(180);
        slide.addUpdateListener(a -> { position = (Float) a.getAnimatedValue(); invalidate(); });
        slide.start();
    }
    @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
    @Override protected void onDetachedFromWindow() {
        if (slide != null) slide.end();
        super.onDetachedFromWindow();
    }
    @Override protected void onDraw(Canvas canvas) {
        boolean focused = false;
        for (int state : getDrawableState()) if (state == android.R.attr.state_focused) focused = true;
        float w = getWidth(), h = getHeight(), gap = h * 0.075f;
        paint.setColor(mix(focused ? OFF_ON_WHITE : OFF_ON_DARK, ON, position));
        canvas.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
        float knobH = h - 2 * gap, knobW = w * 0.59f;
        float left = gap + (w - 2 * gap - knobW) * position;
        paint.setColor(0xffffffff);
        canvas.drawRoundRect(left, gap, left + knobW, gap + knobH, knobH / 2, knobH / 2, paint);
    }
    private static int mix(int a, int b, float t) {
        int out = 0xff;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int from = a >> shift & 255, to = b >> shift & 255;
            out = out << 8 | Math.round(from + (to - from) * t);
        }
        return out;
    }
}
