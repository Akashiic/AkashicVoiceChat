package dev.akashic.voicechat.client.acoustics;

import java.util.Locale;

/** How much of the surroundings the player wants to hear. Clarity is the lowest C50 the reverb may cause, in dB. */
public enum AcousticIntensity {

    SUBTLE(12f, 5.0f, 11.0f),
    NATURAL(9f, 4.0f, 9.0f),
    CINEMATIC(6f, 3.4f, 7.5f);

    /** Early-to-late energy ratio (C50) that the reverb never undercuts, whatever the room. */
    public final float minimumClarityDb;
    /** Mean free path, in blocks, below which a closed room stays completely dry. */
    public final float dryBelow;
    /** Mean free path, in blocks, from which a closed room gets its full reverb. */
    public final float fullAbove;

    AcousticIntensity(float minimumClarityDb, float dryBelow, float fullAbove) {
        this.minimumClarityDb = minimumClarityDb;
        this.dryBelow = dryBelow;
        this.fullAbove = fullAbove;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Unknown text falls back to NATURAL, so a hand-edited config can never disable voice. */
    public static AcousticIntensity parse(String value) {
        for (AcousticIntensity intensity : values()) {
            if (intensity.name()
                .equalsIgnoreCase(value)) return intensity;
        }
        return NATURAL;
    }
}
