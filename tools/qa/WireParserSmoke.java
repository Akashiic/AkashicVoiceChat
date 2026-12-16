import java.nio.ByteBuffer;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatAuthAckPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;

public final class WireParserSmoke {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        require(AkashicVoiceChatAuthAckPacket.read(ByteBuffer.allocate(0)) == null, "short auth ack");
        require(AkashicVoiceChatKeepAlivePacket.read(ByteBuffer.allocate(7)) == null, "short keepalive");
        ByteBuffer trailingAck = ByteBuffer.allocate(2);
        trailingAck.put((byte) 0).put((byte) 1).flip();
        require(AkashicVoiceChatAuthAckPacket.read(trailingAck) == null, "trailing auth ack");
        ByteBuffer trailingKeepAlive = ByteBuffer.allocate(9);
        trailingKeepAlive.putLong(1L).put((byte) 0).flip();
        require(AkashicVoiceChatKeepAlivePacket.read(trailingKeepAlive) == null, "trailing keepalive");

        ByteBuffer oversizedMic = ByteBuffer.allocate(6);
        oversizedMic.putInt(1).putShort((short) 65535).flip();
        require(AkashicVoiceChatMicFramePacket.read(oversizedMic) == null, "oversized mic payload must be rejected");

        ByteBuffer validMic = ByteBuffer.allocate(9);
        validMic.putInt(2).putShort((short) 3).put(new byte[] {1, 2, 3}).flip();
        AkashicVoiceChatMicFramePacket mic = AkashicVoiceChatMicFramePacket.read(validMic);
        require(mic != null && mic.opusLength == 3, "valid mic frame");

        ByteBuffer trailingMic = ByteBuffer.allocate(8);
        trailingMic.putInt(3).putShort((short) 1).put((byte) 1).put((byte) 2).flip();
        require(AkashicVoiceChatMicFramePacket.read(trailingMic) == null, "trailing mic bytes must be rejected");

        ByteBuffer oversizedSound = ByteBuffer.allocate(35);
        oversizedSound.putLong(0).putLong(1).put(AkashicVoiceChatSoundFramePacket.FLAG_SPATIAL);
        oversizedSound.putFloat(0).putFloat(0).putFloat(0).putInt(1).putShort((short) 65535).flip();
        require(AkashicVoiceChatSoundFramePacket.read(oversizedSound) == null, "oversized sound payload must be rejected");

        UUID id = UUID.randomUUID();
        ByteBuffer validSound = ByteBuffer.allocate(37);
        validSound.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
        validSound.put(AkashicVoiceChatSoundFramePacket.FLAG_SPATIAL);
        validSound.putFloat(1).putFloat(2).putFloat(3).putInt(4).putShort((short) 2).put((byte) 7).put((byte) 8).flip();
        AkashicVoiceChatSoundFramePacket sound = AkashicVoiceChatSoundFramePacket.read(validSound);
        require(sound != null && sound.isSpatial() && id.equals(sound.senderId), "valid spatial sound frame");

        System.out.println("wire-parser-smoke-ok");
    }
}
