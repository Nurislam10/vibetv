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
 * A lit frame around the whole screen, over every app, so that the TV itself lights a dark room (the Mac's Edge Light).
 * It never takes focus or keys. It lives in the :airplay process, whose foreground service (AirPlayService) Android
 * keeps while other apps are in front; everything here is for that process and its main thread only.
 */
public final class EdgeLight {
    private static final String TAG = "NeoEdgeLight";
    static final int MIN_STRENGTH = 20, MAX_STRENGTH = 100, STRENGTH_STEP = 10;
    /** From candle-like to daylight, as the colour of full strength. */
    static final int[] TINTS = {0xFFFFA757, 0xFFFFC98F, 0xFFFFE8D2, 0xFFFFFFFF, 0xFFDCE8FF};
    static final String[] TINT_NAMES = {"Өте жылы", "Жылы", "Жұмсақ ақ", "Ақ", "Суық ақ"};
    /** Part of the screen's height that each side of the frame takes. */
    static final float[] WIDTHS = {0.05f, 0.075f, 0.12f};
    static final String[] WIDTH_NAMES = {"Жұқа", "Орта", "Қалың"};
    private static final int FADE_MS = 350;

    private static EdgeLight instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final WindowManager windows;
    private Frame frame;

    private EdgeLight(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("edge_light", Context.MODE_PRIVATE);
        windows = context.getSystemService(WindowManager.class);
    }

    public static EdgeLight get(Context context) {
        if (instance == null) instance = new EdgeLight(context.getApplicationContext());
        return instance;
    }

    boolean on() {
        return prefs.getBoolean("on", false);
    }

    int strength() {
        return clampStrength(prefs.getInt("strength", MAX_STRENGTH));
    }

    int tint() {
        return clampIndex(prefs.getInt("tint", 1), TINTS.length);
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

    /** Shows what is saved: after a change, and when the service starts again. */
    public void apply() {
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
        frame.show(color(TINTS[tint()], strength()), WIDTHS[width()]);
        frame.animate().cancel();
        frame.animate().alpha(1f).setDuration(FADE_MS).withEndAction(null).start();
    }

    private void hide() {
        if (frame == null) return;
        Frame leaving = frame;
        frame = null;
        leaving.animate().cancel();
        leaving.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> {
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

    static int band(int screenHeight, int width) {
        return Math.round(screenHeight * WIDTHS[width]);
    }

    /**
     * Alphas (0-255) of rings painted over each other from the inside out, so that the edge fades in smoothly and the
     * last one is opaque.
     */
    static int[] rings(int count) {
        int[] alphas = new int[count];
        float before = 0f;
        for (int i = 0; i < count; i++) {
            float t = (i + 1f) / count, wanted = t * t * (3 - 2 * t);
            alphas[i] = Math.round(255 * (wanted - before) / (1 - before));
            // What really comes out after rounding, so the errors do not add up.
            before += (1 - before) * alphas[i] / 255f;
        }
        alphas[count - 1] = 255;
        return alphas;
    }

    private static final class Frame extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int color;
        private float part;

        Frame(Context context) {
            super(context);
        }

        void show(int color, float part) {
            this.color = color;
            this.part = part;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight(), band = Math.round(h * part), soft = Math.max(1, band / 4), solid = band - soft;
            int[] alphas = rings(soft);
            paint.setColor(color);
            for (int i = 0; i < soft; i++) {
                int edge = band - 1 - i;
                float corner = h * 0.05f + (band - edge);
                path.rewind();
                path.setFillType(Path.FillType.EVEN_ODD); // rewind drops it, and the hole would be filled
                path.addRoundRect(edge, edge, w - edge, h - edge, corner, corner, Path.Direction.CW);
                // Only the last ring reaches the screen's border; the others need no more than the soft part.
                int outer = i == soft - 1 ? 0 : solid;
                path.addRect(outer, outer, w - outer, h - outer, Path.Direction.CW);
                paint.setAlpha(alphas[i]);
                canvas.drawPath(path, paint);
            }
        }
    }
}
