package dev.akashic.voicechat.common;

import java.nio.ByteBuffer;
import java.util.UUID;

public final class AkashicVoiceChatSoundResetPacket {
    public final UUID senderId;

    public AkashicVoiceChatSoundResetPacket(UUID senderId) {
        if (senderId == null) throw new IllegalArgumentException("senderId");
        this.senderId = senderId;
    }

    public static AkashicVoiceChatSoundResetPacket read(ByteBuffer buf) {
        if (buf.remaining() != 16) return null;
        return new AkashicVoiceChatSoundResetPacket(new UUID(buf.getLong(), buf.getLong()));
    }

    public void write(ByteBuffer buf) {
        buf.put(AkashicVoiceChatWirePacketType.SOUND_RESET);
        buf.putLong(senderId.getMostSignificantBits());
        buf.putLong(senderId.getLeastSignificantBits());
    }
}
