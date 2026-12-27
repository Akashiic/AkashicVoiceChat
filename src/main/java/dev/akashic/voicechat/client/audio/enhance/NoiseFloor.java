package dev.akashic.voicechat.client.audio.enhance;

/** The level of what is always there: hiss, a fan, a computer. Clicks and voices do not count. Pure. */
final class NoiseFloor {

    private static final double SMOOTHING = 0.15;
    /** 10 dB per second up, so that a fan that starts is noticed soon. Down it goes at once. */
    private static final double RISE = Math.pow(10.0, 0.1 / 10.0);
    private static final double SILENCE = 1e-12;
    private static final int FIRST_PAUSE = 8;

    private boolean known;
    private int pauses;
    private double smooth;
    private double floor;

    /** Takes in 10 ms. */
    void hear(double level, float speech) {
        double heard = Math.max(level * level, SILENCE);
        boolean pause = speech < 0.3f;
        if (!known) {
            // The microphone may have opened in the middle of a word, which the network notices only after a moment.
            pauses = pause ? pauses + 1 : 0;
            if (pauses < FIRST_PAUSE) return;
            known = true;
            smooth = floor = heard;
            return;
        }
        smooth += SMOOTHING * (heard - smooth);
        if (smooth < floor) floor = smooth;
        else if (pause) floor = Math.min(smooth, floor * RISE);
    }

    boolean isKnown() {
        return known;
    }

    /** Linear, 1 is full scale. 0 while unknown. */
    double level() {
        return Math.sqrt(floor);
    }
}
