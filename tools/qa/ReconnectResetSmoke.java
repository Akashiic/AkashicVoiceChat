package dev.akashic.voicechat.server;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.UUID;

import dev.akashic.voicechat.common.AkashicVoiceChatSessionHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.crypto.HandshakeProof;
import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.crypto.SessionKeys;

/** Whoever hears a player has to forget the old frame numbers when that player connects again. */
public final class ReconnectResetSmoke {
    public static void main(String[] args) throws Exception {
        VoiceServer server = new VoiceServer(0);
        UUID listenerId = new UUID(0x3300L, 1L), speakerId = new UUID(0x3300L, 2L);
        try (DatagramSocket listener = socket(); DatagramSocket speaker = socket(); DatagramSocket again = socket()) {
            server.start();
            int port = server.metricsSnapshot().udpPort();
            try (SessionCrypto hears = join(listener, port, listenerId);
                SessionCrypto first = join(speaker, port, speakerId)) {
                expectReset(listener, hears, speakerId);
                // The same session from a new address, as after a network change.
                try (SessionCrypto second = join(again, port, speakerId)) {
                    expectReset(listener, hears, speakerId);
                }
            }
        } finally {
            SecretRegistry.invalidate(listenerId);
            SecretRegistry.invalidate(speakerId);
            server.stop();
        }
        System.out.println("RECONNECT_RESET_OK");
    }

    private static DatagramSocket socket() throws Exception {
        DatagramSocket socket = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        socket.setSoTimeout(3_000);
        return socket;
    }

    private static SessionCrypto join(DatagramSocket socket, int port, UUID player) throws Exception {
        socket.connect(InetAddress.getLoopbackAddress(), port);
        byte[] secret = SecretRegistry.getOrCreate(player);
        UUID session = SecretRegistry.getOrCreateSessionId(player);
        byte[] nonce = new byte[SessionKeys.HANDSHAKE_NONCE_BYTES];
        nonce[0] = (byte) port;
        nonce[1] = (byte) socket.getLocalPort();
        ByteBuffer hello = ByteBuffer.allocate(AkashicVoiceChatSessionHandshakePackets.HELLO_BYTES);
        AkashicVoiceChatSessionHandshakePackets.writeHello(hello, session, player, nonce);
        send(socket, hello);
        var challenge = AkashicVoiceChatSessionHandshakePackets.readChallenge(receive(socket));
        try (SessionKeys keys = SessionKeys.derive(secret, nonce, challenge.serverNonce, session)) {
            byte[] proof = HandshakeProof.computeClient(keys, player, nonce, challenge.serverNonce);
            ByteBuffer response = ByteBuffer.allocate(AkashicVoiceChatSessionHandshakePackets.AUTH_RESPONSE_BYTES);
            AkashicVoiceChatSessionHandshakePackets.writeAuthResponse(response, session, proof);
            send(socket, response);
            SessionCrypto crypto = SessionCrypto.forClient(keys, session);
            check(open(crypto, receive(socket)).get() == AkashicVoiceChatWirePacketType.AUTH_ACK, "not accepted");
            return crypto;
        }
    }

    private static void expectReset(DatagramSocket socket, SessionCrypto crypto, UUID speaker) throws Exception {
        ByteBuffer plain = open(crypto, receive(socket));
        check(plain.get() == AkashicVoiceChatWirePacketType.SOUND_RESET, "expected a reset");
        AkashicVoiceChatSoundResetPacket reset = AkashicVoiceChatSoundResetPacket.read(plain);
        check(reset != null && speaker.equals(reset.senderId), "reset of the wrong player");
    }

    private static ByteBuffer open(SessionCrypto crypto, ByteBuffer wire) {
        ByteBuffer plain = ByteBuffer.allocate(1_500);
        check(crypto.open(wire, plain), "did not decrypt");
        return plain;
    }

    private static void send(DatagramSocket socket, ByteBuffer buffer) throws Exception {
        socket.send(new DatagramPacket(buffer.array(), buffer.position()));
    }

    private static ByteBuffer receive(DatagramSocket socket) throws Exception {
        DatagramPacket packet = new DatagramPacket(new byte[1_500], 1_500);
        socket.receive(packet);
        return ByteBuffer.wrap(packet.getData(), 0, packet.getLength());
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
