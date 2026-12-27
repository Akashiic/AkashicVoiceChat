package dev.akashic.voicechat.client.acoustics;

/**
 * Estimates the space around the listener by following sound paths through several reflections.
 *
 * <p>
 * Following reflections is what separates "there is something above my head" from "I am inside a closed space". Under a
 * tree, on a porch or beside a cliff most paths leave for the open air after one or two bounces, however many blocks
 * the first ray touched. The work is spread over several ticks. Call only from the client thread.
 */
public final class RoomProbe implements VoxelRay.Visitor {

    static final int PATHS = 64;
    static final int MAX_BOUNCES = 4;
    static final double MAX_SEGMENT = 48;

    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    private final VoxelRay ray = new VoxelRay();
    private AcousticVoxels voxels;
    private int nextPath;
    private int segments;
    private int escapes;
    private double lengthSum;
    private double absorptionSum;
    private double absorptionHighSum;
    private AcousticMaterial hitMaterial;
    private double hitDistance;

    /** Traces up to {@code paths} paths. Returns an estimate when a full set is complete, otherwise null. */
    public RoomEstimate advance(AcousticVoxels world, double x, double y, double z, int paths) {
        voxels = world;
        for (int i = 0; i < paths; i++) {
            trace(nextPath, x, y, z);
            if (++nextPath == PATHS) {
                RoomEstimate estimate = finish();
                reset();
                return estimate;
            }
        }
        return null;
    }

    public void reset() {
        nextPath = 0;
        segments = 0;
        escapes = 0;
        lengthSum = 0;
        absorptionSum = 0;
        absorptionHighSum = 0;
    }

    private RoomEstimate finish() {
        int hits = segments - escapes;
        if (hits == 0) return RoomEstimate.OPEN_AIR;
        return new RoomEstimate(
            escapes / (double) segments,
            lengthSum / hits,
            absorptionSum / hits,
            absorptionHighSum / hits);
    }

    private void trace(int path, double x, double y, double z) {
        // Evenly spread first directions. The same set every time keeps a still listener's estimate still.
        double dy = 1 - (2 * path + 1) / (double) PATHS;
        double flat = Math.sqrt(1 - dy * dy);
        double dx = Math.cos(GOLDEN_ANGLE * path) * flat;
        double dz = Math.sin(GOLDEN_ANGLE * path) * flat;
        long random = mix(path + 1L);
        for (int bounce = 0; bounce <= MAX_BOUNCES; bounce++) {
            segments++;
            if (!ray.walk(x, y, z, dx, dy, dz, MAX_SEGMENT, this)) {
                escapes++;
                return;
            }
            lengthSum += hitDistance;
            absorptionSum += hitMaterial.absorption;
            absorptionHighSum += hitMaterial.absorptionHigh;
            // Step back so the next segment starts in the air in front of the surface.
            double reach = Math.max(0, hitDistance - 1e-4);
            x += dx * reach;
            y += dy * reach;
            z += dz * reach;
            // Rough surfaces scatter: leave with a cosine-weighted direction around the surface normal.
            random = mix(random);
            double u = (random >>> 40) / (double) (1 << 24);
            double angle = 2 * Math.PI * ((random & 0xFFFFFF) / (double) (1 << 24));
            double normal = Math.sqrt(1 - u);
            double a = Math.sqrt(u) * Math.cos(angle);
            double b = Math.sqrt(u) * Math.sin(angle);
            switch (ray.axis) {
                case 0 -> {
                    dx = dx > 0 ? -normal : normal;
                    dy = a;
                    dz = b;
                }
                case 1 -> {
                    dy = dy > 0 ? -normal : normal;
                    dx = a;
                    dz = b;
                }
                default -> {
                    dz = dz > 0 ? -normal : normal;
                    dx = a;
                    dy = b;
                }
            }
        }
    }

    @Override
    public boolean enter(int x, int y, int z, double distance) {
        AcousticMaterial material = voxels.at(x, y, z);
        if (material == null) return true;
        hitMaterial = material;
        hitDistance = distance;
        return false;
    }

    private static long mix(long value) {
        value += 0x9E3779B97F4A7C15L;
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
}
