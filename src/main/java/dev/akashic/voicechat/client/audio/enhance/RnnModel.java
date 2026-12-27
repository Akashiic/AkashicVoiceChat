package dev.akashic.voicechat.client.audio.enhance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The trained network of RNNoise 0.2 (Xiph.Org, BSD-3-Clause, see META-INF/licenses/rnnoise), computed in Java. Its
 * weights never change, so all captures share one instance. What it remembers of a voice is in {@link Memory}.
 */
final class RnnModel {

    static final int FEATURES = 65;
    static final int BANDS = 32;
    private static final int CONV1 = 128;
    private static final int UNITS = 384;
    private static final String RESOURCE = "/assets/akashicvoicechat/audio/rnnoise.bin";
    private static final byte[] MAGIC = "RNN2".getBytes(StandardCharsets.US_ASCII);

    /** One capture's state of the network. */
    static final class Memory {

        private final float[] features = new float[3 * FEATURES];
        private final float[] convolved = new float[3 * CONV1];
        private final float[][] gru = new float[3][UNITS];
        private final float[] all = new float[4 * UNITS];
        private final float[] gates = new float[3 * UNITS];
        private final float[] recurrent = new float[3 * UNITS];
        private final float[] speech = new float[1];
    }

    /** Weights are stored by column, so that the inner loop runs over the outputs and the JIT can vectorize it. */
    private record Layer(int inputs, int outputs, float[] weights, float[] bias, float[] diagonal) {

        void apply(float[] in, float[] out) {
            System.arraycopy(bias, 0, out, 0, outputs);
            for (int column = 0; column + 4 <= inputs; column += 4) {
                addColumns(out, column * outputs, in[column], in[column + 1], in[column + 2], in[column + 3]);
            }
            for (int column = inputs & ~3; column < inputs; column++) {
                int offset = column * outputs;
                for (int i = 0; i < outputs; i++) out[i] += weights[offset + i] * in[column];
            }
            if (diagonal == null) return;
            for (int gate = 0; gate < outputs; gate += inputs) {
                for (int i = 0; i < inputs; i++) out[gate + i] += diagonal[gate + i] * in[i];
            }
        }

        private void addColumns(float[] out, int offset, float a, float b, float c, float d) {
            float[] w = weights;
            int n = outputs;
            int second = offset + n, third = second + n, fourth = third + n;
            for (int i = 0; i < n; i++) {
                out[i] += w[offset + i] * a + w[second + i] * b + w[third + i] * c + w[fourth + i] * d;
            }
        }
    }

    private final Layer conv1, conv2, gains, speech;
    private final Layer[] input = new Layer[3];
    private final Layer[] recurrent = new Layer[3];

    private RnnModel(ByteBuffer data) {
        conv1 = plain(data, 3 * FEATURES, CONV1);
        conv2 = quantized(data, 3 * CONV1, UNITS, false);
        for (int i = 0; i < 3; i++) {
            input[i] = quantized(data, UNITS, 3 * UNITS, false);
            recurrent[i] = quantized(data, UNITS, 3 * UNITS, true);
        }
        gains = plain(data, 4 * UNITS, BANDS);
        speech = plain(data, 4 * UNITS, 1);
    }

    static RnnModel load() throws IOException {
        try (InputStream in = RnnModel.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("Missing " + RESOURCE);
            ByteBuffer data = ByteBuffer.wrap(in.readAllBytes())
                .order(ByteOrder.LITTLE_ENDIAN);
            byte[] magic = new byte[MAGIC.length];
            data.get(magic);
            if (!Arrays.equals(magic, MAGIC)) throw new IOException("Not a noise model: " + RESOURCE);
            RnnModel model = new RnnModel(data);
            if (data.hasRemaining()) throw new IOException("Unexpected size of " + RESOURCE);
            return model;
        } catch (java.nio.BufferUnderflowException cut) {
            throw new IOException("Incomplete " + RESOURCE, cut);
        }
    }

    private static Layer plain(ByteBuffer data, int inputs, int outputs) {
        return new Layer(inputs, outputs, floats(data, inputs * outputs), floats(data, outputs), null);
    }

    private static Layer quantized(ByteBuffer data, int inputs, int outputs, boolean diagonal) {
        byte[] small = new byte[inputs * outputs];
        data.get(small);
        float[] scale = floats(data, outputs);
        float[] weights = new float[small.length];
        // The scale also undoes the 7 bit inputs of the original, which stay exact here.
        for (int i = 0; i < small.length; i++) weights[i] = small[i] * 127f * scale[i % outputs];
        return new Layer(inputs, outputs, weights, floats(data, outputs), diagonal ? floats(data, outputs) : null);
    }

    private static float[] floats(ByteBuffer data, int count) {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) values[i] = data.getFloat();
        return values;
    }

    /**
     * Advances the network by 10 ms.
     *
     * @param gains receives how much of each band to keep, 0 to 1, for the frame before this one
     * @return how likely it is that someone is speaking, 0 to 1
     */
    float advance(Memory memory, float[] features, float[] gains) {
        push(memory.features, features, FEATURES);
        float[] first = memory.gates;
        conv1.apply(memory.features, first);
        tanh(first, 0, CONV1);
        push(memory.convolved, first, CONV1);
        float[] all = memory.all;
        conv2.apply(memory.convolved, all);
        tanh(all, 0, UNITS);
        float[] from = all;
        for (int i = 0; i < 3; i++) {
            gru(input[i], recurrent[i], memory, from, memory.gru[i]);
            from = memory.gru[i];
        }
        for (int i = 0; i < 3; i++) System.arraycopy(memory.gru[i], 0, all, (i + 1) * UNITS, UNITS);
        this.gains.apply(all, gains);
        sigmoid(gains, BANDS);
        speech.apply(all, memory.speech);
        sigmoid(memory.speech, 1);
        return memory.speech[0];
    }

    /** Keeps the last three frames, oldest first. */
    private static void push(float[] history, float[] frame, int size) {
        System.arraycopy(history, size, history, 0, 2 * size);
        System.arraycopy(frame, 0, history, 2 * size, size);
    }

    private static void gru(Layer input, Layer recurrent, Memory memory, float[] in, float[] state) {
        float[] gates = memory.gates;
        float[] past = memory.recurrent;
        input.apply(in, gates);
        recurrent.apply(state, past);
        for (int i = 0; i < 2 * UNITS; i++) gates[i] += past[i];
        sigmoid(gates, 2 * UNITS);
        for (int i = 0; i < UNITS; i++) gates[2 * UNITS + i] += past[2 * UNITS + i] * gates[UNITS + i];
        tanh(gates, 2 * UNITS, UNITS);
        for (int i = 0; i < UNITS; i++) {
            state[i] = gates[i] * state[i] + (1f - gates[i]) * gates[2 * UNITS + i];
        }
    }

    private static void sigmoid(float[] values, int count) {
        for (int i = 0; i < count; i++) values[i] = 0.5f + 0.5f * tanh(0.5f * values[i]);
    }

    private static void tanh(float[] values, int offset, int count) {
        for (int i = offset; i < offset + count; i++) values[i] = tanh(values[i]);
    }

    /** The approximation that the network was made for. */
    private static float tanh(float x) {
        float x2 = x * x;
        float numerator = (0.60863042f * x2 + 96.39235687f) * x2 + 952.52801514f;
        float denominator = (11.88600922f * x2 + 413.36801147f) * x2 + 952.72399902f;
        return Math.max(-1f, Math.min(1f, numerator * x / denominator));
    }
}
