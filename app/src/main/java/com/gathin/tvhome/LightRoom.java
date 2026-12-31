package com.gathin.tvhome;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.view.View;

import com.gathin.tvhome.airplay.AirPlayService;

/**
 * Keeps the launcher's own screens inside the light (EdgeLight), so that it covers no film, time bar or button of them.
 * The light is in another process, which tells its size with AirPlayService's status.
 */
final class LightRoom {
    /** Pixels on each side, as last told. */
    private static int side;

    private LightRoom() {
    }

    static int side() {
        return side;
    }

    static float heard(Context context, Intent status) {
        float part = status.getFloatExtra("light", 0f);
        side = Math.round(part * context.getResources().getDisplayMetrics().heightPixels);
        return part;
    }

    /** For an activity's onCreate, after setContentView. */
    static void keep(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        BroadcastReceiver statuses = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                heard(context, intent);
                fit(content);
            }
        };
        fit(content);
        content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Pre-33 branch; newer devices use NOT_EXPORTED.
            @Override public void onViewAttachedToWindow(View v) {
                IntentFilter filter = new IntentFilter(AirPlayService.STATUS);
                if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(statuses, filter, Context.RECEIVER_NOT_EXPORTED);
                else activity.registerReceiver(statuses, filter);
                activity.sendBroadcast(new Intent(AirPlayService.REQUEST_STATUS).setPackage(activity.getPackageName()));
            }

            @Override public void onViewDetachedFromWindow(View v) {
                activity.unregisterReceiver(statuses);
            }
        });
    }

    private static void fit(View content) {
        if (content.getPaddingLeft() != side) content.setPadding(side, side, side, side);
    }
}
