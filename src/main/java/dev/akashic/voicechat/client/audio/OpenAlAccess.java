package dev.akashic.voicechat.client.audio;

import java.util.ArrayDeque;
import java.util.Queue;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALCcontext;

import paulscode.sound.SoundSystemConfig;

/** Coordinate voice with Paulscode's loader and the client tick that can unload LWJGL's native stubs. */
public final class OpenAlAccess {

    public static final Object LOCK = SoundSystemConfig.THREAD_SYNC;
    private static final Queue<Runnable> DEFERRED = new ArrayDeque<>();
    private static Thread watchdogThread;

    private OpenAlAccess() {}

    public static void pause() {
        synchronized (LOCK) {
            watchdogThread = Thread.currentThread();
        }
    }

    public static void resume() {
        synchronized (LOCK) {
            watchdogThread = null;
            Runnable cleanup;
            while ((cleanup = DEFERRED.poll()) != null) cleanup.run();
        }
    }

    public static void cleanup(Runnable cleanup) {
        synchronized (LOCK) {
            if (paused()) DEFERRED.add(cleanup);
            else cleanup.run();
        }
    }

    /** Caller holds LOCK. Never hold it across a sleep, queue wait or Minecraft reload. */
    public static boolean paused() {
        return watchdogThread != null && Thread.currentThread() != watchdogThread;
    }

    public static ALCcontext context() {
        try {
            return AL.isCreated() && AL.getDevice() != null ? AL.getContext() : null;
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
