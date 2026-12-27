package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Work mode's timer. It runs on after leaving it: an alarm opens this screen when the time is up, also over a shared
 * screen (the launcher holds the "display over other apps" permission that Android asks for there).
 */
public final class TimerActivity extends Activity {
    private static final String PREFS = "timer";
    private static final String KEY = "state";
    private static final int[] MINUTES = {1, 3, 5, 10, 15, 20, 30, 45, 60};
    private static final int FIRST_FOCUS = 3;
    private static final long MINUTE_MS = 60_000L;
    /** The TV slept through the end by more than this: nobody is waiting for the sound any more. */
    private static final long LATE_MS = 2 * MINUTE_MS;
    private static final int CHIMES = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private float density;
    private TimerState state;
    private TimerState.Phase shown;
    private TimerRing ring;
    private TextView title;
    private LinearLayout buttons;
    private AudioTrack chime;
    private int chimesLeft;
    private long lastLength = 10 * MINUTE_MS;
    private boolean resumed;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            if (resumed && state.phase() == TimerState.Phase.RUNNING) handler.postDelayed(this, 100);
        }
    };
    private final Runnable ringAgain = this::ringOnce;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        density = getResources().getDisplayMetrics().density;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(0, dp(28), 0, dp(36));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF2A1710, 0xFF0B0808}));
        title = new TextView(this);
        title.setTextColor(0xE6FFFFFF);
        title.setTextSize(24);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        ring = new TimerRing(this);
        LinearLayout.LayoutParams face = new LinearLayout.LayoutParams(-1, 0, 1);
        face.setMargins(0, dp(20), 0, dp(26));
        root.addView(ring, face);
        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        buttons.setClipChildren(false);
        root.addView(buttons, new LinearLayout.LayoutParams(-1, dp(46)));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // Read again each time: the alarm may have opened a second timer over a shared screen and ended this one there.
        state = TimerState.decode(prefs().getString(KEY, null), OpenOnStart.boot(this));
        shown = null;
        handler.removeCallbacks(tick);
        tick.run();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(tick);
        silence();
        // Left after the end: the next visit starts with a fresh one.
        if (state.phase() == TimerState.Phase.DONE) state.reset();
        save();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int dp(float n) {
        return Math.round(n * density);
    }

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    private void save() {
        prefs().edit().putString(KEY, state.encode(OpenOnStart.boot(this))).apply();
    }

    /** Every button ends here: keep the state, set the alarm to match, draw it. */
    private void changed() {
        save();
        schedule();
        handler.removeCallbacks(tick);
        tick.run();
    }

    private void schedule() {
        AlarmManager alarms = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (alarms == null) return;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, TimerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        alarms.cancel(open);
        if (state.phase() != TimerState.Phase.RUNNING) return;
        // Not a wake-up alarm: a TV that was switched off stays off.
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
                alarms.setExact(AlarmManager.ELAPSED_REALTIME, state.endsAt(), open);
            else alarms.set(AlarmManager.ELAPSED_REALTIME, state.endsAt(), open);
        } catch (SecurityException refused) {
            Log.w("TvHome.Timer", "no exact alarm", refused);
            alarms.set(AlarmManager.ELAPSED_REALTIME, state.endsAt(), open);
        }
    }

    private void refresh() {
        long now = now(), late = now - state.endsAt();
        if (state.finish(now)) {
            lastLength = state.total();
            if (late > LATE_MS) state.reset();
            else {
                chimesLeft = CHIMES;
                ringOnce();
            }
            save();
        }
        if (state.phase() != shown) {
            shown = state.phase();
            showButtons();
        }
        switch (state.phase()) {
            case RUNNING:
            case PAUSED:
                long left = state.left(now);
                ring.show(TimerState.text(left), (float) left / state.total(), left <= 10_000);
                break;
            case DONE:
                ring.show("00:00", 1f, true);
                break;
            default:
                ring.show(TimerState.text(focusedLength()), 1f, false);
                break;
        }
    }

    /** Before the start the ring shows the length under the focus. */
    private long focusedLength() {
        View focused = buttons.getFocusedChild();
        return focused != null && focused.getTag() instanceof Long ? (Long) focused.getTag() : MINUTES[FIRST_FOCUS] * MINUTE_MS;
    }

    private void showButtons() {
        buttons.removeAllViews();
        switch (state.phase()) {
            case RUNNING:
                title.setText(R.string.tool_timer);
                button(getString(R.string.timer_pause), () -> state.pause(now())).requestFocus();
                button(getString(R.string.timer_more), () -> state.add(MINUTE_MS, now()));
                button(getString(R.string.timer_stop), state::reset);
                break;
            case PAUSED:
                title.setText(R.string.timer_paused);
                button(getString(R.string.timer_resume), () -> state.resume(now())).requestFocus();
                button(getString(R.string.timer_more), () -> state.add(MINUTE_MS, now()));
                button(getString(R.string.timer_stop), state::reset);
                break;
            case DONE:
                title.setText(R.string.timer_done);
                button(getString(R.string.timer_ok), state::reset).requestFocus();
                button(getString(R.string.timer_again), () -> state.start(lastLength, now()));
                break;
            default:
                title.setText(R.string.timer_choose);
                for (int i = 0; i < MINUTES.length; i++) {
                    long length = MINUTES[i] * MINUTE_MS;
                    TextView button = button(getString(R.string.timer_minutes, MINUTES[i]), () -> state.start(length, now()));
                    button.setTag(length);
                    button.setOnFocusChangeListener((v, focused) -> {
                        if (focused && state.phase() == TimerState.Phase.IDLE) ring.show(TimerState.text(length), 1f, false);
                    });
                    if (i == FIRST_FOCUS) button.requestFocus();
                }
                break;
        }
    }

    private TextView button(String text, Runnable action) {
        TextView button = new TextView(this, null, 0, R.style.TopButton);
        button.setText(text);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setOnClickListener(v -> {
            silence();
            action.run();
            changed();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(42));
        lp.setMargins(dp(5), 0, dp(5), 0);
        buttons.addView(button, lp);
        return button;
    }

    // ---- the sound --------------------------------------------------------------------------------

    private void ringOnce() {
        if (chimesLeft-- <= 0) return;
        try {
            if (chime == null) chime = newChime();
            chime.stop();
            chime.reloadStaticData();
            chime.play();
        } catch (RuntimeException noSound) {
            Log.w("TvHome.Timer", "cannot play the chime", noSound);   // the screen still shows the end
            return;
        }
        handler.postDelayed(ringAgain, 2_600);
    }

    private void silence() {
        chimesLeft = 0;
        handler.removeCallbacks(ringAgain);
        if (chime != null) chime.release();
        chime = null;
    }

    /** Three soft bell notes going up, made here rather than shipped as a file. */
    private static AudioTrack newChime() {
        int rate = 44_100;
        double[] notes = {880.0, 1108.73, 1318.51};
        short[] samples = new short[rate * 2];
        for (int n = 0; n < notes.length; n++) {
            int from = n * rate * 22 / 100;
            for (int i = from; i < samples.length; i++) {
                double t = (double) (i - from) / rate;
                double wave = Math.sin(2 * Math.PI * notes[n] * t) + 0.3 * Math.sin(4 * Math.PI * notes[n] * t);
                double level = Math.min(1, t * 200) * Math.exp(-3.5 * t) * 0.2;
                samples[i] += (short) (wave * level * Short.MAX_VALUE);
            }
        }
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.length * 2).build();
        track.write(samples, 0, samples.length);
        return track;
    }
}
