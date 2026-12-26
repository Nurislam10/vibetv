package com.gathin.tvhome;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

import com.gathin.tvhome.miracast.HelperStarter;

/**
 * The TV's own backlight, the same value as in its Picture menu. MediaTek's settings app (TVMenuSettingsService)
 * watches this global setting and hands every change to the panel; Android's screen_brightness does nothing on this
 * firmware. A TV without the setting has no brightness button on Home.
 */
final class Backlight {
    /** The service does not limit the value itself. Below 10 the menu could become too dark to find the way back. */
    static final int MIN = 10, MAX = 100, STEP = 5;
    private static final String KEY = "picture_backlight";

    private Backlight() {
    }

    static boolean supported(Context context) {
        return parse(Settings.Global.getString(context.getContentResolver(), KEY)) >= 0;
    }

    /** Read it each time: a change of picture mode or the TV's own menu can set it too. */
    static int get(Context context) {
        return clamp(parse(Settings.Global.getString(context.getContentResolver(), KEY)));
    }

    static boolean set(Context context, int percent) {
        try {
            return Settings.Global.putInt(context.getContentResolver(), KEY, clamp(percent));
        } catch (SecurityException notAllowed) {
            Log.w("NeoBacklight", "Backlight not allowed", notAllowed);
            return false;
        }
    }

    /** Blocking: never call on the main thread. An app may not write global settings until the shell user lets it. */
    static boolean ensureAllowed(Context context) {
        return allowed(context) || HelperStarter.grantSecureSettings(context, 60_000) && allowed(context);
    }

    static boolean allowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** The stored value, or -1 when there is none. */
    static int parse(String value) {
        try {
            return value == null ? -1 : Integer.parseInt(value.trim());
        } catch (NumberFormatException notANumber) {
            return -1;
        }
    }

    static int clamp(int percent) {
        return Math.max(MIN, Math.min(MAX, percent));
    }
}
