package dev.akashic.voicechat.common.recovery;

/**
 * An Opus frame sent again inside a later packet.
 *
 * @param distance how many sequence numbers before the frame of that packet
 */
public record RepeatedFrame(int distance, byte[] data, int offset, int length) {}
