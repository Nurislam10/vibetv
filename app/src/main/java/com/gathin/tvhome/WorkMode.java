package com.gathin.tvhome;

import android.content.Context;

/**
 * The launcher's two modes. Rest is the ordinary Home with its app tiles; Work puts the chosen dashboard
 * (DashboardActivity) in Home's place. Anybody may switch with the remote, so there is no PIN.
 */
final class WorkMode {
    private static final String PREFS = "work_mode";
    private static final String KEY = "on";

    private WorkMode() {
    }

    static boolean on(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
    }

    /** Written at once: the TV may lose power right after the switch. */
    @android.annotation.SuppressLint("ApplySharedPref")
    static void set(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).commit();
    }
}
