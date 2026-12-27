package dev.akashic.voicechat.client.acoustics;

/** The world as sound sees it. Keeps the acoustics testable without Minecraft. */
@FunctionalInterface
public interface AcousticVoxels {

    /** Returns the material that fills this block, or null where sound passes freely (air, plants, unloaded chunks). */
    AcousticMaterial at(int x, int y, int z);
}
