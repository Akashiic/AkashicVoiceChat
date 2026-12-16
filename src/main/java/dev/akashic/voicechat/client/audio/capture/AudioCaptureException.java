package dev.akashic.voicechat.client.audio.capture;

public final class AudioCaptureException extends Exception {

    public AudioCaptureException(String message) {
        super(message);
    }

    public AudioCaptureException(String message, Throwable cause) {
        super(message, cause);
    }
}
