package dev.akashic.voicechat.network.packets;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketLeaveGroup implements IMessage {

    private UUID groupId;

    public AkashicVoiceChatPacketLeaveGroup() {}

    public AkashicVoiceChatPacketLeaveGroup(UUID groupId) {
        this.groupId = groupId;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        groupId = new UUID(buf.readLong(), buf.readLong());
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(groupId.getMostSignificantBits());
        buf.writeLong(groupId.getLeastSignificantBits());
    }

    public static class Handler implements IMessageHandler<AkashicVoiceChatPacketLeaveGroup, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketLeaveGroup msg, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            GroupRegistryHolder.submit(player, groups -> groups.leaveGroup(player, msg.groupId));
            return null;
        }
    }
}
