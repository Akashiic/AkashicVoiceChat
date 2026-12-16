package dev.akashic.voicechat.common;

import java.nio.ByteBuffer;

public final class AkashicVoiceChatAuthAckPacket {

    public static final byte STATUS_OK = 0;
    public static final byte STATUS_INVALID_SECRET = 1;
    public static final byte STATUS_UNKNOWN_PLAYER = 2;

    public final byte status;

    public AkashicVoiceChatAuthAckPacket(byte status) {
        this.status = status;
    }

    public static AkashicVoiceChatAuthAckPacket read(ByteBuffer buf) {
        if (buf.remaining() != 1) return null;
        return new AkashicVoiceChatAuthAckPacket(buf.get());
    }

    public void write(ByteBuffer buf) {
        buf.put(AkashicVoiceChatWirePacketType.AUTH_ACK);
        buf.put(status);
    }

    public static int byteSize() {
        return 1 + 1;
    }
}
