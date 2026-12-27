package dev.akashic.voicechat.common.recovery;

/** Lets every frame of one talker pass once, whether it came in its own packet or was repeated in a later one. */
public final class SequenceWindow {

    private boolean started;
    private int highest;
    /** Bit n stands for the frame n places before the highest one. */
    private long seen;

    public synchronized boolean accept(int sequence) {
        int ahead = sequence - highest;
        if (!started || ahead <= -Long.SIZE) {
            started = true;
            highest = sequence;
            seen = 1L;
            return true;
        }
        if (ahead > 0) {
            seen = ahead < Long.SIZE ? seen << ahead | 1L : 1L;
            highest = sequence;
            return true;
        }
        long bit = 1L << -ahead;
        if ((seen & bit) != 0L) return false;
        seen |= bit;
        return true;
    }
}
