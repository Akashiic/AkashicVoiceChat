package dev.akashic.voicechat.client.spatial;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dev.akashic.voicechat.client.spatial.SpatialScene.Point;

/** Pure geometry and loudness of 3D voice. No Minecraft, no OpenAL. */
public final class SpatialPlacementSmoke {

    private static final UUID SPEAKER = new UUID(1, 1);
    private static final long MS = 1_000_000L;
    private static int passed;

    public static void main(String[] args) {
        directions();
        lookingStraightDownKeepsLeftAndRight();
        farFromOrigin();
        naturalCurveIsTheOldOne();
        rangeEndsInSilence();
        unknownRangeNeverSilences();
        curvesNeverRise();
        clearIsLouderFarAway();
        entityWinsOverNetwork();
        distrustedEntityIsIgnored();
        networkStepsAreSmoothed();
        teleportIsImmediate();
        insideTheHeadIsCentered();
        walkingThroughHasNoJump();
        invalidInput();
        System.out.println("SPATIAL_PLACEMENT_OK scenarios=" + passed);
    }

    private static void directions() {
        // Yaw 0 looks to +Z, so west (-X) is on the right.
        offset(0, 0, -5, 0, 0, 5, 0, 0);
        offset(0, 0, 0, 0, 5, 0, 0, -5);
        offset(0, 0, 0, 5, 0, 0, 5, 0);
        // Yaw 90 looks to -X, so north (-Z) is on the right.
        offset(90, 0, 0, 0, -5, 5, 0, 0);
        offset(180, 0, 5, 0, 0, 5, 0, 0);
        offset(-90, 0, 5, 0, 0, 0, 0, -5);
        // Looking down 90 degrees: what is below is ahead, what was ahead is above the head.
        offset(0, 90, 0, -5, 0, 0, 0, -5);
        offset(0, 90, 0, 0, 5, 0, 5, 0);
        offset(0, -90, 0, 5, 0, 0, 0, -5);
        passed++;
    }

    private static void offset(float yaw, float pitch, double x, double y, double z, double right, double up,
        double back) {
        double[] result = new double[3];
        new SpatialScene(new Point(0, 0, 0), yaw, pitch, null).toListenerFrame(new Point(x, y, z), result);
        near(right, result[0], 1e-6, "right");
        near(up, result[1], 1e-6, "up");
        near(back, result[2], 1e-6, "back");
    }

    private static void lookingStraightDownKeepsLeftAndRight() {
        for (float pitch : new float[] { -90F, -89.9F, 0F, 89.9F, 90F }) offset(0, pitch, -5, 0, 0, 5, 0, 0);
        passed++;
    }

    private static void farFromOrigin() {
        double far = 29_000_000.25;
        double[] result = new double[3];
        new SpatialScene(new Point(far, 70, far), 0, 0, null).toListenerFrame(new Point(far - 0.75, 70, far), result);
        near(0.75, result[0], 1e-6, "precision at the world border");
        passed++;
    }

    private static void naturalCurveIsTheOldOne() {
        for (double distance = 0; distance <= 80; distance += 0.25) {
            double old = 4 / Math.min(48, Math.max(4, distance));
            near(old, DistanceCurve.NATURAL.gain(distance, 4, 0, 48), 1e-6, "unfaded curve");
            if (distance <= 48 * DistanceCurve.FADE_START)
                near(old, DistanceCurve.NATURAL.gain(distance, 4, 48, 48), 1e-6, "ranged curve before the fade");
        }
        passed++;
    }

    private static void rangeEndsInSilence() {
        for (DistanceCurve curve : DistanceCurve.values()) for (double range : new double[] { 2, 8, 48, 512 }) {
            check(curve.gain(range, 4, range, 48) == 0F, "audible at the end of the range");
            check(curve.gain(range + 1, 4, range, 48) == 0F, "audible beyond the range");
            check(curve.gain(range * 0.5, 4, range, 48) > 0F, "silent halfway");
        }
        passed++;
    }

    private static void unknownRangeNeverSilences() {
        // The server may deliver farther than this client's own setting.
        check(DistanceCurve.NATURAL.gain(100, 4, 0, 48) == DistanceCurve.NATURAL.gain(48, 4, 0, 48), "old limit");
        check(DistanceCurve.NATURAL.gain(100, 4, 0, 48) > 0F, "older server went silent");
        passed++;
    }

    private static void curvesNeverRise() {
        for (DistanceCurve curve : DistanceCurve.values()) for (double range : new double[] { 0, 48 }) {
            float last = 1F;
            for (double distance = 0; distance < 60; distance += 0.05) {
                float gain = curve.gain(distance, 4, range, 48);
                check(gain >= 0F && gain <= last + 1e-6F, "louder when farther at " + distance);
                check(last - gain < 0.02F, "step at " + distance);
                last = gain;
            }
        }
        passed++;
    }

    private static void clearIsLouderFarAway() {
        check(DistanceCurve.CLEAR.gain(32, 4, 48, 48) > 1.9F * DistanceCurve.NATURAL.gain(32, 4, 48, 48), "clear");
        check(DistanceCurve.fromConfig("clear") == DistanceCurve.CLEAR, "clear is not parsed");
        check(DistanceCurve.fromConfig("?") == DistanceCurve.NATURAL && DistanceCurve.fromConfig(null)
            == DistanceCurve.NATURAL, "bad value");
        passed++;
    }

    private static void entityWinsOverNetwork() {
        VoicePlacement placement = spatial(-5, 0, 0, 48);
        check(update(placement, scene(new Point(-4, 1.62, 0)), 0), "not placed");
        near(4, placement.x(), 1e-5, "entity x");
        near(1.62, placement.y(), 1e-5, "entity height");
        near(4, placement.position().distanceTo(new Point(0, 1.62, 0)), 1e-6, "published position");
        passed++;
    }

    private static void distrustedEntityIsIgnored() {
        VoicePlacement placement = spatial(-5, 0, 0, 48);
        update(placement, scene(new Point(-40, 0, 0)), 0);
        near(5, placement.x(), 1e-5, "entity in another place was trusted");
        passed++;
    }

    private static void networkStepsAreSmoothed() {
        VoicePlacement placement = spatial(-10, 0, 0, 48);
        update(placement, scene(null), 0);
        placement.receive(-11, 0, 0, 48);
        update(placement, scene(null), 10 * MS);
        check(placement.x() > 10.1F && placement.x() < 10.3F, "step was not spread: " + placement.x());
        for (int i = 2; i < 50; i++) update(placement, scene(null), i * 10 * MS);
        near(11, placement.x(), 1e-3, "did not arrive");
        passed++;
    }

    private static void teleportIsImmediate() {
        VoicePlacement placement = spatial(-10, 0, 0, 48);
        update(placement, scene(null), 0);
        placement.receive(30, 0, 0, 48);
        update(placement, scene(null), 10 * MS);
        near(-30, placement.x(), 1e-5, "teleport swept past the listener");
        passed++;
    }

    private static void insideTheHeadIsCentered() {
        VoicePlacement placement = spatial(0, 0, 0, 48);
        update(placement, scene(null), 0);
        near(0, placement.x(), 1e-6, "side");
        near(1, placement.y(), 1e-6, "height");
        near(1, placement.gain(), 1e-6, "gain");
        passed++;
    }

    private static void walkingThroughHasNoJump() {
        VoicePlacement placement = spatial(-3, 0, 0.1, 48);
        double last = Double.NaN;
        for (int i = 0; i <= 600; i++) {
            double x = -3 + i * 0.01;
            update(placement, scene(new Point(x, 0, 0.1)), i * 10 * MS);
            double length = Math
                .sqrt(placement.x() * placement.x() + placement.y() * placement.y() + placement.z() * placement.z());
            double side = placement.x() / length;
            check(Double.isNaN(last) || Math.abs(side - last) < 0.03, "voice jumped sides at " + x);
            last = side;
        }
        check(last < -0.99, "did not reach the other side");
        passed++;
    }

    private static void invalidInput() {
        VoicePlacement placement = new VoicePlacement();
        check(!update(placement, scene(null), 0), "placed without a position");
        placement.receive(Double.NaN, 0, 0, 48);
        check(!update(placement, scene(null), 0), "placed at NaN");
        placement.receive(1, 0, 0, Float.NaN);
        check(!placement.update(SPEAKER, null, DistanceCurve.NATURAL, 4, 48, 0), "placed without a listener");
        check(update(placement, scene(null), 0) && placement.gain() == 1F, "unstated range");
        check(placement.position() == null, "a group voice has a world position");
        passed++;
    }

    private static VoicePlacement spatial(double x, double y, double z, float range) {
        VoicePlacement placement = new VoicePlacement();
        placement.setSpatial(true);
        placement.receive(x, y, z, range);
        return placement;
    }

    private static boolean update(VoicePlacement placement, SpatialScene scene, long now) {
        return placement.update(SPEAKER, scene, DistanceCurve.NATURAL, 4, 48, now);
    }

    private static SpatialScene scene(Point speaker) {
        Map<UUID, Point> speakers = new HashMap<>();
        if (speaker != null) speakers.put(SPEAKER, speaker);
        return new SpatialScene(new Point(0, 0, 0), 0, 0, Collections.unmodifiableMap(speakers));
    }

    private static void near(double expected, double actual, double tolerance, String text) {
        check(Math.abs(expected - actual) <= tolerance, text + ": expected " + expected + " but was " + actual);
    }

    private static void check(boolean ok, String text) {
        if (!ok) throw new AssertionError(text);
    }
}
