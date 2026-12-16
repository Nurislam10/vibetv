/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

/** Opens Android's confirmation screen; never silently removes an app or its data. */
final class AppRemoval {
    private AppRemoval() {}

    static boolean canRemove(Context context, String pkg) {
        if (pkg == null || pkg.equals(context.getPackageName())) return false;
        try {
            ApplicationInfo app = context.getPackageManager().getApplicationInfo(pkg, 0);
            return (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0;
        } catch (PackageManager.NameNotFoundException unavailable) { return false; }
    }

    static void request(Activity activity, String pkg) {
        if (!canRemove(activity, pkg)) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_UNINSTALL_PACKAGE,
                    Uri.fromParts("package", pkg, null)));
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            Intent info = SystemSettings.appInfo(activity, pkg);
            if (info != null) {
                try { activity.startActivity(info); return; }
                catch (android.content.ActivityNotFoundException | SecurityException ignored) {}
            }
            Toast.makeText(activity, R.string.app_uninstall_failed, Toast.LENGTH_LONG).show();
        }
    }
}
