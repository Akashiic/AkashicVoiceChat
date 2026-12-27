package dev.akashic.voicechat.client.acoustics;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Turns the world around the player into an {@link AcousticScene}, a few rays per tick. Client thread only. */
public final class AcousticEngine {

    static final float TICK_SECONDS = 0.05f;
    private static final int PATHS_WHILE_TALKING = 8;
    private static final int PATHS_WHILE_QUIET = 2;
    /** Each voice's path is measured again after this many ticks. */
    private static final int PATH_INTERVAL = 4;
    private static final float PATH_FADE_SECONDS = 0.2f;
    /** A jump longer than this between ticks is a teleport, and the old room no longer counts. */
    private static final double TELEPORT = 12;

    private static final class Track {

        VoicePath heard;
        VoicePath goal;
        int age;
        boolean present;
    }

    private final RoomProbe room = new RoomProbe();
    private final ReverbTracker reverb = new ReverbTracker();
    private final OcclusionProbe occlusion = new OcclusionProbe();
    private final Map<UUID, Track> tracks = new HashMap<>();
    private AcousticScene scene = AcousticScene.CLEAN;
    private double lastX = Double.NaN;
    private double lastY;
    private double lastZ;

    public record Settings(AcousticIntensity intensity, boolean occlusion) {}

    public AcousticScene tick(AcousticVoxels world, double x, double y, double z, Collection<HeardVoice> voices,
        Settings settings) {
        double moved = Math.abs(x - lastX) + Math.abs(y - lastY) + Math.abs(z - lastZ);
        if (!(moved < TELEPORT)) reset();
        lastX = x;
        lastY = y;
        lastZ = z;

        boolean submerged = water(world, x, y, z);
        RoomEstimate estimate = room
            .advance(world, x, y, z, voices.isEmpty() ? PATHS_WHILE_QUIET : PATHS_WHILE_TALKING);
        // Under water nothing echoes; the room is measured again after surfacing.
        if (submerged) reverb.measured(RoomEstimate.OPEN_AIR, settings.intensity);
        else if (estimate != null) reverb.measured(estimate, settings.intensity);

        VoicePath ambient = submerged ? OcclusionProbe.SUBMERGED : VoicePath.CLEAR;
        AcousticScene next = new AcousticScene(
            reverb.tick(TICK_SECONDS),
            ambient,
            paths(world, x, y, z, voices, submerged, settings.occlusion));
        // An unchanged scene keeps its identity, so the audio thread has nothing to do.
        if (!next.equals(scene)) scene = next;
        return scene;
    }

    private Map<UUID, VoicePath> paths(AcousticVoxels world, double x, double y, double z,
        Collection<HeardVoice> voices, boolean submerged, boolean walls) {
        for (Track track : tracks.values()) track.present = false;
        for (HeardVoice voice : voices) {
            Track track = tracks.get(voice.speaker());
            boolean fresh = track == null;
            if (fresh) {
                track = new Track();
                // Spread the measuring of a crowd over different ticks.
                track.age = tracks.size() % PATH_INTERVAL;
                tracks.put(voice.speaker(), track);
            }
            track.present = true;
            if (fresh || ++track.age % PATH_INTERVAL == 0) {
                track.goal = walls ? occlusion.trace(world, x, y, z, voice.x(), voice.y(), voice.z()) : VoicePath.CLEAR;
                if (submerged || water(world, voice.x(), voice.y(), voice.z()))
                    track.goal = track.goal.through(OcclusionProbe.SUBMERGED);
            }
            track.heard = fresh ? track.goal
                : track.heard.toward(track.goal, ReverbTracker.blend(TICK_SECONDS, PATH_FADE_SECONDS));
        }
        Map<UUID, VoicePath> paths = new HashMap<>();
        for (Iterator<Map.Entry<UUID, Track>> it = tracks.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<UUID, Track> entry = it.next();
            if (entry.getValue().present) paths.put(entry.getKey(), entry.getValue().heard);
            else it.remove();
        }
        return Map.copyOf(paths);
    }

    public void reset() {
        room.reset();
        reverb.reset();
        tracks.clear();
        scene = AcousticScene.CLEAN;
        lastX = Double.NaN;
    }

    private static boolean water(AcousticVoxels world, double x, double y, double z) {
        return world.at(VoxelRay.floor(x), VoxelRay.floor(y), VoxelRay.floor(z)) == AcousticMaterial.WATER;
    }
}
