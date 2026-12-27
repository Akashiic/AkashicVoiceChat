package dev.akashic.voicechat.client;

/** When to look for a microphone again. A missing microphone must cost less the longer it stays missing. */
final class MicRetryPolicy {

    private static final long SECOND = 1_000_000_000L;
    private static final long[] WAIT_NANOS = { 3L * SECOND, 6L * SECOND, 15L * SECOND, 30L * SECOND, 60L * SECOND };
    private static final long LOST_WAIT_NANOS = SECOND;
    private static final long HEALTHY_RUN_NANOS = 30L * SECOND;

    private int failures;
    private long sinceNanos;
    private long waitNanos;

    synchronized boolean isDue(long nowNanos) {
        return waitNanos == 0L || nowNanos - sinceNanos >= waitNanos;
    }

    /** Player action, a new session or a changed device list. */
    synchronized void retryNow() {
        failures = 0;
        waitNanos = 0L;
    }

    synchronized void failed(long nowNanos) {
        sinceNanos = nowNanos;
        waitNanos = WAIT_NANOS[Math.min(failures, WAIT_NANOS.length - 1)];
        failures++;
    }

    /** A capture that ran well is replaced at once. One that keeps dying is treated as a failure. */
    synchronized void lost(long nowNanos, long ranNanos) {
        if (ranNanos < HEALTHY_RUN_NANOS) {
            failed(nowNanos);
            return;
        }
        failures = 0;
        sinceNanos = nowNanos;
        waitNanos = LOST_WAIT_NANOS;
    }
}
