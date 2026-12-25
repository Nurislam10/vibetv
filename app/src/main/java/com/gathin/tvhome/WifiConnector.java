package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.gathin.tvhome.miracast.HelperStarter;
import com.gathin.tvhome.miracast.MiracastClient;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Connects to a network picked in Home's Wi-Fi list. Android lets no ordinary app switch networks, so the shell
 * helper does it (NeoMiracast, WIFI_ commands). The password goes to it over a local socket, never into a command
 * line or the log. Without the helper, or for a network type it does not handle, the TV's own settings open.
 */
final class WifiConnector {
    enum Security { OPEN, PASSWORD, OTHER }
    enum Result { WAITING, CONNECTED, WRONG_PASSWORD, NOT_FOUND, FAILED }

    private static final long CONNECT_TIMEOUT_MS = 25_000;

    private WifiConnector() {
    }

    /** From ScanResult.capabilities, e.g. "[WPA2-PSK-CCMP][ESS]". WPA3-only, WEP and company networks are OTHER. */
    static Security security(String capabilities) {
        if (capabilities == null) return Security.OTHER;
        if (capabilities.contains("PSK")) return Security.PASSWORD;
        for (String other : new String[]{"SAE", "EAP", "WEP", "OWE", "WPA", "WAPI"})
            if (capabilities.contains(other)) return Security.OTHER;
        return Security.OPEN;
    }

    /** WPA takes 8 to 63 printable ASCII characters. */
    static boolean validPassword(String password) {
        return password.matches("[ -~]{8,63}");
    }

    static String hex(String text) {
        StringBuilder out = new StringBuilder();
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) out.append(String.format("%02x", b));
        return out.toString();
    }

    static void connect(Activity activity, String ssid, ScanResult result, String connectedSsid, Runnable openSettings) {
        Security security = result == null ? Security.OTHER : security(result.capabilities);
        if (ssid.equals(connectedSsid)) {
            openSettings.run();
            return;
        }
        if (security == Security.OTHER) {
            useSettings(activity, openSettings);
            return;
        }
        new Thread(() -> {
            // Also replaces a helper from an older version, which does not know these commands.
            HelperStarter.ensureRunning(activity.getApplicationContext(), 60_000);
            String[] reply = MiracastClient.command("WIFI_SAVED").split(" ");
            Set<String> saved = new HashSet<>(Arrays.asList(reply));
            activity.runOnUiThread(() -> {
                if (gone(activity)) return;
                if (!reply[0].equals("WIFI_OK")) useSettings(activity, openSettings);
                else if (security == Security.OPEN || saved.contains(hex(ssid)))
                    attempt(activity, ssid, null, connectedSsid);
                else askPassword(activity, ssid, null, "", connectedSsid);
            });
        }, "WifiConnector").start();
    }

    private static boolean gone(Activity activity) {
        return activity.isFinishing() || activity.isDestroyed();
    }

    private static void useSettings(Activity activity, Runnable openSettings) {
        toast(activity, activity.getString(R.string.network_use_settings));
        openSettings.run();
    }

    private static void toast(Context context, String text) {
        Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_LONG).show();
    }

    private static void askPassword(Activity activity, String ssid, Result failure, String typed, String previousSsid) {
        // Home's own glass panel, high enough that the TV's keyboard does not cover it.
        Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
        dialog.setContentView(R.layout.dialog_wifi_password);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        WindowManager.LayoutParams place = window.getAttributes();
        place.y = (int) (76 * activity.getResources().getDisplayMetrics().density);
        place.dimAmount = 0.6f;
        window.setAttributes(place);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        ((TextView) dialog.findViewById(R.id.title)).setText(ssid);
        TextView message = dialog.findViewById(R.id.message);
        message.setText(failure == null ? R.string.network_password : reason(failure));
        if (failure != null) message.setTextColor(0xFFFFB4A8);
        // The password stays visible: it is typed with a remote, letter by letter.
        EditText field = dialog.findViewById(R.id.password);
        View connect = dialog.findViewById(R.id.connect);
        connect.setOnClickListener(v -> {
            dialog.dismiss();
            attempt(activity, ssid, field.getText().toString(), previousSsid);
        });
        dialog.findViewById(R.id.cancel).setOnClickListener(v -> dialog.dismiss());
        // What was typed stays, so nobody has to enter it again when the password was not the problem.
        field.setText(typed);
        field.setSelection(typed.length());
        setReady(connect, validPassword(typed));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { setReady(connect, validPassword(text.toString())); }
        });
        field.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE && connect.isEnabled()) connect.performClick();
            return false;
        });
        dialog.show();
        field.requestFocus();
    }

    private static void setReady(View button, boolean ready) {
        button.setEnabled(ready);
        button.setFocusable(ready);
        button.setAlpha(ready ? 1f : 0.4f);
    }

    private static int reason(Result failure) {
        if (failure == Result.WRONG_PASSWORD) return R.string.network_password_wrong;
        return failure == Result.NOT_FOUND ? R.string.network_not_found : R.string.network_failed;
    }

    /** password null: a saved or open network. A failed attempt goes back to the network that was connected. */
    private static void attempt(Activity activity, String ssid, String password, String previousSsid) {
        toast(activity, activity.getString(R.string.network_connecting, ssid));
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            Result result = connectAndWait(app, ssid, password, previousSsid);
            // A weak access point drops out of single scans: wait until it is seen again and try once more.
            if (result == Result.NOT_FOUND && waitUntilSeen(app, ssid)) result = connectAndWait(app, ssid, password, previousSsid);
            Result end = result;
            activity.runOnUiThread(() -> {
                if (end == Result.CONNECTED) toast(app, app.getString(R.string.network_connected, ssid));
                else if ((password != null || end == Result.WRONG_PASSWORD) && !gone(activity))
                    askPassword(activity, ssid, end, password == null ? "" : password, previousSsid);
                else toast(app, ssid + ": " + app.getString(reason(end)));
            });
        }, "WifiConnector").start();
    }

    @SuppressWarnings("deprecation")
    private static Result connectAndWait(Context app, String ssid, String password, String previousSsid) {
        AtomicBoolean refused = new AtomicBoolean();
        BroadcastReceiver errors = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (!isInitialStickyBroadcast() && intent.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0)
                        == WifiManager.ERROR_AUTHENTICATING) refused.set(true);
            }
        };
        IntentFilter filter = new IntentFilter(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(errors, filter, Context.RECEIVER_EXPORTED);
        else app.registerReceiver(errors, filter);
        Result result = Result.FAILED;
        try {
            String reply = MiracastClient.command("WIFI_CONNECT " + hex(ssid) + (password == null ? "" : " " + hex(password)));
            if (reply.equals("WIFI_OK")) {
                WifiManager wifi = app.getSystemService(WifiManager.class);
                Progress progress = new Progress(ssid, previousSsid);
                long until = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS;
                result = Result.WAITING;
                while (result == Result.WAITING && SystemClock.elapsedRealtime() < until) {
                    SystemClock.sleep(500);
                    WifiInfo info = wifi.getConnectionInfo();
                    // The address comes last: a wrong password never gets that far.
                    boolean up = info != null && info.getSupplicantState() == SupplicantState.COMPLETED && info.getIpAddress() != 0;
                    result = progress.next(up ? info.getSSID() : null, refused.get());
                }
                if (result == Result.WAITING) result = Result.FAILED;
            }
            if (result != Result.CONNECTED)
                MiracastClient.command("WIFI_UNDO" + (previousSsid == null ? "" : " " + hex(previousSsid)));
        } finally {
            app.unregisterReceiver(errors);
        }
        Log.i("NeoNetwork", "Connect: " + result);
        return result;
    }

    /** Reads an attempt from the connected network, polled twice a second. */
    static final class Progress {
        private final String target, previous;
        private boolean left;

        Progress(String target, String previous) {
            this.target = "\"" + target + "\"";
            this.previous = previous == null ? null : "\"" + previous + "\"";
        }

        /** ssid: the connected network as WifiInfo gives it, quoted; null while there is none. */
        Result next(String ssid, boolean refused) {
            if (target.equals(ssid)) return Result.CONNECTED;
            if (refused) return Result.WRONG_PASSWORD;
            if (ssid == null) left = true;
            // Android went back by itself, without a refusal: it never found the new network.
            return left && ssid != null && ssid.equals(previous) ? Result.NOT_FOUND : Result.WAITING;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean waitUntilSeen(Context app, String ssid) {
        WifiManager wifi = app.getSystemService(WifiManager.class);
        long asked = SystemClock.elapsedRealtime();
        try {
            wifi.startScan();
            while (SystemClock.elapsedRealtime() < asked + 12_000) {
                SystemClock.sleep(1000);
                for (ScanResult seen : wifi.getScanResults())
                    if (ssid.equals(seen.SSID) && seen.timestamp / 1000 > asked) return true;
            }
        } catch (SecurityException noPermission) {
            Log.w("NeoNetwork", "Wi-Fi scan denied", noPermission);
        }
        return false;
    }
}
