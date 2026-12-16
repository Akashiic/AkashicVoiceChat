package dev.akashic.voicechat.common;

import dev.akashic.voicechat.common.crypto.HandshakeProof;
import dev.akashic.voicechat.common.crypto.SessionKeys;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AkashicVoiceChatIdentityTest {
    @Test
    void usesExactForgeIdentity() {
        assertEquals("AkashicVoiceChat", AkashicVoiceChatIdentity.CHANNEL);
        assertEquals("akashicvoicechat", AkashicVoiceChatIdentity.MOD_ID);
    }

    @Test
    void pinsSessionAndHandshakeDomains() {
        // Independent HKDF-SHA256 and HMAC-SHA256 vectors for synthetic all-zero inputs.
        byte[] master = new byte[32];
        byte[] client = new byte[16];
        byte[] server = new byte[16];
        UUID player = new UUID(0, 1);
        try (SessionKeys v1 = SessionKeys.derive(master, client, server);
             SessionKeys v2 = SessionKeys.derive(master, client, server, new UUID(0, 2))) {
            Base64.Encoder encoder = Base64.getEncoder();
            assertEquals("fgHV8DKtACtj+kEJySp41CxI57sy8a0ZxEkFewQ0weU=",
                encoder.encodeToString(HandshakeProof.computeClient(v1, player, client, server)));
            assertEquals("zk2qn4Kmv1LuYyJBw4amJOgCKu/cove5JuDXGQxlKkg=",
                encoder.encodeToString(HandshakeProof.computeServer(v1, player, client, server)));
            assertEquals("4o++uDjov0mkJTNbE3FkFCBNJubl9VPlv510LWK6PlI=",
                encoder.encodeToString(HandshakeProof.computeClient(v2, player, client, server)));
            assertEquals("Zl2bWP9YVi6/nree6kGjceoq3k45ywpHaNopNKcLe6Q=",
                encoder.encodeToString(HandshakeProof.computeServer(v2, player, client, server)));
        }
    }
}
