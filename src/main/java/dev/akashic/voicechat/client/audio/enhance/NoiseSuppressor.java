package dev.akashic.voicechat.client.audio.enhance;

import java.util.Arrays;

/**
 * RNNoise 0.2 (Xiph.Org, BSD-3-Clause) in Java. It splits the voice into 32 bands and lets a trained network decide how
 * much of each band is voice. Being Java, it runs wherever the game runs and has nothing to install or unpack.
 *
 * <p>
 * One instance per capture, confined to its thread. Samples have the range of 16 bit audio.
 */
final class NoiseSuppressor {

    /** 10 ms at 48 kHz. */
    static final int FRAME = 480;
    /** What comes out was put in this many samples before. */
    static final int DELAY = 2 * FRAME;
    private static final int BINS = FRAME + 1;
    private static final int BANDS = RnnModel.BANDS;
    private static final int[] EDGES = { 0, 2, 4, 6, 8, 10, 12, 15, 18, 21, 24, 28, 32, 36, 41, 47, 53, 60, 68, 77, 87,
        98, 110, 124, 140, 157, 176, 198, 223, 251, 282, 317, 356, 400 };
    private static final int LAST_BIN = EDGES[BANDS + 1];
    private static final float[] WINDOW = new float[2 * FRAME];
    private static final float[] COSINES = new float[BANDS * BANDS];
    /** Fastest decay of a band, about 135 ms for 60 dB, so that word endings are not cut. */
    private static final float DECAY = 0.6f;

    static {
        for (int i = 0; i < FRAME; i++) {
            double slope = Math.sin(0.5 * Math.PI * (i + 0.5) / FRAME);
            WINDOW[i] = WINDOW[2 * FRAME - 1 - i] = (float) Math.sin(0.5 * Math.PI * slope * slope);
        }
        for (int in = 0; in < BANDS; in++) {
            for (int out = 0; out < BANDS; out++) {
                double value = Math.cos((in + 0.5) * out * Math.PI / BANDS) * Math.sqrt(2.0 / 22.0);
                COSINES[out * BANDS + in] = (float) (out == 0 ? value * Math.sqrt(0.5) : value);
            }
        }
    }

    /** The spectrum of 20 ms of voice, of the same voice one pitch period earlier, and their energy by band. */
    private static final class Analysis {

        final float[] re = new float[BINS], im = new float[BINS];
        final float[] pitchRe = new float[BINS], pitchIm = new float[BINS];
        final float[] energy = new float[BANDS], pitchEnergy = new float[BANDS], likeness = new float[BANDS];
    }

    private final RnnModel model;
    private final RnnModel.Memory memory = new RnnModel.Memory();
    private final Spectrum spectrum = new Spectrum();
    private final PitchTracker pitch = new PitchTracker();
    private final float[] history = new float[PitchTracker.HISTORY];
    private final float[] overlap = new float[FRAME];
    private final float[] lastGains = new float[BANDS];
    private Analysis current = new Analysis();
    private Analysis previous = new Analysis();
    private double highPass0, highPass1;

    private final float[] frame = new float[2 * FRAME];
    private final float[] pitchFrame = new float[2 * FRAME];
    private final float[] features = new float[RnnModel.FEATURES];
    private final float[] gains = new float[BANDS];
    private final float[] mix = new float[BANDS];
    private final float[] cleanRe = new float[BINS], cleanIm = new float[BINS];
    private final float[] curve = new float[BINS];
    private final float[] sums = new float[BANDS + 2];

    NoiseSuppressor(RnnModel model) {
        this.model = model;
    }

    /** Takes in 10 ms and returns how likely it is that someone is speaking, 0 to 1. {@link #render} comes next. */
    float analyze(float[] pcm, int offset) {
        System.arraycopy(history, FRAME, history, 0, history.length - FRAME);
        highPass(pcm, offset, history, history.length - FRAME);
        int period = pitch.track(history);
        int start = history.length - 2 * FRAME;
        for (int i = 0; i < 2 * FRAME; i++) {
            frame[i] = history[start + i] * WINDOW[i];
            pitchFrame[i] = history[start - period + i] * WINDOW[i];
        }
        Analysis now = current;
        spectrum.forward(frame, pitchFrame, now.re, now.im, now.pitchRe, now.pitchIm);
        for (float[] part : new float[][] { now.re, now.im, now.pitchRe, now.pitchIm }) {
            for (int k = 0; k < BINS; k++) part[k] /= Spectrum.SIZE;
        }
        correlate(now.re, now.im, now.re, now.im, now.energy);
        correlate(now.pitchRe, now.pitchIm, now.pitchRe, now.pitchIm, now.pitchEnergy);
        correlate(now.re, now.im, now.pitchRe, now.pitchIm, now.likeness);
        for (int b = 0; b < BANDS; b++) {
            now.likeness[b] /= (float) Math.sqrt(0.001 + now.energy[b] * now.pitchEnergy[b]);
        }
        if (!describe(now, period)) {
            // Digital silence says nothing about the voice, so the network does not hear it.
            Arrays.fill(gains, 1f);
            return 0f;
        }
        return model.advance(memory, features, gains);
    }

    /**
     * Writes the 10 ms that were put in {@link #DELAY} samples ago.
     *
     * @param strength 1 removes everything that is not voice, 0 leaves the sound as it was
     */
    void render(float[] out, int offset, float strength) {
        Analysis then = previous;
        sharpen(then);
        for (int b = 0; b < BANDS; b++) {
            gains[b] = Math.max(gains[b], DECAY * lastGains[b]);
            // Follows the change of energy, so that a click right after a word does not slip through.
            float change = (then.energy[b] + 1e-3f) / (current.energy[b] + 1e-3f);
            lastGains[b] = Math.min(1f, gains[b] * change);
        }
        spread(gains);
        float dry = 1f - strength;
        for (int k = 0; k < BINS; k++) {
            float wet = strength * curve[k];
            cleanRe[k] = wet * cleanRe[k] + dry * then.re[k];
            cleanIm[k] = wet * cleanIm[k] + dry * then.im[k];
        }
        spectrum.inverse(cleanRe, cleanIm, frame);
        for (int i = 0; i < FRAME; i++) {
            out[offset + i] = frame[i] * WINDOW[i] + overlap[i];
            overlap[i] = frame[FRAME + i] * WINDOW[FRAME + i];
        }
        previous = current;
        current = then;
    }

    /** Loudness of the last 10 ms put in, without what is below the human voice. */
    double level() {
        double sum = 0.0;
        for (int i = history.length - FRAME; i < history.length; i++) sum += history[i] * history[i];
        return Math.sqrt(sum / FRAME);
    }

    /** Drops every sample still in here. What the network learned about the noise stays. */
    void forgetAudio() {
        Arrays.fill(history, 0f);
        Arrays.fill(overlap, 0f);
        Arrays.fill(lastGains, 0f);
        current = new Analysis();
        previous = new Analysis();
        highPass0 = 0.0;
        highPass1 = 0.0;
    }

    /** Removes what is below the human voice. */
    private void highPass(float[] in, int from, float[] out, int to) {
        for (int i = 0; i < FRAME; i++) {
            double x = in[from + i];
            double y = x + highPass0;
            highPass0 = highPass1 - 2.0 * x + 1.99599 * y;
            highPass1 = x - 0.99600 * y;
            out[to + i] = (float) y;
        }
    }

    /** Fills in the features of the network. False for silence. */
    private boolean describe(Analysis now, int period) {
        float loudest = -2f, follower = -2f, total = 0f;
        for (int b = 0; b < BANDS; b++) {
            float level = (float) Math.log10(0.01 + now.energy[b]);
            level = Math.max(loudest - 7f, Math.max(follower - 1.5f, level));
            loudest = Math.max(loudest, level);
            follower = Math.max(follower - 1.5f, level);
            mix[b] = level;
            total += now.energy[b];
        }
        if (total < 0.04f) return false;
        cosines(mix, 0);
        features[0] -= 12f;
        features[1] -= 4f;
        cosines(now.likeness, BANDS);
        features[2 * BANDS] = 0.01f * (period - 300);
        return true;
    }

    private void cosines(float[] in, int offset) {
        for (int out = 0; out < BANDS; out++) {
            float sum = 0f;
            for (int i = 0; i < BANDS; i++) sum += in[i] * COSINES[out * BANDS + i];
            features[offset + out] = sum;
        }
    }

    /** Adds the voice of one pitch period earlier where noise fills the gaps between the harmonics. */
    private void sharpen(Analysis then) {
        for (int b = 0; b < BANDS; b++) {
            float like = then.likeness[b], gain = gains[b];
            float share = 1f;
            if (like <= gain) {
                float like2 = like * like, gain2 = gain * gain;
                share = Math.clamp(like2 * (1f - gain2) / (0.001f + gain2 * (1f - like2)), 0f, 1f);
            }
            mix[b] = (float) Math.sqrt(share * then.energy[b] / (1e-8f + then.pitchEnergy[b]));
        }
        spread(mix);
        for (int k = 0; k < BINS; k++) {
            cleanRe[k] = then.re[k] + curve[k] * then.pitchRe[k];
            cleanIm[k] = then.im[k] + curve[k] * then.pitchIm[k];
        }
        correlate(cleanRe, cleanIm, cleanRe, cleanIm, mix);
        for (int b = 0; b < BANDS; b++) mix[b] = (float) Math.sqrt(then.energy[b] / (1e-8f + mix[b]));
        spread(mix);
        for (int k = 0; k < BINS; k++) {
            cleanRe[k] *= curve[k];
            cleanIm[k] *= curve[k];
        }
    }

    /** Sums the product of two spectra by band. Bands overlap as triangles. */
    private void correlate(float[] aRe, float[] aIm, float[] bRe, float[] bIm, float[] out) {
        Arrays.fill(sums, 0f);
        for (int band = 0; band <= BANDS; band++) {
            int start = EDGES[band], size = EDGES[band + 1] - start;
            float left = 0f, right = 0f;
            for (int i = 0; i < size; i++) {
                int k = start + i;
                float share = (float) i / size;
                float product = aRe[k] * bRe[k] + aIm[k] * bIm[k];
                left += (1f - share) * product;
                right += share * product;
            }
            sums[band] += left;
            sums[band + 1] += right;
        }
        sums[1] = (sums[0] + sums[1]) * 2f / 3f;
        sums[BANDS] = (sums[BANDS] + sums[BANDS + 1]) * 2f / 3f;
        System.arraycopy(sums, 1, out, 0, BANDS);
    }

    /** Turns values by band into a curve over all bins. Nothing above 20 kHz. */
    private void spread(float[] bands) {
        Arrays.fill(curve, 0, EDGES[1], bands[0]);
        for (int band = 1; band < BANDS; band++) {
            int start = EDGES[band], size = EDGES[band + 1] - start;
            for (int i = 0; i < size; i++) {
                float share = (float) i / size;
                curve[start + i] = (1f - share) * bands[band - 1] + share * bands[band];
            }
        }
        Arrays.fill(curve, EDGES[BANDS], LAST_BIN, bands[BANDS - 1]);
        Arrays.fill(curve, LAST_BIN, BINS, 0f);
    }
}
