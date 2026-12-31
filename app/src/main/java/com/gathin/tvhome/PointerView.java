package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** The browser's pointer, and the frame around what a press of OK would open. */
final class PointerView extends View {
    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final RectF target = new RectF();
    private boolean marked;
    float x, y;

    PointerView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        float d = density * 1.25f;
        arrow.lineTo(0, 17 * d);
        arrow.lineTo(4 * d, 13.5f * d);
        arrow.lineTo(6.6f * d, 19.5f * d);
        arrow.lineTo(9.4f * d, 18.3f * d);
        arrow.lineTo(6.9f * d, 12.4f * d);
        arrow.lineTo(12 * d, 12 * d);
        arrow.close();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        // It waits in the middle; the first size may be a smaller one, with the keyboard still open.
        if (oldW == 0 || (x == oldW / 2f && y == oldH / 2f)) moveTo(w / 2f, h / 2f);
    }

    /** Free movement: nothing is marked. */
    void moveTo(float toX, float toY) {
        x = Math.max(1, Math.min(getWidth() - 2, toX));
        y = Math.max(1, Math.min(getHeight() - 2, toY));
        marked = false;
        invalidate();
    }

    void mark(float toX, float toY, float left, float top, float right, float bottom) {
        moveTo(toX, toY);
        float out = 4 * density;
        target.set(Math.max(out, left - out), Math.max(out, top - out),
                Math.min(getWidth() - out, right + out), Math.min(getHeight() - out, bottom + out));
        marked = true;
    }

    /** The page moved under the frame. */
    void unmark() {
        if (marked) invalidate();
        marked = false;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (marked) {
            float round = 8 * density;
            line.setColor(0xB3000000);
            line.setStrokeWidth(6 * density);
            canvas.drawRoundRect(target, round, round, line);
            line.setColor(0xFF4DA3FF);
            line.setStrokeWidth(3.5f * density);
            canvas.drawRoundRect(target, round, round, line);
        }
        canvas.save();
        canvas.translate(x, y);
        line.setColor(0xFF000000);
        line.setStrokeWidth(2.5f * density);
        canvas.drawPath(arrow, line);
        fill.setColor(0xFFFFFFFF);
        canvas.drawPath(arrow, fill);
        canvas.restore();
    }
}
