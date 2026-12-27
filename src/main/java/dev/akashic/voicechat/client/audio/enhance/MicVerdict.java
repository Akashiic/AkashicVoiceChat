package dev.akashic.voicechat.client.audio.enhance;

import java.util.Locale;

/** What the microphone test tells the player, worst problem first. */
public enum MicVerdict {

    /** The microphone itself is set too loud. Only the system settings can help. */
    CLIPPING,
    /** Nobody spoke yet. */
    WAITING,
    /** Voice activation would not let this voice through. */
    BELOW_THRESHOLD,
    /** Others would have to strain to hear this. */
    TOO_QUIET,
    /** Others hear the room too, and noise reduction is off. */
    NOISY,
    GOOD;

    private static final double QUIET_DB = -32.0;
    private static final double AUDIBLE_NOISE_DB = -50.0;
    private static final double COMFORTABLE_DISTANCE_DB = 25.0;

    /** @return null while there is nothing to say, because the voice is not being analyzed */
    public static MicVerdict of(MicEnhancer.Report report, MicEnhancer.Settings settings, boolean voiceActivation,
        double thresholdDb) {
        if (report.clipped()) return CLIPPING;
        if (!report.listening()) return null;
        double voice = report.voiceDb();
        if (Double.isNaN(voice)) return WAITING;
        if (voiceActivation && voice + AutoGain.decibels(settings.gain()) < thresholdDb) return BELOW_THRESHOLD;
        if (voice + report.gainDb() < QUIET_DB) return TOO_QUIET;
        // A comparison with an unknown noise floor is false, which is right.
        boolean heard = report.noiseDb() + report.gainDb() > AUDIBLE_NOISE_DB
            && voice - report.noiseDb() < COMFORTABLE_DISTANCE_DB;
        return heard && !settings.noiseReduction() ? NOISY : GOOD;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
