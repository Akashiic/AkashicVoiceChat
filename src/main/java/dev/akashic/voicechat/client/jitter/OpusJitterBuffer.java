package dev.akashic.voicechat.client.jitter;

import dev.akashic.voicechat.common.codec.AudioFormatSpec;

public final class OpusJitterBuffer {

    public static final int DEFAULT_SLOT_COUNT = 16;
    public static final int DEFAULT_TARGET_DELAY_FRAMES = 2;

    private static final long FRAME_DURATION_NANOS = AudioFormatSpec.FRAME_DURATION_MS * 1_000_000L;
    private static final long MAX_CONTINUOUS_ARRIVAL_GAP_NANOS = 100_000_000L;
    private static final long TARGET_THREE_JITTER_NANOS = 7_000_000L;
    private static final long TARGET_FOUR_JITTER_NANOS = 18_000_000L;
    private static final long STABLE_VARIATION_NANOS = 4_000_000L;
    private static final int STABLE_SAMPLES_TO_LOWER = 50;
    /** Frames this close behind a pause are the talker's pre-roll, sent at once on purpose. */
    private static final long OPENING_BURST_GAP_NANOS = 5_000_000L;
    private static final int RESTART_DISTANCE = 32;
    private static final int RESTART_PACKETS = 4;

    public static final class Slot {

        final byte[] payload = new byte[AudioFormatSpec.MAX_OPUS_PAYLOAD];
        int sequence;
        int length;
        boolean spatial;
        float x;
        float y;
        float z;
        float maxDistance;
        boolean whispering;
        boolean occupied;

        private void fill(int sequence, boolean spatial, float x, float y, float z, float maxDistance,
            boolean whispering, byte[] source, int offset, int length) {
            System.arraycopy(source, offset, payload, 0, length);
            this.sequence = sequence;
            this.length = length;
            this.spatial = spatial;
            this.x = x;
            this.y = y;
            this.z = z;
            this.maxDistance = maxDistance;
            this.whispering = whispering;
            occupied = true;
        }

        public int sequence() {
            return sequence;
        }

        public int length() {
            return length;
        }

        public boolean isSpatial() {
            return spatial;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }

        public float z() {
            return z;
        }

        public float maxDistance() {
            return maxDistance;
        }

        public boolean isWhispering() {
            return whispering;
        }

        public byte[] payload() {
            return payload;
        }
    }

    private final Slot[] slots;
    private final int mask;
    private final int baseTargetDelayFrames;
    private final int maxTargetDelayFrames;
    private final boolean adaptive;
    private int targetDelayFrames;
    private boolean initialized;
    private boolean haveTimingSample;
    private boolean openingBurst;
    private int lastTimingSequence;
    private long lastTimingArrivalNanos;
    private long jitterEstimateNanos;
    private int stableTimingSamples;
    private int expectedSequence;
    private int highestSequence;
    private int restartRun;
    private int restartSequence;
    private long duplicateCount;
    private long lateCount;
    private long missingCount;
    private long recoveredCount;
    private long resyncCount;

    public OpusJitterBuffer() {
        this(DEFAULT_SLOT_COUNT, DEFAULT_TARGET_DELAY_FRAMES, true);
    }

    public OpusJitterBuffer(int slotCount, int targetDelayFrames) {
        this(slotCount, targetDelayFrames, false);
    }

    public OpusJitterBuffer(int slotCount, int targetDelayFrames, boolean adaptive) {
        if (slotCount < 4 || (slotCount & (slotCount - 1)) != 0) {
            throw new IllegalArgumentException("slotCount must be a power of two >= 4");
        }
        if (targetDelayFrames < 1 || targetDelayFrames >= slotCount) {
            throw new IllegalArgumentException("invalid targetDelayFrames");
        }
        this.slots = new Slot[slotCount];
        for (int i = 0; i < slotCount; i++) {
            slots[i] = new Slot();
        }
        this.mask = slotCount - 1;
        this.baseTargetDelayFrames = targetDelayFrames;
        this.maxTargetDelayFrames = adaptive ? Math.max(targetDelayFrames, Math.min(4, slotCount - 1))
            : targetDelayFrames;
        this.targetDelayFrames = targetDelayFrames;
        this.adaptive = adaptive;
    }

    public synchronized boolean offer(int sequence, boolean spatial, float x, float y, float z, byte[] payload,
        int offset, int length, long nowNanos) {
        return offer(sequence, spatial, x, y, z, Float.NaN, false, payload, offset, length, nowNanos);
    }

    public synchronized boolean offer(int sequence, boolean spatial, float x, float y, float z, float maxDistance,
        boolean whispering, byte[] payload, int offset, int length, long nowNanos) {
        if (length <= 0 || length > AudioFormatSpec.MAX_OPUS_PAYLOAD
            || offset < 0
            || offset + length > payload.length) {
            return false;
        }
        if (!initialized) {
            initialized = true;
            expectedSequence = sequence;
            highestSequence = sequence;
        } else {
            int fromExpected = sequence - expectedSequence;
            if (fromExpected < 0 && isRestart(sequence, fromExpected)) {
                resyncAround(sequence);
            } else if (fromExpected < 0) {
                lateCount++;
                raiseTargetForLatePacket();
                return false;
            }
            if (fromExpected >= slots.length) {
                resyncAround(sequence);
            } else if (sequence - highestSequence > 0) {
                highestSequence = sequence;
            }
        }

        Slot slot = slots[sequence & mask];
        if (slot.occupied) {
            if (slot.sequence == sequence) {
                duplicateCount++;
                return false;
            }
            resyncAround(sequence);
            slot = slots[sequence & mask];
        }

        slot.fill(sequence, spatial, x, y, z, maxDistance, whispering, payload, offset, length);
        if (sequence - highestSequence > 0) highestSequence = sequence;
        observeArrival(sequence, nowNanos);
        return true;
    }

    /**
     * Offers a frame that a later packet repeats. It fills a gap or does nothing: it is no sign of a late packet, a new
     * session or uneven arrival.
     */
    public synchronized boolean offerRepeated(int sequence, boolean spatial, float x, float y, float z,
        float maxDistance, boolean whispering, byte[] payload, int offset, int length) {
        if (length <= 0 || length > AudioFormatSpec.MAX_OPUS_PAYLOAD
            || offset < 0
            || offset + length > payload.length) {
            return false;
        }
        if (!initialized) {
            // The first packet of this talker was lost, and this is the frame it carried.
            initialized = true;
            expectedSequence = sequence;
            highestSequence = sequence;
        }
        int fromExpected = sequence - expectedSequence;
        if (fromExpected < 0 || fromExpected >= slots.length) return false;
        Slot slot = slots[sequence & mask];
        if (slot.occupied) return false;
        slot.fill(sequence, spatial, x, y, z, maxDistance, whispering, payload, offset, length);
        if (sequence - highestSequence > 0) highestSequence = sequence;
        recoveredCount++;
        return true;
    }

    /** State of the next expected frame. When to take it is decided by {@link PlayoutClock}. */
    public synchronized PlayoutClock.Head head() {
        if (bufferedFrames() == 0) return PlayoutClock.Head.EMPTY;
        return expectedSlot() != null ? PlayoutClock.Head.PRESENT : PlayoutClock.Head.GAP;
    }

    /** Frames from the expected one to the newest one, counting the missing ones in between. */
    public synchronized int bufferedFrames() {
        return initialized ? Math.max(0, highestSequence - expectedSequence + 1) : 0;
    }

    /** Audio to hold before an idle stream starts playing: one frame more than the target depth. */
    public synchronized int prebufferFrames() {
        return targetDelayFrames + 1;
    }

    public synchronized long prebufferNanos() {
        return prebufferFrames() * FRAME_DURATION_NANOS;
    }

    /** Drops the expected frame to shorten the delay. Not counted as missing. */
    public synchronized void skipExpected() {
        if (!initialized) return;
        Slot slot = slots[expectedSequence & mask];
        if (slot.occupied && slot.sequence == expectedSequence) {
            slot.occupied = false;
            slot.length = 0;
        }
        expectedSequence++;
    }

    public synchronized Slot expectedSlot() {
        if (!initialized) return null;
        Slot slot = slots[expectedSequence & mask];
        return slot.occupied && slot.sequence == expectedSequence ? slot : null;
    }

    public synchronized void consumeExpected() {
        if (!initialized) return;
        Slot slot = slots[expectedSequence & mask];
        if (slot.occupied && slot.sequence == expectedSequence) {
            slot.occupied = false;
            slot.length = 0;
        } else {
            missingCount++;
        }
        expectedSequence++;
    }

    public synchronized int expectedSequence() {
        return expectedSequence;
    }

    public synchronized long duplicateCount() {
        return duplicateCount;
    }

    public synchronized long lateCount() {
        return lateCount;
    }

    public synchronized long missingCount() {
        return missingCount;
    }

    public synchronized long recoveredCount() {
        return recoveredCount;
    }

    public synchronized long resyncCount() {
        return resyncCount;
    }

    public synchronized int targetDelayFrames() {
        return targetDelayFrames;
    }

    public synchronized long jitterEstimateNanos() {
        return jitterEstimateNanos;
    }

    public synchronized boolean isAdaptive() {
        return adaptive;
    }

    public synchronized void reset() {
        clearSlots();
        initialized = false;
        expectedSequence = 0;
        highestSequence = 0;
        restartRun = 0;
        haveTimingSample = false;
        openingBurst = false;
        lastTimingSequence = 0;
        lastTimingArrivalNanos = 0L;
        jitterEstimateNanos = 0L;
        stableTimingSamples = 0;
        targetDelayFrames = baseTargetDelayFrames;
    }

    private void observeArrival(int sequence, long nowNanos) {
        if (!adaptive) return;
        if (!haveTimingSample) {
            haveTimingSample = true;
            openingBurst = true;
            lastTimingSequence = sequence;
            lastTimingArrivalNanos = nowNanos;
            return;
        }

        int sequenceDelta = sequence - lastTimingSequence;
        if (sequenceDelta <= 0) return;
        long arrivalDelta = nowNanos - lastTimingArrivalNanos;
        lastTimingSequence = sequence;
        lastTimingArrivalNanos = nowNanos;

        if (sequenceDelta != 1 || arrivalDelta < 0L || arrivalDelta > MAX_CONTINUOUS_ARRIVAL_GAP_NANOS) {
            stableTimingSamples = 0;
            openingBurst = arrivalDelta > MAX_CONTINUOUS_ARRIVAL_GAP_NANOS;
            return;
        }
        if (openingBurst && arrivalDelta < OPENING_BURST_GAP_NANOS) return;
        openingBurst = false;

        long variation = arrivalDelta >= FRAME_DURATION_NANOS ? arrivalDelta - FRAME_DURATION_NANOS
            : FRAME_DURATION_NANOS - arrivalDelta;
        updateJitterEstimate(variation);
        adaptTarget(variation);
    }

    private void updateJitterEstimate(long variation) {
        if (variation > jitterEstimateNanos) {
            long delta = variation - jitterEstimateNanos;
            jitterEstimateNanos += Math.max(1L, (delta + 3L) / 4L);
        } else if (variation < jitterEstimateNanos) {
            long delta = jitterEstimateNanos - variation;
            jitterEstimateNanos -= Math.max(1L, delta / 16L);
            if (jitterEstimateNanos < 0L) jitterEstimateNanos = 0L;
        }
    }

    private void adaptTarget(long variation) {
        int desired = desiredTargetDelayFrames();
        if (desired > targetDelayFrames) {
            targetDelayFrames = desired;
            stableTimingSamples = 0;
            return;
        }
        if (desired < targetDelayFrames) {
            if (variation <= STABLE_VARIATION_NANOS) {
                stableTimingSamples++;
                if (stableTimingSamples >= STABLE_SAMPLES_TO_LOWER) {
                    targetDelayFrames--;
                    stableTimingSamples = 0;
                }
            } else {
                stableTimingSamples = 0;
            }
            return;
        }
        stableTimingSamples = 0;
    }

    private int desiredTargetDelayFrames() {
        int desired = baseTargetDelayFrames;
        if (jitterEstimateNanos >= TARGET_THREE_JITTER_NANOS) {
            desired = Math.max(desired, 3);
        }
        if (jitterEstimateNanos >= TARGET_FOUR_JITTER_NANOS) {
            desired = Math.max(desired, 4);
        }
        return Math.min(maxTargetDelayFrames, desired);
    }

    private void raiseTargetForLatePacket() {
        if (!adaptive || targetDelayFrames >= maxTargetDelayFrames) return;
        targetDelayFrames++;
        stableTimingSamples = 0;
    }

    /**
     * A speaker who reconnects counts from zero again, and the reset that announces it can be lost like any packet.
     * Late packets come alone and close to the present; a run of them from far back is a new session.
     */
    private boolean isRestart(int sequence, int fromExpected) {
        if (fromExpected > -RESTART_DISTANCE) {
            restartRun = 0;
            return false;
        }
        int step = sequence - restartSequence;
        restartRun = restartRun > 0 && step > 0 && step < slots.length ? restartRun + 1 : 1;
        restartSequence = sequence;
        if (restartRun < RESTART_PACKETS) return false;
        restartRun = 0;
        return true;
    }

    private void resyncAround(int sequence) {
        clearSlots();
        expectedSequence = sequence - targetDelayFrames;
        highestSequence = sequence;
        resyncCount++;
    }

    private void clearSlots() {
        for (Slot slot : slots) {
            slot.occupied = false;
            slot.length = 0;
        }
    }
}
