package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** The timer's face: a ring that empties clockwise around the time left. */
final class TimerRing extends View {
    private static final int ACCENT = 0xFFFF8A3D, LAST = 0xFFFF5A4D;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint digits = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private float share = 1f;
    private String text = "";

    TimerRing(Context context) {
        super(context);
        track.setStyle(Paint.Style.STROKE);
        track.setColor(0x26FFFFFF);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        digits.setColor(0xFFFFFFFF);
        digits.setTextAlign(Paint.Align.CENTER);
        digits.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        digits.setFontFeatureSettings("tnum");
    }

    /** @param share how much of the ring is left, 0 to 1 */
    void show(String text, float share, boolean lastSeconds) {
        this.text = text;
        this.share = share;
        arc.setColor(lastSeconds ? LAST : ACCENT);
        setContentDescription(text);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight()), stroke = size * 0.045f;
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = (size - stroke) / 2f;
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawOval(oval, track);
        if (share > 0f) canvas.drawArc(oval, -90f + 360f * (1f - share), 360f * share, false, arc);
        digits.setTextSize(size * 0.27f);
        float room = size * 0.78f, width = digits.measureText(text);
        if (width > room) digits.setTextSize(digits.getTextSize() * room / width);
        canvas.drawText(text, cx, cy - (digits.ascent() + digits.descent()) / 2f, digits);
    }
}
