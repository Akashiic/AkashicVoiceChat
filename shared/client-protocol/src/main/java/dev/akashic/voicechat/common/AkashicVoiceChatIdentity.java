package dev.akashic.voicechat.common;

import java.nio.charset.StandardCharsets;

/** Shared by Forge, Velocity and Paper. Changes require a coordinated protocol migration. */
public final class AkashicVoiceChatIdentity {

    public static final String NAME = "AkashicVoiceChat";
    public static final String MOD_ID = "akashicvoicechat";
    public static final String CHANNEL = NAME;

    private AkashicVoiceChatIdentity() {}

    public static byte[] domain(String label) {
        return (NAME + "/" + label).getBytes(StandardCharsets.UTF_8);
    }
}
