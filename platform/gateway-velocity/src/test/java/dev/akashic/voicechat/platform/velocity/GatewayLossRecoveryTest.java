package dev.akashic.voicechat.platform.velocity;

import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.recovery.FrameRepeater;
import dev.akashic.voicechat.common.recovery.RepeatRequestPacket;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;
import dev.akashic.voicechat.common.recovery.RepeatedFramesPacket;
import dev.akashic.voicechat.platform.velocity.GatewayGroupMediaSmoke.Fixture;
import dev.akashic.voicechat.platform.velocity.GatewayGroupMediaSmoke.Peer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loss recovery over the real gateway and encrypted UDP, together with clients that do not know it. */
final class GatewayLossRecoveryTest {

    @BeforeAll
    static void fixture() {
        GatewayGroupMediaIntegrationTest.fixture();
    }

    @Test
    void lostMicrophoneFrameReachesAnOldListenerOnceAndInOrder() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer talker = f.peer("A", "one"), old = f.peer("B", "two");
            f.join(talker, old);
            offer(talker, VoiceCapabilities.SUPPORTED);
            talker.mic(1);
            send(talker, micWithRepeated(talker, 3, 2));
            talker.mic(2);
            talker.mic(4);
            for (int expected = 1; expected <= 4; expected++) assertEquals(expected, old.group().sequence);
            old.silence();
            f.healthy();
        }
    }

    @Test
    void repeatsAreRefusedWithoutAnAgreement() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer talker = f.peer("A", "one"), listener = f.peer("B", "two");
            f.join(talker, listener);
            offer(talker, VoiceCapabilities.STREAM_EPOCHS);
            send(talker, micWithRepeated(talker, 3, 2));
            listener.silence();
            talker.mic(4);
            assertEquals(4, listener.group().sequence);
            f.healthy();
        }
    }

    @Test
    void listenerGetsRepeatsOnlyAfterAsking() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer talker = f.peer("A", "one"), listener = f.peer("B", "two");
            f.join(talker, listener);
            offer(listener, VoiceCapabilities.SUPPORTED);
            talker.mic(1);
            assertEquals(1, voice(listener.plain()).frame.sequence);
            ByteBuffer request = ByteBuffer.allocate(8);
            RepeatRequestPacket.write(request, 1);
            send(listener, request);
            // The keepalive answer shows that the gateway has read the request before it.
            keepAlive(listener, 1L);
            assertEquals(AkashicVoiceChatWirePacketType.KEEPALIVE, listener.plain().get());
            talker.mic(2);
            AkashicVoiceChatSoundFrameV3Packet first = voice(listener.plain());
            talker.mic(3);
            ByteBuffer packet = listener.plain();
            assertEquals(AkashicVoiceChatWirePacketType.REPEATED_FRAMES, packet.get());
            List<RepeatedFrame> repeated = RepeatedFramesPacket.read(packet);
            assertNotNull(repeated);
            assertEquals(1, repeated.size());
            assertEquals(1, repeated.get(0).distance());
            GatewayGroupMediaSmoke.sameOpus(repeated.get(0).data(), repeated.get(0).offset(), repeated.get(0).length());
            AkashicVoiceChatSoundFrameV3Packet second = voice(packet);
            assertEquals(3, second.frame.sequence);
            assertEquals(first.epoch, second.epoch);
            f.healthy();
        }
    }

    @Test
    void gatewayAsksForRepeatsWhenItMeasuresLoss() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer talker = f.peer("A", "one");
            offer(talker, VoiceCapabilities.SUPPORTED);
            for (int i = 0; i < 100; i++) {
                if (i % 10 == 0) lose(talker);
                else keepAlive(talker, i);
            }
            boolean asked = false;
            talker.socket.setSoTimeout(300);
            try {
                while (true) {
                    ByteBuffer packet = talker.plain();
                    if (packet.get() != AkashicVoiceChatWirePacketType.REPEAT_REQUEST) continue;
                    assertTrue(RepeatRequestPacket.read(packet) > 0);
                    asked = true;
                }
            } catch (SocketTimeoutException allRead) {
                assertTrue(asked, "ten percent loss went unnoticed");
            }
            f.healthy();
        }
    }

    private static void offer(Peer peer, int features) throws IOException {
        ByteBuffer packet = ByteBuffer.allocate(8);
        VoiceCapabilities.write(packet, false, features);
        send(peer, packet);
        ByteBuffer answer = peer.plain();
        assertEquals(AkashicVoiceChatWirePacketType.CAPABILITIES_ACK, answer.get());
        assertEquals(features, VoiceCapabilities.read(answer));
    }

    private static ByteBuffer micWithRepeated(Peer talker, int sequence, int earlier) {
        FrameRepeater repeater = new FrameRepeater();
        long now = System.nanoTime();
        repeater.request(1, now);
        repeater.repeat(talker.id, 0L, earlier, GatewayGroupMediaSmoke.opus, mic(earlier), now);
        return repeater.repeat(talker.id, 0L, sequence, GatewayGroupMediaSmoke.opus, mic(sequence), now);
    }

    private static ByteBuffer mic(int sequence) {
        ByteBuffer packet = ByteBuffer.allocate(1500);
        AkashicVoiceChatMicFramePacket.write(packet, sequence, GatewayGroupMediaSmoke.opus, GatewayGroupMediaSmoke.opus.length);
        return packet;
    }

    private static void keepAlive(Peer peer, long time) throws IOException {
        ByteBuffer packet = ByteBuffer.allocate(16);
        new AkashicVoiceChatKeepAlivePacket(time).write(packet);
        send(peer, packet);
    }

    /** Encrypts a packet that the network then loses. */
    private static void lose(Peer peer) {
        ByteBuffer packet = ByteBuffer.allocate(16);
        new AkashicVoiceChatKeepAlivePacket(0L).write(packet);
        assertTrue(peer.crypto.seal(packet, ByteBuffer.allocate(1500)));
    }

    private static void send(Peer peer, ByteBuffer plain) throws IOException {
        ByteBuffer wire = ByteBuffer.allocate(1500);
        assertTrue(peer.crypto.seal(plain, wire));
        peer.raw(GatewayGroupMediaSmoke.written(wire));
    }

    private static AkashicVoiceChatSoundFrameV3Packet voice(ByteBuffer packet) {
        assertEquals(AkashicVoiceChatWirePacketType.SOUND_FRAME_V3, packet.get());
        AkashicVoiceChatSoundFrameV3Packet voice = AkashicVoiceChatSoundFrameV3Packet.read(packet);
        assertNotNull(voice);
        return voice;
    }
}
