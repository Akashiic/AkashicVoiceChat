package dev.akashic.voicechat.client.acoustics;

/**
 * What the way from a speaker to the listener does to the voice. All values are linear gains.
 *
 * @param gain     overall level
 * @param gainHigh extra level at high frequencies; below 1 the voice sounds muffled
 * @param send     share of the voice that feeds the listener's reverb
 */
public record VoicePath(float gain, float gainHigh, float send) {

    public static final VoicePath CLEAR = new VoicePath(1f, 1f, 1f);

    public boolean clear() {
        return gain >= 0.999f && gainHigh >= 0.999f;
    }

    /** The voice after also crossing something else on its way. */
    VoicePath through(VoicePath other) {
        return new VoicePath(gain * other.gain, gainHigh * other.gainHigh, send * other.send);
    }

    /** One tick of a short fade, so walking past a doorway does not click. */
    VoicePath toward(VoicePath goal, float amount) {
        if (Math.abs(goal.gain - gain) + Math.abs(goal.gainHigh - gainHigh) + Math.abs(goal.send - send) < 0.004f)
            return goal;
        return new VoicePath(
            gain + (goal.gain - gain) * amount,
            gainHigh + (goal.gainHigh - gainHigh) * amount,
            send + (goal.send - send) * amount);
    }
}
