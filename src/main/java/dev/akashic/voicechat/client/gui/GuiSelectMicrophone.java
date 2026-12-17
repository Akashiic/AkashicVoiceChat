package dev.akashic.voicechat.client.gui;

import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.audio.MicLevelMonitor;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureBackends;
import dev.akashic.voicechat.client.audio.capture.AudioCaptureDeviceInfo;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.LevelMeterWidget;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

public class GuiSelectMicrophone extends JadeScreen {

    private final GuiScreen parent;
    private List<AudioCaptureDeviceInfo> devices;
    private int selectedIndex = -1;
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
        devices = AudioCaptureBackends.listDevices();
        String saved = AkashicVoiceChatConfig.selectedMicDevice();
        selectedIndex = -1;
        for (int i = 0; i < devices.size(); i++) {
            if (saved != null && saved.equals(
                devices.get(i)
                    .id())) {
                selectedIndex = i;
                break;
            }
        }
        if (selectedIndex == -1 && !devices.isEmpty()) selectedIndex = 0;

        buttonList.clear();
        int cx = width / 2;
        buttonList.add(new IconButton(0, cx - 130, height / 2 - 10, 30, 20, "<"));
        buttonList.add(new IconButton(1, cx + 100, height / 2 - 10, 30, 20, ">"));
        buttonList.add(new IconButton(2, cx - 50, bottom() - 34, 100, 20, I18n.format("akashicvoicechat.gui.done")));

        meter = new LevelMeterWidget(cx - 100, height / 2 + 30, 200, 12);
        startMonitor();
    }

    private void startMonitor() {
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
        String deviceId = (selectedIndex >= 0 && selectedIndex < devices.size()) ? devices.get(selectedIndex)
            .id() : "";
        monitor = new MicLevelMonitor(deviceId);
        monitor.start();
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (devices.isEmpty()) {
            if (btn.id == 2) close();
            return;
        }
        switch (btn.id) {
            case 0:
                selectedIndex = (selectedIndex - 1 + devices.size()) % devices.size();
                startMonitor();
                break;
            case 1:
                selectedIndex = (selectedIndex + 1) % devices.size();
                startMonitor();
                break;
            case 2:
                save();
                close();
                break;
            default:
                break;
        }
    }

    private void save() {
        String deviceId = (selectedIndex >= 0 && selectedIndex < devices.size()) ? devices.get(selectedIndex)
            .id() : "";
        AkashicVoiceChatConfig.setSelectedMicDevice(deviceId);
        AkashicVoiceChatConfig.save();
        dev.akashic.voicechat.client.VoiceClientHolder.notifyMicChanged();
    }

    private void close() {
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
        mc.displayGuiScreen(parent);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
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

        String name = I18n.format("akashicvoicechat.gui.wizard.noMics");
        if (selectedIndex >= 0 && selectedIndex < devices.size()) {
            AudioCaptureDeviceInfo device = devices.get(selectedIndex);
            name = device.id()
                .isEmpty() ? I18n.format("akashicvoicechat.gui.set.speakerUnknown") : device.displayName();
        }
        paragraph(name, height / 2 - 36, 0xFFFFFFFF, 3);
        drawCenteredString(
            fontRendererObj,
            I18n.format("akashicvoicechat.gui.wizard.testHint"),
            cx,
            height / 2 + 15,
            0xFFB2CDCB);

        drawCenteredString(
            fontRendererObj,
            (selectedIndex + 1) + " / " + devices.size(),
            cx,
            height / 2 - 4,
            0xFF84EFB9);
        if (meter != null && monitor != null) meter.draw(monitor.latestRms());
        if (monitor != null && monitor.error() != null) {
            paragraph(monitor.error(), height / 2 + 58, 0xFFFF8877, 2);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
