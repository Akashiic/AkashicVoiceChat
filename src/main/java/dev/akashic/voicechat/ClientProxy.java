package dev.akashic.voicechat;

import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import dev.akashic.voicechat.client.AvStatsCommand;
import dev.akashic.voicechat.client.ClientVoiceBootstrap;
import dev.akashic.voicechat.client.keybinds.AkashicVoiceChatKeybinds;
import dev.akashic.voicechat.client.keybinds.PttInputBridge;
import dev.akashic.voicechat.client.render.MicHudOverlay;
import dev.akashic.voicechat.client.render.SpeakerOverlay;

public class ClientProxy extends CommonProxy {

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
        FMLCommonHandler.instance()
            .bus()
            .register(new ClientEvents());
    }
}
