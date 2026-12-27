package dev.akashic.voicechat.server;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerStateRegistry {

    public static final class PlayerState {

        public final int dimension;
        public final double x;
        public final double y;
        public final double z;
        /** Height that the voice comes from. {@link #y} is the feet. */
        public final double mouthY;

        public PlayerState(int dimension, double x, double y, double z, double mouthY) {
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.mouthY = mouthY;
        }
    }

    private static final Map<UUID, PlayerState> STATES = new ConcurrentHashMap<>();

    private PlayerStateRegistry() {}

    public static void update(UUID playerId, int dimension, double x, double y, double z) {
        update(playerId, dimension, x, y, z, y);
    }

    public static void update(UUID playerId, int dimension, double x, double y, double z, double mouthY) {
        STATES.put(playerId, new PlayerState(dimension, x, y, z, mouthY));
    }

    public static PlayerState get(UUID playerId) {
        return STATES.get(playerId);
    }

    public static void remove(UUID playerId) {
        STATES.remove(playerId);
    }

    public static void clear() {
        STATES.clear();
    }
}
