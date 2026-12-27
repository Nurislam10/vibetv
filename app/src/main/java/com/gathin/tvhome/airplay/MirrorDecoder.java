/* SPDX-License-Identifier: GPL-3.0-or-later
 * MediaCodec feed/drain logic adapted from jqssun/android-airplay-server VideoRenderer.
 */
package com.gathin.tvhome.airplay;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaCodecInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Hardware AVC/HEVC decoder with a periodic output drain, including when the sender's screen is still. */
public final class MirrorDecoder {
    private MediaCodec codec;
    private Surface surface;
    // Volatile: the readout must not wait for the lock, which a stalled codec can hold.
    private volatile int width = 1920;
    private volatile int height = 1080;
    private boolean firstPicture;
    private boolean closed;
    private byte[] pendingConfig;
    private static final int BACKLOG_BYTES = 16 * 1024 * 1024;
    /** Pictures since the last key frame, kept while the viewer opens: a gap would smear the picture. */
    private final java.util.ArrayDeque<Packet> backlog = new java.util.ArrayDeque<>();
    private int backlogBytes;
    private boolean replaying;
    private volatile boolean codecH265;
    /** The viewer's surface is gone but the codec lives on, drawing nothing. */
    private boolean parked;
    private SurfaceTexture placeholderTexture;
    private Surface placeholder;
    /** The viewer was closed in the middle of a session, so a new codec starts without waiting for it. */
    private boolean away;
    private android.media.ImageReader awayReader;
    /** Newest decoded picture not drawn yet: shown first when the viewer returns, as a still screen sends no more. */
    private int held = -1;
    private static final class Packet {
        final byte[] data; final long time; final boolean h265;
        Packet(byte[] data, long time, boolean h265) { this.data = data; this.time = time; this.h265 = h265; }
    }
    private final HandlerThread thread = new HandlerThread("AirPlayVideoOutput",
            android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final MediaCodec.BufferInfo outputInfo = new MediaCodec.BufferInfo();
    private final Handler drainHandler;
    /** Smooth mode: pictures wait here so that short network pauses do not show. */
    static final int SMOOTH_MS = 150;
    private volatile boolean smooth;
    private final PlayoutClock clock = new PlayoutClock(SMOOTH_MS * 1_000_000L);
    private final FrameQueue waiting = new FrameQueue(BACKLOG_BYTES);
    private int session;
    /** The sender left, and the codec is still to be released. */
    private volatile boolean ended;
    private final StreamSpeed speed = new StreamSpeed();
    private Runnable frameListener = () -> {};
    private Runnable lostListener = () -> {};
    /** When undecodable pictures started arriving with no codec (no IDR to restart from); 0 = not waiting. */
    private long waitingForKeySince;
    private boolean lostReported;
    /** False while another screen covers the viewer: decode on, but draw nothing. */
    private boolean visible = true;
    private final Runnable drainTask = new Runnable() {
        @Override public void run() {
            synchronized (MirrorDecoder.this) {
                if (closed || codec == null) return;
                try { drain(); }
                catch (RuntimeException e) { Log.w("NeoAirPlay", "Output failed", e); resetCodec(); }
                if (codec != null) drainHandler.postDelayed(this, 4);
            }
        }
    };

    public MirrorDecoder() {
        thread.start();
        drainHandler = new Handler(thread.getLooper());
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
            waiting.run();
        }, "AirPlayPlayout").start();
    }
    public StreamSpeed speed() { return speed; }
    /** For the readout, e.g. "23,4 Мбит/с · 58 кадр/с · 3840×2160 HEVC". */
    public String speedLine() { return speed.line(width, height, codecH265); }
    public synchronized void onFrame(Runnable listener) { frameListener = listener; }
    /** The stream cannot resume by itself: senders do not repeat key frames. Called on a native thread. */
    public synchronized void onLost(Runnable listener) { lostListener = listener; }
    /** The viewer was closed and has not come back. */
    public synchronized boolean away() { return away; }
    /** Covering the viewer must not drop the codec: only a key frame could start it again. */
    public synchronized void visible(boolean value) { visible = value; }
    /** Release a surface that is going away, unless a newer viewer has already taken over. */
    public synchronized void detach(Surface old) { 
        if (old == null || surface != old) return;
        surface = null;
        waitingForKeySince = 0;
        away = true;
        if (codec == null) return;
        try {
            if (placeholder == null) {
                placeholderTexture = new SurfaceTexture(false);
                placeholderTexture.setDefaultBufferSize(16, 16);
                placeholder = new Surface(placeholderTexture);
            }
            codec.setOutputSurface(placeholder);
            parked = true;
        } catch (RuntimeException e) {
            Log.w("NeoAirPlay", "Cannot keep decoder without a viewer", e);
            resetCodec();
        }
    }
    public synchronized void surface(Surface next) {
        waitingForKeySince = 0;
        if (next != null) away = false;
        if (surface == next) return;
        if (parked && codec != null && next != null && next.isValid()) {
            try {
                codec.setOutputSurface(next);
                surface = next;
                parked = false;
                clearBacklog(); // already decoded
                return;
            } catch (RuntimeException e) { Log.w("NeoAirPlay", "Cannot move decoder to the viewer", e); }
        }
        resetCodec();
        surface = next;
        if (next != null && next.isValid()) drainHandler.post(this::replay);
    }
    private synchronized void replay() {
        if (replaying || surface == null || !surface.isValid()) return;
        replaying = true;
        try {
            Packet p;
            // present() appends while this runs (queue() releases the lock), so order is preserved.
            while ((p = backlog.poll()) != null) {
                backlogBytes -= p.data.length;
                decode(p.data, p.time, p.h265);
            }
            clearBacklog();
        } finally { replaying = false; }
    }
    private void clearBacklog() { backlog.clear(); backlogBytes = 0; }
    private void keep(byte[] data, long time, boolean h265, boolean key) {
        if (key) clearBacklog();
        else if (backlog.isEmpty() && !replaying) return;
        if (backlogBytes + data.length > BACKLOG_BYTES) { clearBacklog(); return; }
        backlog.add(new Packet(data.clone(), time, h265));
        backlogBytes += data.length;
    }
    /** Set only between sessions. */
    public void smooth(boolean value) { smooth = value; }
    /** Queued like the pictures: those before it still have the old size. */
    public void resolution(int w, int h) {
        if (ended) finishEnd();
        if (smooth) later(() -> resize(w, h), System.nanoTime(), 0);
        else resize(w, h);
    }
    public void feed(byte[] data, long timeNs, boolean h265) {
        if (ended) finishEnd();
        if (!smooth) { present(data, timeNs, h265); return; }
        long due;
        synchronized (clock) { due = clock.due(timeNs, System.nanoTime()); }
        byte[] kept = data.clone();
        later(() -> present(kept, timeNs, h265), due, kept.length);
    }
    private void later(Runnable task, long due, int size) {
        final int current;
        synchronized (this) { current = session; }
        waiting.add(() -> {
            // A picture taken from the queue just before a reset must not start the next session.
            synchronized (MirrorDecoder.this) { if (session == current) task.run(); }
        }, due, size);
    }
    private synchronized void resize(int w, int h) {
        if (width != w || height != h) { resetCodec(); clearBacklog(); }
        width = w;
        height = h;
    }

    private synchronized void present(byte[] data, long timeNs, boolean h265) {
        if (closed || data.length == 0) return;
        if (replaying) { keep(data, timeNs, h265, false); return; }
        if (!backlog.isEmpty() && surface != null && surface.isValid()) replay();
        decode(data, timeNs, h265);
    }

    private void decode(byte[] data, long timeNs, boolean h265) {
        if (closed) return;
        if (codecH265 != h265) {
            resetCodec();
            pendingConfig = null;
            codecH265 = h265;
        }
        long types = AnnexB.types(data, h265);
        // Save parameter sets received before the viewer's surface exists.
        if (AnnexB.configOnly(types, h265)) {
            if (AnnexB.sps(types, h265) || pendingConfig == null) pendingConfig = data.clone();
            else {
                byte[] both = java.util.Arrays.copyOf(pendingConfig, pendingConfig.length + data.length);
                System.arraycopy(data, 0, both, pendingConfig.length, data.length);
                if (both.length < 64 * 1024) pendingConfig = both;
            }
        }
        boolean viewer = surface != null && surface.isValid();
        if (!viewer) {
            // Also while parked: lets the picture restart if the codec cannot move to the next viewer.
            if (!replaying) keep(data, timeNs, h265, AnnexB.key(types, h265));
            if (!parked && (!away || awaySurface() == null)) return;
        }
        try {
            if (codec == null) {
                if (!AnnexB.startsDecoder(types, h265)) {
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (waitingForKeySince == 0) waitingForKeySince = now;
                    else if (!lostReported && now - waitingForKeySince > 3000) {
                        lostReported = true;
                        lostListener.run();
                    }
                    return;
                }
                waitingForKeySince = 0;
                lostReported = false;
                String mime = h265 ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
                Log.i("NeoAirPlay", "Decoder " + mime + " " + width + "x" + height);
                codec = MediaCodec.createDecoderByType(mime);
                MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, 60);
                format.setInteger(MediaFormat.KEY_PRIORITY, 0);
                format.setFloat(MediaFormat.KEY_OPERATING_RATE, 60);
                if (Build.VERSION.SDK_INT >= 30 && codec.getCodecInfo()
                        .getCapabilitiesForType(mime)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency))
                    format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(Math.min(width * height * 3 / 4, 4 * 1024 * 1024), 2 * 1024 * 1024));
                codec.configure(format, viewer ? surface : awaySurface(), null, 0);
                parked = !viewer;
                codec.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                codec.start();
                drainHandler.post(drainTask);
                if (pendingConfig != null && !AnnexB.configOnly(types, h265) && !queue(pendingConfig, timeNs)) return;
            }
            if (queue(data, timeNs)) drain();
        } catch (IOException | RuntimeException e) {
            Log.w("NeoAirPlay", "AVC decoder reset", e);
            // Keep SPS/PPS so the next IDR can recover without restarting the AirPlay server.
            resetCodec();
        }
    }

    /** False when the codec was replaced or released while waiting. */
    private boolean queue(byte[] data, long timeNs) {
        // Drain before waiting: a full output queue can prevent the codec returning input buffers.
        // Hardware startup/format renegotiation can take hundreds of milliseconds on this TV.
        // Be patient once playing: killing the codec on a brief stall freezes the picture until a key frame,
        // which senders do not repeat. TCP holds the stream back meanwhile.
        final MediaCodec active = codec;
        drain();
        long deadline = android.os.SystemClock.elapsedRealtime() + (firstPicture ? 5000 : 1500);
        do {
            int input = codec.dequeueInputBuffer(0);
            if (input >= 0) {
                ByteBuffer buffer = codec.getInputBuffer(input);
                if (buffer == null || buffer.capacity() < data.length)
                    throw new IllegalStateException("Video packet exceeds decoder capacity");
                buffer.clear();
                buffer.put(data);
                codec.queueInputBuffer(input, 0, data.length, timeNs / 1000,
                        AnnexB.configOnly(AnnexB.types(data, codecH265), codecH265) ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0);
                return true;
            }
            drain();
            // Release the lock: the output drain and the UI thread must not wait for this stall.
            try { wait(3); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
            if (codec != active) return false;
        } while (android.os.SystemClock.elapsedRealtime() < deadline);
        throw new IllegalStateException("Video input queue full");
    }

    private void drain() {
        int latest = -1;
        for (int count = 0; count < 32; count++) {
            int output = codec.dequeueOutputBuffer(outputInfo, 0);
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
            if (output < 0) break;
            // Surface decoders can report size 0 even for a displayable frame (no CPU output buffer).
            boolean picture = (outputInfo.flags & (MediaCodec.BUFFER_FLAG_CODEC_CONFIG
                    | MediaCodec.BUFFER_FLAG_END_OF_STREAM)) == 0;
            if (!picture) { codec.releaseOutputBuffer(output, false); continue; }
            // Keep decoding every compressed frame (H.264 reference frames are needed),
            // but display only the newest ready image instead of replaying a stale backlog.
            if (latest >= 0) codec.releaseOutputBuffer(latest, false);
            latest = output;
        }
        if (latest >= 0) {
            if (held >= 0) codec.releaseOutputBuffer(held, false);
            held = latest;
        }
        if (held >= 0 && visible && surface != null) {
            int picture = held;
            held = -1;
            codec.releaseOutputBuffer(picture, true);
            speed.drawn();
            if (!firstPicture) { firstPicture = true; frameListener.run(); }
        }
    }

    /**
     * Where a codec started without a viewer draws (nothing is ever drawn there). It asks for the same buffer usage
     * as a SurfaceView, because a codec cannot move to a surface that needs more than its first one did.
     */
    private Surface awaySurface() {
        if (Build.VERSION.SDK_INT < 29) return null;
        if (awayReader == null) {
            long composerOverlay = 1L << 11; // HardwareBuffer.USAGE_COMPOSER_OVERLAY, public since API 33
            try {
                awayReader = android.media.ImageReader.newInstance(16, 16, android.graphics.ImageFormat.PRIVATE, 2,
                        android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | composerOverlay);
            } catch (RuntimeException e) {
                Log.w("NeoAirPlay", "Cannot decode without a viewer", e);
                return null;
            }
        }
        return awayReader.getSurface();
    }

    /** Returns at once, without a lock. {@link #finishEnd} does the work, at the latest before the next session's data. */
    public void end() { ended = true; }
    public synchronized void finishEnd() { if (ended) reset(); }
    public synchronized void reset() {
        session++;
        waiting.clear();
        synchronized (clock) { clock.reset(); }
        resetCodec();
        speed.reset();
        away = false;
        pendingConfig = null;
        clearBacklog();
        ended = false; // last: feed() reads it without the lock
    }
    private void resetCodec() {
        drainHandler.removeCallbacks(drainTask);
        if (codec != null) {
            try { codec.stop(); } catch (RuntimeException ignored) {}
            try { codec.release(); } catch (RuntimeException ignored) {}
            codec = null;
        }
        held = -1;
        firstPicture = false;
        parked = false;
        waitingForKeySince = 0;
    }
    public synchronized void close() {
        reset();
        closed = true;
        surface = null;
        pendingConfig = null;
        if (placeholder != null) { placeholder.release(); placeholderTexture.release(); placeholder = null; }
        if (awayReader != null) { awayReader.close(); awayReader = null; }
        waiting.close();
        thread.quitSafely();
    }
}
