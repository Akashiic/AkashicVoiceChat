package dev.akashic.voicechat.server;

import java.net.SocketAddress;
import java.util.UUID;

import dev.akashic.voicechat.common.crypto.SessionCrypto;
import dev.akashic.voicechat.common.recovery.LinkRecovery;

public final class VoiceConnection implements AutoCloseable {

    public final UUID playerId;
    public final SocketAddress remoteAddress;
    final SessionCrypto crypto;
    private final MediaRateLimiter inboundRateLimiter = new MediaRateLimiter();
    private volatile long lastSeenNanos;
    private volatile boolean acceptsRange;
    private volatile LinkRecovery recovery;

    public VoiceConnection(UUID playerId, SocketAddress remoteAddress, SessionCrypto crypto) {
        if (crypto == null) throw new IllegalArgumentException("crypto");
        this.playerId = playerId;
        this.remoteAddress = remoteAddress;
        this.crypto = crypto;
        this.lastSeenNanos = System.nanoTime();
    }

    public void touch() {
        lastSeenNanos = System.nanoTime();
    }

    /** A client that offers capabilities also reads sound frames that state how far they are delivered. */
    void offeredCapabilities() {
        acceptsRange = true;
    }

    boolean acceptsRange() {
        return acceptsRange;
    }

    /** The client asked for loss recovery and this server allows it. */
    void enableRecovery() {
        if (recovery == null) recovery = new LinkRecovery(crypto);
    }

    /** Null while loss recovery is not agreed. */
    LinkRecovery recovery() {
        return recovery;
    }

    boolean allowInboundDatagram(int bytes) {
        return inboundRateLimiter.allow(bytes);
    }

    public boolean isIdle(long timeoutMillis) {
        long timeoutNanos = timeoutMillis * 1_000_000L;
        return System.nanoTime() - lastSeenNanos > timeoutNanos;
    }

    @Override
    public void close() {
        crypto.close();
    }
}
