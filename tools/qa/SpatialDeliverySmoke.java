package dev.akashic.voicechat.server;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatAuthAckPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.crypto.HandshakeProof;
import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.crypto.SessionKeys;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.server.moderation.VoiceMutes;

/** Where a direct server says a voice comes from, and how far it says it reaches. Real server, loopback UDP. */
public final class SpatialDeliverySmoke {

    private static final byte[] OPUS = { 10, 20, 30, 40 };
    private static final double FEET = 64.0;
    private static final double MOUTH = 65.62;

    public static void main(String[] args) throws Exception {
        int radius = AkashicVoiceChatConfig.voiceRadius();
        VoiceServer server = new VoiceServer(0);
        server.start();
        int port = server.metricsSnapshot()
            .udpPort();
        try (Client speaker = new Client(1, port, 0.0);
            Client current = new Client(2, port, radius - 1.0);
            Client old = new Client(3, port, 5.0);
            Client distant = new Client(4, port, radius + 1.0)) {
            current.offerCapabilities();
            distant.offerCapabilities();
            // The server reads datagrams in order, so the offers are known before this frame arrives.
            speaker.talk(7);

            ByteBuffer ranged = current.receiveVoice();
            check(ranged != null, "a client in range heard nothing");
            check(ranged.get() == AkashicVoiceChatWirePacketType.SOUND_FRAME_V2, "current client got no range");
            AkashicVoiceChatSoundFrameV2Packet frame = AkashicVoiceChatSoundFrameV2Packet.read(ranged);
            check(frame != null && frame.isSpatial() && !frame.isWhispering(), "ranged frame flags");
            check(frame.maxDistance == radius, "stated range differs from the delivery radius");
            check(frame.y == (float) MOUTH, "voice does not come from the mouth");
            check(frame.sequence == 7 && frame.opusLength == OPUS.length, "ranged frame payload");

            ByteBuffer plain = old.receiveVoice();
            check(plain != null, "an older client heard nothing");
            check(plain.get() == AkashicVoiceChatWirePacketType.SOUND_FRAME, "older client got a frame it did not ask for");
            AkashicVoiceChatSoundFramePacket oldFrame = AkashicVoiceChatSoundFramePacket.read(plain);
            check(oldFrame != null && oldFrame.isSpatial() && oldFrame.y == (float) MOUTH, "older client frame");

            check(distant.receiveVoice() == null, "voice crossed the delivery radius");

            VoiceMutes mutes = new VoiceMutes("test");
            VoiceMutes.use(mutes);
            check(mutes.set(speaker.id, true) && !mutes.set(speaker.id, true), "mute not counted once");
            speaker.talk(8);
            check(old.receiveVoice() == null, "a muted player was heard");
            check(mutes.set(speaker.id, false), "not unmuted");
            speaker.talk(9);
            check(old.receiveVoice() != null, "an unmuted player stayed silent");
        } finally {
            VoiceMutes.use(null);
            server.stop();
        }
        System.out.println("SPATIAL_DELIVERY_OK radius=" + radius);
    }

    /** A client on the wire: production handshake and encryption, frames written by hand. */
    static final class Client implements AutoCloseable {

        final UUID id;
        private final DatagramSocket socket = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        private final SessionCrypto crypto;

        Client(long number, int port, double x) throws Exception {
            id = new UUID(5150L, number);
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
            socket.setSoTimeout(5000);
            byte[] secret = SecretRegistry.getOrCreate(id);
            PlayerStateRegistry.update(id, 0, x, FEET, 0.0, MOUTH);

            byte[] nonce = new byte[SessionKeys.HANDSHAKE_NONCE_BYTES];
            nonce[0] = (byte) number;
            ByteBuffer out = ByteBuffer.allocate(256);
            AkashicVoiceChatHandshakePackets.writeHello(out, id, nonce);
            send(out);
            var challenge = AkashicVoiceChatHandshakePackets.readChallenge(datagram());
            check(challenge != null, "no challenge");
            SessionKeys keys = SessionKeys.derive(secret, nonce, challenge.serverNonce);
            out.clear();
            AkashicVoiceChatHandshakePackets
                .writeAuthResponse(out, HandshakeProof.computeClient(keys, id, nonce, challenge.serverNonce));
            crypto = SessionCrypto.forClient(keys);
            keys.close();
            send(out);
            ByteBuffer ack = receive();
            check(ack != null && ack.get() == AkashicVoiceChatWirePacketType.AUTH_ACK, "no authentication answer");
            check(AkashicVoiceChatAuthAckPacket.read(ack).status == AkashicVoiceChatAuthAckPacket.STATUS_OK, "refused");
            socket.setSoTimeout(1000);
        }

        void offerCapabilities() throws Exception {
            ByteBuffer plain = ByteBuffer.allocate(8);
            VoiceCapabilities.write(plain, false, VoiceCapabilities.SUPPORTED);
            seal(plain);
        }

        void talk(int sequence) throws Exception {
            ByteBuffer plain = ByteBuffer.allocate(128);
            AkashicVoiceChatMicFramePacket.write(plain, sequence, OPUS, OPUS.length);
            seal(plain);
        }

        /** The next packet other than the reset announcing a client who joined later and the answer to an offer. */
        ByteBuffer receiveVoice() throws Exception {
            ByteBuffer plain = receive();
            while (plain != null && (plain.get(plain.position()) == AkashicVoiceChatWirePacketType.SOUND_RESET
                || plain.get(plain.position()) == AkashicVoiceChatWirePacketType.CAPABILITIES_ACK)) plain = receive();
            return plain;
        }

        /** The next decrypted packet, or null when none arrives in time. */
        ByteBuffer receive() throws Exception {
            ByteBuffer wire;
            try {
                wire = datagram();
            } catch (SocketTimeoutException silence) {
                return null;
            }
            ByteBuffer plain = ByteBuffer.allocate(1500);
            check(crypto.open(wire, plain), "packet from the server does not decrypt");
            return plain;
        }

        void seal(ByteBuffer plain) throws Exception {
            ByteBuffer wire = ByteBuffer.allocate(1500);
            check(crypto.seal(plain, wire), "seal failed");
            send(wire);
        }

        /** Encrypts a packet that the network then loses. */
        void lose(ByteBuffer plain) {
            check(crypto.seal(plain, ByteBuffer.allocate(1500)), "seal failed");
        }

        private void send(ByteBuffer written) throws Exception {
            socket.send(new DatagramPacket(written.array(), written.position()));
        }

        private ByteBuffer datagram() throws Exception {
            DatagramPacket packet = new DatagramPacket(new byte[1500], 1500);
            socket.receive(packet);
            return ByteBuffer.wrap(packet.getData(), 0, packet.getLength());
        }

        @Override
        public void close() {
            crypto.close();
            socket.close();
            SecretRegistry.invalidate(id);
            PlayerStateRegistry.remove(id);
        }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
