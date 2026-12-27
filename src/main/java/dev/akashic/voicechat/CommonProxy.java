package dev.akashic.voicechat;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import dev.akashic.voicechat.command.AvDebugCommand;
import dev.akashic.voicechat.command.AvVoiceCommand;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.server.SecretRegistry;
import dev.akashic.voicechat.server.VoiceServerHolder;
import dev.akashic.voicechat.server.agent.LegacyGatewayAgentHolder;
import dev.akashic.voicechat.server.groups.GroupRegistryHolder;
import dev.akashic.voicechat.server.moderation.VoiceMutes;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        AkashicVoiceChatConfig.load(event.getSuggestedConfigurationFile());
        AkashicVoiceChatChannel.init();
        AkashicVoiceChat.LOG.info(
            "AkashicVoiceChat preInit (version {}, serverMode={}, voicePort={})",
            BuildIdentity.describe(),
            AkashicVoiceChatConfig.serverMode(),
            AkashicVoiceChatConfig.voicePort());
    }

    public void init(FMLInitializationEvent event) {
        FMLCommonHandler.instance()
            .bus()
            .register(new CommonEvents());
    }

    public void postInit(FMLPostInitializationEvent event) {}

    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new AvDebugCommand());
        if (AkashicVoiceChatConfig.agentMode()) {
            VoiceServerHolder.stop();
            LegacyGatewayAgentHolder.startConfigured();
        } else {
            LegacyGatewayAgentHolder.stop();
            // Behind a Gateway the proxy has this command, and it is the Gateway that passes the voice on.
            event.registerServerCommand(new AvVoiceCommand());
            VoiceServerHolder.start(AkashicVoiceChatConfig.voicePort());
        }
    }

    public void serverStarted(FMLServerStartedEvent event) {
        // World data is available now.
        GroupRegistryHolder.initFromOverworld();
        VoiceMutes.loadFromOverworld();
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        VoiceServerHolder.stop();
        LegacyGatewayAgentHolder.stop();
        SecretRegistry.clear();
        GroupRegistryHolder.clear();
        VoiceMutes.unload();
    }
}
