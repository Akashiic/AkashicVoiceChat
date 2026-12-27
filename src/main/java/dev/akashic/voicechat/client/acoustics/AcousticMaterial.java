package dev.akashic.voicechat.client.acoustics;

/**
 * How a block treats a voice. Absorption is the fraction of energy lost per reflection at 1 kHz and 4 kHz, rounded
 * from published building-acoustics tables. Transmission loss is what one block of wall takes from a voice crossing it.
 * It is far gentler than a real wall, because a muffled voice still has to be understood.
 */
public enum AcousticMaterial {

    ROCK(0.03f, 0.05f, 2.5f, 6.0f),
    METAL(0.03f, 0.03f, 2.5f, 6.0f),
    ICE(0.03f, 0.04f, 2.0f, 4.5f),
    GLASS(0.03f, 0.02f, 1.5f, 3.5f),
    WOOD(0.09f, 0.07f, 1.5f, 4.0f),
    WATER(0.01f, 0.02f, 0.0f, 0.0f),
    SOIL(0.30f, 0.50f, 2.5f, 6.5f),
    SNOW(0.65f, 0.80f, 0.8f, 3.0f),
    FABRIC(0.60f, 0.65f, 0.6f, 3.0f),
    FOLIAGE(0.55f, 0.75f, 0.2f, 0.8f);

    public final float absorption;
    public final float absorptionHigh;
    public final float lossDb;
    public final float lossHighDb;

    AcousticMaterial(float absorption, float absorptionHigh, float lossDb, float lossHighDb) {
        this.absorption = absorption;
        this.absorptionHigh = absorptionHigh;
        this.lossDb = lossDb;
        this.lossHighDb = lossHighDb;
    }
}
