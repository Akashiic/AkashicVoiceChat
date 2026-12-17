package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;
import dev.akashic.voicechat.config.VoiceQualityPreset;

/** Changes only local encoder targets and the existing high-pass option; never opens a microphone. */
public final class GuiVoiceQuality extends JadeScreen {

    private static final VoiceQualityPreset[] PRESETS = VoiceQualityPreset.values();
    private static final int FILTER = 100, BACK = 101;
    private final GuiScreen parent;
    private final GuiButton[] presetButtons = new GuiButton[PRESETS.length];
    private GuiButton filterButton;
    private boolean compact;
    private boolean saveFailed;

    public GuiVoiceQuality(GuiScreen parent) {
        this.parent = parent;
    }

    private static String text(String key, Object... args) {
        return I18n.format("akashicvoicechat.gui.quality." + key, args);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        compact = width < 320 || height < 230;
        buttonList.add(
            new IconButton(BACK, width / 2 - 50, bottom() - 31, 100, 20, I18n.format("akashicvoicechat.gui.back")));
        if (compact) return;
        int panelWidth = Math.min(360, width - 32);
        int left = (width - panelWidth) / 2;
        int cell = (panelWidth - 6) / 2;
        for (int i = 0; i < PRESETS.length; i++) {
            VoiceQualityPreset preset = PRESETS[i];
            presetButtons[i] = new IconButton(
                i,
                left + (i % 2) * (cell + 6),
                top() + 54 + (i / 2) * 26,
                cell,
                22,
                text(preset.id()) + " - " + preset.bitrate() / 1000 + " kbit/s");
            buttonList.add(presetButtons[i]);
        }
        filterButton = new IconButton(FILTER, left, top() + 139, panelWidth, 22, "");
        buttonList.add(filterButton);
        updateLabels();
    }

    private void updateLabels() {
        if (compact) return;
        int rate = AkashicVoiceChatConfig.opusBitrate();
        for (int i = 0; i < PRESETS.length; i++) {
            presetButtons[i].enabled = rate != PRESETS[i].bitrate();
            ((IconButton) presetButtons[i]).selected(!presetButtons[i].enabled);
        }
        filterButton.displayString = text("filter") + ": "
            + I18n.format(AkashicVoiceChatConfig.noiseSuppression() ? "options.on" : "options.off");
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        if (button.id == BACK) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (compact) return;
        if (button.id >= 0 && button.id < PRESETS.length) AkashicVoiceChatConfig.setVoiceQuality(PRESETS[button.id]);
        else if (button.id == FILTER)
            AkashicVoiceChatConfig.setNoiseSuppression(!AkashicVoiceChatConfig.noiseSuppression());
        else return;
        try {
            AkashicVoiceChatConfig.save();
            saveFailed = false;
        } catch (RuntimeException failure) {
            saveFailed = true;
            AkashicVoiceChat.LOG.warn("Voice quality changed in memory; config save failed", failure);
        }
        updateLabels();
    }

    @Override
    public void updateScreen() {
        updateLabels();
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == 1) mc.displayGuiScreen(parent);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int x, int y, float partialTicks) {
        sheet(text("title"), Icon.QUALITY, 384);

        if (compact) {
            drawCenteredString(fontRendererObj, text("small"), width / 2, height / 2, 0xFFCCCCCC);
        } else {
            VoiceQualityPreset preset = AkashicVoiceChatConfig.voiceQuality();
            drawCenteredString(
                fontRendererObj,
                text("current", text(preset != null ? preset.id() : "custom"), AkashicVoiceChatConfig.opusBitrate()),
                width / 2,
                top() + 37,
                0xFF84EFB9);
            drawCenteredString(fontRendererObj, text("apply"), width / 2, top() + 112, 0xFFC6DFDA);
            drawCenteredString(fontRendererObj, text("format"), width / 2, top() + 125, 0xFFB2CDCB);
            drawCenteredString(fontRendererObj, text("filterHelp"), width / 2, top() + 168, 0xFFC6DFDA);
            drawCenteredString(fontRendererObj, text("notDenoiser"), width / 2, top() + 181, 0xFFB2CDCB);
            if (saveFailed)
                drawCenteredString(fontRendererObj, text("saveFailed"), width / 2, bottom() - 39, 0xFFFF7777);
        }
        super.drawScreen(x, y, partialTicks);
    }
}
