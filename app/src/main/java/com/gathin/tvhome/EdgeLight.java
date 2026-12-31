package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * A lit ring around the whole screen, over every app, so that the TV itself lights a dark room (the Mac's Edge Light).
 * It never takes focus or keys. It lives in the :airplay process, whose foreground service (AirPlayService) Android
 * keeps while other apps are in front; everything here is for that process and its main thread only.
 */
public final class EdgeLight {
    private static final String TAG = "NeoEdgeLight";
    static final int MIN_STRENGTH = 20, MAX_STRENGTH = 100, STRENGTH_STEP = 10;
    /** From candle-like to daylight, at full strength: the tube's core, and its borders. */
    static final int[] TINTS = {0xFFFFC183, 0xFFFFDFBA, 0xFFFFF5E8, 0xFFFFFFFF, 0xFFEEF5FF};
    static final int[] BORDERS = {0xFFFFA24D, 0xFFFFC78A, 0xFFFFE4C6, 0xFFE6EEFF, 0xFFD0E1FF};
    static final String[] TINT_NAMES = {"Өте жылы", "Жылы", "Жұмсақ ақ", "Ақ", "Суық ақ"};
    /** Thickness of the tube, as a part of the screen's height. */
    static final float[] WIDTHS = {0.045f, 0.07f, 0.11f};
    static final String[] WIDTH_NAMES = {"Жұқа", "Орта", "Қалың"};
    private static final int FADE_MS = 350;

    private static EdgeLight instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final WindowManager windows;
    private Frame frame;
    private Runnable listener = () -> {};

    private EdgeLight(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("edge_light", Context.MODE_PRIVATE);
        windows = context.getSystemService(WindowManager.class);
    }

    public static EdgeLight get(Context context) {
        if (instance == null) instance = new EdgeLight(context.getApplicationContext());
        return instance;
    }

    /** Told after every change, so that Home can make room (AirPlayService passes it on). */
    public void listen(Runnable changed) {
        listener = changed;
    }

    boolean on() {
        return prefs.getBoolean("on", false);
    }

    int strength() {
        return clampStrength(prefs.getInt("strength", MAX_STRENGTH));
    }

    int tint() {
        return clampIndex(prefs.getInt("tint", 3), TINTS.length);
    }

    int width() {
        return clampIndex(prefs.getInt("width", 1), WIDTHS.length);
    }

    void turn(boolean on) {
        prefs.edit().putBoolean("on", on).apply();
        apply();
    }

    /** A change is only visible with the light on, so it also turns it on. */
    void change(int strength, int tint, int width) {
        prefs.edit().putInt("strength", clampStrength(strength)).putInt("tint", clampIndex(tint, TINTS.length))
                .putInt("width", clampIndex(width, WIDTHS.length)).putBoolean("on", true).apply();
        apply();
    }

    boolean allowed() {
        return Settings.canDrawOverlays(context);
    }

    /** How many pixels of each side the light covers now. */
    public int inset() {
        return frame == null || !on() ? 0 : band(context.getResources().getDisplayMetrics().heightPixels, width());
    }

    /** The same as a part of the screen's height. */
    public float insetPart() {
        return (float) inset() / context.getResources().getDisplayMetrics().heightPixels;
    }

    /** Shows what is saved: after a change, and when the service starts again. */
    public void apply() {
        update();
        listener.run();
    }

    private void update() {
        if (!on()) {
            hide();
            return;
        }
        if (!allowed()) {
            Log.w(TAG, "Not allowed to draw over other apps");
            return;
        }
        boolean fresh = frame == null;
        if (fresh) {
            frame = new Frame(context);
            frame.setAlpha(0f);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.setTitle("VibeTV edge light");
            try {
                windows.addView(frame, lp);
            } catch (RuntimeException refused) {
                Log.w(TAG, "Cannot show the light", refused);
                frame = null;
                return;
            }
        }
        frame.show(color(TINTS[tint()], strength()), color(BORDERS[tint()], strength()), WIDTHS[width()]);
        frame.animate().cancel();
        frame.animate().withLayer().alpha(1f).setDuration(FADE_MS).withEndAction(null).start();
    }

    private void hide() {
        if (frame == null) return;
        Frame leaving = frame;
        frame = null;
        leaving.animate().cancel();
        leaving.animate().withLayer().alpha(0f).setDuration(FADE_MS).withEndAction(() -> {
            // Not from inside the view's own frame callback.
            leaving.post(() -> windows.removeViewImmediate(leaving));
        }).start();
    }

    static int clampStrength(int percent) {
        return Math.max(MIN_STRENGTH, Math.min(MAX_STRENGTH, percent));
    }

    static int clampIndex(int index, int count) {
        return Math.max(0, Math.min(count - 1, index));
    }

    /** The tint made darker, still opaque: the film under the frame must not flicker through it. */
    static int color(int tint, int strength) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((tint >> shift & 0xFF) * strength / 100f);
        return out;
    }

    /** What one side of the light takes, with the free space outside it. */
    static int band(int screenHeight, int width) {
        return Math.round(screenHeight * (WIDTHS[width] + EdgeRing.GAP));
    }

    private static final class Frame extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int core, border;
        private float part;

        Frame(Context context) {
            super(context);
        }

        void show(int core, int border, float part) {
            this.core = core;
            this.border = border;
            this.part = part;
            invalidate();
        }

        /** Tubes inside each other, each a little thinner and nearer to the core's colour. */
        @Override protected void onDraw(Canvas canvas) {
            int h = getHeight();
            float band = h * part, gap = h * EdgeRing.GAP, radius = EdgeRing.outerRadius(h, band);
            for (int i = 0; i < EdgeRing.SHADES; i++) {
                float depth = (float) i / EdgeRing.SHADES, in = band / 2 * depth;
                path.rewind();
                path.setFillType(Path.FillType.EVEN_ODD); // rewind drops it, and the hole would be filled
                add(gap + in, radius - in);
                add(gap + band - in, radius - band + in);
                paint.setColor(EdgeRing.shade(border, core, depth));
                canvas.drawPath(path, paint);
            }
        }

        private void add(float inset, float radius) {
            float[] p = EdgeRing.outline(inset, inset, getWidth() - inset, getHeight() - inset, radius);
            for (int i = 0; i < p.length; i += 20) {
                if (i == 0) path.moveTo(p[0], p[1]);
                else path.lineTo(p[i], p[i + 1]);
                for (int c = i + 2; c < i + 20; c += 6) path.cubicTo(p[c], p[c + 1], p[c + 2], p[c + 3], p[c + 4], p[c + 5]);
            }
            path.close();
        }
    }
}
