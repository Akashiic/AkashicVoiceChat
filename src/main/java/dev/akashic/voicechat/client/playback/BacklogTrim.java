package dev.akashic.voicechat.client.playback;

/**
 * After a stall the frames that waited play one after the other, and everything said later stays late by that much
 * until the speaker pauses. This plays a queue that stays too long 1% faster, which is not heard as a change of pitch
 * and loses no word. Audio-thread confined, one per source.
 */
final class BacklogTrim {

    static final float FASTER = 1.01f;
    /** Buffers left when a frame arrives. Voice normally finds 2 or 3. */
    static final int LONG = 4;
    static final int NORMAL = 3;
    /** Half a second of 20 ms frames: network jitter also fills the queue, but not for that long. */
    static final int CONFIRM_FRAMES = 25;

    private int longFrames;
    private boolean trimming;

    /** Call once per frame, before it is queued. Returns the speed at which the source should play. */
    float update(int queued) {
        if (trimming) {
            if (queued < NORMAL) trimming = false;
        } else {
            longFrames = queued >= LONG ? longFrames + 1 : 0;
            if (longFrames >= CONFIRM_FRAMES) {
                trimming = true;
                longFrames = 0;
            }
        }
        return trimming ? FASTER : 1f;
    }
}
