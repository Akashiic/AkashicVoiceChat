package dev.akashic.voicechat.common.recovery;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dev.akashic.voicechat.common.WireProtocol;

/**
 * Puts earlier frames in front of outgoing voice packets while the receiver asks for it. It only repeats what was already
 * sent to this same receiver, so nobody hears a word that was not meant for them. Requests expire: a receiver that stops
 * asking, or whose requests are lost, gets plain packets again.
 */
public final class FrameRepeater {

    private static final long REQUEST_NANOS = 4_000_000_000L;
    /** A frame from before a pause is no use: its place has already been played. */
    private static final long MAX_AGE_NANOS = 100_000_000L;
    /** Limits the extra traffic of one receiver, so that a crowd cannot make a congested link worse. */
    private static final double EXTRA_BYTES_PER_SECOND = 64.0 * 1024.0;
    private static final double EXTRA_BYTES_BURST = 16.0 * 1024.0;
    private static final int SLOTS = RepeatedFramesPacket.MAX_FRAMES;

    private record Sent(long epoch, int sequence, byte[] payload, long nanos) {}

    private final Map<UUID, Sent[]> streams = new HashMap<>();
    private final ByteBuffer combined = ByteBuffer.allocate(WireProtocol.MAX_SESSION_ENCRYPTED_PLAINTEXT_BYTES);
    private int frames;
    private long requestedNanos;
    private double extraBytes = EXTRA_BYTES_BURST;
    private long refilledNanos;

    public synchronized void request(int requestedFrames, long nowNanos) {
        if (requestedFrames < 1 || requestedFrames > RepeatedFramesPacket.MAX_FRAMES) return;
        if (frames == 0) refilledNanos = nowNanos;
        frames = requestedFrames;
        requestedNanos = nowNanos;
    }

    /** How many frames each packet repeats now. While it is 0 there is no need to call {@link #repeat}. */
    public synchronized int frames(long nowNanos) {
        if (frames > 0 && nowNanos - requestedNanos >= REQUEST_NANOS) {
            frames = 0;
            streams.clear();
        }
        return frames;
    }

    /**
     * @param epoch   sending session of the talker; frames of another one are never repeated
     * @param payload the Opus frame inside {@code packet}; it is kept, so it must not change afterwards
     * @param packet  the ordinary voice packet, written up to its position
     * @return the packet to send instead, written up to its position and valid until the next call
     */
    public synchronized ByteBuffer repeat(UUID talker, long epoch, int sequence, byte[] payload, ByteBuffer packet,
        long nowNanos) {
        int wanted = frames(nowNanos);
        if (wanted == 0) return packet;
        Sent[] sent = streams.computeIfAbsent(talker, id -> new Sent[SLOTS]);
        refill(nowNanos);

        int room = combined.capacity() - RepeatedFramesPacket.HEADER_BYTES - packet.position();
        int count = 0;
        Sent[] chosen = new Sent[wanted + 1];
        // The nearest frame goes first when there is not enough room for both.
        for (int distance = 1; distance <= wanted; distance++) {
            Sent earlier = sent[Math.floorMod(sequence - distance, SLOTS)];
            if (earlier == null || earlier.epoch != epoch
                || earlier.sequence != sequence - distance
                || nowNanos - earlier.nanos > MAX_AGE_NANOS) continue;
            int bytes = RepeatedFramesPacket.FRAME_HEADER_BYTES + earlier.payload.length;
            if (bytes > room || bytes > extraBytes) continue;
            room -= bytes;
            extraBytes -= bytes;
            chosen[distance] = earlier;
            count++;
        }
        sent[Math.floorMod(sequence, SLOTS)] = new Sent(epoch, sequence, payload, nowNanos);
        if (count == 0) return packet;

        combined.clear();
        RepeatedFramesPacket.writeHeader(combined, count);
        for (int distance = wanted; distance >= 1; distance--) {
            if (chosen[distance] != null) {
                RepeatedFramesPacket.writeFrame(combined, distance, chosen[distance].payload);
            }
        }
        combined.put(packet.array(), packet.arrayOffset(), packet.position());
        return combined;
    }

    public synchronized void forget(UUID talker) {
        streams.remove(talker);
    }

    private void refill(long nowNanos) {
        double seconds = Math.max(0L, nowNanos - refilledNanos) / 1_000_000_000.0;
        extraBytes = Math.min(EXTRA_BYTES_BURST, extraBytes + seconds * EXTRA_BYTES_PER_SECOND);
        refilledNanos = nowNanos;
    }
}
