package dev.akashic.voicechat.common.agent;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The bounded outbound queue of one agent link, shared by the Forge agent and the Gateway. Control messages go first,
 * voice keeps its order. One spoken frame becomes one message for every listener, so a busy room arrives as a burst of
 * hundreds of messages. Audio that waited longer than {@link #MAX_AUDIO_AGE_NANOS} is dropped, because it would only
 * delay what is being said now. Resets are never dropped.
 */
public final class OutboundQueue<T> {

    public static final int MAX_CONTROL = 2_048;
    public static final int MAX_MEDIA = 2_048;
    public static final long MAX_AUDIO_AGE_NANOS = 500_000_000L;

    private record Queued<T> (T message, boolean audio, long sinceNanos) {}

    private final AtomicLong droppedAudio;
    private final ArrayDeque<T> control = new ArrayDeque<>();
    private final ArrayDeque<Queued<T>> media = new ArrayDeque<>();
    private boolean closed;

    public OutboundQueue(AtomicLong droppedAudio) {
        if (droppedAudio == null) throw new IllegalArgumentException("droppedAudio");
        this.droppedAudio = droppedAudio;
    }

    /** @return false when the queue is closed or full. A link that is this far behind on control has to be closed. */
    public synchronized boolean offerControl(T message) {
        if (closed || control.size() >= MAX_CONTROL) return false;
        control.addLast(message);
        notifyAll();
        return true;
    }

    /** @return false only when the queue is closed. A full queue makes room by dropping its oldest audio. */
    public synchronized boolean offerMedia(T message, boolean audio, long nowNanos) {
        if (closed) return false;
        if (media.size() >= MAX_MEDIA) dropOldestAudio();
        media.addLast(new Queued<>(message, audio, nowNanos));
        notifyAll();
        return true;
    }

    /** Waits for a message. Returns null once the queue is closed. */
    public synchronized T take() throws InterruptedException {
        while (!closed) {
            T next = poll(System.nanoTime());
            if (next != null) return next;
            wait();
        }
        return null;
    }

    /** The next message to write, or null when there is none now. */
    public synchronized T poll(long nowNanos) {
        T first = control.pollFirst();
        if (first != null) return first;
        Queued<T> next;
        while ((next = media.pollFirst()) != null) {
            if (!next.audio() || nowNanos - next.sinceNanos() <= MAX_AUDIO_AGE_NANOS) return next.message();
            droppedAudio.incrementAndGet();
        }
        return null;
    }

    public synchronized int controlSize() {
        return control.size();
    }

    public synchronized int mediaSize() {
        return media.size();
    }

    public synchronized void close() {
        closed = true;
        control.clear();
        media.clear();
        notifyAll();
    }

    private void dropOldestAudio() {
        for (Iterator<Queued<T>> queued = media.iterator(); queued.hasNext();) {
            if (!queued.next()
                .audio()) continue;
            queued.remove();
            droppedAudio.incrementAndGet();
            return;
        }
        // Nothing but resets. The oldest one has been overtaken by two thousand others.
        media.pollFirst();
    }
}
