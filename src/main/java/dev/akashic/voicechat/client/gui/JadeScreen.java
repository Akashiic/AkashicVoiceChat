package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;

/** Transparent voice menus. Sample the live scene before painting any controls. */
public abstract class JadeScreen extends GuiScreen {

    protected int menuHeight() {
        return Math.min(height, 240);
    }

    protected final int top() {
        return (height - menuHeight()) / 2;
    }

    protected final int bottom() {
        return top() + menuHeight();
    }

    private int contentWidth;

    protected final void paragraph(String text, int centerY, int color, int maxLines) {
        java.util.List<String> lines = fontRendererObj.listFormattedStringToWidth(text, contentWidth);
        int count = Math.min(lines.size(), maxLines);
        for (int i = 0; i < count; i++) {
            String line = lines.get(i);
            if (i == count - 1 && lines.size() > count)
                line = fontRendererObj.trimStringToWidth(line, contentWidth - 8) + "...";
            drawCenteredString(fontRendererObj, line, width / 2, centerY - count * 6 + 2 + i * 12, color);
        }
    }

    protected final void sheet(String title, Icon icon, int preferredWidth) {
        drawDefaultBackground();
        int cx = width / 2, half = Math.min(width - 8, preferredWidth) / 2;
        contentWidth = Math.max(40, half * 2 - 30);
        int x = cx - half, y = top() + 3, right = cx + half, end = bottom() - 3;
        drawRect(x - 2, y - 2, right + 2, end + 2, 0xCC081316);
        drawRect(x, y, right, end, 0xFF76948D);
        drawRect(x + 2, y + 2, right - 2, end - 2, 0xFF253238);
        drawRect(x + 5, y + 25, right - 5, end - 5, 0xFF101B20);
        drawRect(x + 6, y + 26, right - 6, end - 6, 0xFF172327);
        IconRenderer.draw(icon, x + 17, y + 14, 18);
        IconRenderer.drawJade(right - 22, y + 9);
        drawCenteredString(
            fontRendererObj,
            fontRendererObj.trimStringToWidth(title, half * 2 - 65),
            cx,
            y + 10,
            0xFFE4FFF2);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        super.drawScreen(mouseX, mouseY, ticks);
        for (Object value : buttonList) {
            if (value instanceof IconButton && ((IconButton) value).needsTooltip()) {
                drawHoveringText(
                    fontRendererObj.listFormattedStringToWidth(((IconButton) value).displayString, width / 2),
                    mouseX,
                    mouseY,
                    fontRendererObj);
                break;
            }
        }
    }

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
