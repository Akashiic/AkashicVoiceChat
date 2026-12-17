package dev.akashic.voicechat.client.gui.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

abstract class JadeSlider extends GuiButton {

    JadeSlider(int id, int x, int y, int w, int h) {
        super(id, x, y, w, h, "");
    }

    protected final void paint(Minecraft mc, double fraction, int mx, int my) {
        int x = xPosition, y = yPosition;
        int thumb = x + 4 + (int) Math.round((width - 8) * fraction);
        field_146123_n = mx >= x && mx < x + width && my >= y && my < y + height;
        drawRect(x, y, x + width, y + height, 0xFF223238);
        int line = y + height - 4;
        drawRect(x + 4, line, x + width - 4, line + 2, 0xFF455B5E);
        drawRect(x + 4, line, thumb, line + 2, 0xFF53D695);
        drawRect(thumb - 2, line - 2, thumb + 2, line + 4, field_146123_n ? 0xFF89F4C3 : 0xFFDBEFE7);
        int sep = displayString.lastIndexOf(": ");
        String value = displayString.substring(sep + 2);
        int right = x + width - 5 - mc.fontRenderer.getStringWidth(value);
        int labelY = y + (height - 13) / 2;
        mc.fontRenderer.drawStringWithShadow(
            mc.fontRenderer.trimStringToWidth(displayString.substring(0, sep), right - x - 10),
            x + 5,
            labelY,
            0xFFE9F5F0);
        mc.fontRenderer.drawStringWithShadow(value, right, labelY, 0xFF84EFB9);
    }
}
