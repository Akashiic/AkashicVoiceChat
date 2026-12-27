package dev.akashic.voicechat.network.packets;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketCreateGroup implements IMessage {

    private String name;

    public AkashicVoiceChatPacketCreateGroup() {}

    public AkashicVoiceChatPacketCreateGroup(String name) {
        this.name = name;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        name = GroupSnapshot.readString(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        GroupSnapshot.writeString(buf, name);
    }

    public static class Handler implements IMessageHandler<AkashicVoiceChatPacketCreateGroup, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketCreateGroup msg, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            GroupRegistryHolder.submit(
                player,
                groups -> groups.createGroup(player.getUniqueID(), player.getCommandSenderName(), msg.name));
            return null;
        }
    }
}
