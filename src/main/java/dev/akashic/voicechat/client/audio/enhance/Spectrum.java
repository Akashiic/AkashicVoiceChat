package dev.akashic.voicechat.client.audio.enhance;

import java.util.Arrays;

/** The Fourier transform of 20 ms at 48 kHz. Unnormalized in both directions. */
final class Spectrum {

    static final int SIZE = 960;
    private static final int[] RADICES = { 4, 4, 4, 3, 5 };
    private static final float[] COS = new float[SIZE];
    private static final float[] SIN = new float[SIZE];
    /** Where each input goes, so that the passes below can work in place. */
    private static final int[] ORDER = new int[SIZE];

    static {
        Arrays.setAll(ORDER, Spectrum::position);
        for (int i = 0; i < SIZE; i++) {
            COS[i] = (float) Math.cos(2.0 * Math.PI * i / SIZE);
            SIN[i] = (float) Math.sin(2.0 * Math.PI * i / SIZE);
        }
    }

    private final float[] re = new float[SIZE];
    private final float[] im = new float[SIZE];
    private final float[] partRe = new float[5];
    private final float[] partIm = new float[5];

    private static int position(int index) {
        int position = 0;
        int block = SIZE;
        // The last pass splits the input first.
        for (int pass = RADICES.length - 1; pass >= 0; pass--) {
            block /= RADICES[pass];
            position += index % RADICES[pass] * block;
            index /= RADICES[pass];
        }
        return position;
    }

    /** Two real signals at once: one as the real part, the other as the imaginary part. */
    void forward(float[] a, float[] b, float[] aRe, float[] aIm, float[] bRe, float[] bIm) {
        for (int i = 0; i < SIZE; i++) {
            re[ORDER[i]] = a[i];
            im[ORDER[i]] = b[i];
        }
        transform();
        for (int k = 0; k <= SIZE / 2; k++) {
            int mirror = (SIZE - k) % SIZE;
            aRe[k] = 0.5f * (re[k] + re[mirror]);
            aIm[k] = 0.5f * (im[k] - im[mirror]);
            bRe[k] = 0.5f * (im[k] + im[mirror]);
            bIm[k] = 0.5f * (re[mirror] - re[k]);
        }
    }

    /** Back to a real signal, from the bins 0 to SIZE / 2. */
    void inverse(float[] inRe, float[] inIm, float[] out) {
        for (int k = 0; k < SIZE; k++) {
            boolean mirrored = k > SIZE / 2;
            int bin = mirrored ? SIZE - k : k;
            // The conjugate input makes the forward transform an inverse one.
            re[ORDER[k]] = inRe[bin];
            im[ORDER[k]] = mirrored ? inIm[bin] : -inIm[bin];
        }
        transform();
        System.arraycopy(re, 0, out, 0, SIZE);
    }

    private void transform() {
        int done = 1;
        for (int radix : RADICES) {
            int block = done * radix;
            for (int start = 0; start < SIZE; start += block) {
                for (int i = 0; i < done; i++) butterfly(start + i, done, radix, i * (SIZE / block));
            }
            done = block;
        }
    }

    private void butterfly(int first, int stride, int radix, int twiddle) {
        for (int leg = 0; leg < radix; leg++) {
            int from = first + leg * stride;
            float cos = COS[leg * twiddle];
            float sin = SIN[leg * twiddle];
            partRe[leg] = re[from] * cos + im[from] * sin;
            partIm[leg] = im[from] * cos - re[from] * sin;
        }
        if (radix == 4) {
            float sumRe = partRe[0] + partRe[2], sumIm = partIm[0] + partIm[2];
            float differenceRe = partRe[0] - partRe[2], differenceIm = partIm[0] - partIm[2];
            float otherRe = partRe[1] + partRe[3], otherIm = partIm[1] + partIm[3];
            float crossRe = partIm[1] - partIm[3], crossIm = partRe[3] - partRe[1];
            store(first, sumRe + otherRe, sumIm + otherIm);
            store(first + stride, differenceRe + crossRe, differenceIm + crossIm);
            store(first + 2 * stride, sumRe - otherRe, sumIm - otherIm);
            store(first + 3 * stride, differenceRe - crossRe, differenceIm - crossIm);
            return;
        }
        for (int out = 0; out < radix; out++) {
            float sumRe = 0f, sumIm = 0f;
            for (int leg = 0; leg < radix; leg++) {
                int turn = leg * out % radix * (SIZE / radix);
                sumRe += partRe[leg] * COS[turn] + partIm[leg] * SIN[turn];
                sumIm += partIm[leg] * COS[turn] - partRe[leg] * SIN[turn];
            }
            store(first + out * stride, sumRe, sumIm);
        }
    }

    private void store(int index, float real, float imaginary) {
        re[index] = real;
        im[index] = imaginary;
    }
}
