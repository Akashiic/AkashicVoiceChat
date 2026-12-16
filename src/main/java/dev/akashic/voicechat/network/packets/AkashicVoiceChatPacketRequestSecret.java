package dev.akashic.voicechat.network.packets;

import java.util.Arrays;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.server.SecretRegistry;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketRequestSecret implements IMessage {

    public AkashicVoiceChatPacketRequestSecret() {}

    @Override
    public void fromBytes(ByteBuf buf) {}

    @Override
    public void toBytes(ByteBuf buf) {}

    public static class Handler
        implements IMessageHandler<AkashicVoiceChatPacketRequestSecret, AkashicVoiceChatPacketSecret> {

        @Override
        public AkashicVoiceChatPacketSecret onMessage(AkashicVoiceChatPacketRequestSecret msg, MessageContext ctx) {
            // In Agent mode the Velocity Gateway is the only bootstrap authority.
            // If its route is down, fail closed instead of exposing backend UDP.
            if (AkashicVoiceChatConfig.agentMode()) return null;
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            UUID playerId = player.getUniqueID();
            int port = AkashicVoiceChatConfig.voicePort();
            try (SecretRegistry.Material material = SecretRegistry.getOrCreateMaterial(playerId)) {
                byte[] secret = material.secretCopy();
                try {
                    AkashicVoiceChat.LOG
                        .info("Issued voice bootstrap to {} (port {})", player.getCommandSenderName(), port);
                    return new AkashicVoiceChatPacketSecret(playerId, secret, port, material.sessionId());
                } finally {
                    Arrays.fill(secret, (byte) 0);
                }
            }
        }
    }
}
