package dev.akashic.voicechat.client.keybinds;

import net.minecraft.client.settings.KeyBinding;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.client.registry.ClientRegistry;

public final class AkashicVoiceChatKeybinds {

    public static final String CATEGORY = "key.akashicvoicechat.category";

    public static final KeyBinding PTT = new KeyBinding("key.akashicvoicechat.ptt", Keyboard.KEY_V, CATEGORY);
    public static final KeyBinding MUTE_TOGGLE = new KeyBinding("key.akashicvoicechat.mute", Keyboard.KEY_N, CATEGORY);
    public static final KeyBinding OPEN_SETTINGS = new KeyBinding(
        "key.akashicvoicechat.openSettings",
        Keyboard.KEY_O,
        CATEGORY);

    private AkashicVoiceChatKeybinds() {}

    public static void register() {
        ClientRegistry.registerKeyBinding(PTT);
        ClientRegistry.registerKeyBinding(MUTE_TOGGLE);
        ClientRegistry.registerKeyBinding(OPEN_SETTINGS);
    }
}
