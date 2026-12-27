package dev.akashic.voicechat.server;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.common.AkashicVoiceChatAuthAckPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSessionHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.UdpSockets;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.WireProtocol;
import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.recovery.LinkRecovery;
import dev.akashic.voicechat.common.recovery.RepeatRequestPacket;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;
import dev.akashic.voicechat.common.recovery.RepeatedFramesPacket;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.server.groups.GroupRegistry;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import dev.akashic.voicechat.server.moderation.VoiceMutes;

public final class VoiceServer {

    private static final int MAX_DATAGRAM_BYTES = 1500;
    private static final int MAX_PENDING_HANDSHAKES = 1024;
    private static final long IDLE_TIMEOUT_MILLIS = 10_000L;
    private static final long IDLE_SWEEP_INTERVAL_MILLIS = 2_000L;

    private final int port;
    private final SecureRandom random = new SecureRandom();
    private final HandshakeRateLimiter handshakeRateLimiter = new HandshakeRateLimiter();
    private final Object pendingLock = new Object();
    private final Map<UUID, VoiceConnection> connections = new ConcurrentHashMap<>();
    private final Map<SocketAddress, UUID> connectionsByAddress = new ConcurrentHashMap<>();
    private final Map<SocketAddress, PendingHandshake> pendingHandshakes = new HashMap<>();
    private final VoiceServerTelemetry telemetry = new VoiceServerTelemetry();

    private final DatagramPacket outboundPacket = new DatagramPacket(new byte[0], 0);
    private final ByteBuffer handshakeSendBuffer = ByteBuffer.allocate(128);
    private final ByteBuffer plainReceiveBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer spatialInnerBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer rangedInnerBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer nonSpatialInnerBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer controlInnerBuffer = ByteBuffer.allocate(64);
    private final ByteBuffer encryptedSendBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);

    private DatagramSocket socket;
    private Thread receiveThread;
    private Thread sweeperThread;
    private volatile boolean running;

    public VoiceServer(int port) {
        this.port = port;
    }

    public synchronized void start() throws SocketException {
        if (running) return;
        socket = new DatagramSocket(port);
        UdpSockets.enlargeBuffers(socket, UdpSockets.SERVER_BUFFER_BYTES);
        running = true;

        receiveThread = new Thread(this::receiveLoop, "AkashicVoiceChat-Voice-Recv");
        receiveThread.setDaemon(true);
        receiveThread.start();

        sweeperThread = new Thread(this::sweepLoop, "AkashicVoiceChat-Voice-Sweeper");
        sweeperThread.setDaemon(true);
        sweeperThread.start();

        AkashicVoiceChat.LOG.info("Secure voice server bound to UDP port {}", port);
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        if (socket != null) socket.close();
        if (receiveThread != null) receiveThread.interrupt();
        if (sweeperThread != null) sweeperThread.interrupt();
        for (VoiceConnection connection : connections.values()) {
            try {
                closeConnection(connection, false);
            } catch (RuntimeException ignored) {
                // best-effort shutdown
            }
        }
        connections.clear();
        connectionsByAddress.clear();
        synchronized (pendingLock) {
            for (PendingHandshake pending : pendingHandshakes.values()) {
                pending.close();
            }
            pendingHandshakes.clear();
        }
        AkashicVoiceChat.LOG.info("Secure voice server stopped");
    }

    public int connectionCount() {
        return connections.size();
    }

    public VoiceServerMetricsSnapshot metricsSnapshot() {
        int pending;
        synchronized (pendingLock) {
            pending = pendingHandshakes.size();
        }
        DatagramSocket current = socket;
        int boundPort = current != null && !current.isClosed() && current.getLocalPort() >= 0 ? current.getLocalPort()
            : port;
        return telemetry.snapshot(running, boundPort, connections.size(), pending);
    }

    public void disconnectPlayer(UUID playerId) {
        VoiceConnection connection = connections.remove(playerId);
        if (connection != null) {
            connectionsByAddress.remove(connection.remoteAddress, playerId);
            closeConnection(connection, false);
        }
        synchronized (pendingLock) {
            java.util.Iterator<Map.Entry<SocketAddress, PendingHandshake>> it = pendingHandshakes.entrySet()
                .iterator();
            while (it.hasNext()) {
                Map.Entry<SocketAddress, PendingHandshake> entry = it.next();
                if (!entry.getValue().playerId.equals(playerId)) continue;
                entry.getValue()
                    .close();
                it.remove();
            }
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_DATAGRAM_BYTES];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (running) {
            try {
                socket.receive(packet);
                telemetry.received(packet.getLength());
                handleDatagram(packet);
            } catch (IOException e) {
                if (!running || socket.isClosed()) return;
                AkashicVoiceChat.LOG.warn("Voice socket error", e);
                UdpSockets.pauseAfterFailure();
            } catch (Throwable t) {
                if (running) AkashicVoiceChat.LOG.warn("Voice packet handling failed", t);
            }
        }
    }

    private void sweepLoop() {
        while (running) {
            try {
                Thread.sleep(IDLE_SWEEP_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
            for (Map.Entry<UUID, VoiceConnection> entry : connections.entrySet()) {
                UUID playerId = entry.getKey();
                VoiceConnection connection = entry.getValue();
                if (!connection.isIdle(IDLE_TIMEOUT_MILLIS)) continue;
                if (!connections.remove(playerId, connection)) continue;
                connectionsByAddress.remove(connection.remoteAddress, playerId);
                closeConnection(connection, true);
                AkashicVoiceChat.LOG.info("Voice connection for {} timed out", playerId);
            }
            sweepPendingHandshakes(System.currentTimeMillis());
        }
    }

    private void sweepPendingHandshakes(long nowMillis) {
        synchronized (pendingLock) {
            java.util.Iterator<Map.Entry<SocketAddress, PendingHandshake>> it = pendingHandshakes.entrySet()
                .iterator();
            while (it.hasNext()) {
                Map.Entry<SocketAddress, PendingHandshake> entry = it.next();
                if (!entry.getValue()
                    .isExpired(nowMillis)) continue;
                entry.getValue()
                    .close();
                it.remove();
            }
        }
    }

    private void handleDatagram(DatagramPacket packet) {
        if (!WireProtocol.isNormalDatagramLength(packet.getLength())) return;
        ByteBuffer datagram = ByteBuffer.wrap(packet.getData(), packet.getOffset(), packet.getLength());
        byte outerType = WireProtocol.peekHeader(datagram);
        SocketAddress remote = packet.getSocketAddress();

        if (outerType == WireProtocol.OUTER_SESSION_HELLO) {
            if (datagram.remaining() != AkashicVoiceChatSessionHandshakePackets.HELLO_BYTES) {
                telemetry.handshakeRejected();
                return;
            }
            if (!handshakeRateLimiter.allow(remote)) {
                telemetry.helloRateLimited();
                return;
            }
            AkashicVoiceChatSessionHandshakePackets.Hello hello = AkashicVoiceChatSessionHandshakePackets
                .readHello(datagram);
            if (hello != null) handleSessionHello(hello, remote);
            else telemetry.handshakeRejected();
            return;
        }
        if (outerType == WireProtocol.OUTER_HELLO) {
            if (datagram.remaining() != AkashicVoiceChatHandshakePackets.HELLO_BYTES) {
                telemetry.handshakeRejected();
                return;
            }
            if (!handshakeRateLimiter.allow(remote)) {
                telemetry.helloRateLimited();
                return;
            }
            AkashicVoiceChatHandshakePackets.Hello hello = AkashicVoiceChatHandshakePackets.readHello(datagram);
            if (hello != null) handleHello(hello, remote);
            else telemetry.handshakeRejected();
            return;
        }
        if (outerType == WireProtocol.OUTER_SESSION_AUTH_RESPONSE) {
            AkashicVoiceChatSessionHandshakePackets.AuthResponse response = AkashicVoiceChatSessionHandshakePackets
                .readAuthResponse(datagram);
            if (response != null) handleSessionAuthResponse(response, remote);
            else telemetry.handshakeRejected();
            return;
        }
        if (outerType == WireProtocol.OUTER_AUTH_RESPONSE) {
            AkashicVoiceChatHandshakePackets.AuthResponse response = AkashicVoiceChatHandshakePackets
                .readAuthResponse(datagram);
            if (response != null) handleAuthResponse(response, remote);
            else telemetry.handshakeRejected();
            return;
        }
        if (outerType != WireProtocol.OUTER_ENCRYPTED && outerType != WireProtocol.OUTER_SESSION_ENCRYPTED) return;

        UUID playerId = connectionsByAddress.get(remote);
        if (playerId == null) {
            telemetry.encryptedRejected();
            return;
        }
        VoiceConnection connection = connections.get(playerId);
        if (connection == null || !remote.equals(connection.remoteAddress)) {
            telemetry.encryptedRejected();
            return;
        }
        if (!connection.allowInboundDatagram(packet.getLength())) {
            telemetry.mediaRateLimited();
            return;
        }
        boolean opened;
        try {
            opened = connection.crypto.open(datagram, plainReceiveBuffer);
        } catch (IllegalStateException ignored) {
            telemetry.encryptedRejected();
            return;
        }
        if (!opened) {
            telemetry.encryptedRejected();
            return;
        }
        connection.touch();
        handleInner(plainReceiveBuffer, connection);
    }

    private void handleInner(ByteBuffer buf, VoiceConnection connection) {
        if (!buf.hasRemaining()) return;
        byte type = buf.get();
        switch (type) {
            case AkashicVoiceChatWirePacketType.KEEPALIVE: {
                AkashicVoiceChatKeepAlivePacket keepAlive = AkashicVoiceChatKeepAlivePacket.read(buf);
                if (keepAlive != null) {
                    sendKeepAlive(connection, keepAlive.timestamp);
                    sendRepeatRequest(connection);
                }
                break;
            }
            case AkashicVoiceChatWirePacketType.MIC_FRAME: {
                AkashicVoiceChatMicFramePacket mic = AkashicVoiceChatMicFramePacket.read(buf);
                if (mic != null) receiveMicFrames(mic, List.of(), connection);
                break;
            }
            case AkashicVoiceChatWirePacketType.REPEATED_FRAMES: {
                if (connection.recovery() == null) break;
                List<RepeatedFrame> repeated = RepeatedFramesPacket.read(buf);
                if (repeated == null || buf.get() != AkashicVoiceChatWirePacketType.MIC_FRAME) break;
                AkashicVoiceChatMicFramePacket mic = AkashicVoiceChatMicFramePacket.read(buf);
                if (mic != null) receiveMicFrames(mic, repeated, connection);
                break;
            }
            case AkashicVoiceChatWirePacketType.REPEAT_REQUEST: {
                LinkRecovery recovery = connection.recovery();
                int frames = RepeatRequestPacket.read(buf);
                if (recovery != null && frames > 0) recovery.outgoing()
                    .request(frames, System.nanoTime());
                break;
            }
            case AkashicVoiceChatWirePacketType.CAPABILITIES: {
                int features = VoiceCapabilities.read(buf);
                if (features < 0) break;
                // This server has no stream epochs, so it never acknowledges those.
                connection.offeredCapabilities();
                if ((features & VoiceCapabilities.FRAME_RECOVERY) != 0 && AkashicVoiceChatConfig.lossRecovery()) {
                    connection.enableRecovery();
                    sendCapabilitiesAck(connection);
                }
                break;
            }
            case AkashicVoiceChatWirePacketType.DISCONNECT:
                if (!buf.hasRemaining()) handleDisconnect(connection);
                break;
            default:
                break;
        }
    }

    private void handleHello(AkashicVoiceChatHandshakePackets.Hello hello, SocketAddress remote) {
        byte[] masterSecret = SecretRegistry.get(hello.playerId);
        if (masterSecret == null) {
            telemetry.handshakeRejected();
            Arrays.fill(hello.clientNonce, (byte) 0);
            return;
        }
        try {
            long nowMillis = System.currentTimeMillis();
            sweepPendingHandshakes(nowMillis);
            synchronized (pendingLock) {
                PendingHandshake existing = pendingHandshakes.get(remote);
                if (existing != null && !existing.isExpired(nowMillis)
                    && existing.matches(hello.playerId, hello.clientNonce)) {
                    sendChallenge(existing);
                    return;
                }
                if (existing != null) {
                    pendingHandshakes.remove(remote);
                    existing.close();
                }
                if (pendingHandshakes.size() >= MAX_PENDING_HANDSHAKES) {
                    telemetry.handshakeRejected();
                    return;
                }

                PendingHandshake pending = PendingHandshake
                    .create(hello.playerId, remote, masterSecret, hello.clientNonce, random);
                pendingHandshakes.put(remote, pending);
                sendChallenge(pending);
            }
        } finally {
            Arrays.fill(masterSecret, (byte) 0);
            Arrays.fill(hello.clientNonce, (byte) 0);
        }
    }

    private void handleSessionHello(AkashicVoiceChatSessionHandshakePackets.Hello hello, SocketAddress remote) {
        try (SecretRegistry.Material material = SecretRegistry.getMaterial(hello.playerId)) {
            if (material == null || !material.sessionId()
                .equals(hello.sessionId)) {
                telemetry.handshakeRejected();
                return;
            }
            byte[] masterSecret = material.secretCopy();
            try {
                long nowMillis = System.currentTimeMillis();
                sweepPendingHandshakes(nowMillis);
                synchronized (pendingLock) {
                    PendingHandshake existing = pendingHandshakes.get(remote);
                    if (existing != null && !existing.isExpired(nowMillis)
                        && existing.matches(hello.playerId, hello.sessionId, hello.clientNonce)) {
                        sendChallenge(existing);
                        return;
                    }
                    if (existing != null) {
                        pendingHandshakes.remove(remote);
                        existing.close();
                    }
                    if (pendingHandshakes.size() >= MAX_PENDING_HANDSHAKES) {
                        telemetry.handshakeRejected();
                        return;
                    }
                    PendingHandshake pending = PendingHandshake
                        .create(hello.playerId, hello.sessionId, remote, masterSecret, hello.clientNonce, random);
                    pendingHandshakes.put(remote, pending);
                    sendChallenge(pending);
                }
            } finally {
                Arrays.fill(masterSecret, (byte) 0);
            }
        } finally {
            Arrays.fill(hello.clientNonce, (byte) 0);
        }
    }

    private void sendChallenge(PendingHandshake pending) {
        handshakeSendBuffer.clear();
        if (pending.sessionId != null) {
            AkashicVoiceChatSessionHandshakePackets
                .writeChallenge(handshakeSendBuffer, pending.sessionId, pending.serverNonce, pending.serverProof);
        } else {
            AkashicVoiceChatHandshakePackets
                .writeChallenge(handshakeSendBuffer, pending.serverNonce, pending.serverProof);
        }
        sendRaw(handshakeSendBuffer, pending.remoteAddress);
    }

    private void handleAuthResponse(AkashicVoiceChatHandshakePackets.AuthResponse response, SocketAddress remote) {
        try {
            synchronized (pendingLock) {
                PendingHandshake pending = pendingHandshakes.get(remote);
                if (pending == null) {
                    telemetry.handshakeRejected();
                    return;
                }
                if (pending.sessionId != null) {
                    telemetry.handshakeRejected();
                    return;
                }
                if (pending.isExpired(System.currentTimeMillis())) {
                    pendingHandshakes.remove(remote);
                    pending.close();
                    telemetry.handshakeRejected();
                    return;
                }
                if (!pending.verifyClientProof(response.clientProof)) {
                    telemetry.handshakeRejected();
                    return;
                }
                if (pending.isActivated()) {
                    UUID playerId = connectionsByAddress.get(remote);
                    VoiceConnection connection = playerId != null ? connections.get(playerId) : null;
                    if (connection != null && pending.playerId.equals(connection.playerId)) {
                        sendAuthAck(connection);
                    }
                    return;
                }

                SessionCrypto sessionCrypto = pending.activate();
                if (sessionCrypto == null) return;
                VoiceConnection connection = new VoiceConnection(pending.playerId, remote, sessionCrypto);
                installConnection(connection);
                telemetry.sessionOpened();
                sendAuthAck(connection);
                AkashicVoiceChat.LOG
                    .info("Secure voice auth ok for {}; active connections: {}", pending.playerId, connections.size());
            }
        } finally {
            Arrays.fill(response.clientProof, (byte) 0);
        }
    }

    private void handleSessionAuthResponse(AkashicVoiceChatSessionHandshakePackets.AuthResponse response,
        SocketAddress remote) {
        try {
            synchronized (pendingLock) {
                PendingHandshake pending = pendingHandshakes.get(remote);
                if (pending == null || pending.sessionId == null || !pending.sessionId.equals(response.sessionId)) {
                    telemetry.handshakeRejected();
                    return;
                }
                if (pending.isExpired(System.currentTimeMillis())) {
                    pendingHandshakes.remove(remote);
                    pending.close();
                    telemetry.handshakeRejected();
                    return;
                }
                if (!pending.verifyClientProof(response.clientProof)) {
                    telemetry.handshakeRejected();
                    return;
                }
                if (pending.isActivated()) {
                    UUID playerId = connectionsByAddress.get(remote);
                    VoiceConnection connection = playerId != null ? connections.get(playerId) : null;
                    if (connection != null && pending.playerId.equals(connection.playerId)) sendAuthAck(connection);
                    return;
                }
                SessionCrypto sessionCrypto = pending.activate();
                if (sessionCrypto == null) return;
                VoiceConnection connection = new VoiceConnection(pending.playerId, remote, sessionCrypto);
                installConnection(connection);
                telemetry.sessionOpened();
                sendAuthAck(connection);
                AkashicVoiceChat.LOG
                    .info("Secure voice auth ok for {}; active connections: {}", pending.playerId, connections.size());
            }
        } finally {
            Arrays.fill(response.clientProof, (byte) 0);
        }
    }

    private void installConnection(VoiceConnection connection) {
        UUID displacedId = connectionsByAddress.get(connection.remoteAddress);
        if (displacedId != null && !displacedId.equals(connection.playerId)) {
            connectionsByAddress.remove(connection.remoteAddress, displacedId);
            VoiceConnection displaced = connections.remove(displacedId);
            if (displaced != null) closeConnection(displaced, false);
        }

        VoiceConnection previous = connections.put(connection.playerId, connection);
        if (previous != null && previous != connection) {
            connectionsByAddress.remove(previous.remoteAddress, connection.playerId);
            closeConnection(previous, false);
        }
        connectionsByAddress.put(connection.remoteAddress, connection.playerId);
        sendStreamReset(connection.playerId);
    }

    /**
     * Runs on the receive thread, as every send does. A player who comes back counts frames from zero again, and
     * whoever heard the old session would take the new frames for very late ones.
     */
    private void sendStreamReset(UUID speakerId) {
        controlInnerBuffer.clear();
        new AkashicVoiceChatSoundResetPacket(speakerId).write(controlInnerBuffer);
        for (VoiceConnection listener : connections.values()) {
            if (listener.playerId.equals(speakerId)) continue;
            LinkRecovery recovery = listener.recovery();
            if (recovery != null) recovery.outgoing()
                .forget(speakerId);
            sendEncrypted(listener, controlInnerBuffer);
        }
    }

    /** Passes on the frames that this packet brings and that have not come before, oldest first. */
    private void receiveMicFrames(AkashicVoiceChatMicFramePacket mic, List<RepeatedFrame> repeated,
        VoiceConnection connection) {
        LinkRecovery recovery = connection.recovery();
        for (RepeatedFrame frame : repeated) {
            AkashicVoiceChatMicFramePacket earlier = mic.repeated(frame);
            // A recovered frame counts like a packet of its own, so repeating is no way around the limit.
            if (recovery.micFrames()
                .accept(earlier.sequence) && connection.allowInboundDatagram(earlier.opusLength)) {
                telemetry.micAccepted(earlier.opusLength);
                handleMicFrame(earlier, connection);
            }
        }
        if (recovery != null && !recovery.micFrames()
            .accept(mic.sequence)) return;
        telemetry.micAccepted(mic.opusLength);
        handleMicFrame(mic, connection);
    }

    private void handleMicFrame(AkashicVoiceChatMicFramePacket pkt, VoiceConnection senderConnection) {
        UUID senderId = senderConnection.playerId;
        if (VoiceMutes.isSilenced(senderId)) return;
        PlayerStateRegistry.PlayerState senderState = PlayerStateRegistry.get(senderId);
        if (senderState == null) return;
        float sx = (float) senderState.x;
        float mouthY = (float) senderState.mouthY;
        float sz = (float) senderState.z;
        int senderDim = senderState.dimension;

        int radius = AkashicVoiceChatConfig.voiceRadius();
        long radiusSq = (long) radius * radius;

        AkashicVoiceChatSoundFramePacket spatialOut = new AkashicVoiceChatSoundFramePacket(
            senderId,
            true,
            sx,
            mouthY,
            sz,
            pkt.sequence,
            pkt.opusData,
            pkt.opusOffset,
            pkt.opusLength);
        AkashicVoiceChatSoundFramePacket nonSpatialOut = new AkashicVoiceChatSoundFramePacket(
            senderId,
            false,
            sx,
            mouthY,
            sz,
            pkt.sequence,
            pkt.opusData,
            pkt.opusOffset,
            pkt.opusLength);
        AkashicVoiceChatSoundFrameV2Packet rangedOut = new AkashicVoiceChatSoundFrameV2Packet(
            senderId,
            true,
            false,
            sx,
            mouthY,
            sz,
            radius,
            pkt.sequence,
            pkt.opusData,
            pkt.opusOffset,
            pkt.opusLength);
        VoiceSender voice = new VoiceSender(pkt, senderId);
        boolean spatialReady = false;
        boolean rangedReady = false;
        boolean nonSpatialReady = false;

        boolean selfEcho = AkashicVoiceChatConfig.debugSelfEcho();
        GroupRegistry groups = GroupRegistryHolder.get();
        for (Map.Entry<UUID, VoiceConnection> entry : connections.entrySet()) {
            UUID receiverId = entry.getKey();
            VoiceConnection receiverConnection = entry.getValue();
            if (receiverId.equals(senderId) && !selfEcho) continue;

            if (receiverId.equals(senderId)) {
                if (!nonSpatialReady) {
                    serialize(nonSpatialOut, nonSpatialInnerBuffer);
                    nonSpatialReady = true;
                }
                if (voice.send(receiverConnection, nonSpatialInnerBuffer)) telemetry.selfEchoDelivery();
                continue;
            }

            if (groups != null && groups.haveCommonGroup(senderId, receiverId)) {
                if (!nonSpatialReady) {
                    serialize(nonSpatialOut, nonSpatialInnerBuffer);
                    nonSpatialReady = true;
                }
                if (voice.send(receiverConnection, nonSpatialInnerBuffer)) telemetry.groupDelivery();
                continue;
            }

            PlayerStateRegistry.PlayerState recv = PlayerStateRegistry.get(receiverId);
            if (recv == null || recv.dimension != senderDim) continue;
            double dx = recv.x - senderState.x;
            double dy = recv.y - senderState.y;
            double dz = recv.z - senderState.z;
            if (dx * dx + dy * dy + dz * dz > radiusSq) continue;

            if (receiverConnection.acceptsRange()) {
                if (!rangedReady) {
                    rangedInnerBuffer.clear();
                    rangedOut.write(rangedInnerBuffer);
                    rangedReady = true;
                }
                if (voice.send(receiverConnection, rangedInnerBuffer)) telemetry.spatialDelivery();
                continue;
            }
            if (!spatialReady) {
                serialize(spatialOut, spatialInnerBuffer);
                spatialReady = true;
            }
            if (voice.send(receiverConnection, spatialInnerBuffer)) telemetry.spatialDelivery();
        }
    }

    private void closeConnection(VoiceConnection connection, boolean timedOut) {
        if (connection == null) return;
        connection.close();
        telemetry.sessionClosed();
        if (timedOut) telemetry.sessionTimedOut();
    }

    private void handleDisconnect(VoiceConnection connection) {
        if (!connections.remove(connection.playerId, connection)) return;
        connectionsByAddress.remove(connection.remoteAddress, connection.playerId);
        closeConnection(connection, false);
        AkashicVoiceChat.LOG.info("Voice client {} disconnected", connection.playerId);
    }

    private void sendAuthAck(VoiceConnection connection) {
        controlInnerBuffer.clear();
        new AkashicVoiceChatAuthAckPacket(AkashicVoiceChatAuthAckPacket.STATUS_OK).write(controlInnerBuffer);
        sendEncrypted(connection, controlInnerBuffer);
    }

    private void sendCapabilitiesAck(VoiceConnection connection) {
        controlInnerBuffer.clear();
        VoiceCapabilities.write(controlInnerBuffer, true, VoiceCapabilities.FRAME_RECOVERY);
        sendEncrypted(connection, controlInnerBuffer);
    }

    private void sendRepeatRequest(VoiceConnection connection) {
        LinkRecovery recovery = connection.recovery();
        int frames = recovery != null ? recovery.framesToRequest() : 0;
        if (frames == 0) return;
        controlInnerBuffer.clear();
        RepeatRequestPacket.write(controlInnerBuffer, frames);
        sendEncrypted(connection, controlInnerBuffer);
    }

    private void sendKeepAlive(VoiceConnection connection, long timestamp) {
        controlInnerBuffer.clear();
        new AkashicVoiceChatKeepAlivePacket(timestamp).write(controlInnerBuffer);
        sendEncrypted(connection, controlInnerBuffer);
    }

    private static void serialize(AkashicVoiceChatSoundFramePacket packet, ByteBuffer target) {
        target.clear();
        packet.write(target);
    }

    /**
     * Sends one microphone frame to its listeners, and repeats earlier ones to those whose connection loses packets.
     */
    private final class VoiceSender {

        private final AkashicVoiceChatMicFramePacket mic;
        private final UUID senderId;
        private final long nowNanos = System.nanoTime();
        /** Copied once, and only when somebody needs it: the packet lives in the receive buffer. */
        private byte[] payload;

        VoiceSender(AkashicVoiceChatMicFramePacket mic, UUID senderId) {
            this.mic = mic;
            this.senderId = senderId;
        }

        boolean send(VoiceConnection listener, ByteBuffer packet) {
            LinkRecovery recovery = listener.recovery();
            if (recovery == null || recovery.outgoing()
                .frames(nowNanos) == 0) return sendEncrypted(listener, packet);
            if (payload == null) {
                payload = Arrays.copyOfRange(mic.opusData, mic.opusOffset, mic.opusOffset + mic.opusLength);
            }
            return sendEncrypted(
                listener,
                recovery.outgoing()
                    .repeat(senderId, 0L, mic.sequence, payload, packet, nowNanos));
        }
    }

    private boolean sendEncrypted(VoiceConnection connection, ByteBuffer plaintext) {
        try {
            if (!connection.crypto.seal(plaintext, encryptedSendBuffer)) return false;
            return sendRaw(encryptedSendBuffer, connection.remoteAddress);
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    private boolean sendRaw(ByteBuffer buf, SocketAddress remote) {
        DatagramSocket currentSocket = socket;
        int length = buf.position();
        if (currentSocket == null || currentSocket.isClosed() || !WireProtocol.isNormalDatagramLength(length))
            return false;
        try {
            outboundPacket.setData(buf.array(), 0, length);
            outboundPacket.setSocketAddress(remote);
            currentSocket.send(outboundPacket);
            telemetry.sent(length);
            return true;
        } catch (IOException e) {
            if (running) AkashicVoiceChat.LOG.debug("UDP send to {} failed", remote, e);
            return false;
        }
    }
}
