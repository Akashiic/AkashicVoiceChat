package dev.akashic.voicechat.client.gui.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;

import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;

/** Jade button with a themed glyph. Keeps vanilla button hit testing, sound and Forge events. */
public final class IconButton extends GuiButton {

    private Icon icon;
    private boolean primary;
    private boolean selected;

    public IconButton(int id, int x, int y, int w, int h, String label) {
        this(id, x, y, w, h, null, label);
    }

    public void selected(boolean value) {
        selected = value;
    }

    private boolean clipped;
    private String shortLabel;

    public IconButton(int id, int x, int y, int w, int h, Icon icon, String label) {
        super(id, x, y, w, h, label);
        this.icon = icon;
    }

    public IconButton primary() {
        primary = true;
        return this;
    }

    public IconButton compact(String label) {
        shortLabel = label;
        return this;
    }

    public void setIcon(Icon value) {
        icon = value;
    }

    public boolean needsTooltip() {
        return visible && field_146123_n && clipped;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        int x = xPosition, y = yPosition;
        field_146123_n = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        boolean off = icon == Icon.MIC_OFF || icon == Icon.HEADPHONES_OFF || icon == Icon.VOLUME_OFF;
        int color = off ? 0xFF773848 : primary || selected ? 0xFF246D51 : 0xFF40545B;
        drawRect(x, y, x + width, y + height, enabled && field_146123_n ? 0xFF89F4C3 : 0xFF0C171C);
        drawRect(x + 1, y + 1, x + width - 1, y + height - 1, enabled || selected ? color : 0xFF253237);
        drawRect(x + 1, y + 1, x + width - 1, y + 2, 0x35FFFFFF);
        drawRect(x + 1, y + height - 3, x + width - 1, y + height - 1, 0x44000000);

        FontRenderer font = mc.fontRenderer;
        int size = Math.min(18, Math.min(height, width) - 4);
        String label = displayString;
        if (shortLabel != null && font.getStringWidth(label) + 19 > width) label = shortLabel;
        int available = width - font.getStringWidth(label) - 8;
        size = Math.min(size, Math.max(11, available));
        int offset = icon == null || label.isEmpty() ? 0 : size + 3;
        label = font.trimStringToWidth(label, Math.max(0, width - offset - 5));
        clipped = !displayString.equals(label);
        if (clipped && icon != null && !label.equals(shortLabel)) {
            label = "";
            offset = 0;
        }
        if (selected) drawRect(x + 1, y + 1, x + 4, y + height - 1, 0xFF67FABA);
        int start = x + (width - offset - font.getStringWidth(label)) / 2;
        if (icon != null) {
            IconRenderer.draw(icon, label.isEmpty() ? x + width / 2 : start + size / 2, y + height / 2, size);
        }
        font.drawStringWithShadow(
            label,
            start + offset,
            y + (height - 8) / 2,
            enabled || selected ? 0xFFFFFF : 0x999999);
    }
}
