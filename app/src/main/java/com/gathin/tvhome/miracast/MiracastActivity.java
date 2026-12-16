/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.WindowManager;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** MediaTek decodes to its hardware video plane; this opaque activity clears the UI plane. */
public final class MiracastActivity extends Activity {
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private boolean closed;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            io.execute(() -> {
                String state = MiracastClient.command("STATUS");
                main.post(() -> {
                    if (closed) return;
                    if (!"PLAYING".equals(state) && !"CONNECTING".equals(state)) finish();
                    else main.postDelayed(this, 500);
                });
            });
        }
    };
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        View clear = new View(this);
        clear.setBackgroundColor(Color.TRANSPARENT);
        setContentView(clear);
        main.post(poll);
    }
    @Override public void onBackPressed() {
        io.execute(() -> MiracastClient.command("STOP"));
        super.onBackPressed();
    }
    @Override protected void onDestroy() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        io.shutdown();
        super.onDestroy();
    }
}
