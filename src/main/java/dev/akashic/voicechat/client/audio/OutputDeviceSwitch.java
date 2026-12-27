package dev.akashic.voicechat.client.audio;

import java.lang.reflect.Method;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCdevice;

import dev.akashic.voicechat.AkashicVoiceChat;

/**
 * Moves the running sound engine to the system's default output, through OpenAL Soft's ALC_SOFT_reopen_device. Every
 * sound keeps playing, where a restart of the engine is seconds of silence. LWJGL 2 cannot do it.
 */
public final class OutputDeviceSwitch {

    private OutputDeviceSwitch() {}

    /** Client thread. False when it is not supported or OpenAL found no working output, so a restart has to do. */
    public static boolean toDefault() {
        if (!OpenAlAccess.libraryStaysLoaded()) return false;
        synchronized (OpenAlAccess.LOCK) {
            try {
                ALCdevice device = AL.isCreated() ? AL.getDevice() : null;
                if (device == null || !"OpenAL Soft".equalsIgnoreCase(AL10.alGetString(AL10.AL_RENDERER))
                    || !ALC10.alcIsExtensionPresent(device, "ALC_SOFT_reopen_device")) return false;
                long handle = device.getClass()
                    .getField("device")
                    .getLong(device);
                Method reopen = Class.forName("org.lwjgl.openal.SOFTReopenDevice")
                    .getMethod("alcReopenDeviceSOFT", long.class, CharSequence.class, int[].class);
                boolean moved = (Boolean) reopen.invoke(null, handle, null, null);
                if (moved) AkashicVoiceChat.LOG.info("Sound output moved to the system default");
                return moved;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                AkashicVoiceChat.LOG.warn("Could not move the sound output, restarting the engine instead", failure);
                return false;
            }
        }
    }
}
