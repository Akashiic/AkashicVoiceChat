package dev.akashic.voicechat.client.playback;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.lwjgl.openal.AL;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.acoustics.AcousticEngine;
import dev.akashic.voicechat.client.acoustics.AcousticIntensity;
import dev.akashic.voicechat.client.acoustics.AcousticMaterial;
import dev.akashic.voicechat.client.acoustics.AcousticScene;
import dev.akashic.voicechat.client.acoustics.AcousticVoxels;
import dev.akashic.voicechat.client.jitter.DecoderStream;
import dev.akashic.voicechat.client.spatial.SpatialScene;
import dev.akashic.voicechat.client.spatial.SpatialScene.Point;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.codec.OpusCodecFactory;
import dev.akashic.voicechat.common.codec.OpusEncoder;

/**
 * The whole receiving side at once: Opus packets that arrive unevenly, the playout clock, 3D placement, walls and
 * reverb, played by the real OpenAL library into a file. Checks what a listener would hear.
 */
public final class OpenAlVoicePathSmoke {

    private static final int RATE = 48_000;
    private static final double EYES = 65.62;
    private static final UUID SPEAKER = new UUID(3, 4);
    private static final AcousticEngine.Settings NATURAL = new AcousticEngine.Settings(AcousticIntensity.NATURAL, true);

    private static final AcousticVoxels FIELD = (x, y, z) -> y < 64 ? AcousticMaterial.SOIL : null;
    private static final AcousticVoxels WALL = (x, y, z) -> y < 64 ? AcousticMaterial.SOIL
        : z == 2 ? AcousticMaterial.ROCK : null;
    private static final AcousticVoxels CAVE = (x, y, z) -> Math.abs(x) <= 20 && Math.abs(z) <= 20 && y >= 64 && y < 84
        ? null : AcousticMaterial.ROCK;

    /** The speaker talks for {@link #TALK} seconds and then stays silent for {@link #REST}. */
    private record Case(String name, AcousticVoxels world, double distance) {}

    private static final double TALK = 3.0, REST = 1.5;
    private static final List<Case> CASES = List.of(new Case("near", FIELD, 4), new Case("far", FIELD, 16),
        new Case("wall", WALL, 4), new Case("cave", CAVE, 4), new Case("cave-far", CAVE, 16),
        new Case("edge", FIELD, 47.5));

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            play(CASES.get(Integer.parseInt(args[0])));
            return;
        }
        Path folder = Files.createTempDirectory("voice-path");
        double[][] heard = new double[CASES.size()][];
        for (int i = 0; i < heard.length; i++) {
            // One at a time: the other sound smokes run beside this one and have short deadlines.
            Process child = launch(folder, i);
            String log = folder.resolve(i + ".log").toString();
            if (!child.waitFor(40, TimeUnit.SECONDS) || child.exitValue() != 0) {
                child.destroyForcibly();
                throw new AssertionError(CASES.get(i) + "\n" + Files.readString(Path.of(log)));
            }
            heard[i] = measure(folder.resolve(i + ".wav"));
            System.out.printf("%-9s voice=%.1f dB weakest 20 ms=%.1f dB tail=%.1f dB  %s%n", CASES.get(i).name, heard[i][0],
                heard[i][1], heard[i][2], stats(Path.of(log)));
        }
        double[] near = heard[0], far = heard[1], wall = heard[2], cave = heard[3], caveFar = heard[4], edge = heard[5];
        for (int i = 0; i < 5; i++) check(heard[i][1] > heard[i][0] - 6, "voice interrupted: " + CASES.get(i).name);
        near(near[0] - far[0], 12.0, 1.0, "distance");
        check(near[0] - wall[0] > 1 && near[0] - wall[0] < 9, "wall");
        check(near[2] < -60 && far[2] < -60, "echo in an open field");
        check(cave[2] > -45 && cave[2] < -8, "cave has no tail, or a tail as loud as the voice");
        near(cave[2], caveFar[2], 2.0, "the tail does not fade together with a distant voice");
        near(cave[0] - caveFar[0], 12.0, 2.0, "distance in the cave");
        check(near[0] - edge[0] > 50, "voice still loud at the end of its range");
        System.out.println("OPENAL_VOICE_PATH_OK cases=" + heard.length);
    }

    private static void play(Case scenario) throws Exception {
        AkashicVoiceChat.LOG.info("Log ready");
        AL.create();
        AudioPlayback playback = AudioPlayback.start();
        playback.setMaxDistance(48);
        DecoderStream stream = new DecoderStream(SPEAKER, 1L);
        AcousticEngine engine = new AcousticEngine();
        Point mouth = new Point(0.5, EYES, 0.5 + scenario.distance);
        SpatialScene scene = new SpatialScene(new Point(0.5, EYES, 0.5), 0F, 0F, Map.of(SPEAKER, mouth));
        // The room is known before the talking starts, as for a player who has been standing there.
        for (int i = 0; i < 400; i++) engine.tick(scenario.world, 0.5, EYES, 0.5, List.of(), NATURAL);

        int frames = (int) (TALK * 50);
        List<byte[]> packets = new ArrayList<>();
        try (OpusEncoder encoder = OpusCodecFactory.createEncoder()) {
            byte[] out = new byte[1275];
            short[] pcm = new short[RATE / 50];
            for (int f = 0; f < frames; f++) {
                for (int i = 0; i < pcm.length; i++) {
                    double t = (f * pcm.length + i) / (double) RATE;
                    pcm[i] = (short) (6000 * Math.sin(2 * Math.PI * 440 * t) + 4000 * Math.sin(2 * Math.PI * 1320 * t));
                }
                int length = encoder.encode(pcm, out);
                packets.add(java.util.Arrays.copyOf(out, length));
            }
        }
        // Up to 35 ms late, and never in step with the 20 ms frames.
        Random random = new Random(26);
        long start = System.nanoTime() + 200_000_000L;
        long[] arrival = new long[frames];
        for (int f = 0; f < frames; f++) arrival[f] = Math.max(f == 0 ? 0 : arrival[f - 1],
            start + f * 20_000_000L + (long) (random.nextDouble() * 35e6));
        int next = 0;
        long nextTick = System.nanoTime();
        long end = start + (long) ((TALK + REST) * 1e9);
        for (long now = System.nanoTime(); now < end; now = System.nanoTime()) {
            playback.updateScene(scene);
            if (now >= nextTick) {
                nextTick += 50_000_000L;
                AcousticScene acoustics = engine.tick(scenario.world, 0.5, EYES, 0.5, playback.heardVoices(), NATURAL);
                playback.setAcousticScene(acoustics);
            }
            while (next < frames && now >= arrival[next]) {
                // The network position is rounded and late. The loaded player decides where the voice is.
                stream.offer(new AkashicVoiceChatSoundFrameV2Packet(SPEAKER, true, false, 0F, (float) EYES,
                    (float) mouth.z() - 0.5F, 48F, next, packets.get(next)), now, playback);
                next++;
            }
            stream.drain(now, playback);
            Thread.sleep(5);
        }
        System.out.println("STATS " + stream.stats());
        stream.close();
        AudioPlayback.stop();
        Thread.sleep(200);
        AL.destroy();
        System.exit(0);
    }

    /** Level of the voice, level of its weakest 20 ms, and level 150 to 250 ms after it ended relative to it. */
    private static double[] measure(Path file) throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        int start = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("data") + 8;
        ByteBuffer samples = ByteBuffer.wrap(bytes, start, bytes.length - start).order(ByteOrder.LITTLE_ENDIAN);
        // LWJGL asks for 44.1 kHz whatever the configuration says, so believe the file.
        int block = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(24) / 50;
        double[] level = new double[samples.remaining() / 4 / block];
        for (int b = 0; b < level.length; b++) {
            double sum = 0;
            for (int i = 0; i < 2 * block; i++) sum += Math.pow(samples.getShort() / 32768.0, 2);
            level[b] = 10 * Math.log10(sum / (2 * block) + 1e-12);
        }
        double peak = java.util.Arrays.stream(level).max().orElse(-120);
        int first = 0;
        while (level[first] < peak - 10) first++;
        int voiced = (int) (TALK * 50);
        // Skip the start, where walls and gains settle, and the very end.
        double[] middle = java.util.Arrays.copyOfRange(level, first + 40, first + voiced - 10);
        double weakest = java.util.Arrays.stream(middle).min().orElse(-120);
        java.util.Arrays.sort(middle);
        double voice = middle[middle.length / 2];
        double tail = java.util.Arrays.stream(level, first + voiced + 8, first + voiced + 13).average().orElse(-120);
        return new double[] { voice, weakest, tail - voice };
    }

    private static String stats(Path log) throws Exception {
        return Files.readAllLines(log).stream().filter(line -> line.startsWith("STATS")).findFirst().orElse("");
    }

    private static Process launch(Path folder, int id) throws Exception {
        Path config = folder.resolve(id + ".conf");
        Files.writeString(config, "[general]\ndrivers=wave\nfrequency=" + RATE
            + "\nchannels=stereo\nstereo-mode=headphones\nhrtf=false\nsample-type=int16\ndither=false\n[wave]\nfile="
            + folder.resolve(id + ".wav").toString().replace('\\', '/') + "\n");
        // Start again exactly as this program was started: directly, or through Lwjgl3Launcher.
        String command = System.getProperty("sun.java.command");
        int first = command.indexOf(' ');
        int last = command.lastIndexOf(' ');
        List<String> line = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Djava.library.path=" + System.getProperty("java.library.path"),
            "-cp", System.getProperty("java.class.path")));
        if (first < 0) line.add(command);
        else line.addAll(List.of(command.substring(0, first), command.substring(first + 1, last), command.substring(last + 1)));
        line.add(Integer.toString(id));
        ProcessBuilder builder = new ProcessBuilder(line).redirectErrorStream(true)
            .redirectOutput(folder.resolve(id + ".log").toFile());
        builder.environment().put("ALSOFT_CONF", config.toString());
        builder.environment().put("ALSOFT_DRIVERS", "wave");
        return builder.start();
    }

    private static void near(double value, double expected, double tolerance, String what) {
        check(Math.abs(value - expected) <= tolerance, what + ": " + value + " instead of " + expected);
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
