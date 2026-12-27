package dev.akashic.voicechat.platform.agent;

import dev.akashic.voicechat.common.agent.OutboundQueue;
import dev.akashic.voicechat.common.crypto.SessionCrypto;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class AgentSecureChannel implements AutoCloseable {
    private static final int WRITE_BUFFER_BYTES = 16 * 1024;

    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final SessionCrypto crypto;
    private final AtomicLong droppedMediaFrames = new AtomicLong();
    private final OutboundQueue<AgentMessage> outbound = new OutboundQueue<>(droppedMediaFrames);
    private final ByteBuffer plainSend = ByteBuffer.allocate(AgentProtocol.MAX_PLAINTEXT_BYTES);
    private final ByteBuffer encryptedSend = ByteBuffer.allocate(AgentProtocol.MAX_ENCRYPTED_FRAME_BYTES);
    private final byte[] receiveFrame = new byte[AgentProtocol.MAX_ENCRYPTED_FRAME_BYTES];
    private final ByteBuffer encryptedReceive = ByteBuffer.wrap(receiveFrame);
    private final ByteBuffer plainReceive = ByteBuffer.allocate(AgentProtocol.MAX_PLAINTEXT_BYTES);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Thread writerThread;

    AgentSecureChannel(Socket socket, SessionCrypto crypto) throws IOException {
        this.socket = Objects.requireNonNull(socket, "socket");
        this.crypto = Objects.requireNonNull(crypto, "crypto");
        this.input = new DataInputStream(socket.getInputStream());
        this.output = new DataOutputStream(
            new BufferedOutputStream(socket.getOutputStream(), WRITE_BUFFER_BYTES));
        this.writerThread = new Thread(this::writeLoop, "AkashicVoiceChat-Agent-Writer");
        this.writerThread.setDaemon(true);
        this.writerThread.start();
    }

    public boolean isOpen() {
        return !closed.get() && !socket.isClosed() && socket.isConnected();
    }

    public boolean send(AgentMessage message) {
        Objects.requireNonNull(message, "message");
        if (!isOpen()) return false;
        if (isMedia(message)) {
            return outbound.offerMedia(message, isAudio(message), System.nanoTime());
        }
        if (outbound.offerControl(message)) return true;
        close();
        return false;
    }

    public long droppedMediaFrames() {
        return droppedMediaFrames.get();
    }

    public int queuedMediaMessages() {
        return outbound.mediaSize();
    }

    public int queuedControlMessages() {
        return outbound.controlSize();
    }

    private void writeLoop() {
        try {
            while (isOpen()) {
                AgentMessage message = outbound.poll(System.nanoTime());
                if (message == null) {
                    // Nothing else is ready: send what was gathered, then wait.
                    output.flush();
                    message = outbound.take();
                }
                if (message == null || !writeNow(message)) return;
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException disconnected) {
            // The reader reports the lost link.
        } finally {
            close();
        }
    }

    private boolean writeNow(AgentMessage message) {
        if (!isOpen()) return false;
        try {
            plainSend.clear();
            AgentMessageCodec.write(plainSend, message);
            encryptedSend.clear();
            if (!crypto.seal(plainSend, encryptedSend)) return false;
            int length = encryptedSend.position();
            if (length <= 0 || length > AgentProtocol.MAX_ENCRYPTED_FRAME_BYTES) return false;
            output.writeInt(length);
            output.write(encryptedSend.array(), encryptedSend.arrayOffset(), length);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
    private static boolean isAudio(AgentMessage message) {
        return message instanceof AgentMessage.SpeakerFrame || message instanceof AgentMessage.SvcDelivery;
    }

    private static boolean isMedia(AgentMessage message) {
        return message instanceof AgentMessage.SpeakerFrame
            || message instanceof AgentMessage.SpeakerReset
            || message instanceof AgentMessage.SvcDelivery
            || message instanceof AgentMessage.SvcReset;
    }

    public AgentMessage receive() throws IOException {
        if (!isOpen()) throw new EOFException("agent channel closed");
        int length = input.readInt();
        if (length <= 0 || length > AgentProtocol.MAX_ENCRYPTED_FRAME_BYTES) {
            throw new IOException("invalid encrypted agent frame length: " + length);
        }
        input.readFully(receiveFrame, 0, length);
        encryptedReceive.clear();
        encryptedReceive.limit(length);
        plainReceive.clear();
        if (!crypto.open(encryptedReceive, plainReceive)) {
            throw new IOException("invalid encrypted agent frame");
        }
        AgentMessage message = AgentMessageCodec.read(plainReceive);
        if (message == null) throw new IOException("malformed agent message");
        return message;
    }

    public Socket socket() {
        return socket;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        outbound.close();
        crypto.close();
        Arrays.fill(receiveFrame, (byte) 0);
        try {
            socket.close();
        } catch (IOException ignored) {
            // best effort
        }
        if (writerThread != Thread.currentThread()) writerThread.interrupt();
    }
}
