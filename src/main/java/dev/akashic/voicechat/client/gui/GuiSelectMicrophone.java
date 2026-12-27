package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.LevelMeterWidget;

public class GuiSelectMicrophone extends JadeScreen {

    private final GuiScreen parent;
    private MicrophoneChoice choice;
    private MicLevelMonitor monitor;
    private LevelMeterWidget meter;

    public GuiSelectMicrophone(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    protected int menuHeight() {
        return Math.min(height, 218);
    }

    @Override
    public void initGui() {
        if (choice == null) choice = new MicrophoneChoice();

        buttonList.clear();
        int cx = width / 2;
        buttonList.add(new IconButton(0, cx - 130, height / 2 - 10, 30, 20, "<"));
        buttonList.add(new IconButton(1, cx + 100, height / 2 - 10, 30, 20, ">"));
        buttonList.add(new IconButton(2, cx - 50, bottom() - 34, 100, 20, I18n.format("akashicvoicechat.gui.done")));

        meter = new LevelMeterWidget(cx - 100, height / 2 + 30, 200, 12);
        startMonitor();
    }

    private void startMonitor() {
        stopMonitor();
        monitor = new MicLevelMonitor(choice.id());
        monitor.start();
    }

    private void stopMonitor() {
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        switch (btn.id) {
            case 0:
                choice.step(-1);
                startMonitor();
                break;
            case 1:
                choice.step(1);
                startMonitor();
                break;
            case 2:
                stopMonitor();
                choice.apply();
                close();
                break;
            default:
                break;
        }
    }

    private void close() {
        stopMonitor();
        mc.displayGuiScreen(parent);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        stopMonitor();
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == org.lwjgl.input.Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        sheet(I18n.format("akashicvoicechat.gui.set.selectMic"), Icon.MIC, 332);
        int cx = width / 2;

        paragraph(choice.label(), height / 2 - 36, 0xFFFFFFFF, 3);
        drawCenteredString(
            fontRendererObj,
            I18n.format("akashicvoicechat.gui.wizard.testHint"),
            cx,
            height / 2 + 15,
            0xFFB2CDCB);

        drawCenteredString(fontRendererObj, choice.position(), cx, height / 2 - 4, 0xFF84EFB9);
        if (meter != null && monitor != null) meter.draw(monitor.latestRms());
        String inUse = monitor != null ? MicrophoneChoice.inUse(monitor) : null;
        if (monitor != null && monitor.error() != null) {
            paragraph(monitor.error(), height / 2 + 58, 0xFFFF8877, 2);
        } else if (inUse != null) {
            paragraph(inUse, height / 2 + 58, 0xFFB2CDCB, 2);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
