package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/** Transparent voice menus. Sample the live scene before painting any controls. */
public abstract class JadeScreen extends GuiScreen {

    private int texture, sceneWidth, sceneHeight;
    private long opened;

    static float fade(long elapsedNanos) {
        float t = Math.max(0F, Math.min(1F, elapsedNanos / 180_000_000F));
        return t * t * (3F - 2F * t);
    }

    @Override
    public final void drawDefaultBackground() {
        if (mc.theWorld == null || !GLContext.getCapabilities().OpenGL30) return;
        int w = mc.displayWidth, h = mc.displayHeight;
        if (w < 4 || h < 4 || GL11.glGetInteger(GL13.GL_SAMPLES) > 0) return;
        long now = System.nanoTime();
        if (opened == 0L) opened = now;
        float amount = fade(now - opened);
        if (amount == 0F) return;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (texture == 0) texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            if (w != sceneWidth || h != sceneHeight) {
                // Only two reduction levels. RGB keeps the blend independent of the world's alpha.
                parameter(GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                parameter(GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                parameter(GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                parameter(GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                parameter(GL12.GL_TEXTURE_MAX_LEVEL, 2);
                GL11.glCopyTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, 0, 0, w, h, 0);
                sceneWidth = w;
                sceneHeight = h;
            } else {
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            }
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            GL11.glTexParameterf(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MIN_LOD, 2F * amount);
            GL11.glColor4f(1F, 1F, 1F, amount);
            Tessellator quad = Tessellator.instance;
            quad.startDrawingQuads();
            quad.addVertexWithUV(0, height, 0, 0, 0);
            quad.addVertexWithUV(width, height, 0, 1, 0);
            quad.addVertexWithUV(width, 0, 0, 1, 1);
            quad.addVertexWithUV(0, 0, 0, 0, 1);
            quad.draw();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void parameter(int key, int value) {
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, key, value);
    }

    @Override
    public void onGuiClosed() {
        if (texture != 0) GL11.glDeleteTextures(texture);
        texture = sceneWidth = sceneHeight = 0;
        opened = 0L;
        super.onGuiClosed();
    }
}
