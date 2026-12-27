/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import java.util.ArrayDeque;

/** Holds arrived pictures, still compressed and in order, until their time. Its thread runs {@link #run}. */
final class FrameQueue implements Runnable {
    interface Task { void run(); }
    private static final class Item {
        final Task task; final long due; final int size;
        Item(Task task, long due, int size) { this.task = task; this.due = due; this.size = size; }
    }
    private final ArrayDeque<Item> items = new ArrayDeque<>();
    private final int limit;
    private int size;
    private boolean closed;

    FrameQueue(int limitBytes) { limit = limitBytes; }

    /** Waits while the decoder is far behind, so that TCP slows the sender down as it does without a queue. */
    synchronized void add(Task task, long dueNs, int bytes) {
        try { while (!closed && size > 0 && size + bytes > limit) wait(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
        if (closed) return;
        items.add(new Item(task, dueNs, bytes));
        size += bytes;
        notifyAll();
    }
    synchronized void clear() { items.clear(); size = 0; notifyAll(); }
    synchronized void close() { closed = true; clear(); }

    @Override public void run() {
        Task next;
        while ((next = take()) != null) next.run();
    }
    private synchronized Task take() {
        try {
            while (!closed) {
                Item first = items.peek();
                if (first == null) { wait(); continue; }
                long left = first.due - System.nanoTime();
                if (left > 0) { wait(left / 1_000_000, (int) (left % 1_000_000)); continue; }
                items.poll();
                size -= first.size;
                notifyAll();
                return first.task;
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return null;
    }
}
