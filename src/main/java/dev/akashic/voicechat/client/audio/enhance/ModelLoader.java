package dev.akashic.voicechat.client.audio.enhance;

import java.io.IOException;

import dev.akashic.voicechat.AkashicVoiceChat;

/** Reads the network once, off the audio thread, and runs it until the JVM has compiled it. */
final class ModelLoader {

    private static final int WARM_UP_FRAMES = 150;

    private static volatile RnnModel model;
    private static Thread loading;

    private ModelLoader() {}

    /** The network, or null while it is being read. The first call starts that. Null forever if it cannot be read. */
    static RnnModel poll() {
        RnnModel ready = model;
        if (ready == null) begin();
        return ready;
    }

    /** For tests: waits for the network. */
    static RnnModel await() throws InterruptedException {
        begin().join();
        return model;
    }

    private static synchronized Thread begin() {
        if (loading == null) {
            loading = Thread.ofPlatform()
                .name("AkashicVoiceChat-NoiseModel")
                .daemon()
                .priority(Thread.MIN_PRIORITY)
                .start(ModelLoader::load);
        }
        return loading;
    }

    private static void load() {
        try {
            RnnModel read = RnnModel.load();
            warmUp(read);
            model = read;
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            AkashicVoiceChat.LOG
                .warn("Noise reduction and automatic gain are not available; the voice goes out as it is", failure);
        }
    }

    private static void warmUp(RnnModel read) {
        NoiseSuppressor suppressor = new NoiseSuppressor(read);
        float[] sound = new float[NoiseSuppressor.FRAME];
        for (int frame = 0; frame < WARM_UP_FRAMES; frame++) {
            for (int i = 0; i < sound.length; i++) sound[i] = (i * 7919 + frame * 31) % 200 - 100;
            suppressor.analyze(sound, 0);
            suppressor.render(sound, 0, 1f);
        }
    }
}
