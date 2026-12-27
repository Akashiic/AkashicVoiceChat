package dev.akashic.voicechat.client;

/**
 * Voice activation with a tail and a pre-roll. Opens at the configured threshold, stays open down to 6 dB below it and
 * for {@code tailFrames} after the last such frame. With no tail and no pre-roll it is a plain threshold. Pure and
 * confined to the capture thread.
 */
public final class SpeechGate {

    private static final double STAY_OPEN_RATIO = 0.5;

    private final short[][] ring;
    private final int tailFrames;
    private int head;
    private int size;
    private int tailLeft;
    private Object authorization;

    public SpeechGate(int preRollFrames, int tailFrames, int frameSamples) {
        this.ring = new short[preRollFrames][frameSamples];
        this.tailFrames = tailFrames;
    }

    /**
     * @param token the capture authorization; audio buffered under another one is discarded, so nothing recorded before
     *              a mute or a mode change is ever sent
     * @return how many frames to send now: 0, or the pre-roll plus this one. Read them with {@link #frame}.
     */
    public int offer(short[] pcm, double rms, double threshold, Object token) {
        if (token != authorization) {
            reset();
            authorization = token;
        }
        boolean open = tailLeft > 0;
        boolean stays = open && tailFrames > 0 && rms >= threshold * STAY_OPEN_RATIO;
        if (rms >= threshold || stays) {
            int count = (open ? 0 : size) + 1;
            tailLeft = tailFrames + 1;
            return count;
        }
        if (tailLeft > 1) {
            tailLeft--;
            return 1;
        }
        tailLeft = 0;
        remember(pcm);
        return 0;
    }

    /** Pre-roll frame {@code index} of {@code count - 1}, oldest first. The last frame is the one just offered. */
    public short[] frame(int index, int count, short[] current) {
        if (index == count - 1) return current;
        return ring[Math.floorMod(head - (count - 1) + index, ring.length)];
    }

    /** Call after sending an opening burst, so the same audio cannot be sent twice. */
    public void sent() {
        size = 0;
    }

    public void reset() {
        head = 0;
        size = 0;
        tailLeft = 0;
    }

    private void remember(short[] pcm) {
        if (ring.length == 0) return;
        System.arraycopy(pcm, 0, ring[head], 0, pcm.length);
        head = (head + 1) % ring.length;
        if (size < ring.length) size++;
    }
}
