package dev.akashic.voicechat.client.jitter;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.common.codec.OpusDecoder;
import dev.akashic.voicechat.common.recovery.FrameRepeater;
import dev.akashic.voicechat.common.recovery.LossMonitor;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;
import dev.akashic.voicechat.common.recovery.RepeatedFramesPacket;

/**
 * One voice over a simulated bad link on a virtual clock: production repeater, loss monitor, jitter buffer and playout
 * clock; only the network and the Opus decoder are fake. Counts the frames the listener does not really hear.
 */
public final class LossRecoverySmoke {

    private static final UUID TALKER = new UUID(7L, 8L);
    private static final long MILLI = 1_000_000L;
    private static final int FRAME_BYTES = 120;
    private static final int WARM_UP_FRAMES = 500;
    private static final int FRAMES = 30_000;

    private record Arrival(long nanos, byte[] packet, int length) {}

    private record Result(double lostPercent, double missingPercent, double extraTraffic, long interruptions,
        long duplicates, int frames) {}

    public static void main(String[] args) {
        System.out.println("loss burst jitter | missing before -> after | extra traffic | repeated frames");
        Result clean = compare(0.0, 1.0, 15, 0.0);
        check(clean.extraTraffic == 0.0, "a clean link paid for repeated frames");
        // Isolated losses.
        compare(0.02, 1.0, 5, 0.15);
        compare(0.02, 1.0, 15, 0.15);
        compare(0.05, 1.0, 15, 0.4);
        compare(0.05, 1.0, 30, 0.4);
        compare(0.10, 1.0, 15, 0.4);
        compare(0.20, 1.0, 30, 1.5);
        // Losses that come two or three at a time.
        compare(0.05, 2.0, 15, 2.6);
        compare(0.10, 2.0, 30, 3.0);
        System.out.println("LOSS_RECOVERY_OK");
    }

    private static Result compare(double loss, double burst, int jitterMillis, double allowedPercent) {
        Result before = simulate(loss, burst, jitterMillis, false);
        Result after = simulate(loss, burst, jitterMillis, true);
        System.out.printf(
            "%4.0f%% %4.1f %4d ms | %6.2f%% -> %5.2f%% | %+5.0f%% | %d | interruptions %d -> %d%n",
            100 * loss,
            burst,
            jitterMillis,
            before.missingPercent,
            after.missingPercent,
            100 * after.extraTraffic,
            after.frames,
            before.interruptions,
            after.interruptions);
        check(after.missingPercent <= allowedPercent, "too many frames missing: " + after.missingPercent);
        check(after.interruptions <= before.interruptions, "recovery added interruptions");
        // With more jitter than one frame, a repeat can overtake the packet it repeats, which then is a duplicate.
        check(jitterMillis > 15 || after.duplicates == 0, "a repeated frame was counted as a duplicate");
        return after;
    }

    private static Result simulate(double loss, double burst, int jitterMillis, boolean recovery) {
        Random random = new Random(41L);
        FrameRepeater repeater = new FrameRepeater();
        LossMonitor monitor = new LossMonitor();
        DecoderStream stream = new DecoderStream(TALKER, new SilentDecoder(), new OpusJitterBuffer());
        PriorityQueue<Arrival> network = new PriorityQueue<>(Comparator.comparingLong(Arrival::nanos));
        ByteBuffer packet = ByteBuffer.allocate(1500);
        long sent = 0, received = 0, plainBytes = 0, bytes = 0, lost = 0, missingAtStart = 0;
        boolean losing = false;
        long start = 1_000_000_000L;
        for (long step = 0; step < FRAMES * 4L; step++) {
            long now = start + step * 5L * MILLI;
            if (step % 4 == 0) {
                int sequence = (int) (step / 4);
                byte[] opus = new byte[FRAME_BYTES];
                Arrays.fill(opus, (byte) sequence);
                packet.clear();
                new AkashicVoiceChatSoundFrameV2Packet(TALKER, true, false, 1, 2, 3, 48, sequence, opus).write(packet);
                ByteBuffer out = repeater.repeat(TALKER, 0L, sequence, opus, packet, now);
                plainBytes += packet.position();
                bytes += out.position();
                sent++;
                // Two-state link: the mean length of a run of losses is "burst", the overall share is "loss".
                losing = burst <= 1.0 ? random.nextDouble() < loss
                    : random.nextDouble() < (losing ? 1.0 - 1.0 / burst : loss / (burst * (1.0 - loss)));
                double delay = random.nextDouble() * jitterMillis;
                if (losing) lost++;
                else network.add(
                    new Arrival(
                        now + (long) ((30.0 + delay) * MILLI),
                        Arrays.copyOf(out.array(), out.position()),
                        out.position()));
                if (sequence == WARM_UP_FRAMES) missingAtStart = stream.missingCount();
            }
            while (!network.isEmpty() && network.peek().nanos <= now) {
                received++;
                deliver(stream, network.poll(), now);
            }
            stream.drain(now, null);
            if (step % 200 == 199) {
                int wanted = monitor.update(sent - network.size(), received);
                if (recovery && wanted > 0) repeater.request(wanted, now + 30L * MILLI);
            }
        }
        PlayoutStats stats = stream.stats();
        stream.close();
        return new Result(
            100.0 * lost / FRAMES,
            100.0 * (stream.missingCount() - missingAtStart) / (FRAMES - WARM_UP_FRAMES),
            (double) bytes / plainBytes - 1.0,
            stats.interruptions(),
            stats.duplicate(),
            monitor.frames());
    }

    private static void deliver(DecoderStream stream, Arrival arrival, long now) {
        ByteBuffer in = ByteBuffer.wrap(arrival.packet, 0, arrival.length);
        List<RepeatedFrame> repeated = List.of();
        byte type = in.get();
        if (type == AkashicVoiceChatWirePacketType.REPEATED_FRAMES) {
            repeated = RepeatedFramesPacket.read(in);
            check(repeated != null, "own packet is malformed");
            type = in.get();
        }
        check(type == AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, "wrong inner packet");
        stream.offer(AkashicVoiceChatSoundFrameV2Packet.read(in), repeated, now, null);
    }

    /** Checks that frames decode in order: a frame's bytes state its number. */
    private static final class SilentDecoder implements OpusDecoder {

        private int next = -1;

        @Override
        public int decode(byte[] opus, int offset, int length, short[] pcm) {
            byte number = opus[offset];
            check(length == FRAME_BYTES && opus[offset + length - 1] == number, "damaged frame");
            // Ahead is fine: the backlog limit drops missing frames without telling the decoder.
            check(next < 0 || (byte) (number - next) >= 0, "frame played out of place");
            next = (number & 0xFF) + 1;
            return AudioFormatSpec.FRAME_SAMPLES;
        }

        @Override
        public int decodeMissing(short[] pcm) {
            if (next >= 0) next = (next & 0xFF) + 1;
            return AudioFormatSpec.FRAME_SAMPLES;
        }

        @Override
        public void close() {}
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
