package dev.akashic.voicechat.client.acoustics;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Everyday places must stay dry, large closed ones must ring, and a voice must always stay clear. No Minecraft needed. */
public final class AcousticsSmoke {

    private static final AcousticMaterial ROCK = AcousticMaterial.ROCK, WOOD = AcousticMaterial.WOOD,
        GLASS = AcousticMaterial.GLASS, SOIL = AcousticMaterial.SOIL, LEAVES = AcousticMaterial.FOLIAGE,
        WATER = AcousticMaterial.WATER;
    private static final double EYES = 1.62;
    private static final AcousticEngine.Settings NATURAL = new AcousticEngine.Settings(AcousticIntensity.NATURAL, true);
    private static final UUID SPEAKER = new UUID(1, 2);
    private static int passed;

    interface Scenario { void run(); }

    public static void main(String[] args) {
        // Every place the old classifier called a cave, plus open ones it got right.
        dry("open_field", (x, y, z) -> y < 0 ? SOIL : null);
        dry("under_a_tree", (x, y, z) -> y < 0 ? SOIL
            : y >= 4 && y <= 6 && Math.abs(x) <= 2 && Math.abs(z) <= 2 ? LEAVES : x == 3 && z == 0 && y < 5 ? WOOD : null);
        dry("dense_forest", (x, y, z) -> y < 0 ? SOIL : y >= 5 && y <= 7 ? LEAVES
            : Math.floorMod(x, 5) == 3 && Math.floorMod(z, 5) == 3 ? WOOD : null);
        dry("one_block_overhead", (x, y, z) -> y < 0 ? SOIL : x == 0 && z == 0 && y == 3 ? ROCK : null);
        dry("porch", (x, y, z) -> y < 0 ? SOIL : y == 3 && Math.abs(x) <= 3 && z >= -2 && z <= 3 ? WOOD
            : z == -3 && y < 4 && Math.abs(x) <= 6 ? WOOD : null);
        dry("market_roof_on_pillars", (x, y, z) -> y < 0 ? ROCK
            : y == 5 && Math.abs(x) <= 10 && Math.abs(z) <= 10 ? WOOD : null);
        dry("street", (x, y, z) -> y < 0 || Math.abs(x) >= 4 && y < 15 ? ROCK : null);
        dry("wooden_house", box(3, 4, 3, WOOD, null));
        AcousticVoxels stone = box(3, 3, 3, ROCK, null);
        dry("stone_house_with_windows", (x, y, z) -> x == 4 && y == 1 && Math.abs(z) <= 1 ? GLASS : stone.at(x, y, z));
        dry("mine_tunnel", box(2, 3, 60, ROCK, ROCK));
        dry("small_cave", box(4, 5, 4, ROCK, ROCK));
        AcousticVoxels cave = box(10, 10, 10, ROCK, ROCK);
        dry("cave_mouth", (x, y, z) -> z > 3 && y >= 0 ? null : cave.at(x, y, z));

        wet("cave", cave);
        wet("cavern", box(20, 20, 20, ROCK, ROCK));
        wet("cathedral", box(10, 18, 25, ROCK, null));

        test("clarity_is_never_undercut", AcousticsSmoke::clarity);
        test("intensity_orders_reverb", AcousticsSmoke::intensity);
        test("one_odd_measurement_is_silent", AcousticsSmoke::evidence);
        test("reverb_fades_in_slowly_and_out_fast", AcousticsSmoke::fades);
        test("teleport_forgets_the_old_room", AcousticsSmoke::teleport);
        test("water_muffles_and_never_echoes", AcousticsSmoke::water);
        test("clear_view_is_untouched", AcousticsSmoke::clearView);
        test("walls_muffle_but_stay_audible", AcousticsSmoke::walls);
        test("narrow_obstacles_barely_matter", AcousticsSmoke::pillar);
        test("occlusion_can_be_turned_off", AcousticsSmoke::occlusionOff);
        test("steady_scene_keeps_identity", AcousticsSmoke::steady);
        test("silent_speakers_are_forgotten", AcousticsSmoke::forgotten);
        test("unknown_config_text_is_natural",
            () -> check(AcousticIntensity.parse("??") == AcousticIntensity.NATURAL
                && AcousticIntensity.parse("Subtle") == AcousticIntensity.SUBTLE, "parse"));
        System.out.println("ACOUSTICS_OK scenarios=" + passed);
    }

    private static void clarity() {
        for (AcousticIntensity intensity : AcousticIntensity.values())
            for (double open = 0; open <= 0.1; open += 0.01) for (double path = 1; path < 60; path += 1.5)
                for (double loss = 0.01; loss < 0.7; loss += 0.03) {
                    VoiceReverb reverb = VoiceReverb.of(new RoomEstimate(open, path, loss, loss), intensity);
                    check(reverb.clarityDb() >= intensity.minimumClarityDb - 0.01, "clarity " + reverb);
                    check(Float.isFinite(reverb.level()) && reverb.decay() >= 0.1f && reverb.decay() <= 20f,
                        "EFX range " + reverb);
                }
    }

    private static void intensity() {
        RoomEstimate cavern = measure(box(20, 20, 20, ROCK, ROCK), 0.5, 0.5);
        float subtle = VoiceReverb.of(cavern, AcousticIntensity.SUBTLE).level();
        float natural = VoiceReverb.of(cavern, AcousticIntensity.NATURAL).level();
        float cinematic = VoiceReverb.of(cavern, AcousticIntensity.CINEMATIC).level();
        check(subtle > 0 && subtle < natural && natural < cinematic, "order");
    }

    private static void evidence() {
        ReverbTracker tracker = new ReverbTracker();
        RoomEstimate cavern = new RoomEstimate(0, 20, 0.03, 0.05);
        for (int i = 0; i < 400; i++) {
            tracker.measured(i % 16 < 8 ? cavern : RoomEstimate.OPEN_AIR, AcousticIntensity.CINEMATIC);
            check(tracker.tick(0.05f).dry(), "flicker became audible");
        }
    }

    private static void fades() {
        ReverbTracker tracker = new ReverbTracker();
        tracker.measured(new RoomEstimate(0, 20, 0.03, 0.05), AcousticIntensity.NATURAL);
        float previous = 0;
        int ticks = 0;
        VoiceReverb now;
        do {
            now = tracker.tick(0.05f);
            check(now.level() >= previous, "fade-in went back");
            check(now.clarityDb() >= 8.99, "clarity while fading");
            previous = now.level();
        } while (++ticks < 100);
        check(previous > 0.1f, "never arrived");
        tracker.measured(RoomEstimate.OPEN_AIR, AcousticIntensity.NATURAL);
        for (int i = 0; i < 6; i++) now = tracker.tick(0.05f);
        check(now.level() < previous * 0.06f, "slow fade-out");
        for (int i = 0; i < 20; i++) now = tracker.tick(0.05f);
        check(now.dry(), "tail never ended");
    }

    private static void teleport() {
        AcousticEngine engine = new AcousticEngine();
        AcousticVoxels cavern = box(20, 20, 20, ROCK, ROCK);
        AcousticScene scene = settle(engine, cavern, List.of());
        check(!scene.reverb().dry(), "cavern dry");
        scene = engine.tick((x, y, z) -> y < 0 ? SOIL : null, 500, EYES, 500, List.of(), NATURAL);
        check(scene.reverb().dry(), "cavern followed the player");
    }

    private static void water() {
        AcousticVoxels lake = (x, y, z) -> Math.abs(x) > 20 || Math.abs(z) > 20 || y < 0 || y > 20 ? ROCK
            : x < 5 ? WATER : null;
        AcousticEngine engine = new AcousticEngine();
        AcousticScene scene = settle(engine, lake, List.of(new HeardVoice(SPEAKER, 2.5, EYES, 0.5)));
        VoicePath path = scene.path(SPEAKER);
        check(scene.reverb().dry(), "echo under water");
        check(path.gainHigh() < 0.3f && path.gain() > 0.6f && path.send() == 0f, "not muffled " + path);
        // Listener in the air, speaker under water: muffled as well.
        engine = new AcousticEngine();
        for (int i = 0; i < 40; i++)
            scene = engine.tick(lake, 8.5, EYES, 0.5, List.of(new HeardVoice(SPEAKER, 2.5, EYES, 0.5)), NATURAL);
        check(scene.path(SPEAKER).gainHigh() < 0.3f, "submerged speaker clear");
    }

    private static void clearView() {
        AcousticVoxels field = (x, y, z) -> y < 0 ? SOIL : null;
        for (double angle = 0; angle < 6.28; angle += 0.1) for (double distance : new double[] { 0, 0.5, 2, 9, 47 }) {
            VoicePath path = trace(field, 0.5 + Math.cos(angle) * distance, EYES, 0.5 + Math.sin(angle) * distance);
            check(path.clear() && path.send() == 1f, "open air changed the voice " + path);
        }
        // Side by side in a corridor one block wide: the walls next to the line must not count.
        VoicePath corridor = trace((x, y, z) -> x != 0 || y < 0 || y > 1 ? ROCK : null, 0.5, EYES, 12.5);
        check(corridor.clear(), "corridor walls counted " + corridor);
    }

    private static void walls() {
        VoicePath one = trace(wall(1, ROCK), 0.5, EYES, 8.5);
        VoicePath many = trace(wall(6, ROCK), 0.5, EYES, 12.5);
        VoicePath glass = trace(wall(1, GLASS), 0.5, EYES, 8.5);
        check(one.gainHigh() < 0.6f && one.gainHigh() > 0.4f, "one wall " + one);
        check(many.gainHigh() <= one.gainHigh() && many.gain() <= one.gain(), "more wall, less muffling");
        check(glass.gainHigh() > one.gainHigh(), "glass blocks more than rock");
        check(db(many.gain()) >= -5.01 && db(many.gainHigh()) >= -12.01, "voice lost behind walls " + many);
    }

    private static void pillar() {
        VoicePath path = trace((x, y, z) -> y < 0 ? SOIL : x == 0 && z == 4 ? ROCK : null, 0.5, EYES, 8.5);
        check(db(path.gain() * path.gainHigh()) > -4, "pillar acted as a wall " + path);
    }

    private static void occlusionOff() {
        AcousticScene scene = settle(new AcousticEngine(), wall(3, ROCK),
            List.of(new HeardVoice(SPEAKER, 0.5, EYES, 8.5)),
            new AcousticEngine.Settings(AcousticIntensity.NATURAL, false));
        check(scene.path(SPEAKER).equals(VoicePath.CLEAR), "wall counted");
    }

    private static void steady() {
        AcousticEngine engine = new AcousticEngine();
        List<HeardVoice> voices = List.of(new HeardVoice(SPEAKER, 0.5, EYES, 8.5));
        AcousticScene scene = settle(engine, wall(1, ROCK), voices);
        for (int i = 0; i < 40; i++)
            check(engine.tick(wall(1, ROCK), 0.5, EYES, 0.5, voices, NATURAL) == scene, "needless audio update");
    }

    private static void forgotten() {
        AcousticEngine engine = new AcousticEngine();
        settle(engine, wall(1, ROCK), List.of(new HeardVoice(SPEAKER, 0.5, EYES, 8.5)));
        AcousticScene scene = engine.tick(wall(1, ROCK), 0.5, EYES, 0.5, List.of(), NATURAL);
        check(scene.paths().equals(Map.of()), "speaker leaked");
    }

    // Helpers

    /** Standing still, stepping around and walking through a place must never produce any reverb, at any setting. */
    private static void dry(String name, AcousticVoxels place) {
        test("dry_" + name, () -> {
            for (AcousticIntensity intensity : AcousticIntensity.values()) {
                // Cinematic is meant to reach smaller rooms.
                if (intensity == AcousticIntensity.CINEMATIC && name.equals("small_cave")) continue;
                AcousticEngine engine = new AcousticEngine();
                AcousticEngine.Settings settings = new AcousticEngine.Settings(intensity, true);
                for (int i = 0; i < 1200; i++) {
                    double x = 0.5 + 1.8 * Math.sin(i * 0.031);
                    double z = 0.5 + 1.8 * Math.sin(i * 0.047);
                    AcousticScene scene = engine.tick(place, x, EYES, z, List.of(new HeardVoice(SPEAKER, x, EYES, z)),
                        settings);
                    check(scene.reverb().dry(), intensity + " echoed at " + x + "," + z + " " + scene.reverb());
                }
            }
        });
    }

    private static void wet(String name, AcousticVoxels place) {
        test("wet_" + name, () -> {
            for (double x = -6; x <= 6; x += 3) for (double z = -6; z <= 6; z += 3) {
                VoiceReverb reverb = VoiceReverb.of(measure(place, x + 0.5, z + 0.5), AcousticIntensity.NATURAL);
                check(reverb.level() > 0.05f, "silent at " + x + "," + z);
            }
        });
    }

    private static RoomEstimate measure(AcousticVoxels place, double x, double z) {
        return new RoomProbe().advance(place, x, EYES, z, RoomProbe.PATHS);
    }

    private static VoicePath trace(AcousticVoxels place, double x, double y, double z) {
        return new OcclusionProbe().trace(place, 0.5, EYES, 0.5, x, y, z);
    }

    private static AcousticScene settle(AcousticEngine engine, AcousticVoxels place, List<HeardVoice> voices) {
        return settle(engine, place, voices, NATURAL);
    }

    private static AcousticScene settle(AcousticEngine engine, AcousticVoxels place, List<HeardVoice> voices,
        AcousticEngine.Settings settings) {
        AcousticScene scene = null;
        for (int i = 0; i < 200; i++) scene = engine.tick(place, 0.5, EYES, 0.5, voices, settings);
        return scene;
    }

    private static AcousticVoxels wall(int thickness, AcousticMaterial material) {
        return (x, y, z) -> y < 0 ? SOIL : z >= 3 && z < 3 + thickness ? material : null;
    }

    private static AcousticVoxels box(int halfX, int height, int halfZ, AcousticMaterial shell, AcousticMaterial outside) {
        return (x, y, z) -> {
            if (Math.abs(x) <= halfX && Math.abs(z) <= halfZ && y >= 0 && y < height) return null;
            if (Math.abs(x) <= halfX + 1 && Math.abs(z) <= halfZ + 1 && y >= -1 && y <= height) return shell;
            return y < 0 ? SOIL : outside;
        };
    }

    private static double db(double gain) {
        return 20 * Math.log10(gain);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void test(String name, Scenario scenario) {
        try {
            scenario.run();
        } catch (AssertionError failure) {
            throw new AssertionError(name + ": " + failure.getMessage(), failure);
        }
        passed++;
        System.out.println("PASS " + name);
    }
}
