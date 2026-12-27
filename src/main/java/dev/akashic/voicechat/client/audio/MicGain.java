package dev.akashic.voicechat.client.audio;

import java.util.Arrays;

/**
 * The microphone gain of the settings, with a limiter. A gain of 3 used to cut off every loud syllable, which is heard
 * as crackling by everyone nearby. The limiter turns the loud part down instead, within the frame, so it adds no delay.
 */
public final class MicGain {

    /** 2.5 ms at 48 kHz: short enough to catch a syllable, long enough not to follow the wave itself. */
    private static final int BLOCK_SAMPLES = 120;
    private static final double CEILING = 0.97 * Short.MAX_VALUE;
    /** The gain comes back at 40 dB per second. */
    private static final double RELEASE_PER_BLOCK = Math.pow(10.0, 0.1 / 20.0);

    private double applied = Double.NaN;
    private double[] allowed = new double[0];

    /** Changes the samples in place. A gain of 1 leaves them exactly as they are. */
    public void apply(short[] pcm, double gain) {
        if (Math.abs(gain - 1.0) < 1e-4) {
            applied = 1.0;
            return;
        }
        if (Double.isNaN(applied)) applied = gain;
        int blocks = Math.ceilDiv(pcm.length, BLOCK_SAMPLES);
        if (allowed.length != blocks) allowed = new double[blocks];
        Arrays.setAll(allowed, block -> allowedGain(pcm, block, gain));
        for (int block = 0; block < blocks; block++) {
            double next = block + 1 < blocks ? allowed[block + 1] : allowed[block];
            // Both ends of the ramp fit the peak of this block, so everything between them does too.
            double end = Math.min(Math.min(allowed[block], next), applied * RELEASE_PER_BLOCK + 1e-6);
            ramp(pcm, block, applied, end);
            applied = end;
        }
    }

    private static double allowedGain(short[] pcm, int block, double gain) {
        int peak = 0;
        for (int i = block * BLOCK_SAMPLES, end = Math.min(pcm.length, i + BLOCK_SAMPLES); i < end; i++) {
            peak = Math.max(peak, Math.abs(pcm[i]));
        }
        return peak * gain <= CEILING ? gain : CEILING / peak;
    }

    private static void ramp(short[] pcm, int block, double from, double to) {
        int start = block * BLOCK_SAMPLES;
        int length = Math.min(pcm.length - start, BLOCK_SAMPLES);
        for (int i = 0; i < length; i++) {
            double gain = from + (to - from) * (i + 1) / length;
            // Only the first block of a frame can still pass the limit, when the voice jumps up right at its start.
            pcm[start + i] = (short) Math.clamp(Math.round(pcm[start + i] * gain), Short.MIN_VALUE, Short.MAX_VALUE);
        }
    }
}
