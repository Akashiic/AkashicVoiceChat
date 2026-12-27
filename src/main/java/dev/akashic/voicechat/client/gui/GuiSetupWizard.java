package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.LevelMeterWidget;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public class GuiSetupWizard extends JadeScreen {

    private static final int BTN_PREV = 0;
    private static final int BTN_NEXT = 1;
    private static final int BTN_DONE = 2;
    private static final int BTN_CANCEL = 3;

    private MicrophoneChoice choice;
    private MicLevelMonitor monitor;
    private LevelMeterWidget meter;

    @Override
    public void initGui() {
        if (choice == null) choice = new MicrophoneChoice();

        int cx = width / 2;
        buttonList.clear();
        buttonList.add(new IconButton(BTN_PREV, cx - 130, height / 2 - 10, 30, 20, "<"));
        buttonList.add(new IconButton(BTN_NEXT, cx + 100, height / 2 - 10, 30, 20, ">"));
        buttonList
            .add(new IconButton(BTN_DONE, cx - 100, bottom() - 40, 90, 20, I18n.format("akashicvoicechat.gui.done")));
        buttonList.add(
            new IconButton(BTN_CANCEL, cx + 10, bottom() - 40, 90, 20, I18n.format("akashicvoicechat.gui.cancel")));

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
            case BTN_PREV:
                choice.step(-1);
                startMonitor();
                break;
            case BTN_NEXT:
                choice.step(1);
                startMonitor();
                break;
            case BTN_DONE:
                stopMonitor();
                AkashicVoiceChatConfig.setFirstRunComplete(true);
                choice.apply();
                close();
                break;
            case BTN_CANCEL:
                AkashicVoiceChatConfig.setFirstRunComplete(true); // don't keep popping the wizard
                AkashicVoiceChatConfig.save();
                close();
                break;
            default:
                break;
        }
    }

    private void close() {
        stopMonitor();
        mc.displayGuiScreen(null);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        stopMonitor();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        sheet(I18n.format("akashicvoicechat.gui.wizard.title"), Icon.MIC, 356);
        int cx = width / 2;

        paragraph(I18n.format("akashicvoicechat.gui.wizard.subtitle"), top() + 52, 0xFFB2CDCB, 2);
        paragraph(
            I18n.format("akashicvoicechat.gui.wizard.device") + ": " + choice.label(),
            height / 2 - 32,
            0xFFFFFFFF,
            2);

        drawCenteredString(
            fontRendererObj,
            I18n.format("akashicvoicechat.gui.wizard.testHint"),
            cx,
            height / 2 + 15,
            0xFFB2CDCB);

        drawCenteredString(fontRendererObj, choice.position(), cx, height / 2 - 4, 0xFF84EFB9);
        if (meter != null && monitor != null) {
            meter.draw(monitor.latestRms());
        }
        String inUse = monitor != null ? MicrophoneChoice.inUse(monitor) : null;
        if (monitor != null && monitor.error() != null) {
            paragraph(monitor.error(), height / 2 + 62, 0xFFFF6644, 2);
        } else if (inUse != null) {
            paragraph(inUse, height / 2 + 62, 0xFFB2CDCB, 2);
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
