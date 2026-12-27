package dev.akashic.voicechat.client.spatial;

import java.util.UUID;

import dev.akashic.voicechat.client.spatial.SpatialScene.Point;

/**
 * Where one speaker is heard from, updated many times per voice frame. Audio-thread confined, except for
 * {@link #position()}.
 */
public final class VoicePlacement {

    /** A network position and the loaded player may differ by the latency, but not by more than this. */
    static final double TRUST_ENTITY_BLOCKS = 16.0;
    /** A longer jump is a teleport: the voice moves at once instead of sweeping past the listener. */
    static final double TELEPORT_BLOCKS = 8.0;
    /** Inside this distance the direction to a voice stops meaning anything, so it is drawn to the center. */
    static final double HEAD_BLOCKS = 1.0;
    /** Network positions change 20 times per second. This spreads each step over the time to the next one. */
    static final double NETWORK_SMOOTHING_SECONDS = 0.05;
    static final double GAIN_SMOOTHING_SECONDS = 0.02;

    private final double[] offset = new double[3];
    private Point network;
    private volatile Point heard;
    private volatile boolean spatial;
    private double range;
    private long lastNanos;
    private boolean started;
    private float gain;

    /** False for groups, radio and self-echo, which have no place in the world. */
    public void setSpatial(boolean value) {
        spatial = value;
    }

    public boolean spatial() {
        return spatial;
    }

    /** World position of the voice, readable from any thread, or null before the first update. */
    public Point position() {
        return spatial ? heard : null;
    }

    /** Position and delivery range carried by the newest voice frame. A range of 0 means that none was stated. */
    public void receive(double x, double y, double z, float statedRange) {
        network = new Point(x, y, z);
        range = Float.isFinite(statedRange) && statedRange > 0F ? statedRange : 0.0;
    }

    /** Returns false while there is not enough information to place the voice. */
    public boolean update(UUID speaker, SpatialScene scene, DistanceCurve curve, double reference, double limit,
        long nowNanos) {
        if (scene == null || network == null || !network.finite()) return false;
        double elapsed = started ? Math.max(0.0, (nowNanos - lastNanos) / 1.0e9) : 0.0;
        lastNanos = nowNanos;

        Point entity = scene.speaker(speaker);
        if (entity != null && entity.finite() && entity.distanceTo(network) <= TRUST_ENTITY_BLOCKS) {
            // The renderer already interpolates this one, and it is what the player sees.
            heard = entity;
        } else if (!started || heard.distanceTo(network) > TELEPORT_BLOCKS) {
            heard = network;
        } else {
            double step = blend(elapsed, NETWORK_SMOOTHING_SECONDS);
            heard = new Point(
                heard.x() + (network.x() - heard.x()) * step,
                heard.y() + (network.y() - heard.y()) * step,
                heard.z() + (network.z() - heard.z()) * step);
        }

        double distance = heard.distanceTo(scene.listener);
        float target = curve.gain(distance, reference, range, limit);
        gain = started ? gain + (target - gain) * (float) blend(elapsed, GAIN_SMOOTHING_SECONDS) : target;
        if (Math.abs(target - gain) < 1.0e-4F) gain = target;
        started = true;

        scene.toListenerFrame(heard, offset);
        if (distance < HEAD_BLOCKS) {
            // Every renderer spreads height over both ears, so raising the source narrows it smoothly.
            offset[1] += Math.sqrt(HEAD_BLOCKS * HEAD_BLOCKS - distance * distance);
        }
        return true;
    }

    private static double blend(double elapsed, double timeConstant) {
        return 1.0 - Math.exp(-elapsed / timeConstant);
    }

    public float x() {
        return (float) offset[0];
    }

    public float y() {
        return (float) offset[1];
    }

    public float z() {
        return (float) offset[2];
    }

    /** Distance gain only. Voice volume and the speaker's own volume are applied by the channel. */
    public float gain() {
        return gain;
    }
}
