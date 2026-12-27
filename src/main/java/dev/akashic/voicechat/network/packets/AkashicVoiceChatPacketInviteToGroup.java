package dev.akashic.voicechat.network.packets;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketInviteToGroup implements IMessage {

    private UUID groupId;
    private UUID targetId;

    public AkashicVoiceChatPacketInviteToGroup() {}

    public AkashicVoiceChatPacketInviteToGroup(UUID groupId, UUID targetId) {
        this.groupId = groupId;
        this.targetId = targetId;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        groupId = new UUID(buf.readLong(), buf.readLong());
        targetId = new UUID(buf.readLong(), buf.readLong());
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(groupId.getMostSignificantBits());
        buf.writeLong(groupId.getLeastSignificantBits());
        buf.writeLong(targetId.getMostSignificantBits());
        buf.writeLong(targetId.getLeastSignificantBits());
    }

    public static class Handler implements IMessageHandler<AkashicVoiceChatPacketInviteToGroup, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketInviteToGroup msg, MessageContext ctx) {
            EntityPlayerMP inviter = ctx.getServerHandler().playerEntity;
            GroupRegistryHolder.submit(inviter, groups -> groups.invite(inviter, msg.groupId, msg.targetId));
            return null;
        }
    }
}
