package dev.akashic.voicechat.client.acoustics;

/** Walks a ray block by block (Amanatides and Woo). Reusable and allocation-free; confined to one thread. */
final class VoxelRay {

    interface Visitor {

        /** Called for each block entered after the first, with the distance at which it was entered. */
        boolean enter(int x, int y, int z, double distance);
    }

    /** Face crossed by the last step: 0 = x, 1 = y, 2 = z. */
    int axis;

    /**
     * Visits blocks until the visitor returns false or maxDistance is passed. Returns true if the visitor stopped it.
     */
    boolean walk(double ox, double oy, double oz, double dx, double dy, double dz, double maxDistance,
        Visitor visitor) {
        int x = floor(ox);
        int y = floor(oy);
        int z = floor(oz);
        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        int stepZ = dz > 0 ? 1 : -1;
        double deltaX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double deltaY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double deltaZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double nextX = dx == 0 ? Double.POSITIVE_INFINITY : (dx > 0 ? x + 1 - ox : ox - x) * deltaX;
        double nextY = dy == 0 ? Double.POSITIVE_INFINITY : (dy > 0 ? y + 1 - oy : oy - y) * deltaY;
        double nextZ = dz == 0 ? Double.POSITIVE_INFINITY : (dz > 0 ? z + 1 - oz : oz - z) * deltaZ;
        while (true) {
            double distance;
            if (nextX <= nextY && nextX <= nextZ) {
                distance = nextX;
                nextX += deltaX;
                x += stepX;
                axis = 0;
            } else if (nextY <= nextZ) {
                distance = nextY;
                nextY += deltaY;
                y += stepY;
                axis = 1;
            } else {
                distance = nextZ;
                nextZ += deltaZ;
                z += stepZ;
                axis = 2;
            }
            if (distance > maxDistance) return false;
            if (!visitor.enter(x, y, z, distance)) return true;
        }
    }

    static int floor(double value) {
        return (int) Math.floor(value);
    }
}
