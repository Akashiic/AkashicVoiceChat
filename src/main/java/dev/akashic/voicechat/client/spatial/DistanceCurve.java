package dev.akashic.voicechat.client.spatial;

import java.util.Locale;

/**
 * Loudness of a voice by distance. Within the reference distance a voice plays at full volume.
 *
 * <p>
 * When the server states how far the voice is delivered, the last fifth of that range fades to silence, so a speaker
 * who walks out of range fades out instead of being cut. An older server states no range. Its voices keep the
 * unfaded curve, because the client's own setting may be shorter than the server's.
 */
public enum DistanceCurve {

    /** Free field: 6 dB less for each doubling of the distance. This is what the mod always used. */
    NATURAL(1.0),
    /** About 4 dB less for each doubling, as measured in reverberant rooms. Distant speech stays clearer. */
    CLEAR(2.0 / 3.0);

    static final double FADE_START = 0.8;

    private final double exponent;

    DistanceCurve(double exponent) {
        this.exponent = exponent;
    }

    /**
     * @param range the distance at which the server stops delivering this voice, or 0 when it is unknown
     * @param limit the distance beyond which an unfaded voice gets no quieter
     */
    public float gain(double distance, double reference, double range, double limit) {
        if (!(distance >= 0.0)) return 0F;
        double nearest = Math.max(reference, 0.01);
        double effective = range > 0.0 ? distance : Math.min(distance, Math.max(limit, nearest));
        double gain = effective <= nearest ? 1.0 : Math.pow(nearest / effective, exponent);
        return (float) (range > 0.0 ? gain * edgeFade(distance / range) : gain);
    }

    private static double edgeFade(double fraction) {
        if (fraction <= FADE_START) return 1.0;
        if (fraction >= 1.0) return 0.0;
        return 0.5 + 0.5 * Math.cos(Math.PI * (fraction - FADE_START) / (1.0 - FADE_START));
    }

    public static DistanceCurve fromConfig(String value) {
        return value != null && "clear".equals(
            value.trim()
                .toLowerCase(Locale.ROOT)) ? CLEAR : NATURAL;
    }
}
