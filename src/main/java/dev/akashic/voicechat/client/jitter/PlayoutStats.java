package dev.akashic.voicechat.client.jitter;

/**
 * Playout counters of one talker, or of many added together. Frames are 20 ms. A recovered frame was lost and came back
 * inside a later packet. The last two values describe the current
 * state of one stream and are zero in a sum.
 */
public record PlayoutStats(long played, long concealed, long recovered, long late, long duplicate, long skipped,
    long resync, long interruptions, int prebufferMillis, int jitterMillis) {

    public static final PlayoutStats NONE = new PlayoutStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    public PlayoutStats plus(PlayoutStats other) {
        return new PlayoutStats(
            played + other.played,
            concealed + other.concealed,
            recovered + other.recovered,
            late + other.late,
            duplicate + other.duplicate,
            skipped + other.skipped,
            resync + other.resync,
            interruptions + other.interruptions,
            0,
            0);
    }
}
