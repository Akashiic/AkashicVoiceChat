package dev.akashic.voicechat.client.playback;

import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALCdevice;

/** Lightweight health probe for the OpenAL playback device used by voice. */
final class OpenAlOutputHealth {

    enum Status {
        HEALTHY,
        UNAVAILABLE,
        DISCONNECTED,
        DEFAULT_CHANGED
    }

    private enum ConnectionState {
        CONNECTED,
        DISCONNECTED,
        UNKNOWN
    }

    private final IntBuffer intScratch = BufferUtils.createIntBuffer(1);
    private String expectedDefaultDevice;
    private String boundDevice;

    private final boolean enumerateAll;
    private final int connectedEnum;
    private String pendingDefault;
    private long nextEnumeration;

    private OpenAlOutputHealth(ALCdevice device) {
        boolean all = false;
        int connected = 0;
        try {
            if (device != null) {
                if (ALC10.alcIsExtensionPresent(device, "ALC_EXT_disconnect")) {
                    connected = ALC10.alcGetEnumValue(device, "ALC_CONNECTED");
                    if (connected == 0) connected = 0x0313;
                }
                all = ALC10.alcIsExtensionPresent(device, "ALC_ENUMERATE_ALL_EXT");
            }
        } catch (OutOfMemoryError exhausted) {
            checkStackFailure(exhausted);
        } catch (RuntimeException | LinkageError unavailable) {
            // Optional probes can be missing on older bindings.
        }
        enumerateAll = all;
        connectedEnum = connected;
        boundDevice = deviceName(device);
        expectedDefaultDevice = defaultDeviceName();
    }

    // LWJGL 3 reports exhaustion of its thread-local native scratch stack as an OOME.
    static void checkStackFailure(OutOfMemoryError failure) {
        if (!"Out of stack space.".equals(failure.getMessage())) throw failure;
        for (StackTraceElement frame : failure.getStackTrace()) {
            if ("org.lwjgl.system.MemoryStack".equals(frame.getClassName())) return;
        }
        throw failure;
    }

    static OpenAlOutputHealth capture() {
        return new OpenAlOutputHealth(currentDevice());
    }

    Status poll(boolean followSystemDefault) {
        ALCdevice device = currentDevice();
        if (device == null) return Status.UNAVAILABLE;
        ConnectionState connection = connectionState(device);
        if (connection == ConnectionState.DISCONNECTED) return Status.DISCONNECTED;
        if (connection == ConnectionState.UNKNOWN) return Status.UNAVAILABLE;

        long now = System.nanoTime();
        if (!followSystemDefault || (nextEnumeration != 0 && now - nextEnumeration < 0)) return Status.HEALTHY;
        nextEnumeration = now + 2_000_000_000L;
        boundDevice = deviceName(device);
        String current = defaultDeviceName();
        if (decide(expectedDefaultDevice, current, boundDevice, true) == Status.DEFAULT_CHANGED) {
            if (same(current, pendingDefault)) return Status.DEFAULT_CHANGED;
            pendingDefault = current;
        } else {
            pendingDefault = null;
            if (meaningful(current)) expectedDefaultDevice = current;
        }
        return Status.HEALTHY;
    }

    String outputName() {
        return meaningful(boundDevice) ? boundDevice : expectedDefaultDevice;
    }

    String expectedDefaultDevice() {
        return expectedDefaultDevice;
    }

    private ConnectionState connectionState(ALCdevice device) {
        try {
            if (connectedEnum == 0) return ConnectionState.CONNECTED;
            intScratch.clear();
            intScratch.put(0, -1);
            ALC10.alcGetInteger(device, connectedEnum, intScratch);
            int value = intScratch.get(0);
            if (value == ALC10.ALC_FALSE) return ConnectionState.DISCONNECTED;
            return value == ALC10.ALC_TRUE ? ConnectionState.CONNECTED : ConnectionState.UNKNOWN;
        } catch (RuntimeException | LinkageError failure) {
            return ConnectionState.UNKNOWN;
        }
    }

    static Status decide(String expectedDefault, String currentDefault, String currentBound, boolean connected) {
        if (!connected) return Status.DISCONNECTED;
        if (!meaningful(expectedDefault) || !meaningful(currentDefault)) return Status.HEALTHY;
        if (same(expectedDefault, currentDefault)) return Status.HEALTHY;
        return same(currentBound, currentDefault) ? Status.HEALTHY : Status.DEFAULT_CHANGED;
    }

    static boolean same(String first, String second) {
        return meaningful(first) && meaningful(second)
            && first.trim()
                .equalsIgnoreCase(second.trim());
    }

    private static boolean meaningful(String value) {
        return value != null && !value.trim()
            .isEmpty();
    }

    private static ALCdevice currentDevice() {
        try {
            return AL.isCreated() ? AL.getDevice() : null;
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private String deviceName(ALCdevice device) {
        if (device == null) return null;
        try {
            return normalize(
                ALC10
                    .alcGetString(device, enumerateAll ? ALC11.ALC_ALL_DEVICES_SPECIFIER : ALC10.ALC_DEVICE_SPECIFIER));
        } catch (OutOfMemoryError failure) {
            checkStackFailure(failure);
            return null;
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private String defaultDeviceName() {
        try {
            if (!AL.isCreated()) return null;
            // OpenAL Soft 1.15 caches Windows endpoints until an explicit enumeration.
            if (enumerateAll) ALC10.alcGetString(null, ALC11.ALC_ALL_DEVICES_SPECIFIER);
            int token = enumerateAll ? ALC11.ALC_DEFAULT_ALL_DEVICES_SPECIFIER : ALC10.ALC_DEFAULT_DEVICE_SPECIFIER;
            return normalize(ALC10.alcGetString(null, token));
        } catch (OutOfMemoryError failure) {
            checkStackFailure(failure);
            return null;
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static String normalize(String value) {
        if (value == null) return null;
        int end = value.indexOf('\0');
        String trimmed = (end < 0 ? value : value.substring(0, end)).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
