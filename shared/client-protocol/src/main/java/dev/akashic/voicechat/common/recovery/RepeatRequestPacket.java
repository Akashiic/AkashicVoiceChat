package dev.akashic.voicechat.common.recovery;

import java.nio.ByteBuffer;

import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;

/** A receiver that loses packets asks the other side to repeat this many earlier frames in each voice packet. */
public final class RepeatRequestPacket {

    private RepeatRequestPacket() {}

    public static void write(ByteBuffer out, int frames) {
        if (frames < 1 || frames > RepeatedFramesPacket.MAX_FRAMES) throw new IllegalArgumentException("frames");
        out.put(AkashicVoiceChatWirePacketType.REPEAT_REQUEST)
            .put((byte) frames);
    }

    /** @return the number of frames, or 0 when the packet is malformed */
    public static int read(ByteBuffer buffer) {
        if (buffer.remaining() != 1) return 0;
        int frames = buffer.get();
        return frames >= 1 && frames <= RepeatedFramesPacket.MAX_FRAMES ? frames : 0;
    }
}
