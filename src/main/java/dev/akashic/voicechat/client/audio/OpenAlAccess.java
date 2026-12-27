package dev.akashic.voicechat.client.audio;

import java.util.ArrayDeque;
import java.util.Queue;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALCcontext;

import paulscode.sound.SoundSystemConfig;

/** Coordinate voice with Paulscode's loader and the client tick that can unload LWJGL's native stubs. */
public final class OpenAlAccess {

    public static final Object LOCK = SoundSystemConfig.THREAD_SYNC;
    private static final Queue<Runnable> DEFERRED = new ArrayDeque<>();
    /**
     * lwjgl3ify runs this mod on LWJGL 3, which never unloads the OpenAL library when the game closes its engine. LWJGL
     * 2 does, and a call that arrives then has nowhere to go.
     */
    private static final boolean LIBRARY_STAYS_LOADED = AL.class.getName()
        .contains("lwjglx");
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

    public static boolean libraryStaysLoaded() {
        return LIBRARY_STAYS_LOADED;
    }

    /**
     * True when the sound engine may be closed while another thread is inside OpenAL: calls without a context do
     * nothing. Voice then plays without waiting for the game tick or for a sound that Paulscode is loading.
     * OpenAlTeardownSmoke guards this. Needs a current context.
     */
    public static boolean toleratesTeardown() {
        return LIBRARY_STAYS_LOADED && "OpenAL Soft".equalsIgnoreCase(AL10.alGetString(AL10.AL_RENDERER));
    }

    public static ALCcontext context() {
        try {
            return AL.isCreated() && AL.getDevice() != null ? AL.getContext() : null;
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
