/* SPDX-License-Identifier: GPL-3.0-or-later */
import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * One sender at a time: when to start, end and restart a Miracast session. Main thread only, except state().
 * No Android classes, so the order of events seen on the TV can be replayed in a unit test.
 *
 * MediaTek's RTSP start blocks until it plays or gives up (16 s to 112 s seen on a dead link), and any other WFD
 * call made meanwhile waits for it. So while a start runs, WFD calls are kept for later instead of being made.
 */
final class MiracastSession {
    interface Tv {
        /** Starts RTSP on another thread, then answers on the main thread: true when it plays. */
        void rtspStart(String address, Consumer<Boolean> done);
        void rtspStop();
        void clientStart() throws Exception;
        void clientStop();
        /** Asks for the Wi-Fi Direct group to be removed. */
        void dropGroup();
        /** Makes the TV visible to senders again. */
        void listen();
        /** Leaves the router while a session plays, and goes back after it. */
        void leaveRouter();
        void joinRouter();
        void later(Runnable action, long delayMs);
        void log(String text);
    }
    private static final int DROP_AGAIN_TICKS = 30;
    private final Tv tv;
    private final ArrayDeque<Runnable> afterStart = new ArrayDeque<>();
    private volatile String state = "OFF";
    private boolean enabled, active, clientStarted;
    /** An RTSP start is running; it outlives STOP. */
    private boolean starting;
    /** During this start: the group went away, or the sender closed the session. */
    private boolean linkLost, endAfterStart;
    /** The last session is over but its group is still reported; connecting to it would block for minutes. */
    private boolean groupEnding;
    private boolean groupFormed, offRouter;
    private int endingTicks, run;

    MiracastSession(Tv tv) { this.tv = tv; }
    String state() { return state; }
    void fail(String error) { state = error; }
    boolean enabled() { return enabled; }
    boolean wantsPeer() { return enabled && !active && !starting && !groupEnding; }
    boolean canListen() { return enabled && !groupFormed && !groupEnding && (!active || linkLost); }
    /** A sender may join again within two seconds of leaving, so watch closely until the old group is gone. */
    long tickMs() { return groupEnding ? 300 : 1000; }

    void start() {
        if (enabled) return;
        enabled = true;
        groupFormed = false;
        state = "STARTING";
        int current = run;
        whenFree(() -> {
            if (current != run) return;
            clientStarted = true;
            try { tv.clientStart(); }
            catch (Exception error) {
                state = "ERROR:" + error.getClass().getSimpleName();
                tv.log(error.toString());
                return;
            }
            tv.later(() -> {
                if (current != run) return;
                if (state.equals("STARTING")) state = "READY";
                tv.listen();
            }, 2500);
        });
    }
    void stop() {
        run++;
        enabled = active = groupEnding = false;
        state = "OFF";
        joinRouter();
        whenFree(() -> {
            tv.rtspStop();
            if (clientStarted) tv.clientStop();
            clientStarted = false;
        });
    }
    void connect(String address) {
        if (!wantsPeer()) return;
        active = starting = groupFormed = true;
        linkLost = endAfterStart = false;
        state = "CONNECTING";
        int current = run;
        tv.rtspStart(address, playing -> started(current, playing));
    }
    private void started(int startedRun, boolean playing) {
        starting = false;
        if (startedRun == run && active) {
            if (playing && !endAfterStart) { playing(); linkLost = false; }
            // After a failure on a lost link, a group reported now is a new one: keep it and connect to it.
            else end(playing ? "closed by the sender" : "RTSP start failed", playing || !linkLost);
        }
        while (!starting && !afterStart.isEmpty()) afterStart.remove().run();
    }
    /** What the TV reports about the Wi-Fi Direct group, every tick. */
    void group(boolean formed) {
        if (!enabled) return;
        groupFormed = formed;
        if (formed) {
            if (groupEnding && ++endingTicks % DROP_AGAIN_TICKS == 0) tv.dropGroup();
            return;
        }
        groupEnding = false;
        if (!active) return;
        if (!starting) { end("Wi-Fi Direct group gone", false); return; }
        // Let the running start be: MediaTek keeps trying, and plays if the sender comes back on the same address.
        if (!linkLost) tv.log("Wi-Fi Direct group gone while connecting");
        linkLost = true;
        if (state.equals("CONNECTING")) state = "READY";
    }
    void event(String event) {
        if (!active) return; // the echo of our own stop
        if (event.contains("PLAY-SUCCESS")) {
            playing();
            linkLost = endAfterStart = false;
        } else if (event.contains("TEARDOWN") || event.contains("TERMINATE") || event.contains("RTP_ERR")) {
            if (starting) endAfterStart = true;
            else end(event, !event.contains("RTP_ERR"));
        }
    }
    private void end(String reason, boolean dropGroup) {
        tv.log("Session ended: " + reason);
        active = false;
        state = "READY";
        joinRouter();
        tv.rtspStop();
        if (dropGroup) {
            groupEnding = true;
            endingTicks = 0;
            tv.dropGroup();
        }
        tv.listen();
    }
    /**
     * The TV has one radio. With the router on 5 GHz and the sender's group on 2.4 GHz it lost packets every half
     * second and the sound broke up, so the sender gets the radio to itself.
     */
    private void playing() {
        state = "PLAYING";
        if (offRouter) return;
        offRouter = true;
        tv.leaveRouter();
    }
    private void joinRouter() {
        if (!offRouter) return;
        offRouter = false;
        tv.joinRouter();
    }
    private void whenFree(Runnable action) {
        if (starting) afterStart.add(action);
        else action.run();
    }
}
