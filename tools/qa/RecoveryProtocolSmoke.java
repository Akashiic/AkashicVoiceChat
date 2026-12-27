package dev.akashic.voicechat.common.recovery;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.WireProtocol;
import dev.akashic.voicechat.common.codec.AudioFormatSpec;
import dev.akashic.voicechat.common.crypto.ReplayWindow;

/** Wire format and decisions of loss recovery, without a network. */
public final class RecoveryProtocolSmoke {

    private static final UUID TALKER = new UUID(3L, 4L);
    private static final long SECOND = 1_000_000_000L;
    private static final long FRAME = 20_000_000L;

    public static void main(String[] args) {
        repeatsWhatWasSent();
        neverRepeatsTheWrongFrame();
        requestsExpire();
        staysInsideTheDatagram();
        extraTrafficIsLimited();
        malformedPacketsAreRefused();
        lossDecides();
        framesPassOnce();
        System.out.println("RECOVERY_PROTOCOL_OK");
    }

    private static void repeatsWhatWasSent() {
        FrameRepeater repeater = new FrameRepeater();
        long now = SECOND;
        ByteBuffer plain = mic(1);
        check(repeater.repeat(TALKER, 0L, 1, opus(1), plain, now) == plain, "repeated without a request");
        repeater.request(2, now);
        send(repeater, 0L, 2, now);
        check(distances(send(repeater, 0L, 3, now + FRAME)).equals(List.of(1)), "one earlier frame");
        ByteBuffer packet = send(repeater, 0L, 4, now + 2 * FRAME);
        List<RepeatedFrame> frames = RepeatedFramesPacket.read(packet);
        check(frames.size() == 2 && frames.get(0).distance() == 2 && frames.get(1).distance() == 1, "oldest first");
        check(packet.get() == AkashicVoiceChatWirePacketType.MIC_FRAME, "ordinary packet follows");
        AkashicVoiceChatMicFramePacket mic = AkashicVoiceChatMicFramePacket.read(packet);
        check(mic.sequence == 4 && mic.opusData[mic.opusOffset] == 4, "ordinary packet changed");
        AkashicVoiceChatMicFramePacket earlier = mic.repeated(frames.get(0));
        check(earlier.sequence == 2 && earlier.opusLength == 100 && earlier.opusData[earlier.opusOffset] == 2, "frame 2");
    }

    private static void neverRepeatsTheWrongFrame() {
        FrameRepeater repeater = new FrameRepeater();
        long now = SECOND;
        repeater.request(1, now);
        send(repeater, 1L, 10, now);
        check(isPlain(send(repeater, 2L, 11, now)), "a frame of another session was repeated");
        check(isPlain(send(repeater, 2L, 13, now)), "a frame this receiver never got was repeated");
        check(isPlain(send(repeater, 2L, 14, now + 5 * FRAME + 1)), "a frame from before a pause was repeated");
        repeater.forget(TALKER);
        check(isPlain(send(repeater, 2L, 15, now + 5 * FRAME + 2)), "a forgotten frame was repeated");
        send(repeater, 2L, Integer.MAX_VALUE, now + 6 * FRAME);
        check(!isPlain(send(repeater, 2L, Integer.MIN_VALUE, now + 7 * FRAME)), "sequence wrap");
    }

    private static void requestsExpire() {
        FrameRepeater repeater = new FrameRepeater();
        repeater.request(3, SECOND);
        check(repeater.frames(SECOND) == 0, "an invalid request was accepted");
        repeater.request(1, SECOND);
        check(repeater.frames(4 * SECOND) == 1, "one lost request ended the repetition");
        check(repeater.frames(5 * SECOND) == 0, "an old request lives on");
    }

    private static void staysInsideTheDatagram() {
        FrameRepeater repeater = new FrameRepeater();
        repeater.request(2, SECOND);
        for (int size : new int[] { 100, 350, 540, 600, AudioFormatSpec.MAX_OPUS_PAYLOAD }) {
            for (int i = 0; i < 4; i++) {
                byte[] opus = new byte[size];
                ByteBuffer packet = ByteBuffer.allocate(1500);
                new AkashicVoiceChatSoundFrameV3Packet(
                    1L,
                    new AkashicVoiceChatSoundFrameV2Packet(TALKER, true, false, 1, 2, 3, 4, i, opus)).write(packet);
                ByteBuffer out = repeater.repeat(TALKER, 1L, i, opus, packet, SECOND + i);
                check(out.position() <= WireProtocol.MAX_SESSION_ENCRYPTED_PLAINTEXT_BYTES, "datagram too large");
                if (size == 540 && i == 3) check(distances(flip(out)).equals(List.of(1)), "the nearest frame has priority");
            }
            repeater.forget(TALKER);
        }
    }

    private static void extraTrafficIsLimited() {
        FrameRepeater repeater = new FrameRepeater();
        long extra = 0;
        for (int tick = 0; tick < 500; tick++) {
            long now = SECOND + tick * FRAME;
            repeater.request(2, now);
            for (int talker = 0; talker < 60; talker++) {
                ByteBuffer packet = mic(tick);
                ByteBuffer out = repeater.repeat(new UUID(1L, talker), 0L, tick, opus(tick), packet, now);
                extra += out.position() - packet.position();
            }
        }
        check(extra > 9 * 64 * 1024 && extra < 11 * 66 * 1024, "extra bytes in ten seconds: " + extra);
    }

    private static void malformedPacketsAreRefused() {
        byte type = AkashicVoiceChatWirePacketType.MIC_FRAME;
        byte[] good = { 1, 1, 0, 1, 9, type };
        check(RepeatedFramesPacket.read(ByteBuffer.wrap(good)) != null, "valid packet refused");
        byte[][] bad = { {}, { 0, type }, { 3, 1, 0, 1, 9, type }, { 1, 0, 0, 1, 9, type }, { 1, 3, 0, 1, 9, type },
            { 1, 1, 0, 0, type }, { 1, 1, 0, 9, 9, type }, { 1, 1, 0, 1, 9 }, { 1, 1, -1, -1, 9, type },
            { 2, 1, 0, 1, 9, 2, 0, 1, 9, type }, { 2, 1, 0, 1, 9, 1, 0, 1, 9, type }, { -1, type },
            { 1, 1, 0, 1, 9, AkashicVoiceChatWirePacketType.REPEATED_FRAMES },
            { 1, 1, 0, 1, 9, AkashicVoiceChatWirePacketType.DISCONNECT } };
        for (byte[] packet : bad) {
            check(RepeatedFramesPacket.read(ByteBuffer.wrap(packet)) == null, "accepted " + Arrays.toString(packet));
        }
        check(RepeatRequestPacket.read(ByteBuffer.wrap(new byte[] { 2 })) == 2, "valid request refused");
        for (byte[] request : new byte[][] { {}, { 0 }, { 3 }, { -1 }, { 1, 1 } }) {
            check(RepeatRequestPacket.read(ByteBuffer.wrap(request)) == 0, "bad request accepted");
        }
        Random random = new Random(99L);
        for (int i = 0; i < 200_000; i++) {
            byte[] noise = new byte[random.nextInt(40)];
            random.nextBytes(noise);
            if (noise.length > 1 && random.nextBoolean()) noise[0] = (byte) (1 + random.nextInt(2));
            RepeatedFramesPacket.read(ByteBuffer.wrap(noise));
        }
    }

    private static void lossDecides() {
        LossMonitor monitor = new LossMonitor();
        long sent = 0, received = 0;
        for (int i = 0; i < 20; i++) check(monitor.update(sent += 60, received += 60) == 0, "clean link");
        check(monitor.update(sent += 60, received += 59) == 0, "one lost packet is no reason");
        monitor.update(sent += 60, received += 57);
        check(monitor.update(sent += 60, received += 57) == 1, "repeated loss needs one frame");
        check(monitor.update(sent += 10, received) == 1, "ten packets say nothing yet");
        received += 10;
        for (int i = 0; i < 6; i++) monitor.update(sent += 60, received += 50);
        check(monitor.frames() == 2, "heavy loss needs two frames");
        check(monitor.update(sent += 60, received += 65) >= 1, "late packets broke the count");
        int seconds = 0;
        while (monitor.update(sent += 60, received += 60) > 0) seconds++;
        check(seconds > 10 && seconds < 60, "gave up after " + seconds);

        ReplayWindow window = new ReplayWindow();
        for (long counter : new long[] { 0, 2, 1, 1, 5 }) window.accept(counter);
        check(window.highestAccepted() == 5, "window");
    }

    private static void framesPassOnce() {
        SequenceWindow window = new SequenceWindow();
        check(window.accept(5) && window.accept(6) && !window.accept(5), "repeated frame passed twice");
        check(window.accept(9) && window.accept(8) && window.accept(7) && !window.accept(8), "gap");
        check(window.accept(200) && !window.accept(200) && window.accept(140), "jump");
        check(window.accept(0) && window.accept(1) && !window.accept(0), "restart");
        check(window.accept(Integer.MAX_VALUE) && window.accept(Integer.MIN_VALUE), "wrap");
        check(!window.accept(Integer.MAX_VALUE), "frame before the wrap passed twice");
    }

    private static ByteBuffer send(FrameRepeater repeater, long epoch, int sequence, long now) {
        return flip(repeater.repeat(TALKER, epoch, sequence, opus(sequence), mic(sequence), now));
    }

    /** Readable copy, past the type byte when the packet carries repeated frames. */
    private static ByteBuffer flip(ByteBuffer written) {
        ByteBuffer copy = ByteBuffer.wrap(Arrays.copyOf(written.array(), written.position()));
        if (copy.get(0) == AkashicVoiceChatWirePacketType.REPEATED_FRAMES) copy.get();
        return copy;
    }

    private static boolean isPlain(ByteBuffer packet) {
        return packet.position() == 0;
    }

    private static List<Integer> distances(ByteBuffer packet) {
        return RepeatedFramesPacket.read(packet)
            .stream()
            .map(RepeatedFrame::distance)
            .toList();
    }

    private static byte[] opus(int sequence) {
        byte[] opus = new byte[100];
        Arrays.fill(opus, (byte) sequence);
        return opus;
    }

    private static ByteBuffer mic(int sequence) {
        ByteBuffer packet = ByteBuffer.allocate(1500);
        AkashicVoiceChatMicFramePacket.write(packet, sequence, opus(sequence), 100);
        return packet;
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
