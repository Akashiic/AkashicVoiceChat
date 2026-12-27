package dev.akashic.voicechat.client.acoustics;

/**
 * Measures how much wall stands between a speaker and the listener. It compares several parallel paths and follows the
 * clearest ones, so a pillar, a fence or an open door beside the speaker barely changes the voice. The loss is capped:
 * a voice behind a wall sounds muffled but stays understandable. Call only from the client thread.
 */
public final class OcclusionProbe implements VoxelRay.Visitor {

    static final float MAX_LOSS_DB = 5f;
    static final float MAX_HIGH_LOSS_DB = 12f;

    /** Muffling under water: the low end stays, the top end is softened. */
    static final VoicePath SUBMERGED = new VoicePath(0.85f, 0.25f, 0f);

    private static final double SIDE = 0.9;
    private static final double[][] OFFSETS = { { 0, 0 }, { SIDE, 0 }, { -SIDE, 0 }, { 0, SIDE }, { 0, -SIDE } };

    private final VoxelRay ray = new VoxelRay();
    private AcousticVoxels voxels;
    private int endX;
    private int endY;
    private int endZ;
    private float loss;
    private float lossHigh;

    public VoicePath trace(AcousticVoxels world, double lx, double ly, double lz, double sx, double sy, double sz) {
        double dx = sx - lx;
        double dy = sy - ly;
        double dz = sz - lz;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.5) return VoicePath.CLEAR;
        dx /= length;
        dy /= length;
        dz /= length;
        double flat = Math.sqrt(dx * dx + dz * dz);
        double sideX = flat < 1e-3 ? 1 : -dz / flat;
        double sideZ = flat < 1e-3 ? 0 : dx / flat;
        // side x direction
        double upX = -sideZ * dy;
        double upY = sideZ * dx - sideX * dz;
        double upZ = sideX * dy;
        voxels = world;
        double best = 0;
        double sum = 0;
        double bestHigh = 0;
        double sumHigh = 0;
        for (double[] offset : OFFSETS) {
            double ox = sideX * offset[0] + upX * offset[1];
            double oy = upY * offset[1];
            double oz = sideZ * offset[0] + upZ * offset[1];
            loss = 0;
            lossHigh = 0;
            endX = VoxelRay.floor(sx + ox);
            endY = VoxelRay.floor(sy + oy);
            endZ = VoxelRay.floor(sz + oz);
            // A shifted path that starts inside a wall counts that wall. The first path starts in the listener's head.
            if (offset != OFFSETS[0])
                add(world.at(VoxelRay.floor(lx + ox), VoxelRay.floor(ly + oy), VoxelRay.floor(lz + oz)));
            ray.walk(lx + ox, ly + oy, lz + oz, dx, dy, dz, length, this);
            if (loss == 0 && offset == OFFSETS[0]) return VoicePath.CLEAR;
            double through = linear(loss);
            double throughHigh = linear(loss + lossHigh);
            best = Math.max(best, through);
            bestHigh = Math.max(bestHigh, throughHigh);
            sum += through;
            sumHigh += throughHigh;
        }
        double level = (best + sum / OFFSETS.length) / 2;
        double levelHigh = (bestHigh + sumHigh / OFFSETS.length) / 2;
        float gain = (float) Math.max(linear(MAX_LOSS_DB), level);
        float high = (float) Math.clamp(levelHigh / level, linear(MAX_HIGH_LOSS_DB), 1.0);
        return new VoicePath(gain, high, gain * high);
    }

    @Override
    public boolean enter(int x, int y, int z, double distance) {
        // The block that holds the speaker's head is not a wall.
        if (x == endX && y == endY && z == endZ) return false;
        add(voxels.at(x, y, z));
        return loss < 4 * MAX_LOSS_DB;
    }

    private void add(AcousticMaterial material) {
        if (material == null) return;
        loss += material.lossDb;
        lossHigh += material.lossHighDb;
    }

    static double linear(double lossDb) {
        return Math.pow(10, -lossDb / 20);
    }
}
