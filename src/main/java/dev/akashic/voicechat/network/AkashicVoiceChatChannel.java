package dev.akashic.voicechat.network;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import dev.akashic.voicechat.common.AkashicVoiceChatIdentity;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketCreateGroup;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketGroupStateSync;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteNotify;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteResponse;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteToGroup;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketLeaveGroup;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRebootstrap;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRequestSecret;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRosterSync;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketSecret;

public final class AkashicVoiceChatChannel {

    public static final String CHANNEL_NAME = AkashicVoiceChatIdentity.CHANNEL;

    private static SimpleNetworkWrapper channel;

    private AkashicVoiceChatChannel() {}

    public static void init() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL_NAME);

        // C → S
        channel.registerMessage(
            AkashicVoiceChatPacketRequestSecret.Handler.class,
            AkashicVoiceChatPacketRequestSecret.class,
            0,
            Side.SERVER);
        channel.registerMessage(
            AkashicVoiceChatPacketCreateGroup.Handler.class,
            AkashicVoiceChatPacketCreateGroup.class,
            2,
            Side.SERVER);
        channel.registerMessage(
            AkashicVoiceChatPacketInviteToGroup.Handler.class,
            AkashicVoiceChatPacketInviteToGroup.class,
            3,
            Side.SERVER);
        channel.registerMessage(
            AkashicVoiceChatPacketInviteResponse.Handler.class,
            AkashicVoiceChatPacketInviteResponse.class,
            4,
            Side.SERVER);
        channel.registerMessage(
            AkashicVoiceChatPacketLeaveGroup.Handler.class,
            AkashicVoiceChatPacketLeaveGroup.class,
            5,
            Side.SERVER);

        // S → C
        channel.registerMessage(
            AkashicVoiceChatPacketSecret.Handler.class,
            AkashicVoiceChatPacketSecret.class,
            1,
            Side.CLIENT);
        channel.registerMessage(
            AkashicVoiceChatPacketInviteNotify.Handler.class,
            AkashicVoiceChatPacketInviteNotify.class,
            6,
            Side.CLIENT);
        channel.registerMessage(
            AkashicVoiceChatPacketGroupStateSync.Handler.class,
            AkashicVoiceChatPacketGroupStateSync.class,
            7,
            Side.CLIENT);
        channel.registerMessage(
            AkashicVoiceChatPacketRosterSync.Handler.class,
            AkashicVoiceChatPacketRosterSync.class,
            8,
            Side.CLIENT);
        channel.registerMessage(
            AkashicVoiceChatPacketRebootstrap.Handler.class,
            AkashicVoiceChatPacketRebootstrap.class,
            9,
            Side.CLIENT);
    }

    public static SimpleNetworkWrapper get() {
        if (channel == null) {
            throw new IllegalStateException("AkashicVoiceChatChannel not initialized");
        }
        return channel;
    }
}
