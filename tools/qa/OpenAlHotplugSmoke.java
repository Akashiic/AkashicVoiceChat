package dev.akashic.voicechat.client.playback;

import java.lang.reflect.Field;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import dev.akashic.voicechat.client.audio.OpenAlAccess;

/** Standalone process only. Use ALSOFT_DRIVERS=null for a virtual playback sink. */
public final class OpenAlHotplugSmoke {
    private static final UUID SPEAKER = new UUID(42, 1);

    public static void main(String[] args) throws Exception {
        OutOfMemoryError nativeStack = new OutOfMemoryError("Out of stack space.");
        nativeStack.setStackTrace(new StackTraceElement[] {
            new StackTraceElement("org.lwjgl.system.MemoryStack", "nmalloc", "MemoryStack.java", 322) });
        OpenAlOutputHealth.checkStackFailure(nativeStack);
        try {
            OpenAlOutputHealth.checkStackFailure(new OutOfMemoryError("Java heap space"));
            throw new AssertionError("swallowed heap failure");
        } catch (OutOfMemoryError expected) {}
        check(!AL.isCreated(), "needs an isolated process");
        AudioPlayback output = AudioPlayback.start();
        Field worker = AudioPlayback.class.getDeclaredField("thread");
        worker.setAccessible(true);
        Thread thread = (Thread) worker.get(output);
        try {
            // The first two waits also load every sound class, which is slow on a busy machine.
            await(output::claimSharedOutputReload, 30);
            check(!AL.isCreated(), "voice created Minecraft's engine");
            AL.create();
            output.sharedOutputReloadIssued();
            await(() -> !output.isOutputRecovering(), 30);
            for (int i = 0; i < 6; i++) {
                PlaybackFrame old = output.acquireFrame(SPEAKER);
                check(old != null, "missing initial PCM");
                output.takeAudibleLevel();
                PlaybackFrame voice = output.acquireFrame(SPEAKER);
                java.util.Arrays.fill(voice.pcm(), (short) 8192);
                check(output.submitFrame(voice, SPEAKER, false, 0, 0, 0), "send");
                await(() -> output.takeAudibleLevel() == 0.25F);
                OpenAlAccess.pause();
                int sentinel;
                try {
                    AL.destroy();
                    AL.create();
                    sentinel = AL10.alGenSources();
                } finally {
                    OpenAlAccess.resume();
                }
                await(output::claimSharedOutputReload);
                check(output.contextReplaced(), "external restart missed");
                check(!output.claimSharedOutputReload(), "duplicate claim");
                output.sharedOutputReloadIssued();
                await(() -> !output.isOutputRecovering());
                check(!output.submitFrame(old, SPEAKER, false, 0, 0, 0), "old PCM crossed restart");
                synchronized (OpenAlAccess.LOCK) {
                    check(AL10.alIsSource(sentinel), "stale source deleted new owner's audio");
                    AL10.alDeleteSources(sentinel);
                }
            }
            check(output.outputRecoveryCount() == 7 && thread.isAlive(), "recovery count or worker");
        } finally {
            AudioPlayback.stop();
            thread.join(2000);
            check(!thread.isAlive() && AL.isCreated(), "worker stop affected shared engine");
            AL.destroy();
        }
        System.out.println("HOTPLUG_OK cycles=6");
    }
    private static void await(BooleanSupplier test) throws Exception {
        await(test, 4);
    }
    private static void await(BooleanSupplier test, int seconds) throws Exception {
        long deadline = System.nanoTime() + seconds * 1_000_000_000L;
        while (!test.getAsBoolean()) {
            check(System.nanoTime() - deadline < 0, "timeout");
            Thread.sleep(10);
        }
    }
    private static void check(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
}
