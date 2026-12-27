package dev.akashic.voicechat;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.akashic.voicechat.server.PlayerStateRegistry;
import dev.akashic.voicechat.server.SecretRegistry;
import dev.akashic.voicechat.server.VoiceServer;
import dev.akashic.voicechat.server.VoiceServerHolder;
import dev.akashic.voicechat.server.agent.LegacyGatewayAgentHolder;
import dev.akashic.voicechat.server.groups.GroupRegistry;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import dev.akashic.voicechat.server.groups.GroupRequests;

public class CommonEvents {

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        GroupRegistry registry = GroupRegistryHolder.get();
        if (registry != null) {
            registry.sendStateTo(event.player.getUniqueID());
            registry.broadcastRoster();
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LegacyGatewayAgentHolder.removeLocalIdentity(event.player.getCommandSenderName(), event.player.getUniqueID());
        SecretRegistry.invalidate(event.player.getUniqueID());
        PlayerStateRegistry.remove(event.player.getUniqueID());
        VoiceServer server = VoiceServerHolder.get();
        if (server != null) {
            server.disconnectPlayer(event.player.getUniqueID());
        }
        GroupRequests.INSTANCE.forget(event.player.getUniqueID());
        GroupRegistry registry = GroupRegistryHolder.get();
        if (registry != null) {
            registry.onPlayerLogout(event.player.getUniqueID());
            // Broadcast updated roster (one fewer name).
            registry.broadcastRoster(event.player.getUniqueID());
        }
        AkashicVoiceChat.LOG.info("Cleaned up voice state for {}", event.player.getCommandSenderName());
    }

    @SuppressWarnings("unchecked")
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;
        GroupRegistry registry = GroupRegistryHolder.get();
        GroupRequests.INSTANCE.runNext();
        if (registry != null) registry.maintenanceTick();
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        for (EntityPlayerMP p : players) {
            PlayerStateRegistry.update(p.getUniqueID(), p.dimension, p.posX, p.posY, p.posZ, p.posY + p.getEyeHeight());
            LegacyGatewayAgentHolder.updateLocalIdentity(p.getCommandSenderName(), p.getUniqueID());
        }
    }
}
