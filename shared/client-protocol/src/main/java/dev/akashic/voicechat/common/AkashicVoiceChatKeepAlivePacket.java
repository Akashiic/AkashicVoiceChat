package dev.akashic.voicechat.common;

import java.nio.ByteBuffer;

public final class AkashicVoiceChatKeepAlivePacket {

    public final long timestamp;

    public AkashicVoiceChatKeepAlivePacket(long timestamp) {
        this.timestamp = timestamp;
    }

    public static AkashicVoiceChatKeepAlivePacket read(ByteBuffer buf) {
        if (buf.remaining() != 8) return null;
        return new AkashicVoiceChatKeepAlivePacket(buf.getLong());
    }

    public void write(ByteBuffer buf) {
        buf.put(AkashicVoiceChatWirePacketType.KEEPALIVE);
        buf.putLong(timestamp);
    }

    public static int byteSize() {
        return 1 + 8;
    }
}
