package dev.akashic.voicechat.common;

import java.nio.ByteBuffer;

/** Optional features offered only inside an authenticated UDP envelope. */
public final class VoiceCapabilities {
    public static final int STREAM_EPOCHS = 1;
    /** Repeats earlier voice frames in later packets while the receiver reports loss. */
    public static final int FRAME_RECOVERY = 2;
    public static final int SUPPORTED = STREAM_EPOCHS | FRAME_RECOVERY;
    private VoiceCapabilities() {}

    public static int read(ByteBuffer buffer) {
        if (buffer == null || buffer.remaining() != 4) return -1;
        int features = buffer.getInt();
        return features >= 0 ? features : -1;
    }

    public static void write(ByteBuffer buffer, boolean acknowledgement, int features) {
        if (features < 0) throw new IllegalArgumentException("negative capabilities");
        if (buffer == null || buffer.remaining() < 5) throw new IllegalArgumentException("short output");
        buffer.put(acknowledgement ? AkashicVoiceChatWirePacketType.CAPABILITIES_ACK : AkashicVoiceChatWirePacketType.CAPABILITIES);
        buffer.putInt(features);
    }
}
