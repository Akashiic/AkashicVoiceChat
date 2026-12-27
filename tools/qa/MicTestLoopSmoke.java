package dev.akashic.voicechat.client.audio;

/** The parts of the microphone test that decide what the player hears. No device is opened. */
public final class MicTestLoopSmoke {

    public static void main(String[] args) {
        HowlGuard talk = new HowlGuard();
        for (int frame = 0; frame < 5_000; frame++) check(!talk.hear(frame % 60 < 55 ? 0.4 : 0.05), "speech taken for a howl");
        HowlGuard howl = new HowlGuard();
        int frames = 0;
        while (!howl.hear(0.5)) check(++frames < 100, "a howl went on for two seconds");
        check(howl.hear(0.0), "playing resumed into the same howl");

        try (VoiceRoundTrip codec = new VoiceRoundTrip()) {
            double in = 0, out = 0;
            for (int frame = 0; frame < 50; frame++) {
                short[] pcm = new short[960];
                for (int i = 0; i < pcm.length; i++) {
                    pcm[i] = (short) (8_000 * Math.sin(2 * Math.PI * 440 * (frame * 960 + i) / 48_000.0));
                    if (frame > 10) in += pcm[i] * (double) pcm[i];
                }
                codec.pass(pcm);
                if (frame > 10) for (short sample : pcm) out += sample * (double) sample;
            }
            check(Math.abs(10 * Math.log10(out / in)) < 1.0, "the codec changed the loudness");
        }
        System.out.println("MIC_TEST_LOOP_OK");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
