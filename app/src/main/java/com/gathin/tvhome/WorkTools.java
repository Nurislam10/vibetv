package com.gathin.tvhome;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import com.gathin.tvhome.airplay.AirPlayPopupActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Work mode's tiles on Home, in their order. Each is a screen of this launcher that looks and opens like an app; a new
 * tool is one more line here. Their banners are drawn, so they need no artwork.
 */
enum WorkTools {
    DASHBOARDS(DashboardActivity.class, R.string.tool_dashboards, R.drawable.ic_chart, 0xFF2F6BFF, 0xFF1B2F8F),
    TIMER(TimerActivity.class, R.string.tool_timer, R.drawable.ic_timer, 0xFFFF8A3D, 0xFFB8321F),
    SCREEN(AirPlayPopupActivity.class, R.string.tool_screen, R.drawable.ic_cast, 0xFF22B8A6, 0xFF0B5563),
    CLOCK(ClockActivity.class, R.string.tool_clock, R.drawable.ic_clock, 0xFF8B6CF0, 0xFF3E2A8C),
    /** Not a work tool: this one is among the apps in rest mode (AppAdapter.reload). */
    BROWSER(BrowserActivity.class, R.string.tool_browser, R.drawable.ic_globe, 0xFF2E9BFF, 0xFF0B3F8C);

    private final Class<? extends Activity> screen;
    private final int label, icon, top, bottom;

    WorkTools(Class<? extends Activity> screen, int label, int icon, int top, int bottom) {
        this.screen = screen;
        this.label = label;
        this.icon = icon;
        this.top = top;
        this.bottom = bottom;
    }

    static List<AppAdapter.Entry> entries(Context context) {
        List<AppAdapter.Entry> tiles = new ArrayList<>();
        for (WorkTools tool : values()) if (tool != BROWSER) tiles.add(tool.entry(context));
        return tiles;
    }

    AppAdapter.Entry entry(Context context) {
        String name = context.getString(label);
        return new AppAdapter.Entry(AppAdapter.Entry.TOOL, name, new ComponentName(context, screen),
                banner(context, name), null, null, top);
    }

    /** Opened inside Home's own task: Back and the end of a shared screen lead back to it, and the Home key closes it. */
    static Intent intent(Context context, ComponentName screen) {
        Intent open = new Intent().setComponent(screen);
        if (screen.getClassName().equals(AirPlayPopupActivity.class.getName())) {
            // Its menu hangs under a button of Home; from a tile it opens at the right, clear of the title.
            float density = context.getResources().getDisplayMetrics().density;
            int width = context.getResources().getDisplayMetrics().widthPixels;
            open.putExtra("anchor_x", Math.round(width - 360 * density)).putExtra("anchor_bottom", Math.round(170 * density));
        }
        return open;
    }

    /** The icon over the name on a gradient, at the focused tile's size so that the zoom keeps it sharp. */
    private Drawable banner(Context context, String text) {
        float density = context.getResources().getDisplayMetrics().density;
        float unit = density * 1.12f;
        int w = Math.round(AppAdapter.DESIGN_W_DP * unit), h = Math.round(AppAdapter.DESIGN_H_DP * unit);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(SmoothGradient.linear(w, h, 1, 1, top, bottom), 0, w, 0, 0, w, h);
        bitmap.setDensity(context.getResources().getDisplayMetrics().densityDpi);
        bitmap.setHasAlpha(false);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Drawable mark = context.getDrawable(icon);
        int side = Math.round(40 * unit), y = Math.round(17 * unit);
        mark.setBounds((w - side) / 2, y, (w + side) / 2, y + side);
        mark.draw(canvas);
        paint.setColor(0xFFFFFFFF);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(16 * unit);
        float room = w - 20 * unit, width = paint.measureText(text);
        if (width > room) paint.setTextSize(paint.getTextSize() * room / width);
        canvas.drawText(text, w / 2f, 80 * unit, paint);
        return new BitmapDrawable(context.getResources(), bitmap);
    }
}
