package dev.akashic.voicechat.platform.svc;

import dev.akashic.voicechat.platform.bridge.DisconnectedGatewayLink;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SvcBridgeStatusTest {
    @Test
    void reportsSafeInitialStateWithoutExposingIdentity() {
        SvcBridgeEngine engine = new SvcBridgeEngine(
            new DisconnectedGatewayLink(), "lobby", new BukkitPositionSnapshots());
        try {
            SvcBridgeStatus status = engine.statusSnapshot();
            assertFalse(status.gatewayConnected());
            assertFalse(status.voicechatBound());
            assertEquals(0, status.desiredPlayers());
            assertEquals(0, status.activeSessions());
            assertEquals(0, status.identityBindings());
        assertEquals(0L, status.gatewayMediaDropped());
        assertEquals(0, status.gatewayMediaQueued());
        assertEquals(0, status.gatewayControlQueued());
        } finally {
            engine.close();
        }
    }
}
