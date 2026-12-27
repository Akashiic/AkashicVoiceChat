package dev.akashic.voicechat.client.gui.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

public class PercentSlider extends JadeSlider {

    private final String labelKey;
    private final double min;
    private final double max;
    private double value;
    private boolean dragging;

    public PercentSlider(int id, int x, int y, int w, int h, String labelKey, double initial, double min, double max) {
        super(id, x, y, w, h);
        this.labelKey = labelKey;
        this.min = min;
        this.max = max;
        this.value = clamp(initial);
        this.displayString = render();
    }

    public double getValue() {
        return value;
    }

    public void setValue(double v) {
        value = clamp(v);
        displayString = render();
    }

    /** Shows {@code state} in place of the percentage and holds the slider still, or lets go of it with null. */
    public void hold(String state) {
        enabled = state == null;
        if (state != null) dragging = false;
        displayString = state == null ? render() : I18n.format(labelKey) + ": " + state;
    }

    private double clamp(double v) {
        return Math.max(min, Math.min(max, v));
    }

    private String render() {
        return I18n.format(labelKey) + ": " + ((int) Math.round((value / 1.0) * 100)) + "%";
    }

    @Override
    public int getHoverState(boolean hover) {
        return 0;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        if (dragging) updateFromMouse(mouseX);
        paint(mc, (value - min) / (max - min), mouseX, mouseY);
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        if (super.mousePressed(mc, mouseX, mouseY)) {
            dragging = true;
            updateFromMouse(mouseX);
            return true;
        }
        return false;
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY) {
        dragging = false;
    }

    private void updateFromMouse(int mouseX) {
        double frac = (mouseX - (xPosition + 4)) / (double) (width - 8);
        if (frac < 0) frac = 0;
        if (frac > 1) frac = 1;
        value = min + frac * (max - min);
        displayString = render();
    }
}
