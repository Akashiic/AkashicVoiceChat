package dev.akashic.voicechat.client.jitter;

import java.util.List;
import java.util.UUID;

import dev.akashic.voicechat.client.playback.AudioPlayback;
import dev.akashic.voicechat.client.playback.PlaybackFrame;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.common.codec.OpusCodecFactory;
import dev.akashic.voicechat.common.codec.OpusDecoder;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;

public final class DecoderStream implements AutoCloseable {

    private static final int MAX_DRAIN_PER_CALL = 16;
    /** Backlog tolerated above the prebuffer before old audio is dropped, so a stall does not add delay for good. */
    private static final int MAX_EXTRA_FRAMES = 4;

    private final UUID senderId;
    private long playbackEpoch;
    private final OpusDecoder decoder;
    private final OpusJitterBuffer jitter;
    private final PlayoutClock clock = new PlayoutClock();
    private long playedCount;
    private long skippedCount;
    private final short[] discardPcm = new short[AudioFormatSpec.FRAME_SAMPLES];
    private boolean haveMetadata;
    private boolean lastSpatial;
    private float lastX;
    private float lastY;
    private float lastZ;
    private float lastMaxDistance = Float.NaN;
    private boolean lastWhispering;
    private long lastPacketNanos;
    private long decodeErrorCount;
    private boolean closed;
    private Object listeningIdentity;
    private Object speakerListeningIdentity;

    public DecoderStream(UUID senderId) {
        this(senderId, 0L);
    }

    public DecoderStream(UUID senderId, long playbackEpoch) {
        this(senderId, OpusCodecFactory.createDecoder(), new OpusJitterBuffer());
        if (playbackEpoch < 0) throw new IllegalArgumentException("Invalid playback epoch");
        this.playbackEpoch = playbackEpoch;
    }

    public long playbackEpoch() {
        return playbackEpoch;
    }

    DecoderStream(UUID senderId, OpusDecoder decoder, OpusJitterBuffer jitter) {
        this.senderId = senderId;
        this.decoder = decoder;
        this.jitter = jitter;
    }

    public void offer(AkashicVoiceChatSoundFramePacket packet, long nowNanos, AudioPlayback playback) {
        offer(packet, List.of(), nowNanos, playback);
    }

    /** @param repeated earlier frames of this talker that came in the same packet, oldest first */
    public synchronized void offer(AkashicVoiceChatSoundFramePacket packet, List<RepeatedFrame> repeated, long nowNanos,
        AudioPlayback playback) {
        if (closed || !senderId.equals(packet.senderId)) return;
        offer(
            packet.sequence,
            packet.isSpatial(),
            packet.x,
            packet.y,
            packet.z,
            Float.NaN,
            false,
            packet.opusData,
            packet.opusOffset,
            packet.opusLength,
            repeated,
            nowNanos,
            playback);
    }

    public void offer(AkashicVoiceChatSoundFrameV2Packet packet, long nowNanos, AudioPlayback playback) {
        offer(packet, List.of(), nowNanos, playback);
    }

    /** @param repeated earlier frames of this talker that came in the same packet, oldest first */
    public synchronized void offer(AkashicVoiceChatSoundFrameV2Packet packet, List<RepeatedFrame> repeated,
        long nowNanos, AudioPlayback playback) {
        if (closed || !senderId.equals(packet.senderId)) return;
        offer(
            packet.sequence,
            packet.isSpatial(),
            packet.x,
            packet.y,
            packet.z,
            packet.maxDistance,
            packet.isWhispering(),
            packet.opusData,
            packet.opusOffset,
            packet.opusLength,
            repeated,
            nowNanos,
            playback);
    }

    private void offer(int sequence, boolean spatial, float x, float y, float z, float maxDistance, boolean whispering,
        byte[] opus, int offset, int length, List<RepeatedFrame> repeated, long nowNanos, AudioPlayback playback) {
        // A stream whose packets are all refused still has to end some day.
        if (lastPacketNanos == 0L) lastPacketNanos = nowNanos;
        reconcilePlaybackBoundary(playback, nowNanos);
        for (RepeatedFrame frame : repeated) {
            jitter.offerRepeated(
                sequence - frame.distance(),
                spatial,
                x,
                y,
                z,
                maxDistance,
                whispering,
                frame.data(),
                frame.offset(),
                frame.length());
        }
        boolean accepted = jitter
            .offer(sequence, spatial, x, y, z, maxDistance, whispering, opus, offset, length, nowNanos);
        if (accepted) {
            lastPacketNanos = nowNanos;
            clock.onPacket(nowNanos, jitter.prebufferNanos());
        }
        drain(nowNanos, playback);
    }

    public synchronized void drain(long nowNanos, AudioPlayback playback) {
        if (closed) return;
        reconcilePlaybackBoundary(playback, nowNanos);
        drainBuffered(nowNanos, playback);
    }

    private void reconcilePlaybackBoundary(AudioPlayback playback, long nowNanos) {
        if (playback == null) return;
        Object nextListening = playback.listeningIdentity();
        Object nextSpeaker = playback.speakerListeningIdentity(senderId);
        if (listeningIdentity != null
            && (listeningIdentity != nextListening || speakerListeningIdentity != nextSpeaker)) {
            // Drain the bounded encoded backlog into discard PCM; keep decoder and sequence state.
            discardBuffered();
        }
        listeningIdentity = nextListening;
        speakerListeningIdentity = nextSpeaker;
    }

    private void drainBuffered(long nowNanos, AudioPlayback playback) {
        while (jitter.bufferedFrames() > jitter.prebufferFrames() + MAX_EXTRA_FRAMES) {
            // Still decoded, so the decoder stays in step with the talker's encoder.
            if (jitter.expectedSlot() != null) decodeExpected(true, null);
            jitter.skipExpected();
            skippedCount++;
        }
        for (int i = 0; i < MAX_DRAIN_PER_CALL; i++) {
            PlayoutClock.Action action = clock.poll(nowNanos, jitter.head());
            if (action == PlayoutClock.Action.WAIT) return;
            boolean present = action == PlayoutClock.Action.PLAY;
            decodeExpected(present, playback);
            if (present) playedCount++;
            jitter.consumeExpected();
        }
    }

    private void discardBuffered() {
        while (jitter.head() != PlayoutClock.Head.EMPTY) {
            decodeExpected(jitter.expectedSlot() != null, null);
            jitter.consumeExpected();
        }
        clock.reset();
    }

    private void decodeExpected(boolean present, AudioPlayback playback) {
        PlaybackFrame frame = playback != null ? playback.acquireFrame(senderId) : null;
        short[] pcm = frame != null ? frame.pcm() : discardPcm;
        int decoded;
        try {
            if (present) {
                OpusJitterBuffer.Slot slot = jitter.expectedSlot();
                if (slot == null) {
                    if (frame != null) playback.releaseFrame(frame);
                    return;
                }
                decoded = decoder.decode(slot.payload(), 0, slot.length(), pcm);
                if (decoded > 0) {
                    haveMetadata = true;
                    lastSpatial = slot.isSpatial();
                    lastX = slot.x();
                    lastY = slot.y();
                    lastZ = slot.z();
                    lastMaxDistance = slot.maxDistance();
                    lastWhispering = slot.isWhispering();
                }
            } else {
                decoded = decoder.decodeMissing(pcm);
            }
        } catch (RuntimeException e) {
            decodeErrorCount++;
            if (frame != null) playback.releaseFrame(frame);
            return;
        }

        if (frame == null) return;
        if (decoded <= 0 || !haveMetadata) {
            playback.releaseFrame(frame);
            return;
        }
        playback.submitFrame(
            frame,
            senderId,
            lastSpatial,
            lastX,
            lastY,
            lastZ,
            lastMaxDistance,
            lastWhispering,
            playbackEpoch);
    }

    public synchronized boolean isIdle(long nowNanos, long timeoutNanos) {
        return lastPacketNanos != 0L && nowNanos - lastPacketNanos >= timeoutNanos;
    }

    /** Whether the maintenance loop has to keep draining this stream. */
    public synchronized boolean isPlayingOut() {
        return !closed && clock.isActive();
    }

    public synchronized PlayoutStats stats() {
        return new PlayoutStats(
            playedCount,
            jitter.missingCount(),
            jitter.recoveredCount(),
            jitter.lateCount(),
            jitter.duplicateCount(),
            skippedCount,
            jitter.resyncCount(),
            clock.interruptions(),
            (int) (jitter.prebufferNanos() / 1_000_000L),
            (int) (jitter.jitterEstimateNanos() / 1_000_000L));
    }

    public synchronized long decodeErrorCount() {
        return decodeErrorCount;
    }

    public synchronized long duplicateCount() {
        return jitter.duplicateCount();
    }

    public synchronized long lateCount() {
        return jitter.lateCount();
    }

    public synchronized long missingCount() {
        return jitter.missingCount();
    }

    public synchronized long resyncCount() {
        return jitter.resyncCount();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        jitter.reset();
        decoder.close();
    }
}
