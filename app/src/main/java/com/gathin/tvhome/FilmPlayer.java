package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.Collections;

/**
 * Plays a page's film outside the page. A page is drawn in the interface's 1080p layer, which a 4K TV stretches; a
 * SurfaceView goes to the panel as video, as in the film apps. Only for a film whose own address the page gives openly.
 */
@OptIn(markerClass = UnstableApi.class)
final class FilmPlayer extends FrameLayout implements Player.Listener {
    interface Listener {
        void state(boolean playing, double at, double length, boolean ended);
        void failed();
    }

    private static final String TAG = "TvHome.Film";
    private static final int BUFFER_BYTES = 24 << 20;   // it lies in the app's heap, and this TV gives an app 128 MB

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SurfaceView surface;
    private final Listener listener;
    private final ExoPlayer player;
    private float shape;
    private boolean released;
    private final Runnable tick = this::report;

    FilmPlayer(Context context, String url, String agent, String origin, double from, Listener listener) {
        super(context);
        this.listener = listener;
        setBackgroundColor(0xFF000000);
        surface = new SurfaceView(context);
        addView(surface, new LayoutParams(-1, -1, Gravity.CENTER));
        // What the page itself would send, but no cookies: a redirect could take them to another site.
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(agent)
                .setDefaultRequestProperties(Collections.singletonMap("Referer", origin + "/"));
        player = new ExoPlayer.Builder(context, new DefaultRenderersFactory(context).setEnableDecoderFallback(true))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 40_000, 1_500, 3_000)
                        .setTargetBufferBytes(BUFFER_BYTES).setPrioritizeTimeOverSizeThresholds(false).build())
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.addListener(this);
        player.setVideoSurfaceView(surface);
        player.setMediaItem(MediaItem.fromUri(url), Math.round(from * 1000));
        player.setPlayWhenReady(true);
        player.prepare();
    }

    /** The same words as for the page's script. */
    void tell(String what) {
        if (released) return;
        if (what.equals("toggle")) player.setPlayWhenReady(!player.getPlayWhenReady());
        else if (what.equals("pause")) player.pause();
        else if (what.startsWith("to ")) player.seekTo(Math.round(Double.parseDouble(what.substring(3)) * 1000));
        report();
    }

    void release() {
        released = true;
        handler.removeCallbacks(tick);
        player.release();
    }

    private void report() {
        handler.removeCallbacks(tick);
        if (released) return;
        long length = player.getDuration();
        handler.postDelayed(tick, 1000);
        listener.state(player.isPlaying(), player.getCurrentPosition() / 1000.0,
                length == C.TIME_UNSET ? 0 : length / 1000.0, player.getPlaybackState() == Player.STATE_ENDED);
    }

    @Override public void onIsPlayingChanged(boolean playing) {
        report();
    }

    @Override public void onPlaybackStateChanged(int state) {
        report();
    }

    @Override public void onPlayerError(PlaybackException error) {
        Log.w(TAG, "back to the page's player: " + error.getErrorCodeName());
        if (!released) listener.failed();
    }

    @Override public void onVideoSizeChanged(VideoSize size) {
        if (size.width == 0 || size.height == 0) return;
        Log.i(TAG, "film " + size.width + "x" + size.height);
        shape = size.width * size.pixelWidthHeightRatio / size.height;
        fit();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        post(this::fit);
    }

    private void fit() {
        int w = getWidth(), h = getHeight();
        if (shape == 0 || w == 0 || h == 0) return;
        LayoutParams place = (LayoutParams) surface.getLayoutParams();
        place.width = Math.min(w, Math.round(h * shape));
        place.height = Math.min(h, Math.round(w / shape));
        surface.setLayoutParams(place);
    }
}
