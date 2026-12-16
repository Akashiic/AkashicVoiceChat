package dev.akashic.voicechat.network.packets;

import java.util.UUID;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.client.groups.PendingInviteQueue;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketInviteNotify implements IMessage {

    private UUID groupId;
    private String groupName;
    private UUID inviterId;
    private String inviterName;

    public AkashicVoiceChatPacketInviteNotify() {}

    public AkashicVoiceChatPacketInviteNotify(UUID groupId, String groupName, UUID inviterId, String inviterName) {
        this.groupId = groupId;
        this.groupName = groupName;
        this.inviterId = inviterId;
        this.inviterName = inviterName;
    }

    public UUID getGroupId() {
        return groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public UUID getInviterId() {
        return inviterId;
    }

    public String getInviterName() {
        return inviterName;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        groupId = new UUID(buf.readLong(), buf.readLong());
        groupName = GroupSnapshot.readString(buf);
        inviterId = new UUID(buf.readLong(), buf.readLong());
        inviterName = GroupSnapshot.readString(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(groupId.getMostSignificantBits());
        buf.writeLong(groupId.getLeastSignificantBits());
        GroupSnapshot.writeString(buf, groupName);
        buf.writeLong(inviterId.getMostSignificantBits());
        buf.writeLong(inviterId.getLeastSignificantBits());
        GroupSnapshot.writeString(buf, inviterName);
    }

    public static class Handler implements IMessageHandler<AkashicVoiceChatPacketInviteNotify, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketInviteNotify msg, MessageContext ctx) {
            PendingInviteQueue.enqueue(msg);
            return null;
        }
    }
}
