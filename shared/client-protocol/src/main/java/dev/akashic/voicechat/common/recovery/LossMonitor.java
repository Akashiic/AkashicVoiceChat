package dev.akashic.voicechat.common.recovery;

/**
 * Turns the packet counters of one encrypted link into the number of frames worth repeating on it. It reacts to repeated
 * loss within one or two seconds of speech and gives up slowly, because loss tends to come back.
 */
public final class LossMonitor {

    /** One second of one voice. Fewer packets say too little about the link. */
    private static final int MIN_PACKETS = 50;
    private static final double RISE = 0.4;
    private static final double FALL = 0.1;
    private static final double ONE_FRAME_ON = 0.01;
    private static final double ONE_FRAME_OFF = 0.003;
    private static final double TWO_FRAMES_ON = 0.06;
    private static final double TWO_FRAMES_OFF = 0.04;

    private long lastSent;
    private long lastReceived;
    private double loss;
    private int frames;

    /**
     * @param sent     packets the other side has sent so far
     * @param received how many of them arrived
     * @return how many earlier frames each voice packet should repeat
     */
    public synchronized int update(long sent, long received) {
        long newlySent = sent - lastSent;
        if (newlySent < MIN_PACKETS) return frames;
        // A packet that arrives out of order can be counted one update late, so one update may look like a gain.
        double measured = Math.clamp((double) (newlySent - (received - lastReceived)) / newlySent, 0.0, 1.0);
        lastSent = sent;
        lastReceived = received;
        loss += (measured - loss) * (measured > loss ? RISE : FALL);
        frames = decide();
        return frames;
    }

    private int decide() {
        if (loss >= TWO_FRAMES_ON || frames == 2 && loss >= TWO_FRAMES_OFF) return 2;
        return loss >= ONE_FRAME_ON || frames > 0 && loss >= ONE_FRAME_OFF ? 1 : 0;
    }

    /** Smoothed share of lost packets, 0 to 1. */
    public synchronized double loss() {
        return loss;
    }

    public synchronized int frames() {
        return frames;
    }
}
