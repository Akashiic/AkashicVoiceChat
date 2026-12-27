package dev.akashic.voicechat.client.audio.enhance;

/**
 * Finds the gain that brings a voice to the same loudness for everyone. It listens only while somebody speaks, so
 * pauses,
 * keyboards and fans never turn the microphone up. The limiter of the microphone gain catches what it cannot foresee.
 * Pure, one instance per capture, levels are linear with 1 as full scale.
 */
final class AutoGain {

    static final double TARGET_DB = -20.0;
    static final double MIN_DB = -12.0;
    static final double MAX_DB = 18.0;
    /** Noise that goes out with the voice stays below this. */
    private static final double NOISE_CEILING_DB = -50.0;
    private static final float SURE_SPEECH = 0.8f;
    /** Speech this much quieter than usual is a breath, a distant voice or a word ending. */
    private static final double FAINT = db(-20.0);
    private static final double FAINT_DECAY = Math.pow(10.0, -0.01 / 10.0);
    private static final int MEMORY = 200;
    private static final int FIRST_SECOND = 100;
    private static final double UP = 0.06;
    private static final double DOWN = 0.12;
    private static final double TOLERANCE_DB = 1.0;

    /** What one capture learned about a voice, for the next one. */
    record Learned(double power, int frames, double gainDb) {}

    private double power;
    private int frames;
    private double gainDb;

    /** @param startDb the gain to begin with, usually the one of the settings */
    AutoGain(double startDb) {
        gainDb = Math.clamp(startDb, MIN_DB, MAX_DB);
    }

    AutoGain(Learned learned) {
        power = learned.power;
        frames = learned.frames;
        gainDb = learned.gainDb;
    }

    Learned learned() {
        return new Learned(power, frames, gainDb);
    }

    /** Takes in 10 ms. */
    void hear(double level, float speech, double noiseFloor) {
        if (speech < SURE_SPEECH || level <= 0.0) return;
        double heard = level * level;
        if (frames > 0 && heard < power * FAINT) {
            // Someone who really became quieter is followed after a while.
            power *= FAINT_DECAY;
            return;
        }
        frames = Math.min(MEMORY, frames + 1);
        power += (heard - power) / frames;
        // Half a word is not enough to judge a voice.
        if (frames < 10) return;

        double wanted = TARGET_DB - levelDb();
        if (noiseFloor > 0.0) wanted = Math.min(wanted, Math.max(0.0, NOISE_CEILING_DB - decibels(noiseFloor)));
        wanted = Math.clamp(wanted, MIN_DB, MAX_DB);
        double missing = wanted - gainDb;
        if (Math.abs(missing) <= TOLERANCE_DB) return;
        double hurry = frames < FIRST_SECOND ? 5.0 : 1.0;
        gainDb += Math.clamp(missing, -DOWN * hurry, UP * hurry);
    }

    double gain() {
        return Math.pow(10.0, gainDb / 20.0);
    }

    double gainDb() {
        return gainDb;
    }

    /** How loud the voice reaches the microphone, or negative infinity before anyone spoke. */
    double levelDb() {
        return 10.0 * Math.log10(power);
    }

    boolean knowsVoice() {
        return frames >= 50;
    }

    static double decibels(double level) {
        return 20.0 * Math.log10(level);
    }

    private static double db(double value) {
        return Math.pow(10.0, value / 10.0);
    }
}
