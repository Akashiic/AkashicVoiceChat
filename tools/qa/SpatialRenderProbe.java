package dev.akashic.voicechat.client.playback;

import java.util.UUID;
import java.util.concurrent.locks.LockSupport;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import dev.akashic.voicechat.client.spatial.SpatialScene;
import dev.akashic.voicechat.client.spatial.SpatialScene.Point;

/**
 * Plays a tone through the production playback thread and the real OpenAL library, for a capture to disk.
 * Run it with ALSOFT_DRIVERS=wave. Each scene lasts one second. START is the time of the first one in the
 * capture, in seconds.
 */
public final class SpatialRenderProbe {

    private static final UUID SPEAKER = new UUID(7, 7);

    interface Scene {

        /** Sets listener yaw, pitch and speaker offset for a time within the scene. */
        void at(double seconds, float[] pose);
    }

    private static final String[] NAMES = { "right", "right-looking-down", "left-looking-up", "ahead", "8", "16", "32",
        "47.5", "through-head", "spin" };
    private static final Scene[] SCENES = { (t, p) -> set(p, 0, 0, -4, 0), (t, p) -> set(p, 0, 90, -4, 0),
        (t, p) -> set(p, 0, -90, 4, 0), (t, p) -> set(p, 0, 0, 0, 4), (t, p) -> set(p, 0, 0, 0, 8),
        (t, p) -> set(p, 0, 0, 0, 16), (t, p) -> set(p, 0, 0, 0, 32), (t, p) -> set(p, 0, 0, 0, 47.5f),
        (t, p) -> set(p, 0, 0, (float) (3 - 6 * t), 0), (t, p) -> set(p, (float) (360 * t), 0, 0, 4) };

    private static void set(float[] pose, float yaw, float pitch, float x, float z) {
        pose[0] = yaw;
        pose[1] = pitch;
        pose[2] = x;
        pose[3] = z;
    }

    public static void main(String[] args) throws Exception {
        AL.create();
        long created = System.nanoTime();
        System.out.println("VERSION " + AL10.alGetString(AL10.AL_VERSION));
        // Minecraft's listener is somewhere else on purpose: voice must not depend on it.
        AL10.alListener3f(AL10.AL_POSITION, 1000, -50, 300);
        AudioPlayback playback = AudioPlayback.start();
        float[] pose = new float[4];
        // Load every class before the clock starts, so the scenes line up with the capture.
        SCENES[0].at(0, pose);
        int frame = 0;
        while (System.nanoTime() - created < 20_000_000_000L && playback.takeAudibleLevel() == 0F) {
            playback.updateScene(new SpatialScene(new Point(0, 64, 0), pose[0], pose[1], null));
            submit(playback, frame++, pose);
            LockSupport.parkNanos(20_000_000L);
        }
        long start = System.nanoTime();
        System.out.println("START " + (start - created) / 1.0e9);
        int warm = frame;
        for (long now = start; now - start < SCENES.length * 1_000_000_000L; now = System.nanoTime()) {
            double time = (now - start) / 1.0e9;
            int index = (int) time;
            SCENES[index].at(time - index, pose);
            playback.updateScene(new SpatialScene(new Point(0, 64, 0), pose[0], pose[1], null));
            while ((frame - warm) * 0.02 < time + 0.06) submit(playback, frame++, pose);
            LockSupport.parkNanos(5_000_000L);
        }
        for (int i = 0; i < NAMES.length; i++) System.out.println("SCENE " + i + " " + NAMES[i]);
        AudioPlayback.stop();
        Thread.sleep(200);
        AL.destroy();
    }

    private static void submit(AudioPlayback playback, int index, float[] pose) {
        PlaybackFrame frame = playback.acquireFrame(SPEAKER);
        if (frame == null) return;
        short[] pcm = frame.pcm();
        for (int i = 0; i < pcm.length; i++)
            pcm[i] = (short) (12000 * Math.sin(2 * Math.PI * 500 * (index * (double) pcm.length + i) / 48000));
        playback.submitFrame(frame, SPEAKER, true, pose[2], 64, pose[3], 48F, false, 1L);
    }
}
