package dev.akashic.voicechat.client.spatial;

import java.util.Map;
import java.util.UUID;

/**
 * Immutable picture of where everyone is in one rendered frame, handed from the client thread to the audio thread.
 * World coordinates stay in double precision here. Only the small offset between the two heads becomes a float.
 */
public final class SpatialScene {

    /** A world position at the height of a player's mouth or ears. */
    public record Point(double x, double y, double z) {

        public double distanceTo(Point other) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        boolean finite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    public final Point listener;
    private final Map<UUID, Point> speakers;
    private final double sinYaw;
    private final double cosYaw;
    private final double sinPitch;
    private final double cosPitch;

    /** Angles are Minecraft's, in degrees: yaw 0 looks to +Z, and a positive pitch looks down. */
    public SpatialScene(Point listener, float yawDegrees, float pitchDegrees, Map<UUID, Point> speakers) {
        if (listener == null || !listener.finite() || !Float.isFinite(yawDegrees) || !Float.isFinite(pitchDegrees))
            throw new IllegalArgumentException("Invalid listener pose");
        this.listener = listener;
        this.speakers = speakers == null ? Map.of() : speakers;
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        sinYaw = Math.sin(yaw);
        cosYaw = Math.cos(yaw);
        sinPitch = Math.sin(pitch);
        cosPitch = Math.cos(pitch);
    }

    /** Position of a speaker whose player entity is loaded on this client, or null. */
    public Point speaker(UUID id) {
        return speakers.get(id);
    }

    /**
     * Writes the offset to {@code target} in OpenAL's listener frame: x to the right ear, y out of the top of the
     * head, z to the back. The up vector follows the pitch, so looking straight up or down keeps left and right.
     */
    void toListenerFrame(Point target, double[] offset) {
        double dx = target.x - listener.x;
        double dy = target.y - listener.y;
        double dz = target.z - listener.z;
        double ahead = -sinYaw * dx + cosYaw * dz;
        offset[0] = -cosYaw * dx - sinYaw * dz;
        offset[1] = dy * cosPitch + ahead * sinPitch;
        offset[2] = dy * sinPitch - ahead * cosPitch;
    }
}
