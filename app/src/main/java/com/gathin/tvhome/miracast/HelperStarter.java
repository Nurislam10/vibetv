/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Starts the shell-owned Miracast helper (helper/src/NeoMiracast.java, built into this APK) with no computer:
 * the launcher connects to the TV's own network ADB on 127.0.0.1 and runs the same app_process command
 * that helper/README.md gives for `adb shell`. Needs network debugging on, and one "Always allow" on the TV.
 */
public final class HelperStarter {
    public enum Outcome { RUNNING, ADB_CLOSED, NOT_ALLOWED, FAILED }
    private static final String TAG = "NeoMiracast";
    private static final String KEY_NAME = "VibeTV@314tv";
    /** NeoMiracast.VERSION. */
    private static final String VERSION = "V5";
    private static final Object LOCK = new Object();
    private HelperStarter() {}

    /** Blocking: never call on the main thread. Starts the helper unless it already answers. */
    public static Outcome ensureRunning(Context context, int approvalMs) {
        synchronized (LOCK) {
            String status = MiracastClient.command("STATUS");
            if (!"UNAVAILABLE".equals(status) && !replaceOldHelper(context, status, approvalMs)) return Outcome.RUNNING;
            String apk = context.getApplicationInfo().sourceDir;
            if (apk == null || apk.indexOf('\'') >= 0) return Outcome.FAILED;
            Outcome outcome = run(context, command(apk), approvalMs);
            if (outcome != Outcome.RUNNING) return outcome;
            for (int i = 0; i < 20; i++) {
                if (!"UNAVAILABLE".equals(MiracastClient.command("STATUS"))) {
                    Log.i(TAG, "Helper started without a computer");
                    return Outcome.RUNNING;
                }
                SystemClock.sleep(500);
            }
            Log.w(TAG, "Helper did not answer after start; see /data/local/tmp/neo-miracast.log");
            return Outcome.FAILED;
        }
    }

    /** The helper outlives an update of this APK. Stop one with older commands, but only while reception is off. */
    private static boolean replaceOldHelper(Context context, String status, int approvalMs) {
        if (!"OFF".equals(status) || VERSION.equals(MiracastClient.command("VERSION"))) return false;
        // [N]: the pattern does not match the shell that runs this command.
        if (run(context, "pkill -f 'app_process.*[N]eoMiracast'; echo stopped", approvalMs) != Outcome.RUNNING) return false;
        for (int i = 0; i < 10; i++) {
            if ("UNAVAILABLE".equals(MiracastClient.command("STATUS"))) return true;
            SystemClock.sleep(300);
        }
        return false;
    }

    /** Blocking. Lets the launcher write the TV's global settings (Backlight); Android keeps the grant across updates. */
    public static boolean grantSecureSettings(Context context, int approvalMs) {
        synchronized (LOCK) {
            return run(context, "pm grant " + context.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS",
                    approvalMs) == Outcome.RUNNING;
        }
    }

    /** Blocking. Lets the launcher draw over other apps (EdgeLight). */
    public static boolean grantOverlay(Context context, int approvalMs) {
        synchronized (LOCK) {
            return run(context, "appops set " + context.getPackageName() + " SYSTEM_ALERT_WINDOW allow",
                    approvalMs) == Outcome.RUNNING;
        }
    }

    /**
     * Android forgets an "Always allow" key after 7 days without a connection (adb_allowed_connection_time).
     * A daily empty command keeps it; it never offers the key, so the TV never asks because of it.
     */
    public static void keepAlive(Context context) {
        if (!prefs(context).getBoolean("allowed", false)) return;
        synchronized (LOCK) { run(context, "true", 0); }
    }

    /**
     * The README's command, with the APK as the class path. adbd runs it on a terminal and hangs that up as soon
     * as this shell exits, which can kill the child before nohup or setsid has taken effect. So ignore SIGHUP
     * first (the child inherits that), and give it a second to detach.
     */
    static String command(String apk) {
        String run = "app_process /system/bin NeoMiracast >neo-miracast.log 2>&1 </dev/null &";
        return "trap '' HUP; cd /data/local/tmp && export CLASSPATH='" + apk + "' && "
                + "if command -v setsid >/dev/null; then setsid nohup " + run + " else nohup " + run + " fi; sleep 1; echo started";
    }

    private static Outcome run(Context context, String command, int approvalMs) {
        SelfAdb adb;
        try { adb = new SelfAdb(SelfAdb.loadOrCreateKey(new File(context.getFilesDir(), "self-adb")), KEY_NAME); }
        catch (IOException error) { Log.w(TAG, "ADB key unavailable", error); return Outcome.FAILED; }
        boolean closed = true;
        for (int port : ports()) {
            try {
                String output = adb.shell("127.0.0.1", port, command, approvalMs);
                Log.i(TAG, "Self-ADB on port " + port + ": " + output.trim());
                prefs(context).edit().putBoolean("allowed", true).apply();
                return Outcome.RUNNING;
            } catch (SelfAdb.Failure failure) {
                Log.w(TAG, "Self-ADB: " + failure.getMessage());
                if (failure.rejected) return Outcome.NOT_ALLOWED;
                if (!failure.refused) closed = false;
            } catch (IOException error) {
                Log.w(TAG, "Self-ADB on port " + port, error);
                closed = false;
            }
        }
        return closed ? Outcome.ADB_CLOSED : Outcome.FAILED;
    }

    /** adbd's TCP port as the TV set it (adb tcpip or the firmware), then the usual 5555. */
    @android.annotation.SuppressLint("PrivateApi")
    private static Set<Integer> ports() {
        Set<Integer> ports = new LinkedHashSet<>();
        for (String name : new String[]{"service.adb.tcp.port", "persist.adb.tcp.port"}) {
            try {
                String value = (String) Class.forName("android.os.SystemProperties")
                        .getMethod("get", String.class, String.class).invoke(null, name, "");
                int port = Integer.parseInt(value == null ? "" : value.trim());
                if (port > 0 && port < 65536) ports.add(port);
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
        }
        ports.add(5555);
        return ports;
    }
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("miracast_helper", Context.MODE_PRIVATE);
    }
}
