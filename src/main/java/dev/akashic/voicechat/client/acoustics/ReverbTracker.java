package dev.akashic.voicechat.client.acoustics;

/**
 * Moves the audible reverb toward the measured one. Entering a large space needs lasting evidence and fades in slowly;
 * leaving it fades out quickly. A single odd measurement therefore never makes a sound.
 */
public final class ReverbTracker {

    static final float CONFIRM_SECONDS = 1.0f;
    static final float FADE_IN_SECONDS = 1.5f;
    static final float FADE_OUT_SECONDS = 0.3f;

    private VoiceReverb target = VoiceReverb.DRY;
    private float minimumClarityDb = AcousticIntensity.NATURAL.minimumClarityDb;
    private float evidence;
    private float level;
    private float decay = VoiceReverb.DRY.decay();
    private float highRatio = VoiceReverb.DRY.highRatio();

    public void measured(RoomEstimate room, AcousticIntensity intensity) {
        target = VoiceReverb.of(room, intensity);
        minimumClarityDb = intensity.minimumClarityDb;
    }

    public VoiceReverb tick(float seconds) {
        evidence = target.dry() ? 0f : Math.min(CONFIRM_SECONDS, evidence + seconds);
        boolean confirmed = evidence >= CONFIRM_SECONDS;
        float goal = confirmed ? target.level() : 0f;
        if (confirmed) {
            // An inaudible tail can take the new shape at once; an audible one glides to it.
            float glide = level <= 0f ? 1f : blend(seconds, FADE_IN_SECONDS);
            decay += (target.decay() - decay) * glide;
            highRatio += (target.highRatio() - highRatio) * glide;
        }
        level += (goal - level) * blend(seconds, goal > level ? FADE_IN_SECONDS : FADE_OUT_SECONDS);
        if (goal == 0f && level < 1e-4f) level = 0f;
        if (level == 0f) return VoiceReverb.DRY;
        // The clarity limit also holds while the decay is still gliding toward the new room.
        return new VoiceReverb(Math.min(level, VoiceReverb.loudest(decay, minimumClarityDb)), decay, highRatio);
    }

    public void reset() {
        target = VoiceReverb.DRY;
        evidence = 0f;
        level = 0f;
    }

    /** Step for an exponential fade that is 95 % done after the given time. */
    static float blend(float seconds, float fadeSeconds) {
        return 1f - (float) Math.exp(-3f * seconds / fadeSeconds);
    }
}
