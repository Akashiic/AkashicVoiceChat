package dev.akashic.voicechat.server;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.recovery.FrameRepeater;
import dev.akashic.voicechat.common.recovery.RepeatRequestPacket;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;
import dev.akashic.voicechat.common.recovery.RepeatedFramesPacket;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.server.SpatialDeliverySmoke.Client;

/** Loss recovery on a direct server, together with clients that do not know it. Real server, loopback UDP. */
public final class LossRecoveryServerSmoke {

    public static void main(String[] args) throws Exception {
        VoiceServer server = new VoiceServer(0);
        server.start();
        int port = server.metricsSnapshot()
            .udpPort();
        try (Client speaker = new Client(11, port, 0.0);
            Client current = new Client(12, port, 5.0);
            Client old = new Client(13, port, 5.0);
            Client newcomer = new Client(14, port, 10_000.0)) {
            negotiation(speaker, current, old, newcomer);
            uplink(speaker, current, old);
            downlink(speaker, current, old, newcomer);
            measuredLoss(speaker, old);
            switchedOff(newcomer);
        } finally {
            server.stop();
        }
        System.out.println("LOSS_RECOVERY_SERVER_OK");
    }

    private static void negotiation(Client speaker, Client current, Client old, Client newcomer) throws Exception {
        for (Client client : List.of(speaker, current, newcomer)) {
            client.offerCapabilities();
            check(answer(client) == VoiceCapabilities.FRAME_RECOVERY, "recovery not acknowledged");
        }
        ByteBuffer offer = ByteBuffer.allocate(8);
        VoiceCapabilities.write(offer, false, VoiceCapabilities.STREAM_EPOCHS);
        old.seal(offer);
        check(answer(old) == -1, "a client that did not offer recovery got an answer");
    }

    private static void uplink(Client speaker, Client current, Client old) throws Exception {
        speaker.talk(1);
        // Frame 2 is lost and comes back inside the packet of frame 3. Then the network delivers it after all.
        speaker.seal(withRepeated(3, 2));
        speaker.talk(2);
        speaker.talk(4);
        for (int expected = 1; expected <= 4; expected++) {
            check(ranged(current.receiveVoice()).sequence == expected, "current listener misses frame " + expected);

            ByteBuffer packet = old.receiveVoice();
            check(packet != null && packet.get() == AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, "old client frame type");
            AkashicVoiceChatSoundFrameV2Packet frame = AkashicVoiceChatSoundFrameV2Packet.read(packet);
            check(frame != null && frame.sequence == expected, "old listener misses frame " + expected);
        }
    }

    private static void downlink(Client speaker, Client current, Client old, Client newcomer) throws Exception {
        for (Client client : List.of(current, newcomer)) {
            ByteBuffer request = ByteBuffer.allocate(8);
            RepeatRequestPacket.write(request, 2);
            client.seal(request);
        }
        speaker.talk(10);
        speaker.talk(11);
        ranged(current.receiveVoice());
        checkRepeats(current.receiveVoice(), 11, 1);
        // The newcomer walks into range now. What was said before was not meant for them.
        PlayerStateRegistry.update(newcomer.id, 0, 5.0, 64.0, 0.0, 65.62);
        speaker.talk(12);
        speaker.talk(13);
        checkRepeats(current.receiveVoice(), 12, 2, 1);
        checkRepeats(current.receiveVoice(), 13, 2, 1);
        check(ranged(newcomer.receiveVoice()).sequence == 12, "newcomer heard something from before");
        checkRepeats(newcomer.receiveVoice(), 13, 1);
        for (int expected = 10; expected <= 13; expected++) {
            ByteBuffer packet = old.receiveVoice();
            check(packet != null && packet.get() == AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, "old client got repeats");
        }
        PlayerStateRegistry.update(newcomer.id, 0, 10_000.0, 64.0, 0.0, 65.62);
    }

    private static void measuredLoss(Client speaker, Client old) throws Exception {
        keepAlive(speaker);
        check(type(speaker) == AkashicVoiceChatWirePacketType.KEEPALIVE, "no keepalive answer");
        check(speaker.receive() == null, "the server asked for repeats on a clean connection");
        for (int i = 0; i < 100; i++) {
            ByteBuffer packet = ByteBuffer.allocate(128);
            new AkashicVoiceChatKeepAlivePacket(i).write(packet);
            // Ten of a hundred packets never arrive.
            if (i % 10 == 0) speaker.lose(packet);
            else speaker.seal(packet);
        }
        boolean asked = false;
        ByteBuffer packet;
        while ((packet = speaker.receive()) != null) {
            if (packet.get() == AkashicVoiceChatWirePacketType.REPEAT_REQUEST) {
                int frames = RepeatRequestPacket.read(packet);
                check(frames >= 1, "bad request");
                asked = true;
            }
        }
        check(asked, "ten percent loss went unnoticed");
        while (old.receive() != null) {}
    }

    private static void switchedOff(Client client) throws Exception {
        Field setting = AkashicVoiceChatConfig.class.getDeclaredField("lossRecovery");
        setting.setAccessible(true);
        setting.setBoolean(null, false);
        try {
            client.offerCapabilities();
            check(answer(client) == -1, "lossRecovery=false still answers");
        } finally {
            setting.setBoolean(null, true);
        }
    }

    private static ByteBuffer withRepeated(int sequence, int earlier) {
        FrameRepeater repeater = new FrameRepeater();
        long now = System.nanoTime();
        UUID anyone = new UUID(0L, 1L);
        repeater.request(1, now);
        repeater.repeat(anyone, 0L, earlier, opus(earlier), mic(earlier), now);
        return repeater.repeat(anyone, 0L, sequence, opus(sequence), mic(sequence), now);
    }

    private static byte[] opus(int sequence) {
        return new byte[] { 10, 20, 30, (byte) sequence };
    }

    private static ByteBuffer mic(int sequence) {
        ByteBuffer packet = ByteBuffer.allocate(128);
        AkashicVoiceChatMicFramePacket.write(packet, sequence, opus(sequence), 4);
        return packet;
    }

    private static void keepAlive(Client client) throws Exception {
        ByteBuffer packet = ByteBuffer.allocate(16);
        new AkashicVoiceChatKeepAlivePacket(1L).write(packet);
        client.seal(packet);
    }

    /** The features the server acknowledges, or -1 when it does not answer. */
    private static int answer(Client client) throws Exception {
        ByteBuffer packet = client.receive();
        while (packet != null && packet.get(packet.position()) == AkashicVoiceChatWirePacketType.SOUND_RESET) {
            packet = client.receive();
        }
        if (packet == null) return -1;
        check(packet.get() == AkashicVoiceChatWirePacketType.CAPABILITIES_ACK, "unexpected answer");
        return VoiceCapabilities.read(packet);
    }

    private static byte type(Client client) throws Exception {
        ByteBuffer packet = client.receive();
        return packet != null ? packet.get() : 0;
    }

    private static AkashicVoiceChatSoundFrameV2Packet ranged(ByteBuffer packet) {
        check(packet != null, "no voice");
        check(packet.get() == AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, "expected a plain voice packet");
        AkashicVoiceChatSoundFrameV2Packet frame = AkashicVoiceChatSoundFrameV2Packet.read(packet);
        check(frame != null, "bad voice packet");
        return frame;
    }

    private static void checkRepeats(ByteBuffer packet, int sequence, int... distances) {
        check(packet != null && packet.get() == AkashicVoiceChatWirePacketType.REPEATED_FRAMES, "no repeats at " + sequence);
        List<RepeatedFrame> frames = RepeatedFramesPacket.read(packet);
        check(frames != null, "malformed repeats");
        int[] actual = frames.stream()
            .mapToInt(RepeatedFrame::distance)
            .toArray();
        check(Arrays.equals(actual, distances), "repeated " + Arrays.toString(actual) + " at " + sequence);
        check(ranged(packet).sequence == sequence, "wrong frame after the repeats");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
