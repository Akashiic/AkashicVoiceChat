import dev.akashic.voicechat.client.jitter.OpusJitterBuffer;
import dev.akashic.voicechat.client.jitter.PlayoutClock;

/** A speaker who comes back counts from zero again, even when the reset that announces it is lost. */
public final class JitterRestartSmoke {
    private static final byte[] FRAME = {1, 2, 3};

    public static void main(String[] args) {
        OpusJitterBuffer buffer = playedUpTo(5_000);
        int heard = 0;
        for (int sequence = 0; sequence < 12; sequence++) {
            if (offer(buffer, sequence)) heard++;
        }
        check(heard >= 8, "the new session stayed mute: " + heard);
        while (buffer.head() == PlayoutClock.Head.GAP) buffer.consumeExpected();
        check(buffer.head() == PlayoutClock.Head.PRESENT, "nothing to play after the restart");
        check(buffer.expectedSlot().sequence() < 12, "plays the old session");

        OpusJitterBuffer late = playedUpTo(5_000);
        for (int i = 0; i < 20; i++) check(!offer(late, 4_990 + i % 4), "a late packet was accepted");
        for (int i = 0; i < 20; i++) check(!offer(late, 100), "one repeated packet restarted the stream");
        for (int i = 0; i < 3; i++) check(!offer(late, 200 + i), "three packets restarted the stream");
        check(offer(late, 5_000), "the running session was lost");
        System.out.println("JITTER_RESTART_OK");
    }

    /** A buffer that played everything before this sequence. */
    private static OpusJitterBuffer playedUpTo(int next) {
        OpusJitterBuffer buffer = new OpusJitterBuffer(8, 2);
        check(offer(buffer, next - 2) && offer(buffer, next - 1), "setup refused");
        while (buffer.head() == PlayoutClock.Head.PRESENT) buffer.consumeExpected();
        return buffer;
    }

    private static boolean offer(OpusJitterBuffer buffer, int sequence) {
        return buffer.offer(sequence, true, sequence, 2, 3, FRAME, 0, FRAME.length, 1L);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
