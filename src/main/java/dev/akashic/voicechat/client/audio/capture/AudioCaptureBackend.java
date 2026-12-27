package dev.akashic.voicechat.client.audio.capture;

import java.util.List;

public interface AudioCaptureBackend {

    AudioCaptureDevice open(String deviceId) throws AudioCaptureException;

    /** Opens the player's selection and nothing else, to return to it from a substitute. */
    default AudioCaptureDevice openSelected(String deviceId) throws AudioCaptureException {
        return open(deviceId);
    }

    List<AudioCaptureDeviceInfo> listDevices();

    String name();

    /** False while the backend cannot work at all, so an attempt would prove nothing about the microphone. */
    default boolean isReady() {
        return true;
    }

    /** Changes when a capture device appears or disappears. Must not take the sound lock. */
    default String deviceFingerprint() {
        return "";
    }
}
