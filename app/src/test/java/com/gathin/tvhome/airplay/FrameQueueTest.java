package com.gathin.tvhome.airplay;

import org.junit.Test;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public final class FrameQueueTest {
    @Test(timeout = 5000) public void runsInOrderAndNotBeforeTime() throws Exception {
        FrameQueue queue = new FrameQueue(1000);
        Thread thread = new Thread(queue);
        thread.start();
        List<Integer> seen = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(1);
        long due = System.nanoTime() + 50_000_000L;
        long[] ran = new long[1];
        queue.add(() -> { ran[0] = System.nanoTime(); seen.add(1); }, due, 10);
        queue.add(() -> { seen.add(2); done.countDown(); }, due, 10);
        assertTrue(done.await(2, TimeUnit.SECONDS));
        assertTrue(ran[0] >= due);
        assertEquals(List.of(1, 2), seen);
        queue.close();
        thread.join();
    }
    @Test(timeout = 5000) public void aFullQueueHoldsTheReceiverUntilItIsCleared() throws Exception {
        FrameQueue queue = new FrameQueue(100);
        queue.add(() -> {}, Long.MAX_VALUE, 80);
        Thread receiver = new Thread(() -> queue.add(() -> {}, 0, 80));
        receiver.start();
        receiver.join(100);
        assertTrue(receiver.isAlive());
        queue.clear();
        receiver.join();
        queue.close();
        queue.run(); // returns at once when closed
    }
}
