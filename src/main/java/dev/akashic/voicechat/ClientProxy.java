package dev.akashic.voicechat;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import dev.akashic.voicechat.client.AvStatsCommand;
import dev.akashic.voicechat.client.ClientVoiceBootstrap;
import dev.akashic.voicechat.client.keybinds.AkashicVoiceChatKeybinds;
import dev.akashic.voicechat.client.keybinds.PttInputBridge;
import dev.akashic.voicechat.client.playback.SpeakerPreferences;
import dev.akashic.voicechat.client.render.MicHudOverlay;
import dev.akashic.voicechat.client.render.SpeakerOverlay;
import dev.akashic.voicechat.config.LegacySettings;

public class ClientProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        LegacySettings.importKeys(new File(Minecraft.getMinecraft().mcDataDir, "options.txt"));
        SpeakerPreferences.share(
            event.getSuggestedConfigurationFile()
                .toPath()
                .resolveSibling("akashicvoicechat-players.txt"));
    }

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        AkashicVoiceChatKeybinds.register();
        ClientVoiceBootstrap.install();
        ClientCommandHandler.instance.registerCommand(new AvStatsCommand());
        MinecraftForge.EVENT_BUS.register(new SpeakerOverlay());
        MinecraftForge.EVENT_BUS.register(new MicHudOverlay());
        PttInputBridge pttInput = new PttInputBridge();
        MinecraftForge.EVENT_BUS.register(pttInput);
        FMLCommonHandler.instance()
            .bus()
            .register(pttInput);
    }
}
