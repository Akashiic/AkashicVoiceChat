package dev.akashic.voicechat.platform.velocity;

import dev.akashic.voicechat.common.AkashicVoiceChatAuthAckPacket;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetPacket;
import dev.akashic.voicechat.common.WireProtocol;
import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.recovery.LinkRecovery;
import dev.akashic.voicechat.common.recovery.RepeatRequestPacket;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

final class GatewayVoiceConnection implements AutoCloseable {
    private static final int MAX_DATAGRAM_BYTES = 1500;

    final UUID proxyPlayerId;
    final String playerName;
    final String backendName;
    final UUID voiceIdentity;
    final UUID sessionId;
    final UUID streamIncarnation = UUID.randomUUID();
    final SocketAddress remoteAddress;

    private final SessionCrypto crypto;
    private final GatewayMediaRateLimiter mediaRateLimiter = new GatewayMediaRateLimiter();
    private final ByteBuffer decryptBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer innerSendBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer encryptedSendBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final DatagramPacket outboundPacket = new DatagramPacket(new byte[0], 0);
    private volatile long lastSeenNanos = System.nanoTime();
    private volatile boolean closed;
    private int capabilities;
    private volatile LinkRecovery recovery;
    private final OutboundStreamEpochs streamEpochs = new OutboundStreamEpochs();

    GatewayVoiceConnection(UUID proxyPlayerId, String playerName, String backendName, UUID voiceIdentity,
                           SocketAddress remoteAddress, SessionCrypto crypto) {
        this(proxyPlayerId, playerName, backendName, voiceIdentity, null, remoteAddress, crypto);
    }

    GatewayVoiceConnection(UUID proxyPlayerId, String playerName, String backendName, UUID voiceIdentity,
                           UUID sessionId, SocketAddress remoteAddress, SessionCrypto crypto) {
        this.proxyPlayerId = proxyPlayerId;
        this.playerName = playerName;
        this.backendName = backendName;
        this.voiceIdentity = voiceIdentity;
        this.sessionId = sessionId;
        this.remoteAddress = remoteAddress;
        this.crypto = crypto;
        outboundPacket.setSocketAddress(remoteAddress);
    }

    boolean allowInboundDatagram(int bytes) {
        return !closed && mediaRateLimiter.allow(bytes);
    }

    synchronized ByteBuffer open(ByteBuffer datagram) {
        if (closed || datagram == null || !WireProtocol.isNormalDatagramLength(datagram.remaining())) return null;
        try {
            if (!crypto.open(datagram, decryptBuffer)) return null;
            lastSeenNanos = System.nanoTime();
            return decryptBuffer;
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    void touch() {
        lastSeenNanos = System.nanoTime();
    }

    boolean isIdle(long timeoutNanos) {
        return System.nanoTime() - lastSeenNanos >= timeoutNanos;
    }

    synchronized boolean offerCapabilities(DatagramSocket socket, int offered) {
        if (closed || offered < 0) return false;
        capabilities |= offered & VoiceCapabilities.SUPPORTED;
        if (recovery == null && (capabilities & VoiceCapabilities.FRAME_RECOVERY) != 0) recovery = new LinkRecovery(crypto);
        innerSendBuffer.clear();
        VoiceCapabilities.write(innerSendBuffer, true, capabilities);
        return sealAndSend(socket);
    }

    /** Null while the client has not offered loss recovery. */
    LinkRecovery recovery() {
        return recovery;
    }

    /** Asks the client to repeat microphone frames while its connection to the gateway loses packets. */
    synchronized void sendRepeatRequest(DatagramSocket socket) {
        if (closed || recovery == null) return;
        int frames = recovery.framesToRequest();
        if (frames == 0) return;
        innerSendBuffer.clear();
        RepeatRequestPacket.write(innerSendBuffer, frames);
        sealAndSend(socket);
    }

    synchronized boolean sendAuthAck(DatagramSocket socket) {
        if (closed) return false;
        innerSendBuffer.clear();
        new AkashicVoiceChatAuthAckPacket(AkashicVoiceChatAuthAckPacket.STATUS_OK).write(innerSendBuffer);
        return sealAndSend(socket);
    }

    synchronized boolean sendKeepAlive(DatagramSocket socket, long timestamp) {
        if (closed) return false;
        innerSendBuffer.clear();
        new AkashicVoiceChatKeepAlivePacket(timestamp).write(innerSendBuffer);
        return sealAndSend(socket);
    }

    synchronized boolean sendSound(DatagramSocket socket, AkashicVoiceChatSoundFramePacket packet, UUID source) {
        if (closed) return false;
        innerSendBuffer.clear();
        long epoch = 0L;
        if ((capabilities & VoiceCapabilities.STREAM_EPOCHS) != 0) {
            epoch = streamEpochs.frame(packet.senderId, source, true);
            if (epoch == 0L) return false;
            new AkashicVoiceChatSoundFrameV3Packet(epoch, new AkashicVoiceChatSoundFrameV2Packet(packet.senderId, packet.isSpatial(), false,
                packet.x, packet.y, packet.z, 0F, packet.sequence,
                packet.opusData, packet.opusOffset, packet.opusLength)).write(innerSendBuffer);
        } else {
            packet.write(innerSendBuffer);
        }
        return sendVoice(socket, packet.senderId, epoch, packet.sequence, packet.opusData, packet.opusOffset, packet.opusLength);
    }

    synchronized boolean sendSoundV2(DatagramSocket socket, AkashicVoiceChatSoundFrameV2Packet packet, UUID source) {
        if (closed) return false;
        innerSendBuffer.clear();
        long epoch = 0L;
        if ((capabilities & VoiceCapabilities.STREAM_EPOCHS) != 0) {
            epoch = streamEpochs.frame(packet.senderId, source, false);
            if (epoch == 0L) return false;
            new AkashicVoiceChatSoundFrameV3Packet(epoch, packet).write(innerSendBuffer);
        } else {
            packet.write(innerSendBuffer);
        }
        return sendVoice(socket, packet.senderId, epoch, packet.sequence, packet.opusData, packet.opusOffset, packet.opusLength);
    }

    synchronized boolean sendSoundReset(DatagramSocket socket, UUID senderId, UUID source) {
        if (closed) return false;
        innerSendBuffer.clear();
        if ((capabilities & VoiceCapabilities.STREAM_EPOCHS) != 0) {
            long epoch = streamEpochs.retire(senderId, source, false);
            if (epoch == 0L) return false;
            new AkashicVoiceChatSoundResetV3Packet(senderId, epoch).write(innerSendBuffer);
        } else {
            if (recovery != null) recovery.outgoing().forget(senderId);
            new AkashicVoiceChatSoundResetPacket(senderId).write(innerSendBuffer);
        }
        return sealAndSend(socket);
    }

    synchronized boolean sendHardReset(DatagramSocket socket, UUID senderId) {
        if (closed || senderId == null) return false;
        innerSendBuffer.clear();
        if ((capabilities & VoiceCapabilities.STREAM_EPOCHS) != 0) {
            long epoch = streamEpochs.retire(senderId);
            if (epoch == 0L) return false;
            new AkashicVoiceChatSoundResetV3Packet(senderId, epoch).write(innerSendBuffer);
        } else {
            if (recovery != null) recovery.outgoing().forget(senderId);
            new AkashicVoiceChatSoundResetPacket(senderId).write(innerSendBuffer);
        }
        return sealAndSend(socket);
    }

    private boolean sendVoice(DatagramSocket socket, UUID senderId, long epoch, int sequence,
                              byte[] opus, int offset, int length) {
        long now = System.nanoTime();
        if (recovery == null || recovery.outgoing().frames(now) == 0) return sealAndSend(socket);
        // Frames of the gateway are private copies already, so the usual case keeps the array as it is.
        byte[] payload = offset == 0 && length == opus.length ? opus : Arrays.copyOfRange(opus, offset, offset + length);
        return sealAndSend(socket, recovery.outgoing().repeat(senderId, epoch, sequence, payload, innerSendBuffer, now));
    }

    private boolean sealAndSend(DatagramSocket socket) {
        return sealAndSend(socket, innerSendBuffer);
    }

    private boolean sealAndSend(DatagramSocket socket, ByteBuffer plaintext) {
        if (socket == null || socket.isClosed()) return false;
        if (!crypto.seal(plaintext, encryptedSendBuffer)) return false;
        if (!WireProtocol.isNormalDatagramLength(encryptedSendBuffer.position())) return false;
        try {
            outboundPacket.setData(encryptedSendBuffer.array(), 0, encryptedSendBuffer.position());
            outboundPacket.setSocketAddress(remoteAddress);
            socket.send(outboundPacket);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        streamEpochs.clear();
        crypto.close();
        decryptBuffer.clear();
        innerSendBuffer.clear();
        encryptedSendBuffer.clear();
    }
}
