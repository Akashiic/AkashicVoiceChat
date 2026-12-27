package dev.akashic.voicechat.client.playback;

import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCdevice;
import org.lwjgl.openal.EFX10;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.audio.OpenAlAccess;
import dev.akashic.voicechat.client.audio.OutputDeviceSwitch;

/**
 * Voice shares one OpenAL with the game. It must play on while the game holds the sound lock or a long tick, and that
 * is only allowed if the engine can be closed in the middle of a voice call. Standalone process with
 * ALSOFT_DRIVERS=null.
 */
public final class OpenAlTeardownSmoke {

    private static final UUID SPEAKER = new UUID(42, 7);

    public static void main(String[] args) throws Exception {
        AkashicVoiceChat.LOG.info("Log ready");
        backlog();
        AL.create();
        check(OpenAlAccess.toleratesTeardown(), "needs LWJGL 3 and OpenAL Soft");
        teardownUnderFire();
        playback();
        AL.destroy();
        System.out.println("TEARDOWN_OK");
        System.exit(0);
    }

    private static void backlog() {
        BacklogTrim trim = new BacklogTrim();
        for (int i = 0; i < 500; i++) check(trim.update(2 + i % 3) == 1f, "normal queue trimmed");
        for (int i = 1; i < BacklogTrim.CONFIRM_FRAMES; i++) check(trim.update(6) == 1f, "trimmed too soon");
        check(trim.update(6) > 1f, "long queue kept");
        check(trim.update(4) > 1f && trim.update(3) > 1f, "stopped early");
        check(trim.update(2) == 1f, "did not stop");
        check(trim.update(6) == 1f, "restarted without confirmation");
    }

    /** The calls that voice makes, against an engine that is closed and opened as fast as possible. */
    private static void teardownUnderFire() throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicLong rounds = new AtomicLong();
        long end = System.nanoTime() + 4_000_000_000L;
        Thread[] voices = new Thread[2];
        for (int i = 0; i < voices.length; i++) {
            voices[i] = new Thread(() -> {
                try {
                    while (System.nanoTime() - end < 0) {
                        oneVoice();
                        rounds.incrementAndGet();
                    }
                } catch (Throwable thrown) {
                    failure.set(thrown);
                }
            });
            voices[i].start();
        }
        int cycles = 0;
        while (System.nanoTime() - end < 0) {
            AL.destroy();
            if (cycles % 3 == 0) Thread.sleep(1);
            AL.create();
            if (++cycles % 5 == 0) Thread.sleep(2);
        }
        for (Thread voice : voices) voice.join();
        if (failure.get() != null) throw new AssertionError("voice call failed during a teardown", failure.get());
        check(cycles > 50 && rounds.get() > 1000, "too little was tested: " + cycles + ", " + rounds);
        System.out.println("teardowns=" + cycles + " voice rounds=" + rounds);
    }

    private static void oneVoice() {
        ShortBuffer pcm = BufferUtils.createShortBuffer(960);
        IntBuffer id = BufferUtils.createIntBuffer(1);
        int source = AL10.alGenSources();
        AL10.alSourcef(source, AL10.AL_PITCH, BacklogTrim.FASTER);
        id.clear();
        AL10.alGenBuffers(id);
        int buffer = id.get(0);
        AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, pcm, 48000);
        id.clear();
        AL10.alSourceQueueBuffers(source, id);
        AL10.alSourcePlay(source);
        ALCdevice device = AL.getDevice();
        if (device != null) {
            IntBuffer connected = BufferUtils.createIntBuffer(1);
            ALC10.alcGetInteger(device, 0x313, connected);
            ALC10.alcGetString(device, 0x1013);
        }
        int filter = EFX10.alGenFilters();
        EFX10.alFilteri(filter, EFX10.AL_FILTER_TYPE, EFX10.AL_FILTER_LOWPASS);
        AL10.alSourcei(source, EFX10.AL_DIRECT_FILTER, filter);
        EFX10.alDeleteFilters(filter);
        AL10.alSourceStop(source);
        id.clear();
        AL10.alSourceUnqueueBuffers(source, id);
        id.clear();
        id.put(buffer)
            .flip();
        AL10.alDeleteBuffers(id);
        AL10.alDeleteSources(source);
    }

    private static void playback() throws Exception {
        AudioPlayback output = AudioPlayback.start();
        output.setMixerFollowsDefault(true);
        talk(output, 25);
        check(output.outputStats().lostFrames() == 0, "lost at rest: " + output.outputStats());

        synchronized (OpenAlAccess.LOCK) {
            talk(output, 25);
        }
        OpenAlAccess.pause();
        try {
            talk(output, 25);
        } finally {
            OpenAlAccess.resume();
        }
        OutputStats shared = output.outputStats();
        check(shared.lostFrames() == 0 && shared.stalls() == 0, "the game held voice up: " + shared);

        // The game closes its engine and opens another. The voice in between is gone, and the counter says so.
        AL.destroy();
        talk(output, 10);
        AL.create();
        talk(output, 10);
        check(output.claimSharedOutputReload() && output.contextReplaced(), "engine change missed");
        output.sharedOutputReloadIssued();
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (output.isOutputRecovering()) {
            check(System.nanoTime() - deadline < 0, "no recovery");
            Thread.sleep(10);
        }
        OutputStats after = output.outputStats();
        check(after.lostFrames() >= 15 && after.lostFrames() <= 20 && after.recoveries() == 1, "miscounted: " + after);
        talk(output, 25);
        check(output.outputStats().lostFrames() == after.lostFrames(), "lost after the recovery");

        // A move to another output keeps the engine, its context and what is queued.
        Object context = OpenAlAccess.context();
        check(OutputDeviceSwitch.toDefault(), "output could not be moved");
        talk(output, 40);
        check(
            OpenAlAccess.context() == context && output.outputRecoveryCount() == 1
                && output.outputStats()
                    .lostFrames() == after.lostFrames(),
            "moving the output cost voice: " + output.outputStats());

        // Whatever still holds the worker up is counted as a stall and as the frames that did not fit.
        flood(output);
        check(output.outputStats().lostFrames() > after.lostFrames(), "a full queue lost frames in silence");
        System.out.println(output.outputStats());
        AudioPlayback.stop();
    }

    private static void talk(AudioPlayback output, int frames) throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            send(output);
            long wait = start + (i + 1) * 20_000_000L - System.nanoTime();
            if (wait > 0) Thread.sleep(wait / 1_000_000L);
        }
    }

    private static void flood(AudioPlayback output) throws Exception {
        for (int i = 0; i < 20; i++) send(output);
        Thread.sleep(200);
    }

    private static void send(AudioPlayback output) {
        PlaybackFrame frame = output.acquireFrame(SPEAKER);
        if (frame != null) output.submitFrame(frame, SPEAKER, false, 0, 0, 0);
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
