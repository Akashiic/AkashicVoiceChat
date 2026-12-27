package dev.akashic.voicechat.common.recovery;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;

/**
 * Earlier frames of a talker in front of an ordinary voice packet of the same talker: type, count, then distance, length
 * and Opus data of each frame, oldest first, then the ordinary packet from its type byte on. It exists only inside the
 * encrypted envelope and only between peers that both offered {@code VoiceCapabilities.FRAME_RECOVERY}.
 */
public final class RepeatedFramesPacket {

    /** The most frames one packet repeats, and how far back they may lie. */
    public static final int MAX_FRAMES = 2;
    static final int HEADER_BYTES = 2;
    static final int FRAME_HEADER_BYTES = 3;

    private RepeatedFramesPacket() {}

    static void writeHeader(ByteBuffer out, int count) {
        out.put(AkashicVoiceChatWirePacketType.REPEATED_FRAMES)
            .put((byte) count);
    }

    static void writeFrame(ByteBuffer out, int distance, byte[] payload) {
        out.put((byte) distance)
            .putShort((short) payload.length)
            .put(payload);
    }

    /**
     * Reads what follows the type byte and leaves the buffer at the type byte of the ordinary packet.
     *
     * @return the repeated frames, oldest first, or null when the packet is malformed
     */
    public static List<RepeatedFrame> read(ByteBuffer buffer) {
        if (!buffer.hasArray() || !buffer.hasRemaining()) return null;
        int count = buffer.get();
        if (count < 1 || count > MAX_FRAMES) return null;
        List<RepeatedFrame> frames = new ArrayList<>(count);
        int previous = MAX_FRAMES + 1;
        for (int i = 0; i < count; i++) {
            if (buffer.remaining() < FRAME_HEADER_BYTES) return null;
            int distance = buffer.get();
            int length = buffer.getShort() & 0xFFFF;
            if (distance < 1 || distance >= previous) return null;
            if (length == 0 || length > AudioFormatSpec.MAX_OPUS_PAYLOAD || length > buffer.remaining()) return null;
            frames.add(new RepeatedFrame(distance, buffer.array(), buffer.arrayOffset() + buffer.position(), length));
            buffer.position(buffer.position() + length);
            previous = distance;
        }
        return buffer.hasRemaining() && carriesVoice(buffer.get(buffer.position())) ? frames : null;
    }

    private static boolean carriesVoice(byte type) {
        return switch (type) {
            case AkashicVoiceChatWirePacketType.MIC_FRAME, AkashicVoiceChatWirePacketType.SOUND_FRAME,
                AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, AkashicVoiceChatWirePacketType.SOUND_FRAME_V3 -> true;
            default -> false;
        };
    }
}
