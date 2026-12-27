package dev.akashic.voicechat.client.audio.capture;

public interface AudioCaptureDevice {

    int read(byte[] buffer, int offset, int length);

    String backendName();

    String description();

    /** True when the player selected this device, so automatic detection must leave it alone. */
    default boolean isPlayerChoice() {
        return true;
    }

    void close();
}
