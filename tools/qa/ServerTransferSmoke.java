package dev.akashic.voicechat.client;

import java.net.InetAddress;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import dev.akashic.voicechat.server.SecretRegistry;
import dev.akashic.voicechat.server.VoiceServer;

/** The player goes from one server of the network to another. Two real voice servers and the real client. */
public final class ServerTransferSmoke {

    public static void main(String[] args) throws Exception {
        onlyAJoinCounts();
        voiceFollowsThePlayer();
    }

    private static void onlyAJoinCounts() {
        ServerJoinDetector joins = new ServerJoinDetector();
        Object lobby = new Object(), lobbyController = new Object();
        check(!joins.movedTo(lobby, lobbyController), "the first join is not a transfer");
        check(!joins.movedTo(lobby, lobbyController), "nothing happened");
        Object nether = new Object();
        check(!joins.movedTo(nether, lobbyController), "a portal is not a transfer");
        Object modController = new Object();
        check(!joins.movedTo(nether, modController), "a mod's controller is not a transfer");
        Object survival = new Object(), survivalController = new Object();
        check(joins.movedTo(survival, survivalController), "transfer missed");
        check(!joins.movedTo(survival, survivalController), "one transfer counted twice");
        joins.reset();
        check(!joins.movedTo(new Object(), new Object()), "leaving and joining again is a first join");
    }

    private static void voiceFollowsThePlayer() throws Exception {
        UUID player = new UUID(0x4400L, 1L);
        VoiceServer lobby = new VoiceServer(0), survival = new VoiceServer(0);
        try {
            lobby.start();
            survival.start();
            join(player, lobby);
            waitFor(() -> VoiceClientHolder.get().isAuthenticated(), "no voice in the lobby");
            check(lobby.connectionCount() == 1, "lobby session");

            // What the lobby does when the player leaves, then what the client does on the join that follows.
            lobby.disconnectPlayer(player);
            SecretRegistry.invalidate(player);
            UUID old = SecretRegistry.getOrCreateSessionId(player);
            check(!VoiceClientHolder.get().isSession(old), "the new server's session is another one");
            long moved = System.nanoTime();
            join(player, survival);
            waitFor(() -> VoiceClientHolder.get().isAuthenticated(), "no voice after the transfer");
            long millis = (System.nanoTime() - moved) / 1_000_000L;
            check(survival.connectionCount() == 1 && lobby.connectionCount() == 0, "voice on the wrong server");
            check(millis < 2_000L, "voice came back only after " + millis + " ms");
            System.out.println("SERVER_TRANSFER_OK reconnect_ms=" + millis);
        } finally {
            VoiceClientHolder.stop();
            SecretRegistry.invalidate(player);
            lobby.stop();
            survival.stop();
        }
    }

    private static void join(UUID player, VoiceServer server) {
        check(VoiceClientHolder.connect(player, SecretRegistry.getOrCreateSessionId(player),
            SecretRegistry.getOrCreate(player), InetAddress.getLoopbackAddress(),
            server.metricsSnapshot().udpPort()), "client did not start");
    }

    private static void waitFor(BooleanSupplier condition, String message) throws Exception {
        long deadline = System.nanoTime() + 8_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(2L);
        check(condition.getAsBoolean(), message);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
