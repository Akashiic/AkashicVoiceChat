package dev.akashic.voicechat.client.gui.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/** Both 4 x 4 atlases follow the same row order as the editable SVG sheets in docs/design. */
public final class IconRenderer {

    public enum Icon {
        MIC,
        HEADPHONES,
        VOLUME,
        GROUP,
        SETTINGS,
        QUALITY,
        TOUCH,
        CROWN,
        MIC_OFF,
        HEADPHONES_OFF,
        VOLUME_OFF,
        TALK,
        OFFLINE,
        INVITE,
        LEAVE,
        CLOSE
    }

    private static final ResourceLocation BRISA = texture("brisa");
    private static final ResourceLocation GELO = texture("gelo");
    private static final ResourceLocation JADE = texture("jade");

    private IconRenderer() {}

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(AkashicVoiceChat.MODID, "textures/gui/" + name + ".png");
    }

    public static void draw(Icon icon, int cx, int cy, int size) {
        int index = icon.ordinal();
        ResourceLocation atlas = AkashicVoiceChatConfig.useGeloIcons() ? GELO : BRISA;
        blit(atlas, cx - size / 2, cy - size / 2, size, size, index % 4 * 32, index / 4 * 32, 32, 32, 128, 128);
    }

    public static void drawJade(int x, int y) {
        blit(JADE, x, y, 12, 11, 0, 0, 12, 11, 12, 11);
    }

    private static void blit(ResourceLocation texture, int x, int y, int w, int h, int u, int v, int sw, int sh, int tw,
        int th) {
        // The same glyphs are used inside world-space nameplates and the 2D GUI.
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1F, 1F, 1F, 1F);
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(texture);
            Gui.func_152125_a(x, y, u, v, sw, sh, w, h, tw, th);
        } finally {
            GL11.glPopAttrib();
        }
    }

    public static void drawMic(int cx, int cy, int size, boolean muted) {
        draw(muted ? Icon.MIC_OFF : Icon.MIC, cx, cy, size);
    }

    public static void drawTalkingMic(int cx, int cy, int size) {
        draw(Icon.TALK, cx, cy, size);
    }

    public static void drawConnect(int cx, int cy, int size) {
        draw(Icon.OFFLINE, cx, cy, size);
    }
}
