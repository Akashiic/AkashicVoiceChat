package dev.akashic.voicechat.common.crypto;

import java.util.Arrays;

/**
 * Accepts every packet counter once. One counter covers all the voices a receiver hears, so the window has to be wide:
 * thirty voices are 1,500 packets per second, and 64 packets would already refuse a packet that is 43 ms late.
 */
public final class ReplayWindow {

    public static final int WINDOW_BITS = 1_024;
    private static final int COUNTER_MASK = WINDOW_BITS - 1;

    // A ring: the bit of a counter is its remainder, so moving the window only clears the bits it passes.
    private final long[] seen = new long[WINDOW_BITS / Long.SIZE];
    private long highest = -1L;
    private long accepted;

    public synchronized boolean canAccept(long counter) {
        if (counter < 0L) return false;
        if (counter > highest) return true;
        return highest - counter < WINDOW_BITS && (seen[word(counter)] & bit(counter)) == 0L;
    }

    public synchronized boolean accept(long counter) {
        if (!canAccept(counter)) return false;
        if (counter > highest) {
            if (counter - highest >= WINDOW_BITS) {
                Arrays.fill(seen, 0L);
            } else {
                for (long passed = highest + 1L; passed < counter; passed++) seen[word(passed)] &= ~bit(passed);
            }
            highest = counter;
        }
        seen[word(counter)] |= bit(counter);
        accepted++;
        return true;
    }

    public synchronized long highestAccepted() {
        return highest;
    }

    synchronized SessionCrypto.Received received() {
        return new SessionCrypto.Received(highest + 1L, accepted);
    }

    public synchronized void reset() {
        highest = -1L;
        accepted = 0L;
        Arrays.fill(seen, 0L);
    }

    private static int word(long counter) {
        return (int) (counter & COUNTER_MASK) / Long.SIZE;
    }

    private static long bit(long counter) {
        return 1L << counter;
    }
}
