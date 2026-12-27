package dev.akashic.voicechat.client.playback;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import dev.akashic.voicechat.client.acoustics.VoicePath;
import dev.akashic.voicechat.client.acoustics.VoiceReverb;

/**
 * Records what OpenAL really plays and measures speech clarity (C50) in the recording. Each case is a child process that
 * plays a click through the production classes into OpenAL Soft's wave writer. No audio hardware is opened.
 */
public final class OpenAlReverbClaritySmoke {

    private static final int RATE = 48_000;

    private record Case(float level, float decay, float distance) {}

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            play(Float.parseFloat(args[0]), Float.parseFloat(args[1]), Float.parseFloat(args[2]));
            return;
        }
        List<Case> cases = List.of(new Case(0f, 1f, 4f), new Case(0.10f, 0.6f, 4f), new Case(0.12f, 1.2f, 4f),
            new Case(0.15f, 2.6f, 4f), new Case(0.15f, 2.6f, 40f));
        Path folder = Files.createTempDirectory("reverb-clarity");
        for (int i = 0; i < cases.size(); i++) {
            Case scenario = cases.get(i);
            // One at a time: the other sound smokes run beside this one and have short deadlines.
            Process child = launch(scenario, folder, i);
            if (!child.waitFor(20, TimeUnit.SECONDS) || child.exitValue() != 0) {
                child.destroyForcibly();
                throw new AssertionError("renderer failed: " + scenario + "\n" + Files.readString(folder.resolve(i + ".log")));
            }
            double heard = clarity(folder.resolve(i + ".wav"));
            double asked = new VoiceReverb(scenario.level, scenario.decay, 0.7f).clarityDb();
            System.out.printf("%s asked=%.1f dB heard=%.1f dB%n", scenario, asked, heard);
            if (scenario.level == 0f) {
                if (heard < 60) throw new AssertionError("dry voice has a tail: " + heard);
            } else {
                if (heard < asked - 1) throw new AssertionError("reverb louder than asked: " + scenario + " " + heard);
                if (heard > asked + 15) throw new AssertionError("reverb is missing: " + scenario + " " + heard);
            }
        }
        System.out.println("OPENAL_REVERB_CLARITY_OK cases=" + cases.size());
    }

    private static Process launch(Case scenario, Path folder, int id) throws Exception {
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
        line.addAll(List.of("" + scenario.level, "" + scenario.decay, "" + scenario.distance));
        ProcessBuilder builder = new ProcessBuilder(line).redirectErrorStream(true)
            .redirectOutput(folder.resolve(id + ".log").toFile());
        builder.environment().put("ALSOFT_CONF", config.toString());
        builder.environment().put("ALSOFT_DRIVERS", "wave");
        return builder.start();
    }

    private static void play(float level, float decay, float distance) throws Exception {
        AL.create();
        AL10.alDistanceModel(AL10.AL_INVERSE_DISTANCE_CLAMPED);
        VoiceEnvironmentEffects effects = VoiceEnvironmentEffects.create();
        if (!effects.supported()) throw new AssertionError("EFX missing");
        effects.apply(level == 0f ? VoiceReverb.DRY : new VoiceReverb(level, decay, 0.7f));
        PlaybackChannel channel = new PlaybackChannel(4f);
        channel.setSpatial(true);
        channel.setMaxDistance(48f);
        channel.setPosition(0f, 0f, -distance);
        channel.setAcoustics(effects, VoicePath.CLEAR);
        short[] click = new short[960];
        click[480] = 30_000;
        channel.enqueue(new short[960]);
        channel.enqueue(click);
        channel.enqueue(new short[960]);
        Thread.sleep((long) (500 + decay * 1000));
        channel.close();
        effects.close();
        AL.destroy();
        System.exit(0);
    }

    private static double clarity(Path file) throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        int start = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("data") + 8;
        ByteBuffer samples = ByteBuffer.wrap(bytes, start, bytes.length - start).order(ByteOrder.LITTLE_ENDIAN);
        double[] energy = new double[samples.remaining() / 4];
        double peak = 0;
        for (int i = 0; i < energy.length; i++) {
            double left = samples.getShort(), right = samples.getShort();
            energy[i] = left * left + right * right;
            peak = Math.max(peak, energy[i]);
        }
        int direct = 0;
        while (energy[direct] < peak * 0.05) direct++;
        double early = 0, late = 0;
        for (int i = direct; i < energy.length; i++) {
            if (i < direct + RATE / 20) early += energy[i];
            else late += energy[i];
        }
        return 10 * Math.log10(early / Math.max(late, 1e-3));
    }
}
