package dev.akashic.voicechat.client.audio.capture;

import java.util.List;

public interface AudioCaptureBackend {

    AudioCaptureDevice open(String deviceId) throws AudioCaptureException;

    List<AudioCaptureDeviceInfo> listDevices();

    String name();
}
