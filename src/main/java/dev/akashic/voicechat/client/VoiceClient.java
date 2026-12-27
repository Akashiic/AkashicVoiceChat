package dev.akashic.voicechat.client;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.PortUnreachableException;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDevice;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureException;
import dev.akashic.voicechat.client.jitter.DecoderStream;
import dev.akashic.voicechat.client.jitter.PlayoutStats;
import dev.akashic.voicechat.client.playback.AudioPlayback;
import dev.akashic.voicechat.client.talk.TalkCache;
import dev.akashic.voicechat.common.AkashicVoiceChatAuthAckPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatKeepAlivePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatMicFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSessionHandshakePackets;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFramePacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV2Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundFrameV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetPacket;
import dev.akashic.voicechat.common.AkashicVoiceChatSoundResetV3Packet;
import dev.akashic.voicechat.common.AkashicVoiceChatWirePacketType;
import dev.akashic.voicechat.common.StreamEpochTracker;
import dev.akashic.voicechat.common.UdpSockets;
import dev.akashic.voicechat.common.VoiceCapabilities;
import dev.akashic.voicechat.common.WireProtocol;
import dev.akashic.voicechat.common.codec.OpusCodecFactory;
import dev.akashic.voicechat.common.crypto.HandshakeProof;
import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.crypto.SessionKeys;
import dev.akashic.voicechat.common.recovery.LinkRecovery;
import dev.akashic.voicechat.common.recovery.RepeatRequestPacket;
import dev.akashic.voicechat.common.recovery.RepeatedFrame;
import dev.akashic.voicechat.common.recovery.RepeatedFramesPacket;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public final class VoiceClient {

    private enum HandshakeStage {
        HELLO,
        AUTH_RESPONSE,
        AUTHENTICATED
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_DATAGRAM_BYTES = 1500;
    private static final long HANDSHAKE_RETRY_NANOS = 1_000_000_000L;
    private static final long HANDSHAKE_TIMEOUT_NANOS = 12_000_000_000L;
    private static final long RECOVERY_HANDSHAKE_TIMEOUT_NANOS = 6_000_000_000L;
    private static final long KEEPALIVE_INTERVAL_NANOS = 1_000_000_000L;
    private static final long SERVER_TIMEOUT_NANOS = 8_000_000_000L;
    private static final long MAINTENANCE_SLEEP_MILLIS = 20L;
    /** Used while somebody is being heard, so frames reach the output on time. */
    private static final long PLAYOUT_SLEEP_MILLIS = 5L;
    private static final long MAINTENANCE_WARNING_NANOS = 10_000_000_000L;
    static final int MAX_DECODER_STREAMS = 256;
    private static final long STREAM_IDLE_NANOS = 30_000_000_000L;
    private static final long MIC_SUPERVISION_MILLIS = 50L;
    private static final long MIC_SUPERVISION_GAP_NANOS = 1_000_000_000L;
    private static final long MIC_DEVICE_CHECK_NANOS = 3_000_000_000L;
    private static final long MIC_IDLE_MILLIS = 2_000L;
    private static final long MIC_CHOICE_WAIT_NANOS = 30_000_000_000L;
    private static final long MIC_CHOICE_MAX_WAIT_NANOS = 300_000_000_000L;

    private final UUID playerId;
    private final UUID sessionId;
    private final byte[] masterSecret;
    private final InetAddress serverHost;
    private final int serverPort;
    private final Object sendLock = new Object();
    private final Object handshakeLock = new Object();
    private final ByteBuffer innerSendBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer encryptedSendBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final ByteBuffer handshakeSendBuffer = ByteBuffer.allocate(128);
    private final ByteBuffer decryptBuffer = ByteBuffer.allocate(MAX_DATAGRAM_BYTES);
    private final DatagramPacket outboundPacket = new DatagramPacket(new byte[0], 0);
    private final Map<UUID, DecoderStream> decoderStreams = new ConcurrentHashMap<>();
    private final AtomicLong receivedFrames = new AtomicLong();
    private final AtomicLong decoderStreamCapacityDrops = new AtomicLong();
    private final StreamEpochTracker remoteEpochs = new StreamEpochTracker();
    private final AtomicLong nextPlaybackEpoch = new AtomicLong();
    private SessionCrypto streamCrypto;
    private volatile SessionCrypto capabilityCrypto;
    private volatile boolean capabilitiesAcknowledged;
    /** Null until the server agrees to it for the current session. */
    private volatile LinkRecovery recovery;
    private int capabilityOffers;
    private long lastCapabilityOffer;
    // Guarded by sendLock. Capture restarts must not rewind a live remote stream.
    private int nextMicSequence;
    // Guarded by sendLock.
    private MicGate.TransmissionState repeatedAuthorization;
    /** Counters of talkers whose decoder stream is already gone. */
    private PlayoutStats retiredStats = PlayoutStats.NONE;

    private DatagramSocket socket;
    private SocketAddress serverAddress;
    private volatile MicCapture micCapture;
    private volatile MicCapture.FrameSink activeCaptureSink;
    private AudioPlayback playback;
    private Thread receiveThread;
    private Thread maintenanceThread;
    // Used only by the maintenance thread.
    private long lastMaintenanceWarningNanos = System.nanoTime() - MAINTENANCE_WARNING_NANOS;
    private Thread micThread;

    private volatile boolean running;
    private volatile boolean authenticated;
    private volatile boolean freshBootstrapRequired;
    private volatile boolean recoveryHandshake;
    private volatile boolean closed;
    private volatile HandshakeStage handshakeStage = HandshakeStage.HELLO;
    private volatile byte[] clientNonce;
    private volatile byte[] serverNonce;
    private volatile byte[] clientProof;
    private volatile SessionCrypto crypto;
    private volatile long stageSinceNanos;
    private volatile long lastHandshakeAttemptNanos;
    private volatile long lastKeepAliveNanos;
    private volatile long lastServerPacketNanos;
    private volatile boolean micFailureLogged;
    /** Waits for the game thread to tell the player, once per failure. */
    private volatile boolean microphoneBlocked;
    private final MicRetryPolicy micRetry = new MicRetryPolicy();
    // Guarded by this. A stop while a device is still opening must win over the late result.
    private int micGeneration;
    // Used only by the microphone thread.
    private String micDevices;
    private boolean micDevicesChanged;
    private long lastMicDeviceCheckNanos;
    private long lastMicChoiceNanos;
    private long micChoiceWaitNanos;

    public VoiceClient(UUID playerId, byte[] masterSecret, InetAddress serverHost, int serverPort) {
        this(playerId, masterSecret, serverHost, serverPort, null);
    }

    public VoiceClient(UUID playerId, byte[] masterSecret, InetAddress serverHost, int serverPort, UUID sessionId) {
        if (playerId == null || serverHost == null) throw new IllegalArgumentException("null voice client input");
        if (masterSecret == null || masterSecret.length != SessionKeys.MASTER_SECRET_BYTES) {
            throw new IllegalArgumentException("invalid master secret");
        }
        this.playerId = playerId;
        this.sessionId = sessionId;
        this.masterSecret = Arrays.copyOf(masterSecret, masterSecret.length);
        this.serverHost = serverHost;
        this.serverPort = serverPort;
    }

    public synchronized void start() throws IOException {
        if (running || closed) return;
        socket = new DatagramSocket();
        serverAddress = new java.net.InetSocketAddress(serverHost, serverPort);
        UdpSockets.enlargeBuffers(socket, UdpSockets.CLIENT_BUFFER_BYTES);
        socket.connect(serverAddress);
        outboundPacket.setSocketAddress(serverAddress);
        clientNonce = newNonce();
        handshakeStage = HandshakeStage.HELLO;
        stageSinceNanos = System.nanoTime();
        running = true;
        playback = AudioPlayback.start();

        receiveThread = new Thread(this::receiveLoop, "AkashicVoiceChat-Voice-Client-Recv");
        receiveThread.setDaemon(true);
        receiveThread.start();

        maintenanceThread = new Thread(this::maintenanceLoop, "AkashicVoiceChat-Voice-Client-Maintenance");
        maintenanceThread.setDaemon(true);
        maintenanceThread.start();

        // Opening a device can take long, so it never runs on a thread that moves voice or draws the game.
        micThread = new Thread(this::superviseMicrophone, "AkashicVoiceChat-Mic-Finder");
        micThread.setDaemon(true);
        micThread.start();

        sendHello();
        AkashicVoiceChat.LOG.info("Voice client started, server={}:{}", serverHost.getHostAddress(), serverPort);
    }

    public synchronized void stop() {
        if (closed) return;
        closed = true;
        if (running && authenticated) sendDisconnect();
        running = false;
        authenticated = false;
        stopMicCapture();
        if (socket != null) socket.close();
        if (maintenanceThread != null) maintenanceThread.interrupt();
        // The other two are not interrupted. Either may be loading the Opus library, and an interrupted load would
        // disable native Opus until the game restarts. The closed socket ends the receive thread, and the microphone
        // thread sees "running" and closes a late device by itself.
        clearDecoderStreams();
        SessionCrypto currentCrypto = crypto;
        crypto = null;
        if (currentCrypto != null) currentCrypto.close();
        clearArray(clientNonce);
        clearArray(serverNonce);
        clearArray(clientProof);
        clientNonce = null;
        serverNonce = null;
        clientProof = null;
        Arrays.fill(masterSecret, (byte) 0);
        AudioPlayback.stop();
        playback = null;
        AkashicVoiceChat.LOG.info("Voice client stopped");
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    boolean isSession(UUID other) {
        return java.util.Objects.equals(sessionId, other);
    }

    boolean takeMicrophoneBlocked() {
        boolean blocked = microphoneBlocked;
        if (blocked) microphoneBlocked = false;
        return blocked;
    }

    public boolean needsFreshBootstrap() {
        return freshBootstrapRequired;
    }

    public synchronized void restartMicCapture() {
        if (!running || !authenticated) return;
        AudioCaptureBackends.forgetFailures(dev.akashic.voicechat.config.AkashicVoiceChatConfig.selectedMicDevice());
        stopMicCapture();
        micFailureLogged = false;
        micRetry.retryNow();
    }

    public long receivedFrameCount() {
        return receivedFrames.get();
    }

    public long decoderStreamCapacityDropCount() {
        return decoderStreamCapacityDrops.get();
    }

    public VoiceClientStatusSnapshot statusSnapshot() {
        return new VoiceClientStatusSnapshot(
            true,
            authenticated,
            freshBootstrapRequired,
            receivedFrames.get(),
            decoderStreamCapacityDrops.get(),
            decoderStreams.size(),
            MAX_DECODER_STREAMS);
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_DATAGRAM_BYTES];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (running) {
            try {
                socket.receive(packet);
                handleDatagram(packet);
            } catch (PortUnreachableException noServer) {
                // Nothing listens there right now, such as while the server restarts. The handshake keeps trying.
                if (running) AkashicVoiceChat.LOG.debug("Voice server port is unreachable");
                UdpSockets.pauseAfterFailure();
            } catch (IOException e) {
                if (!running || socket.isClosed()) return;
                AkashicVoiceChat.LOG.warn("Voice client socket error", e);
                UdpSockets.pauseAfterFailure();
            } catch (Throwable t) {
                if (running) AkashicVoiceChat.LOG.warn("Voice client packet handling failed", t);
            }
        }
    }

    private void maintenanceLoop() {
        while (running) {
            try {
                Thread.sleep(isPlayingOut() ? PLAYOUT_SLEEP_MILLIS : MAINTENANCE_SLEEP_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
            long now = System.nanoTime();
            try {
                maintain(now);
            } catch (RuntimeException | LinkageError failure) {
                // This thread sends the keepalives and drains every voice, so one failure must not end it.
                if (now - lastMaintenanceWarningNanos >= MAINTENANCE_WARNING_NANOS) {
                    lastMaintenanceWarningNanos = now;
                    AkashicVoiceChat.LOG.warn("Voice client maintenance failed; it goes on", failure);
                }
            }
        }
    }

    private void maintain(long now) {
        if (freshBootstrapRequired) return;
        HandshakeStage stage = handshakeStage;
        if (stage != HandshakeStage.AUTHENTICATED) {
            long timeout = recoveryHandshake ? RECOVERY_HANDSHAKE_TIMEOUT_NANOS : HANDSHAKE_TIMEOUT_NANOS;
            if (now - stageSinceNanos >= timeout) {
                if (recoveryHandshake) requireFreshBootstrap();
                else resetHandshake(now, false);
            } else if (now - lastHandshakeAttemptNanos >= HANDSHAKE_RETRY_NANOS) {
                if (stage == HandshakeStage.HELLO) sendHello();
                else sendAuthResponse();
            }
            return;
        }

        sendCapabilities(now);
        drainDecoderStreams(now);
        if (now - lastServerPacketNanos >= SERVER_TIMEOUT_NANOS) {
            AkashicVoiceChat.LOG.warn("Voice server timed out; restarting secure handshake");
            resetHandshake(now, true);
        } else if (now - lastKeepAliveNanos >= KEEPALIVE_INTERVAL_NANOS) {
            lastKeepAliveNanos = now;
            sendKeepAlive();
        }
    }

    private void handleDatagram(DatagramPacket packet) {
        if (!serverAddress.equals(packet.getSocketAddress())) return;
        if (!WireProtocol.isNormalDatagramLength(packet.getLength())) return;
        ByteBuffer datagram = ByteBuffer.wrap(packet.getData(), packet.getOffset(), packet.getLength());
        byte outerType = WireProtocol.peekHeader(datagram);
        if (sessionId != null && outerType == WireProtocol.OUTER_SESSION_CHALLENGE) {
            AkashicVoiceChatSessionHandshakePackets.Challenge challenge = AkashicVoiceChatSessionHandshakePackets
                .readChallenge(datagram);
            if (challenge != null) handleSessionChallenge(challenge);
            return;
        }
        if (sessionId == null && outerType == WireProtocol.OUTER_CHALLENGE) {
            AkashicVoiceChatHandshakePackets.Challenge challenge = AkashicVoiceChatHandshakePackets
                .readChallenge(datagram);
            if (challenge != null) handleChallenge(challenge);
            return;
        }
        byte expectedEncrypted = sessionId != null ? WireProtocol.OUTER_SESSION_ENCRYPTED
            : WireProtocol.OUTER_ENCRYPTED;
        if (outerType != expectedEncrypted) return;

        SessionCrypto currentCrypto = crypto;
        if (currentCrypto == null) return;
        boolean opened;
        try {
            opened = currentCrypto.open(datagram, decryptBuffer);
        } catch (IllegalStateException ignored) {
            return;
        }
        if (!opened || currentCrypto != crypto) return;
        lastServerPacketNanos = System.nanoTime();
        handleInner(decryptBuffer, currentCrypto);
    }

    private void handleInner(ByteBuffer buf, SessionCrypto expectedCrypto) {
        handleInner(buf, expectedCrypto, List.of());
    }

    /** @param repeated earlier frames that came in the same packet as the voice frame in the buffer */
    private void handleInner(ByteBuffer buf, SessionCrypto expectedCrypto, List<RepeatedFrame> repeated) {
        if (!buf.hasRemaining()) return;
        byte type = buf.get();
        if (!authenticated && type != AkashicVoiceChatWirePacketType.AUTH_ACK) return;
        if (type != AkashicVoiceChatWirePacketType.AUTH_ACK && !acceptStreamSession(expectedCrypto)) return;
        switch (type) {
            case AkashicVoiceChatWirePacketType.AUTH_ACK: {
                AkashicVoiceChatAuthAckPacket ack = AkashicVoiceChatAuthAckPacket.read(buf);
                if (ack != null) {
                    handleAuthAck(ack);
                    if (authenticated) sendCapabilities(System.nanoTime());
                }
                break;
            }
            case AkashicVoiceChatWirePacketType.CAPABILITIES_ACK: {
                int features = VoiceCapabilities.read(buf);
                if (features >= 0) handleCapabilitiesAck(features, expectedCrypto);
                break;
            }
            case AkashicVoiceChatWirePacketType.SOUND_FRAME_V3: {
                AkashicVoiceChatSoundFrameV3Packet sound = AkashicVoiceChatSoundFrameV3Packet.read(buf);
                if (sound != null) handleEpochFrame(sound, repeated, expectedCrypto);
                break;
            }
            case AkashicVoiceChatWirePacketType.SOUND_RESET_V3: {
                AkashicVoiceChatSoundResetV3Packet reset = AkashicVoiceChatSoundResetV3Packet.read(buf);
                if (reset != null) handleEpochReset(reset, expectedCrypto);
                break;
            }
            case AkashicVoiceChatWirePacketType.REPEATED_FRAMES: {
                if (recovery == null) break;
                // The packet format allows only a plain voice packet behind the repeated frames, so this nests once.
                List<RepeatedFrame> frames = RepeatedFramesPacket.read(buf);
                if (frames != null) handleInner(buf, expectedCrypto, frames);
                break;
            }
            case AkashicVoiceChatWirePacketType.REPEAT_REQUEST: {
                LinkRecovery link = recovery;
                int frames = RepeatRequestPacket.read(buf);
                if (link != null && frames > 0) link.outgoing()
                    .request(frames, System.nanoTime());
                break;
            }
            case AkashicVoiceChatWirePacketType.KEEPALIVE:
                AkashicVoiceChatKeepAlivePacket.read(buf);
                break;
            case AkashicVoiceChatWirePacketType.SOUND_FRAME: {
                AkashicVoiceChatSoundFramePacket sound = AkashicVoiceChatSoundFramePacket.read(buf);
                if (sound != null && !remoteEpochs.hasEpoch(sound.senderId)) handleSoundFrame(sound, repeated);
                break;
            }
            case AkashicVoiceChatWirePacketType.SOUND_FRAME_V2: {
                AkashicVoiceChatSoundFrameV2Packet sound = AkashicVoiceChatSoundFrameV2Packet.read(buf);
                if (sound != null && !remoteEpochs.hasEpoch(sound.senderId)) handleSoundFrame(sound, repeated);
                break;
            }
            case AkashicVoiceChatWirePacketType.SOUND_RESET: {
                AkashicVoiceChatSoundResetPacket reset = AkashicVoiceChatSoundResetPacket.read(buf);
                if (reset != null && !remoteEpochs.hasEpoch(reset.senderId)) handleSoundReset(reset.senderId);
                break;
            }
            default:
                break;
        }
    }

    private boolean acceptStreamSession(SessionCrypto expected) {
        synchronized (remoteEpochs) {
            if (expected == null || expected != crypto || !authenticated) return false;
            if (streamCrypto != expected) {
                clearDecoderStreamsLocked();
                remoteEpochs.clear();
                streamCrypto = expected;
            }
            return true;
        }
    }

    private void sendCapabilities(long now) {
        synchronized (sendLock) {
            SessionCrypto current = crypto;
            if (!authenticated || current == null) return;
            if (capabilityCrypto != current) {
                capabilityCrypto = current;
                capabilitiesAcknowledged = false;
                recovery = null;
                capabilityOffers = 0;
                lastCapabilityOffer = 0L;
            }
            if (capabilitiesAcknowledged || capabilityOffers >= 3) return;
            if (capabilityOffers > 0 && now - lastCapabilityOffer < 1_000_000_000L) return;
            innerSendBuffer.clear();
            VoiceCapabilities.write(innerSendBuffer, false, offeredCapabilities());
            sealAndSendLocked(current);
            capabilityOffers++;
            lastCapabilityOffer = now;
        }
    }

    private static int offeredCapabilities() {
        return AkashicVoiceChatConfig.lossRecovery() ? VoiceCapabilities.SUPPORTED
            : VoiceCapabilities.SUPPORTED & ~VoiceCapabilities.FRAME_RECOVERY;
    }

    private void handleCapabilitiesAck(int features, SessionCrypto expected) {
        synchronized (sendLock) {
            if (expected != capabilityCrypto || expected != crypto) return;
            capabilitiesAcknowledged = true;
            if (recovery == null && (features & offeredCapabilities() & VoiceCapabilities.FRAME_RECOVERY) != 0) {
                recovery = new LinkRecovery(expected);
            }
        }
    }

    private void handleEpochFrame(AkashicVoiceChatSoundFrameV3Packet packet, List<RepeatedFrame> repeated,
        SessionCrypto expected) {
        synchronized (remoteEpochs) {
            if (!acceptStreamSession(expected) || capabilityCrypto != expected) return;
            UUID sender = packet.frame.senderId;
            StreamEpochTracker.Decision decision = remoteEpochs.frame(sender, packet.epoch);
            if (decision == StreamEpochTracker.Decision.REJECT) return;
            if (decision == StreamEpochTracker.Decision.NEW) {
                DecoderStream old = decoderStreams.remove(sender);
                if (old != null) {
                    old.close();
                    retirePlayback(sender, old);
                }
            }
            DecoderStream stream = streamFor(sender);
            if (stream == null) return;
            stream.offer(packet.frame, repeated, System.nanoTime(), playback);
            receivedFrames.incrementAndGet();
            TalkCache.markSpeaking(sender);
        }
    }

    private void handleEpochReset(AkashicVoiceChatSoundResetV3Packet packet, SessionCrypto expected) {
        synchronized (remoteEpochs) {
            if (!acceptStreamSession(expected) || capabilityCrypto != expected) return;
            if (!remoteEpochs.reset(packet.senderId, packet.epoch)) return;
            DecoderStream stream = decoderStreams.remove(packet.senderId);
            if (stream != null) {
                stream.close();
                retirePlayback(packet.senderId, stream);
            }
        }
    }

    private void retirePlayback(UUID senderId, DecoderStream stream) {
        keepStats(stream);
        AudioPlayback output = playback;
        if (output == null) return;
        if (stream.playbackEpoch() > 0) output.retireStream(senderId, stream.playbackEpoch());
        else output.dropChannel(senderId);
    }

    private void handleChallenge(AkashicVoiceChatHandshakePackets.Challenge challenge) {
        boolean sendResponse = false;
        try {
            synchronized (handshakeLock) {
                if (handshakeStage == HandshakeStage.AUTHENTICATED) return;
                if (handshakeStage == HandshakeStage.AUTH_RESPONSE) {
                    sendResponse = serverNonce != null && Arrays.equals(serverNonce, challenge.serverNonce);
                } else {
                    byte[] nonceSnapshot = clientNonce;
                    if (nonceSnapshot == null) return;
                    SessionKeys keys = SessionKeys.derive(masterSecret, nonceSnapshot, challenge.serverNonce);
                    try {
                        if (!HandshakeProof.verifyServer(
                            keys,
                            playerId,
                            nonceSnapshot,
                            challenge.serverNonce,
                            challenge.serverProof)) {
                            return;
                        }
                        byte[] proof = HandshakeProof
                            .computeClient(keys, playerId, nonceSnapshot, challenge.serverNonce);
                        SessionCrypto nextCrypto = SessionCrypto.forClient(keys);
                        SessionCrypto previousCrypto = crypto;
                        MicGate.cancelTouchPtt();
                        crypto = nextCrypto;
                        if (previousCrypto != null) previousCrypto.close();
                        clearArray(serverNonce);
                        clearArray(clientProof);
                        serverNonce = Arrays.copyOf(challenge.serverNonce, challenge.serverNonce.length);
                        clientProof = proof;
                        handshakeStage = HandshakeStage.AUTH_RESPONSE;
                        stageSinceNanos = System.nanoTime();
                        sendResponse = true;
                    } finally {
                        keys.close();
                    }
                }
            }
        } finally {
            clearArray(challenge.serverNonce);
            clearArray(challenge.serverProof);
        }
        if (sendResponse) sendAuthResponse();
    }

    private void handleSessionChallenge(AkashicVoiceChatSessionHandshakePackets.Challenge challenge) {
        boolean sendResponse = false;
        try {
            if (!sessionId.equals(challenge.sessionId)) return;
            synchronized (handshakeLock) {
                if (handshakeStage == HandshakeStage.AUTHENTICATED) return;
                if (handshakeStage == HandshakeStage.AUTH_RESPONSE) {
                    sendResponse = serverNonce != null && Arrays.equals(serverNonce, challenge.serverNonce);
                } else {
                    byte[] nonceSnapshot = clientNonce;
                    if (nonceSnapshot == null) return;
                    SessionKeys keys = SessionKeys
                        .derive(masterSecret, nonceSnapshot, challenge.serverNonce, sessionId);
                    try {
                        if (!HandshakeProof
                            .verifyServer(keys, playerId, nonceSnapshot, challenge.serverNonce, challenge.serverProof))
                            return;
                        byte[] proof = HandshakeProof
                            .computeClient(keys, playerId, nonceSnapshot, challenge.serverNonce);
                        SessionCrypto nextCrypto = SessionCrypto.forClient(keys, sessionId);
                        SessionCrypto previousCrypto = crypto;
                        MicGate.cancelTouchPtt();
                        crypto = nextCrypto;
                        if (previousCrypto != null) previousCrypto.close();
                        clearArray(serverNonce);
                        clearArray(clientProof);
                        serverNonce = Arrays.copyOf(challenge.serverNonce, challenge.serverNonce.length);
                        clientProof = proof;
                        handshakeStage = HandshakeStage.AUTH_RESPONSE;
                        stageSinceNanos = System.nanoTime();
                        sendResponse = true;
                    } finally {
                        keys.close();
                    }
                }
            }
        } finally {
            clearArray(challenge.serverNonce);
            clearArray(challenge.serverProof);
        }
        if (sendResponse) sendAuthResponse();
    }

    private void handleAuthAck(AkashicVoiceChatAuthAckPacket ack) {
        if (ack.status != AkashicVoiceChatAuthAckPacket.STATUS_OK) {
            AkashicVoiceChat.LOG.warn("Secure voice authentication rejected (status {})", ack.status);
            resetHandshake(System.nanoTime(), false);
            return;
        }
        synchronized (handshakeLock) {
            if (handshakeStage != HandshakeStage.AUTH_RESPONSE) return;
            authenticated = true;
            freshBootstrapRequired = false;
            recoveryHandshake = false;
            handshakeStage = HandshakeStage.AUTHENTICATED;
            stageSinceNanos = System.nanoTime();
            lastKeepAliveNanos = stageSinceNanos;
            lastServerPacketNanos = stageSinceNanos;
            clearArray(serverNonce);
            clearArray(clientProof);
            serverNonce = null;
            clientProof = null;
        }
        AkashicVoiceChat.LOG.info("Secure voice session authenticated");
    }

    /** Loads the Opus library before the first voice needs it, so that loading does not hold up the receive thread. */
    private static void warmUpOpus() {
        try {
            OpusCodecFactory.createDecoder()
                .close();
        } catch (RuntimeException | LinkageError failure) {
            AkashicVoiceChat.LOG.warn("Opus is unavailable", failure);
        }
    }

    private void superviseMicrophone() {
        warmUpOpus();
        long previous = System.nanoTime();
        while (running) {
            try {
                Thread.sleep(MIC_SUPERVISION_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
            long now = System.nanoTime();
            // After a suspended computer or a long pause every device looks silent. Give it one more round.
            boolean resumed = now - previous >= MIC_SUPERVISION_GAP_NANOS;
            previous = now;
            if (resumed || !authenticated) continue;
            try {
                reconcileMicCapture(now);
                watchMicDevices(now);
                retryMicChoice(now);
                if (micCapture == null && micRetry.isDue(now)) startMicCapture();
            } catch (RuntimeException | LinkageError failure) {
                micRetry.failed(now);
                AkashicVoiceChat.LOG.warn("Microphone supervision failed; it will be retried", failure);
            }
            previous = System.nanoTime();
        }
    }

    private void reconcileMicCapture(long nowNanos) {
        MicCapture current = micCapture;
        if (current == null) return;
        boolean stalled = current.isStalled(nowNanos);
        if (current.isRunning() && !stalled) return;
        if (stalled) AkashicVoiceChat.LOG.warn("The microphone stopped sending audio; looking for a working one");
        synchronized (this) {
            if (micCapture != current) return;
            activeCaptureSink = null;
            micCapture = null;
            micRetry.lost(nowNanos, current.runNanos(nowNanos));
        }
        current.stop();
    }

    /** Pick up a microphone that was just plugged in, and return to the player's choice when it is back. */
    private void watchMicDevices(long nowNanos) {
        MicCapture current = micCapture;
        if (current != null && current.isPlayerChoice()) {
            micDevicesChanged = false;
            return;
        }
        if (micDevices == null || nowNanos - lastMicDeviceCheckNanos >= MIC_DEVICE_CHECK_NANOS) {
            lastMicDeviceCheckNanos = nowNanos;
            String devices = AudioCaptureBackends.get()
                .deviceFingerprint();
            if (micDevices != null && !micDevices.equals(devices)) {
                micDevicesChanged = true;
                AudioCaptureBackends.forgetFailures();
            }
            micDevices = devices;
        }
        if (!micDevicesChanged || (current != null && isSpeaking())) return;
        micDevicesChanged = false;
        if (current != null) {
            AkashicVoiceChat.LOG.info("Audio devices changed; choosing the microphone again");
            stopMicCapture();
        }
        micRetry.retryNow();
    }

    /** A selected microphone that was only busy never changes the device list, so it is also retried now and then. */
    private void retryMicChoice(long nowNanos) {
        MicCapture current = micCapture;
        if (current == null || current.isPlayerChoice()) return;
        if (nowNanos - lastMicChoiceNanos < micChoiceWaitNanos || isSpeaking()) return;
        // The generation comes first: a new selection in the menu changes the configuration and then the generation.
        int generation;
        synchronized (this) {
            generation = micGeneration;
        }
        String selected = dev.akashic.voicechat.config.AkashicVoiceChatConfig.selectedMicDevice();
        if (selected.isEmpty()) return;
        lastMicChoiceNanos = nowNanos;
        micChoiceWaitNanos = Math.min(2L * micChoiceWaitNanos, MIC_CHOICE_MAX_WAIT_NANOS);
        AudioCaptureDevice device;
        try {
            device = AudioCaptureBackends.get()
                .openSelected(selected);
        } catch (AudioCaptureException stillUnavailable) {
            return;
        }
        synchronized (this) {
            // The open can take long. The player may have picked another device or started to speak meanwhile.
            if (generation == micGeneration && !isSpeaking()) {
                stopMicCapture();
                generation = micGeneration;
            } else {
                generation = -1;
            }
        }
        if (generation < 0) {
            device.close();
            return;
        }
        AkashicVoiceChat.LOG.info("The selected microphone works again; returning to it");
        startMicCapture(device, generation);
    }

    private static boolean isSpeaking() {
        if (MicGate.mode() == MicGate.Mode.ALWAYS) return false;
        return MicGate.isPttEngaged() || System.currentTimeMillis() - MicGate.lastTransmitMillis() < MIC_IDLE_MILLIS;
    }

    private void startMicCapture() {
        int generation;
        synchronized (this) {
            generation = micGeneration;
        }
        startMicCapture(null, generation);
    }

    /**
     * Runs on the microphone thread. The device opens without this client's monitor, which the game thread needs.
     *
     * @param opened a device to use, or null to search for one
     */
    private void startMicCapture(AudioCaptureDevice opened, int generation) {
        MicCapture created;
        synchronized (this) {
            SessionCrypto currentCrypto = crypto;
            if (!running || !authenticated
                || currentCrypto == null
                || micCapture != null
                || generation != micGeneration) {
                if (opened != null) opened.close();
                return;
            }
            created = new MicCapture(
                createCaptureSink(currentCrypto),
                dev.akashic.voicechat.config.AkashicVoiceChatConfig.selectedMicDevice());
        }
        String failure = null;
        try {
            if (opened != null) created.start(opened);
            else created.start();
        } catch (AudioCaptureException | RuntimeException | LinkageError e) {
            failure = String.valueOf(e.getMessage());
        }
        synchronized (this) {
            if (generation != micGeneration || !running || !authenticated) {
                created.stop();
                return;
            }
            if (failure == null) {
                micCapture = created;
                micFailureLogged = false;
                lastMicChoiceNanos = System.nanoTime();
                micChoiceWaitNanos = MIC_CHOICE_WAIT_NANOS;
                return;
            }
            activeCaptureSink = null;
            micRetry.failed(System.nanoTime());
        }
        if (!micFailureLogged) {
            micFailureLogged = true;
            AkashicVoiceChat.LOG.warn(
                "Microphone unavailable: {}. Plug one in or pick it in the voice menu; the search goes on",
                failure);
            if (AndroidRuntime.isPresent()) {
                AkashicVoiceChat.LOG.warn("On Android the launcher needs the system's microphone permission");
                microphoneBlocked = true;
            }
        } else {
            AkashicVoiceChat.LOG.debug("Microphone still unavailable: {}", failure);
        }
    }

    private synchronized void stopMicCapture() {
        MicGate.cancelTouchPtt();
        micGeneration++;
        activeCaptureSink = null;
        MicCapture capture = micCapture;
        micCapture = null;
        if (capture == null) return;
        micRetry.retryNow();
        capture.stop();
    }

    private MicCapture.FrameSink createCaptureSink(final SessionCrypto expectedCrypto) {
        java.util.Objects.requireNonNull(expectedCrypto, "expectedCrypto");
        MicCapture.FrameSink created = new MicCapture.FrameSink() {

            @Override
            public void onFrame(int sequence, byte[] payload, int length) {
                sendAuthorizedFrame(sequence, payload, length, MicGate.transmissionState());
            }

            @Override
            public boolean sendAuthorizedFrame(int sequence, byte[] payload, int length,
                MicGate.TransmissionState authorization) {
                return transmitMicFrame(this, expectedCrypto, authorization, payload, length);
            }
        };
        activeCaptureSink = created;
        return created;
    }

    private boolean transmitMicFrame(MicCapture.FrameSink origin, SessionCrypto expectedCrypto,
        MicGate.TransmissionState authorization, byte[] payload, int length) {
        if (!authenticated || origin != activeCaptureSink || !MicGate.permitsTransmission(authorization)) return false;
        synchronized (sendLock) {
            SessionCrypto currentCrypto = crypto;
            if (currentCrypto == null || currentCrypto != expectedCrypto
                || !authenticated
                || origin != activeCaptureSink
                || !MicGate.permitsTransmission(authorization)) return false;
            // Final dispatch boundary. An already-dispatched datagram cannot be recalled.
            innerSendBuffer.clear();
            int sequence = nextMicSequence++;
            AkashicVoiceChatMicFramePacket.write(innerSendBuffer, sequence, payload, length);
            LinkRecovery link = recovery;
            long now = System.nanoTime();
            if (link == null || currentCrypto != capabilityCrypto
                || link.outgoing()
                    .frames(now) == 0) {
                return sealAndSendLocked(currentCrypto);
            }
            if (repeatedAuthorization != authorization) {
                // Words from before a mute or a released key are over. They are not sent a second time.
                link.outgoing()
                    .forget(playerId);
                repeatedAuthorization = authorization;
            }
            return sealAndSendLocked(
                currentCrypto,
                link.outgoing()
                    .repeat(playerId, 0L, sequence, Arrays.copyOf(payload, length), innerSendBuffer, now));
        }
    }

    private void handleSoundReset(UUID senderId) {
        DecoderStream stream = decoderStreams.remove(senderId);
        if (stream != null) {
            keepStats(stream);
            stream.close();
        }
        AudioPlayback currentPlayback = playback;
        if (currentPlayback != null && stream != null) {
            if (stream.playbackEpoch() > 0) currentPlayback.retireStream(senderId, stream.playbackEpoch());
            else currentPlayback.dropChannel(senderId);
        }
    }

    private void handleSoundFrame(AkashicVoiceChatSoundFramePacket pkt, List<RepeatedFrame> repeated) {
        long count = receivedFrames.incrementAndGet();
        DecoderStream stream = streamFor(pkt.senderId);
        if (stream == null) return;
        stream.offer(pkt, repeated, System.nanoTime(), playback);
        TalkCache.markSpeaking(pkt.senderId);
        logReceived(count);
    }

    private void handleSoundFrame(AkashicVoiceChatSoundFrameV2Packet pkt, List<RepeatedFrame> repeated) {
        long count = receivedFrames.incrementAndGet();
        DecoderStream stream = streamFor(pkt.senderId);
        if (stream == null) return;
        stream.offer(pkt, repeated, System.nanoTime(), playback);
        TalkCache.markSpeaking(pkt.senderId);
        logReceived(count);
    }

    private static void logReceived(long count) {
        if (count == 1L) AkashicVoiceChat.LOG.info("Received 1 sound frames so far");
        else if (count % 3_000L == 0L) AkashicVoiceChat.LOG.debug("Received {} sound frames so far", count);
    }

    private DecoderStream streamFor(UUID senderId) {
        synchronized (remoteEpochs) {
            DecoderStream existing = decoderStreams.get(senderId);
            if (existing != null) return existing;
            // A packet still in flight while the client stops would leave a native decoder open.
            if (closed) return null;
            if (decoderStreams.size() >= MAX_DECODER_STREAMS) {
                decoderStreamCapacityDrops.incrementAndGet();
                return null;
            }
            DecoderStream created = new DecoderStream(senderId, nextPlaybackEpoch.incrementAndGet());
            decoderStreams.put(senderId, created);
            return created;
        }
    }

    private boolean isPlayingOut() {
        for (DecoderStream stream : decoderStreams.values()) {
            if (stream.isPlayingOut()) return true;
        }
        return false;
    }

    private synchronized void keepStats(DecoderStream stream) {
        retiredStats = retiredStats.plus(stream.stats());
    }

    /** Playout counters of the talkers that currently have a decoder stream. */
    public Map<UUID, PlayoutStats> talkerStats() {
        Map<UUID, PlayoutStats> stats = new HashMap<>();
        decoderStreams.forEach((senderId, stream) -> stats.put(senderId, stream.stats()));
        return stats;
    }

    /** Playout counters of everybody heard since this voice connection started. */
    public PlayoutStats totalStats() {
        PlayoutStats total;
        synchronized (this) {
            total = retiredStats;
        }
        for (DecoderStream stream : decoderStreams.values()) total = total.plus(stream.stats());
        return total;
    }

    /** State of the connection to the voice server, or null when the server does not measure and repair loss. */
    public LinkStats linkStats() {
        LinkRecovery link = recovery;
        if (link == null || !authenticated) return null;
        return new LinkStats(
            link.incoming()
                .loss(),
            link.incoming()
                .frames(),
            link.outgoing()
                .frames(System.nanoTime()));
    }

    private void drainDecoderStreams(long nowNanos) {
        for (Map.Entry<UUID, DecoderStream> entry : decoderStreams.entrySet()) {
            UUID senderId = entry.getKey();
            DecoderStream stream = entry.getValue();
            stream.drain(nowNanos, playback);
            if (!stream.isIdle(nowNanos, STREAM_IDLE_NANOS)) continue;
            if (!decoderStreams.remove(senderId, stream)) continue;
            try {
                stream.close();
            } catch (RuntimeException ignored) {
                // best-effort cleanup
            }
            retirePlayback(senderId, stream);
        }
    }

    private void sendHello() {
        byte[] nonce = clientNonce;
        if (nonce == null || handshakeStage != HandshakeStage.HELLO) return;
        lastHandshakeAttemptNanos = System.nanoTime();
        synchronized (sendLock) {
            handshakeSendBuffer.clear();
            if (sessionId != null)
                AkashicVoiceChatSessionHandshakePackets.writeHello(handshakeSendBuffer, sessionId, playerId, nonce);
            else AkashicVoiceChatHandshakePackets.writeHello(handshakeSendBuffer, playerId, nonce);
            sendRawLocked(handshakeSendBuffer);
        }
    }

    private void sendAuthResponse() {
        byte[] proof = clientProof;
        if (proof == null || handshakeStage != HandshakeStage.AUTH_RESPONSE) return;
        lastHandshakeAttemptNanos = System.nanoTime();
        synchronized (sendLock) {
            handshakeSendBuffer.clear();
            if (sessionId != null)
                AkashicVoiceChatSessionHandshakePackets.writeAuthResponse(handshakeSendBuffer, sessionId, proof);
            else AkashicVoiceChatHandshakePackets.writeAuthResponse(handshakeSendBuffer, proof);
            sendRawLocked(handshakeSendBuffer);
        }
    }

    private void sendKeepAlive() {
        synchronized (sendLock) {
            SessionCrypto currentCrypto = crypto;
            if (currentCrypto == null || !authenticated) return;
            innerSendBuffer.clear();
            new AkashicVoiceChatKeepAlivePacket(System.currentTimeMillis()).write(innerSendBuffer);
            sealAndSendLocked(currentCrypto);
            LinkRecovery link = recovery;
            int frames = link != null && currentCrypto == capabilityCrypto ? link.framesToRequest() : 0;
            if (frames == 0) return;
            innerSendBuffer.clear();
            RepeatRequestPacket.write(innerSendBuffer, frames);
            sealAndSendLocked(currentCrypto);
        }
    }

    private void sendDisconnect() {
        synchronized (sendLock) {
            SessionCrypto currentCrypto = crypto;
            if (currentCrypto == null || !authenticated) return;
            innerSendBuffer.clear();
            innerSendBuffer.put(AkashicVoiceChatWirePacketType.DISCONNECT);
            sealAndSendLocked(currentCrypto);
        }
    }

    /** @return false when a handshake on another thread closed the session in the meantime, and nothing was sent. */
    private boolean sealAndSendLocked(SessionCrypto currentCrypto) {
        return sealAndSendLocked(currentCrypto, innerSendBuffer);
    }

    private boolean sealAndSendLocked(SessionCrypto currentCrypto, ByteBuffer plaintext) {
        try {
            if (currentCrypto.seal(plaintext, encryptedSendBuffer)) sendRawLocked(encryptedSendBuffer);
            return true;
        } catch (IllegalStateException sessionClosed) {
            return false;
        }
    }

    private void sendRawLocked(ByteBuffer buf) {
        DatagramSocket currentSocket = socket;
        int length = buf.position();
        if (currentSocket == null || currentSocket.isClosed() || !WireProtocol.isNormalDatagramLength(length)) return;
        try {
            outboundPacket.setData(buf.array(), 0, length);
            currentSocket.send(outboundPacket);
        } catch (IOException e) {
            if (running) AkashicVoiceChat.LOG.debug("UDP send failed", e);
        }
    }

    private void requireFreshBootstrap() {
        boolean changed = false;
        synchronized (handshakeLock) {
            if (!freshBootstrapRequired) {
                freshBootstrapRequired = true;
                authenticated = false;
                recoveryHandshake = false;
                SessionCrypto previousCrypto = crypto;
                crypto = null;
                if (previousCrypto != null) previousCrypto.close();
                clearArray(clientNonce);
                clearArray(serverNonce);
                clearArray(clientProof);
                clientNonce = null;
                serverNonce = null;
                clientProof = null;
                changed = true;
            }
        }
        if (!changed) return;
        stopMicCapture();
        clearDecoderStreams();
        AkashicVoiceChat.LOG.warn("Voice secure rehandshake failed; requesting a fresh bootstrap");
    }

    private void resetHandshake(long nowNanos, boolean recovery) {
        synchronized (handshakeLock) {
            authenticated = false;
            freshBootstrapRequired = false;
            recoveryHandshake = recovery;
            handshakeStage = HandshakeStage.HELLO;
            stageSinceNanos = nowNanos;
            lastHandshakeAttemptNanos = 0L;
            lastKeepAliveNanos = 0L;
            lastServerPacketNanos = 0L;
            SessionCrypto previousCrypto = crypto;
            crypto = null;
            if (previousCrypto != null) previousCrypto.close();
            clearArray(clientNonce);
            clearArray(serverNonce);
            clearArray(clientProof);
            clientNonce = newNonce();
            serverNonce = null;
            clientProof = null;
        }
        stopMicCapture();
        clearDecoderStreams();
        if (running) sendHello();
    }

    private void clearDecoderStreams() {
        synchronized (remoteEpochs) {
            clearDecoderStreamsLocked();
        }
    }

    private void clearDecoderStreamsLocked() {
        for (Map.Entry<UUID, DecoderStream> entry : decoderStreams.entrySet()) {
            UUID senderId = entry.getKey();
            DecoderStream stream = entry.getValue();
            if (!decoderStreams.remove(senderId, stream)) continue;
            try {
                stream.close();
            } catch (RuntimeException ignored) {
                // best-effort cleanup
            }
            retirePlayback(senderId, stream);
        }
    }

    private static byte[] newNonce() {
        byte[] nonce = new byte[SessionKeys.HANDSHAKE_NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        return nonce;
    }

    private static void clearArray(byte[] value) {
        if (value != null) Arrays.fill(value, (byte) 0);
    }
}
