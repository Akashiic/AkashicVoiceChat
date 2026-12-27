package dev.akashic.voicechat.client.acoustics;

/**
 * Reverb for the space around the listener.
 *
 * @param level     reverberant energy relative to the direct voice; 0 means no reverb at all
 * @param decay     seconds for the tail to fall by 60 dB
 * @param highRatio how much shorter the tail is at high frequencies
 */
public record VoiceReverb(float level, float decay, float highRatio) {

    public static final VoiceReverb DRY = new VoiceReverb(0f, 1f, 0.7f);

    /** The reverb starts this long after the voice, which keeps consonants clean. */
    public static final float PRE_DELAY = 0.020f;

    static final float MIN_DECAY = 0.6f;
    static final float MAX_DECAY = 2.6f;

    public boolean dry() {
        return level <= 0f;
    }

    /**
     * Decides whether a space deserves reverb. All three must hold: it is closed, it is large, and it rings. Missing
     * any of them leaves the voice untouched, so trees, porches, houses, tunnels and streets stay dry.
     */
    public static VoiceReverb of(RoomEstimate room, AcousticIntensity intensity) {
        double closed = 1 - ramp(room.openness(), 0.02, 0.08);
        double large = ramp(room.meanFreePath(), intensity.dryBelow, intensity.fullAbove);
        double time = room.reverberationTime();
        double rings = ramp(time, 0.6, 1.1);
        double presence = closed * large * rings;
        if (presence < 0.1) return DRY;
        float decay = (float) Math.clamp(time, MIN_DECAY, MAX_DECAY);
        float highRatio = (float) Math.clamp(room.reverberationTimeHigh() / time, 0.3, 0.85);
        return new VoiceReverb((float) presence * loudest(decay, intensity.minimumClarityDb), decay, highRatio);
    }

    /** Largest reverberant energy that still leaves the requested C50 for a tail with this decay. */
    static float loudest(float decay, float clarityDb) {
        double late = lateShare(decay);
        double ratio = Math.pow(10, clarityDb / 10);
        // C50 = (direct + early) / late, with direct = 1.
        return (float) (1 / (late * ratio - (1 - late)));
    }

    /** Share of the tail's energy that arrives more than 50 ms after the voice. */
    static double lateShare(float decay) {
        return Math.exp(-6 * Math.log(10) * (0.050 - PRE_DELAY) / decay);
    }

    /** C50 in dB heard with this reverb, before anything the output device adds. */
    public double clarityDb() {
        if (dry()) return Double.POSITIVE_INFINITY;
        double late = lateShare(decay);
        return 10 * Math.log10((1 + level * (1 - late)) / (level * late));
    }

    private static double ramp(double value, double low, double high) {
        double t = Math.clamp((value - low) / (high - low), 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }
}
