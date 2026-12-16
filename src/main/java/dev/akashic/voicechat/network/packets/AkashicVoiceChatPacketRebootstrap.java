package dev.akashic.voicechat.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.client.ClientVoiceBootstrap;
import io.netty.buffer.ByteBuf;

public final class AkashicVoiceChatPacketRebootstrap implements IMessage {

    public AkashicVoiceChatPacketRebootstrap() {}

    @Override
    public void fromBytes(ByteBuf buf) {}

    @Override
    public void toBytes(ByteBuf buf) {}

    public static final class Handler implements IMessageHandler<AkashicVoiceChatPacketRebootstrap, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketRebootstrap message, MessageContext context) {
            ClientVoiceBootstrap.requestRebootstrap();
            return null;
        }
    }
}
