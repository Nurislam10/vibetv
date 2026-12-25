import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Replays what the TV's log showed on 2026-12-26, when Windows could cast once and then not again. */
public final class MiracastSessionTest {
    private static final String PC = "192.168.137.1";
    private static final class FakeTv implements MiracastSession.Tv {
        final List<String> calls = new ArrayList<>();
        final List<Runnable> delayed = new ArrayList<>();
        Consumer<Boolean> running;
        private void call(String name) {
            // On the TV, a WFD call made during an RTSP start blocks the main thread until the start is over.
            if (running != null) throw new AssertionError(name + " during an RTSP start");
            calls.add(name);
        }
        void finishStart(boolean playing) {
            Consumer<Boolean> done = running;
            running = null;
            done.accept(playing);
        }
        @Override public void rtspStart(String address, Consumer<Boolean> done) { call("start " + address); running = done; }
        @Override public void rtspStop() { call("rtspStop"); }
        @Override public void clientStart() { call("clientStart"); }
        @Override public void clientStop() { call("clientStop"); }
        @Override public void dropGroup() { calls.add("dropGroup"); }
        @Override public void listen() { calls.add("listen"); }
        @Override public void leaveRouter() { calls.add("leaveRouter"); }
        @Override public void joinRouter() { calls.add("joinRouter"); }
        @Override public void later(Runnable action, long delayMs) { delayed.add(action); }
        @Override public void log(String text) {}
        int count(String name) { return java.util.Collections.frequency(calls, name); }
    }
    private final FakeTv tv = new FakeTv();
    private final MiracastSession session = new MiracastSession(tv);

    /** One tick of the helper: the group's state, and a connection attempt when there is a group. */
    private void tick(boolean formed) {
        session.group(formed);
        if (formed) session.connect(PC);
    }
    private void switchOn() {
        session.start();
        tv.delayed.remove(0).run();
        assertEquals("READY", session.state());
    }
    private void play() {
        tick(true);
        assertEquals("CONNECTING", session.state());
        session.event("[WFD-RTSP-PLAY-SUCCESS]");
        tv.finishStart(true);
        assertEquals("PLAYING", session.state());
    }

    @Test public void senderCanComeBackAfterItDisconnects() {
        switchOn();
        play();
        session.event("[WFD-RTSP-TEARDOWN-SUCCESS]");
        assertEquals("READY", session.state());
        assertEquals(1, tv.count("dropGroup"));
        // The old group is still reported for a while: the attempt that used to block for 16 to 112 seconds.
        for (int i = 0; i < 5; i++) tick(true);
        assertEquals(1, tv.count("start " + PC));
        assertFalse(session.canListen());
        tick(false);
        assertTrue(session.canListen());
        play();
        assertEquals(2, tv.count("start " + PC));
    }
    @Test public void aLostGroupDuringStartDoesNotKillTheSessionThatFollows() {
        switchOn();
        tick(true);
        tick(false); // FakeTv fails here if the session stops RTSP now, as the old helper did
        assertEquals("READY", session.state());
        assertTrue(session.canListen());
        tick(true);
        session.event("[WFD-RTSP-PLAY-SUCCESS]");
        tv.finishStart(true);
        tick(true);
        assertEquals("PLAYING", session.state());
        assertEquals(0, tv.count("rtspStop"));
        assertFalse(session.canListen());
    }
    @Test public void aFailedStartLeavesTheTvVisible() {
        switchOn();
        tick(true);
        tv.finishStart(false);
        assertEquals("READY", session.state());
        assertEquals(1, tv.count("dropGroup"));
        tick(false);
        assertTrue(session.canListen());
        assertTrue(session.wantsPeer());
    }
    @Test public void aNewGroupIsKeptWhenTheStartOnTheOldOneFails() {
        switchOn();
        tick(true);
        tick(false);
        tick(true);
        tv.finishStart(false);
        assertEquals(0, tv.count("dropGroup"));
        tick(true);
        assertEquals("CONNECTING", session.state());
    }
    @Test public void switchingOffAndOnDuringAStartWaitsForIt() {
        switchOn();
        tick(true);
        session.stop();
        assertEquals("OFF", session.state());
        session.start();
        assertEquals("STARTING", session.state());
        assertEquals(1, tv.count("clientStart"));
        tick(true);
        tv.finishStart(true); // nobody wants this one any more
        assertEquals("STARTING", session.state());
        assertEquals(List.of("rtspStop", "clientStop", "clientStart"),
                tv.calls.subList(tv.calls.size() - 3, tv.calls.size()));
        tv.delayed.remove(0).run();
        assertEquals("READY", session.state());
    }
    @Test public void senderThatLeavesDuringTheStartIsNotShownAsPlaying() {
        switchOn();
        tick(true);
        session.event("[WFD-RTSP-TEARDOWN-SUCCESS]");
        tv.finishStart(true);
        assertEquals("READY", session.state());
        assertEquals(1, tv.count("rtspStop"));
    }
    @Test public void theEchoOfOurOwnStopIsIgnored() {
        switchOn();
        play();
        session.event("[RTP_ERR]");
        assertEquals(0, tv.count("dropGroup"));
        session.event("[WFD-RTSP-TEARDOWN-SUCCESS]");
        assertEquals(1, tv.count("rtspStop"));
        tick(true); // same group: the link was fine, so try it again
        assertEquals("CONNECTING", session.state());
    }
    @Test public void theRouterIsLeftOnlyWhileASessionPlays() {
        switchOn();
        tick(true);
        assertEquals(0, tv.count("leaveRouter"));
        session.event("[WFD-RTSP-PLAY-SUCCESS]");
        tv.finishStart(true);
        assertEquals(1, tv.count("leaveRouter"));
        assertEquals(0, tv.count("joinRouter"));
        session.event("[WFD-RTSP-TEARDOWN-SUCCESS]");
        assertEquals(1, tv.count("joinRouter"));
        session.stop();
        assertEquals(1, tv.count("joinRouter"));
    }
    @Test public void theRouterComesBackHoweverTheSessionEnds() {
        switchOn();
        play();
        tick(false); // the sender walked away
        assertEquals(1, tv.count("joinRouter"));
        play();
        session.stop();
        assertEquals(2, tv.count("joinRouter"));
        session.start();
        tv.delayed.remove(0).run();
        tick(true);
        session.event("[WFD-RTSP-PLAY-SUCCESS]");
        session.stop(); // before the start has returned
        assertEquals(3, tv.count("joinRouter"));
        tv.finishStart(true);
        assertEquals(3, tv.count("leaveRouter"));
    }
    @Test public void aGroupThatWillNotGoIsRemovedAgain() {
        switchOn();
        play();
        session.event("[WFD-RTSP-TEARDOWN-SUCCESS]");
        for (int i = 0; i < 30; i++) tick(true);
        assertEquals(2, tv.count("dropGroup"));
    }
}
