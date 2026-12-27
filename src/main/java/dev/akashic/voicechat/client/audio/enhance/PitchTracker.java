package dev.akashic.voicechat.client.audio.enhance;

/** Finds the pitch of the voice, as RNNoise 0.2 and Opus do (Xiph.Org, BSD-3-Clause). */
final class PitchTracker {

    static final int MAX_PERIOD = 768;
    static final int HISTORY = MAX_PERIOD + 960;
    private static final int MIN_PERIOD = 60;
    private static final int HALF = HISTORY / 2;
    private static final int HALF_MAX = MAX_PERIOD / 2;
    private static final int HALF_FRAME = 480;
    private static final int SEARCH = MAX_PERIOD - 3 * MIN_PERIOD;
    private static final int[] SECOND_CHECK = { 0, 0, 3, 2, 3, 2, 5, 2, 3, 2, 3, 2, 5, 2, 3, 2 };

    private final float[] low = new float[HALF];
    private final float[] coarse = new float[HALF / 2];
    private final float[] correlation = new float[SEARCH / 2];
    private final float[] energy = new float[HALF_MAX + 1];
    private final int[] best = new int[2];
    private int lastPeriod;
    private float lastGain;

    /** @return the period in samples at 48 kHz of the last 20 ms of the history */
    int track(float[] history) {
        halveRate(history);
        return refine(MAX_PERIOD - search());
    }

    /** Half the sample rate, flattened so that the formants do not hide the pitch. */
    private void halveRate(float[] x) {
        low[0] = 0.25f * x[1] + 0.5f * x[0];
        for (int i = 1; i < HALF; i++) low[i] = 0.25f * (x[2 * i - 1] + x[2 * i + 1]) + 0.5f * x[2 * i];
        float[] auto = new float[5];
        for (int lag = 0; lag < 5; lag++) auto[lag] = product(low, lag, low, 0, HALF - lag);
        auto[0] *= 1.0001f;
        for (int lag = 1; lag < 5; lag++) auto[lag] -= auto[lag] * (0.008f * lag) * (0.008f * lag);
        float[] lpc = linearPrediction(auto);
        float shrink = 1f;
        for (int i = 0; i < 4; i++) {
            shrink *= 0.9f;
            lpc[i] *= shrink;
        }
        float a = lpc[0] + 0.8f, b = lpc[1] + 0.8f * lpc[0], c = lpc[2] + 0.8f * lpc[1];
        float d = lpc[3] + 0.8f * lpc[2], e = 0.8f * lpc[3];
        float m0 = 0f, m1 = 0f, m2 = 0f, m3 = 0f, m4 = 0f;
        for (int i = 0; i < HALF; i++) {
            float sample = low[i];
            low[i] = sample + a * m0 + b * m1 + c * m2 + d * m3 + e * m4;
            m4 = m3;
            m3 = m2;
            m2 = m1;
            m1 = m0;
            m0 = sample;
        }
    }

    private static float[] linearPrediction(float[] auto) {
        float[] lpc = new float[4];
        float error = auto[0];
        if (error == 0f) return lpc;
        for (int i = 0; i < 4; i++) {
            float sum = auto[i + 1];
            for (int j = 0; j < i; j++) sum += lpc[j] * auto[i - j];
            float reflection = -sum / error;
            lpc[i] = reflection;
            for (int j = 0; j < (i + 1) / 2; j++) {
                float left = lpc[j], right = lpc[i - 1 - j];
                lpc[j] = left + reflection * right;
                lpc[i - 1 - j] = right + reflection * left;
            }
            error -= reflection * reflection * error;
            if (error < 0.001f * auto[0]) break;
        }
        return lpc;
    }

    /** @return the offset into the history, at 48 kHz, that looks most like the current frame */
    private int search() {
        for (int i = 0; i < coarse.length; i++) coarse[i] = low[2 * i];
        int lags = SEARCH / 4;
        for (int lag = 0; lag < lags; lag++) {
            correlation[lag] = product(coarse, HALF_MAX / 2, coarse, lag, HALF_FRAME / 2);
        }
        findBest(coarse, HALF_FRAME / 2, lags);
        int first = 2 * best[0], second = 2 * best[1];
        lags = SEARCH / 2;
        for (int lag = 0; lag < lags; lag++) {
            boolean near = Math.abs(lag - first) <= 2 || Math.abs(lag - second) <= 2;
            correlation[lag] = near ? Math.max(-1f, product(low, HALF_MAX, low, lag, HALF_FRAME)) : 0f;
        }
        findBest(low, HALF_FRAME, lags);
        int found = best[0];
        if (found <= 0 || found >= lags - 1) return 2 * found;
        return 2 * found - lean(correlation[found - 1], correlation[found], correlation[found + 1]);
    }

    /** Whether the true peak leans towards c (1), towards a (-1) or neither. */
    private static int lean(float a, float b, float c) {
        if (c - a > 0.7f * (b - a)) return 1;
        return a - c > 0.7f * (b - c) ? -1 : 0;
    }

    private void findBest(float[] y, int length, int lags) {
        float firstScore = -1f, secondScore = -1f, firstEnergy = 0f, secondEnergy = 0f;
        best[0] = 0;
        best[1] = 1;
        float sum = 1f + product(y, 0, y, 0, length);
        for (int lag = 0; lag < lags; lag++) {
            if (correlation[lag] > 0f) {
                float scaled = correlation[lag] * 1e-12f;
                float score = scaled * scaled;
                if (score * secondEnergy > secondScore * sum) {
                    if (score * firstEnergy > firstScore * sum) {
                        secondScore = firstScore;
                        secondEnergy = firstEnergy;
                        best[1] = best[0];
                        firstScore = score;
                        firstEnergy = sum;
                        best[0] = lag;
                    } else {
                        secondScore = score;
                        secondEnergy = sum;
                        best[1] = lag;
                    }
                }
            }
            sum = Math.max(1f, sum + y[lag + length] * y[lag + length] - y[lag] * y[lag]);
        }
    }

    /** Rejects a multiple of the true period, which the search often prefers. */
    private int refine(int found) {
        int minimum = MIN_PERIOD / 2;
        int previous = lastPeriod / 2;
        int start = Math.min(found / 2, HALF_MAX - 1);
        int x = HALF_MAX;
        float own = product(low, x, low, x, HALF_FRAME);
        float matching = product(low, x, low, x - start, HALF_FRAME);
        energy[0] = own;
        float running = own;
        for (int i = 1; i <= HALF_MAX; i++) {
            running += low[x - i] * low[x - i] - low[x + HALF_FRAME - i] * low[x + HALF_FRAME - i];
            energy[i] = Math.max(0f, running);
        }
        int period = start;
        float bestMatch = matching, bestEnergy = energy[start];
        float startGain = gain(matching, own, bestEnergy);
        float bestGain = startGain;
        for (int k = 2; k <= 15; k++) {
            int shorter = (2 * start + k) / (2 * k);
            if (shorter < minimum) break;
            int other = (2 * SECOND_CHECK[k] * start + k) / (2 * k);
            if (k == 2) other = shorter + start > HALF_MAX ? start : start + shorter;
            float match = 0.5f
                * (product(low, x, low, x - shorter, HALF_FRAME) + product(low, x, low, x - other, HALF_FRAME));
            float both = 0.5f * (energy[shorter] + energy[other]);
            float gain = gain(match, own, both);
            float continuity = 0f;
            if (Math.abs(shorter - previous) <= 1) continuity = lastGain;
            else if (Math.abs(shorter - previous) <= 2 && 5 * k * k < start) continuity = 0.5f * lastGain;
            float threshold = shorter < 3 * minimum ? Math.max(0.4f, 0.85f * startGain - continuity)
                : Math.max(0.3f, 0.7f * startGain - continuity);
            if (gain > threshold) {
                bestMatch = match;
                bestEnergy = both;
                period = shorter;
                bestGain = gain;
            }
        }
        bestMatch = Math.max(0f, bestMatch);
        float ratio = bestEnergy <= bestMatch ? 1f : bestMatch / (bestEnergy + 1f);
        int offset = lean(
            product(low, x, low, x - (period - 1), HALF_FRAME),
            product(low, x, low, x - period, HALF_FRAME),
            product(low, x, low, x - (period + 1), HALF_FRAME));
        lastGain = Math.min(ratio, bestGain);
        lastPeriod = Math.max(MIN_PERIOD, 2 * period + offset);
        return lastPeriod;
    }

    private static float gain(float match, float a, float b) {
        return (float) (match / Math.sqrt(1.0 + a * b));
    }

    /** Four sums side by side: the JIT does not vectorize a single floating point sum. */
    private static float product(float[] a, int from, float[] b, int with, int length) {
        float s0 = 0f, s1 = 0f, s2 = 0f, s3 = 0f;
        int i = 0;
        for (; i + 4 <= length; i += 4) {
            s0 += a[from + i] * b[with + i];
            s1 += a[from + i + 1] * b[with + i + 1];
            s2 += a[from + i + 2] * b[with + i + 2];
            s3 += a[from + i + 3] * b[with + i + 3];
        }
        for (; i < length; i++) s0 += a[from + i] * b[with + i];
        return s0 + s1 + s2 + s3;
    }
}
