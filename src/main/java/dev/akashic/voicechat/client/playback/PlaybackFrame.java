package dev.akashic.voicechat.client.playback;

import java.util.UUID;

import dev.akashic.voicechat.common.codec.AudioFormatSpec;

public final class PlaybackFrame {

    long streamEpoch;
    long submittedNanos;
    // Captured at acquisition, not submission: in-flight old PCM must not cross deafening.
    Object listeningStateToken;
    UUID controlledSender;
    Object speakerStateToken;

    private final short[] pcm = new short[AudioFormatSpec.FRAME_SAMPLES];
    UUID senderId;
    boolean sourceSpatial;
    boolean whispering;
    float x;
    float y;
    float z;
    float maxDistance;

    public short[] pcm() {
        return pcm;
    }

    void prepare(UUID senderId, boolean sourceSpatial, float x, float y, float z, float maxDistance,
        boolean whispering) {
        this.senderId = senderId;
        this.sourceSpatial = sourceSpatial;
        this.x = x;
        this.y = y;
        this.z = z;
        this.maxDistance = maxDistance;
        this.whispering = whispering;
    }
}
