package dev.akashic.voicechat.client.audio;

/**
 * Notices when the microphone test hears itself through the speakers. A voice has pauses and a howl has none, so this
 * waits for a sound that stays loud for longer than anyone speaks without a break. Pure.
 */
final class HowlGuard {

    private static final double LOUD = 0.2;
    private static final int FRAMES = 75;

    private int loud;
    private boolean howling;

    /** @return true from the moment a howl was noticed, for good */
    boolean hear(double rms) {
        loud = rms >= LOUD ? loud + 1 : 0;
        if (loud >= FRAMES) howling = true;
        return howling;
    }
}
