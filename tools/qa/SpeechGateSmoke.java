import dev.akashic.voicechat.client.SpeechGate;

public final class SpeechGateSmoke {
    static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static short[] f(int id) { return new short[] { (short) id }; }

    public static void main(String[] args) {
        Object token = new Object();
        SpeechGate g = new SpeechGate(2, 3, 1);
        for (int i = 1; i <= 5; i++) require(g.offer(f(i), 0.0, 0.1, token) == 0, "sent silence");
        short[] loud = f(6);
        int count = g.offer(loud, 0.2, 0.1, token);
        require(count == 3, "pre-roll missing: " + count);
        require(g.frame(0, count, loud)[0] == 4 && g.frame(1, count, loud)[0] == 5
            && g.frame(2, count, loud) == loud, "pre-roll order");
        g.sent();
        require(g.offer(f(7), 0.06, 0.1, token) == 1, "soft continuation cut");
        for (int i = 0; i < 3; i++) require(g.offer(f(8), 0.0, 0.1, token) == 1, "tail frame " + i);
        require(g.offer(f(9), 0.0, 0.1, token) == 0, "gate never closed");
        System.out.println("PASS preroll_hysteresis_tail");

        require(g.offer(f(10), 0.06, 0.1, token) == 0, "soft noise opened a closed gate");
        require(g.offer(f(11), 0.2, 0.1, new Object()) == 1, "audio from before a mute or mode change was sent");
        System.out.println("PASS no_audio_across_authorizations");

        SpeechGate none = new SpeechGate(0, 0, 1);
        require(none.offer(f(1), 0.2, 0.1, token) == 1, "zero settings open");
        require(none.offer(f(2), 0.0, 0.1, token) == 0, "zero settings match the old gate");
        System.out.println("PASS zero_settings");
    }
}
