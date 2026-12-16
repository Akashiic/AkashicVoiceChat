package dev.akashic.voicechat.network.packets;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import dev.akashic.voicechat.client.groups.ClientGroupCache;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import io.netty.buffer.ByteBuf;

public class AkashicVoiceChatPacketGroupStateSync implements IMessage {

    private List<GroupSnapshot> groups;

    public AkashicVoiceChatPacketGroupStateSync() {}

    public AkashicVoiceChatPacketGroupStateSync(List<GroupSnapshot> groups) {
        this.groups = groups;
    }

    public List<GroupSnapshot> getGroups() {
        return groups;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int n = buf.readShort() & 0xFFFF;
        groups = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            groups.add(GroupSnapshot.read(buf));
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeShort(groups.size());
        for (GroupSnapshot g : groups) g.write(buf);
    }

    public static class Handler implements IMessageHandler<AkashicVoiceChatPacketGroupStateSync, IMessage> {

        @Override
        public IMessage onMessage(AkashicVoiceChatPacketGroupStateSync msg, MessageContext ctx) {
            ClientGroupCache.update(msg.groups);
            return null;
        }
    }
}
