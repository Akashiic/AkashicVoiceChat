package dev.akashic.voicechat.client.playback;

/** Deterministic output-recovery state machine; contains no OpenAL calls. */
final class OutputRecoveryController {

    enum State {
        READY,
        SHARED_REQUESTED,
        SHARED_RELOADING,
        WAITING_CONTEXT
    }

    static final long CONTEXT_SETTLE_NANOS = 500_000_000L;
    static final long SHARED_RETRY_NANOS = 5_000_000_000L;

    private State state = State.READY;
    private long notBeforeNanos;
    private long retryNanos;

    synchronized boolean request(long nowNanos) {
        if (state != State.READY) return false;
        state = State.SHARED_REQUESTED;
        notBeforeNanos = nowNanos;
        retryNanos = nowNanos;
        return true;
    }

    synchronized boolean claimSharedReload() {
        if (state != State.SHARED_REQUESTED) return false;
        state = State.SHARED_RELOADING;
        return true;
    }

    synchronized void sharedReloadIssued(long nowNanos) {
        if (state != State.SHARED_RELOADING) return;
        state = State.WAITING_CONTEXT;
        notBeforeNanos = nowNanos + CONTEXT_SETTLE_NANOS;
        retryNanos = nowNanos + SHARED_RETRY_NANOS;
    }

    synchronized void sharedReloadFailed(long nowNanos) {
        if (state != State.SHARED_RELOADING) return;
        state = State.WAITING_CONTEXT;
        notBeforeNanos = nowNanos + SHARED_RETRY_NANOS;
        retryNanos = notBeforeNanos;
    }

    synchronized boolean shouldProbeContext(long nowNanos) {
        return state == State.WAITING_CONTEXT && nowNanos - notBeforeNanos >= 0;
    }

    synchronized boolean retrySharedIfDue(long nowNanos) {
        if (state != State.WAITING_CONTEXT || nowNanos - retryNanos < 0) return false;
        state = State.SHARED_REQUESTED;
        return true;
    }

    synchronized void complete() {
        state = State.READY;
        notBeforeNanos = 0L;
        retryNanos = 0L;
    }

    synchronized boolean recovering() {
        return state != State.READY;
    }

    synchronized State state() {
        return state;
    }
}
