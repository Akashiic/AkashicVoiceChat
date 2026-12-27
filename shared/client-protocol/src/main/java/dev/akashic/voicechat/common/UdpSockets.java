package dev.akashic.voicechat.common;

import java.net.DatagramSocket;
import java.net.SocketException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/** Settings common to the UDP sockets of the client, the Forge server and the Gateway. */
public final class UdpSockets {

    /** Holds about a second of thirty voices, enough for a garbage collection pause. */
    public static final int CLIENT_BUFFER_BYTES = 512 * 1024;
    public static final int SERVER_BUFFER_BYTES = 4 * 1024 * 1024;

    private static final long FAILURE_PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(50L);

    private UdpSockets() {}

    /**
     * The default of Windows is 64 KB, which a crowd fills in a fraction of a second while the receiving thread is
     * stopped. The system may grant less than asked, and the socket works with whatever it grants.
     */
    public static void enlargeBuffers(DatagramSocket socket, int bytes) {
        try {
            if (socket.getReceiveBufferSize() < bytes) socket.setReceiveBufferSize(bytes);
            if (socket.getSendBufferSize() < bytes) socket.setSendBufferSize(bytes);
        } catch (SocketException refused) {
            // Keep the default size.
        }
    }

    /** Keeps a receive loop from spinning when the socket fails over and over. */
    public static void pauseAfterFailure() {
        LockSupport.parkNanos(FAILURE_PAUSE_NANOS);
    }
}
