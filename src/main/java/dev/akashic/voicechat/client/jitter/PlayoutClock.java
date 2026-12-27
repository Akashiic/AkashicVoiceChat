package dev.akashic.voicechat.client.jitter;

/**
 * Decides when the next 20 ms frame of one talker must be handed to the output. It keeps a virtual copy of the output
 * queue, so playback no longer depends on the arrival of the next packet. Pure and single threaded.
 */
public final class PlayoutClock {

    /** What the buffer holds, from the point of view of the next expected frame. */
    public enum Head {
        /** The expected frame is here. */
        PRESENT,
        /** The expected frame is absent but a later one is here. */
        GAP,
        /** Nothing is buffered. */
        EMPTY
    }

    public enum Action {
        WAIT,
        PLAY,
        CONCEAL
    }

    static final long FRAME = 20_000_000L;
    /** Audio kept in the output queue. Covers the worker period and scheduling hiccups. */
    static final long LEAD = 40_000_000L;
    /** A stream that resumes this soon after running dry was interrupted, not finished. */
    static final long INTERRUPTION = 200_000_000L;

    private boolean running;
    private boolean starting;
    private long startAt;
    private long queuedUntil;
    private long ranDryAt;
    private boolean ranDry;
    private long interruptions;

    /** A packet was accepted. {@code prebuffer} is only used when the stream is idle. */
    public void onPacket(long now, long prebuffer) {
        if (running || starting) return;
        if (ranDry && now - ranDryAt < INTERRUPTION) interruptions++;
        ranDry = false;
        starting = true;
        startAt = now + prebuffer;
    }

    /** Call repeatedly until it answers WAIT. Each PLAY or CONCEAL accounts for one frame. */
    public Action poll(long now, Head head) {
        if (starting) {
            if (now - startAt < 0) return Action.WAIT;
            starting = false;
            running = true;
            queuedUntil = now;
        }
        if (!running) return Action.WAIT;
        if (queuedUntil - now >= LEAD) return Action.WAIT;
        if (head == Head.EMPTY) {
            if (now - queuedUntil >= 0) {
                running = false;
                ranDry = true;
                ranDryAt = queuedUntil;
            }
            return Action.WAIT;
        }
        if (queuedUntil - now < 0) queuedUntil = now;
        queuedUntil += FRAME;
        return head == Head.PRESENT ? Action.PLAY : Action.CONCEAL;
    }

    /** Waiting out the prebuffer or playing: the owner has to keep polling. */
    public boolean isActive() {
        return running || starting;
    }

    public long interruptions() {
        return interruptions;
    }

    public void reset() {
        running = false;
        starting = false;
        ranDry = false;
    }
}
