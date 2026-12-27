package dev.akashic.voicechat.client.acoustics;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.BlockWall;
import net.minecraft.block.material.Material;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/** Reads the client world as sound sees it. Works for modded blocks through their material. Client thread only. */
public final class MinecraftVoxels implements AcousticVoxels {

    /** Below this share of a full block, sound goes around: signs, plates, torches, lanterns. */
    private static final double SOLID_VOLUME = 0.45;

    private record Traits(AcousticMaterial material, boolean opens) {}

    private static final Traits AIR = new Traits(null, false);

    private final Map<Block, Traits> traits = new IdentityHashMap<>();
    private World world;
    private Chunk chunk;

    public MinecraftVoxels in(World current) {
        world = current;
        // Chunks can be replaced between ticks, so never keep one longer than that.
        chunk = null;
        return this;
    }

    @Override
    public AcousticMaterial at(int x, int y, int z) {
        if (y < 0 || y > 255) return null;
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        if (chunk == null || chunk.xPosition != chunkX || chunk.zPosition != chunkZ)
            chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
        Block block = chunk.getBlock(x & 15, y, z & 15);
        Traits known = traits.get(block);
        if (known == null) {
            known = classify(block);
            traits.put(block, known);
        }
        // An open door is a hole in the wall.
        if (known.opens && open(block, x, y, z)) return null;
        return known.material;
    }

    private boolean open(Block block, int x, int y, int z) {
        // For a trapdoor, vanilla's "blocks movement" answers whether one can walk over it, which is the opposite.
        return block instanceof BlockTrapDoor ? BlockTrapDoor.func_150118_d(chunk.getBlockMetadata(x & 15, y, z & 15))
            : block.getBlocksMovement(world, x, y, z);
    }

    private static Traits classify(Block block) {
        Material material = block.getMaterial();
        if (material == Material.water) return new Traits(AcousticMaterial.WATER, false);
        if (material == Material.leaves) return new Traits(AcousticMaterial.FOLIAGE, false);
        if (material == Material.lava) return new Traits(AcousticMaterial.ROCK, false);
        if (!material.blocksMovement() || block instanceof BlockFence
            || block instanceof BlockFenceGate
            || block instanceof BlockWall) return AIR;
        boolean opens = block instanceof BlockDoor || block instanceof BlockTrapDoor;
        // Doors and panes are thin but close their opening. Their bounds depend on the block drawn last.
        if (!opens && !(block instanceof BlockPane) && volume(block) < SOLID_VOLUME) return AIR;
        return new Traits(materialOf(material), opens);
    }

    private static double volume(Block block) {
        return (block.getBlockBoundsMaxX() - block.getBlockBoundsMinX())
            * (block.getBlockBoundsMaxY() - block.getBlockBoundsMinY())
            * (block.getBlockBoundsMaxZ() - block.getBlockBoundsMinZ());
    }

    private static AcousticMaterial materialOf(Material material) {
        if (material == Material.wood || material == Material.gourd) return AcousticMaterial.WOOD;
        if (material == Material.iron || material == Material.anvil) return AcousticMaterial.METAL;
        if (material == Material.glass || material == Material.redstoneLight) return AcousticMaterial.GLASS;
        if (material == Material.ice || material == Material.packedIce) return AcousticMaterial.ICE;
        if (material == Material.cloth || material == Material.carpet || material == Material.sponge)
            return AcousticMaterial.FABRIC;
        if (material == Material.snow || material == Material.craftedSnow) return AcousticMaterial.SNOW;
        if (material == Material.grass || material == Material.ground
            || material == Material.sand
            || material == Material.clay) return AcousticMaterial.SOIL;
        if (material == Material.cactus || material == Material.plants || material == Material.vine)
            return AcousticMaterial.FOLIAGE;
        return AcousticMaterial.ROCK;
    }
}
