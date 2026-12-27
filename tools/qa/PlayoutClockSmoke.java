import dev.akashic.voicechat.client.jitter.PlayoutClock;
import dev.akashic.voicechat.client.jitter.PlayoutClock.Head;
import java.util.Random;

public final class PlayoutClockSmoke {
    static final long MS = 1_000_000L;

    static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    /** One 3 s phrase through a jittery network into an ideal output device. Returns {gaps, played, delayMs}. */
    static long[] phrase(long seed, double jitterMs, long prebufferMs) {
        Random r = new Random(seed);
        int n = 150, next = 0, played = 0, gaps = 0;
        double[] at = new double[n];
        for (int i = 0; i < n; i++) at[i] = i * 20 + r.nextDouble() * jitterMs;
        boolean[] here = new boolean[n];
        PlayoutClock clock = new PlayoutClock();
        long outputEnd = -1, delay = 0;
        for (long t = 0; t < 8000 * MS; t += MS) {
            for (int i = 0; i < n; i++)
                if (!here[i] && at[i] * MS <= t) { here[i] = true; clock.onPacket(t, prebufferMs * MS); }
            if (t % (5 * MS) != 0) continue;
            while (true) {
                Head head = next < n && here[next] ? Head.PRESENT : Head.EMPTY;
                if (head == Head.EMPTY) for (int i = next + 1; i < n; i++) if (here[i]) { head = Head.GAP; break; }
                if (clock.poll(t, head) == PlayoutClock.Action.WAIT) break;
                if (outputEnd >= 0 && t > outputEnd) gaps++;
                outputEnd = Math.max(outputEnd, t) + 20 * MS;
                if (head == Head.PRESENT) played++;
                if (next == n - 1) delay = (outputEnd - 20 * MS) / MS - next * 20;
                next++;
            }
        }
        return new long[] { gaps, played, delay };
    }

    public static void main(String[] args) {
        for (int jitter : new int[] { 0, 5, 15, 30, 45 }) {
            for (int seed = 0; seed < 50; seed++) {
                long[] r = phrase(seed, jitter, 60);
                require(r[0] == 0, "gap inside a phrase, jitter " + jitter + " seed " + seed);
                require(r[1] == 150, "frame not played, jitter " + jitter + " seed " + seed + ": " + r[1]);
                require(r[2] <= 60 + jitter + 10, "delay grew to " + r[2] + " ms at jitter " + jitter);
            }
            System.out.println("PASS no_gap_all_frames jitter_ms=" + jitter);
        }
        PlayoutClock c = new PlayoutClock();
        c.onPacket(0, 60 * MS);
        require(c.poll(59 * MS, Head.PRESENT) == PlayoutClock.Action.WAIT, "played before prebuffer");
        require(c.poll(60 * MS, Head.PRESENT) == PlayoutClock.Action.PLAY, "did not start");
        require(c.poll(60 * MS, Head.GAP) == PlayoutClock.Action.CONCEAL, "loss not concealed");
        require(c.poll(60 * MS, Head.PRESENT) == PlayoutClock.Action.WAIT, "queued past the lead");
        require(c.poll(120 * MS, Head.EMPTY) == PlayoutClock.Action.WAIT, "invented audio");
        c.onPacket(150 * MS, 60 * MS);
        require(c.interruptions() == 1, "interruption not counted");
        c.poll(210 * MS, Head.PRESENT);
        c.poll(600 * MS, Head.EMPTY);
        c.onPacket(900 * MS, 60 * MS);
        require(c.interruptions() == 1, "end of speech counted as interruption");
        System.out.println("PASS start_conceal_lead_and_counter");
    }
}
