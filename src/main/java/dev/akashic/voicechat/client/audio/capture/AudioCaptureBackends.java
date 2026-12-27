package dev.akashic.voicechat.client.audio.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.akashic.voicechat.client.AndroidRuntime;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public final class AudioCaptureBackends {

    private static volatile AudioCaptureBackend override;

    private AudioCaptureBackends() {}

    public static AudioCaptureBackend get() {
        AudioCaptureBackend replacement = override;
        if (replacement != null) return replacement;
        return select(AkashicVoiceChatConfig.captureBackend(), AndroidRuntime.isPresent());
    }

    static AudioCaptureBackend select(String configured, boolean android) {
        // A modpack made on a computer can carry a choice that cannot work on a phone.
        if (android) return AutoCaptureBackend.INSTANCE;
        if ("javasound".equals(configured)) return AutoCaptureBackend.JAVA_SOUND_ONLY;
        if ("openal".equals(configured)) return OpenALCaptureBackend.INSTANCE;
        return AutoCaptureBackend.INSTANCE;
    }

    public static List<AudioCaptureDeviceInfo> listDevices() {
        List<AudioCaptureDeviceInfo> result = new ArrayList<>();
        result.add(new AudioCaptureDeviceInfo("", "System default (auto)"));
        appendUnique(result, get().listDevices());
        return Collections.unmodifiableList(result);
    }

    /** The listed device that live voice would use for a saved id, or null when it is not connected. */
    public static AudioCaptureDeviceInfo find(String savedId, List<AudioCaptureDeviceInfo> devices) {
        List<AudioCaptureDeviceInfo> javaSound = new ArrayList<>();
        for (AudioCaptureDeviceInfo device : devices) {
            if (device.id()
                .equals(savedId)) return device;
            if (device.id()
                .startsWith(JavaSoundCaptureBackend.ID_PREFIX)) javaSound.add(device);
        }
        if (!savedId.startsWith(JavaSoundCaptureBackend.ID_PREFIX)) return null;
        return MicrophoneNames.find(JavaSoundCaptureBackend.mixerName(savedId), javaSound);
    }

    /** True for a description that says only "the default device", which a screen should translate. */
    public static boolean isUnnamedDefault(String description) {
        return JavaSoundCaptureBackend.SYSTEM_DEFAULT.equals(description);
    }

    /** Call when the device list changed. */
    public static void forgetFailures() {
        AutoCaptureBackend.INSTANCE.forgetFailures();
        AutoCaptureBackend.JAVA_SOUND_ONLY.forgetFailures();
    }

    /** Call when the player picks or tests this device. */
    public static void forgetFailures(String deviceId) {
        AutoCaptureBackend.INSTANCE.forgetFailures(deviceId);
        AutoCaptureBackend.JAVA_SOUND_ONLY.forgetFailures(deviceId);
    }

    public static void install(AudioCaptureBackend replacement) {
        if (replacement == null) throw new IllegalArgumentException("replacement");
        override = replacement;
    }

    public static void clearOverride() {
        override = null;
    }

    private static void appendUnique(List<AudioCaptureDeviceInfo> target, List<AudioCaptureDeviceInfo> source) {
        for (AudioCaptureDeviceInfo candidate : source) {
            boolean exists = false;
            for (AudioCaptureDeviceInfo current : target) {
                if (current.id()
                    .equals(candidate.id())) {
                    exists = true;
                    break;
                }
            }
            if (!exists) target.add(candidate);
        }
    }
}
