package dev.akashic.voicechat.client.gui.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

public class ThresholdSlider extends JadeSlider {

    private static final double MIN_DB = -80.0;
    private static final double MAX_DB = 0.0;

    private double valueDb;
    private boolean dragging;

    public ThresholdSlider(int id, int x, int y, int w, int h, double initialDb) {
        super(id, x, y, w, h);
        this.valueDb = clamp(initialDb);
        this.displayString = render();
    }

    public double getValue() {
        return valueDb;
    }

    private double clamp(double db) {
        return Math.max(MIN_DB, Math.min(MAX_DB, db));
    }

    private String render() {
        return I18n.format("akashicvoicechat.gui.set.threshold") + ": " + ((int) Math.round(valueDb)) + " dB";
    }

    @Override
    public int getHoverState(boolean hover) {
        return 0;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        if (dragging) updateFromMouse(mouseX);
        paint(mc, (valueDb - MIN_DB) / (MAX_DB - MIN_DB), mouseX, mouseY);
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
        valueDb = MIN_DB + frac * (MAX_DB - MIN_DB);
        displayString = render();
    }
}
