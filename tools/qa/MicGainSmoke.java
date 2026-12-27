import java.util.Arrays;

import dev.akashic.voicechat.client.audio.MicGain;

public final class MicGainSmoke {
    private static final int FRAME = 960;

    public static void main(String[] args) {
        short[] untouched = tone(20_000, 0);
        short[] expected = untouched.clone();
        new MicGain().apply(untouched, 1.0);
        check(Arrays.equals(untouched, expected), "a gain of 1 changed the voice");

        short[] quiet = tone(3_000, 0);
        short[] source = quiet.clone();
        new MicGain().apply(quiet, 3.0);
        for (int i = 0; i < FRAME; i++) check(Math.abs(quiet[i] - 3 * source[i]) <= 1, "quiet voice is not exact");

        // From a whisper to a shout and back, for one second each. A shout may not be cut off anywhere.
        MicGain gain = new MicGain();
        int limit = (int) Math.ceil(0.97 * Short.MAX_VALUE) + 1;
        for (int frame = 0; frame < 150; frame++) {
            boolean loud = frame >= 50 && frame < 100;
            short[] pcm = tone(loud ? 30_000 : 2_000, frame * FRAME);
            gain.apply(pcm, 3.0);
            int peak = peak(pcm);
            // The very first block of the shout can pass the limit, and is then clipped as before.
            if (loud && frame > 50) check(peak <= limit, "clipped in frame " + frame + ": " + peak);
            if (loud && frame > 50) check(peak >= limit * 0.9, "shout too quiet in frame " + frame + ": " + peak);
            if (frame == 149) check(peak >= 5_900, "the gain did not come back: " + peak);
        }

        short[] extreme = new short[FRAME];
        Arrays.fill(extreme, Short.MIN_VALUE);
        new MicGain().apply(extreme, 3.0);
        for (short sample : extreme) check(sample < 0, "sample wrapped around");
        new MicGain().apply(new short[0], 3.0);
        short[] silence = new short[7];
        new MicGain().apply(silence, 2.0);
        check(peak(silence) == 0, "silence became noise");
        System.out.println("MIC_GAIN_OK");
    }

    private static short[] tone(int amplitude, int start) {
        short[] pcm = new short[FRAME];
        for (int i = 0; i < FRAME; i++) {
            pcm[i] = (short) (amplitude * Math.sin((start + i) * 2.0 * Math.PI * 440.0 / 48_000.0));
        }
        return pcm;
    }

    private static int peak(short[] pcm) {
        int peak = 0;
        for (short sample : pcm) peak = Math.max(peak, Math.abs(sample));
        return peak;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
