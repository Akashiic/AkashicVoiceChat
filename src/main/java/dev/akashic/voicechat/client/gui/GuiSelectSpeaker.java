package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.playback.AudioPlayback;

/** Shows the auto-follow output endpoint and live recovery state. */
public class GuiSelectSpeaker extends JadeScreen {

    private final GuiScreen parent;

    public GuiSelectSpeaker(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    protected int menuHeight() {
        return Math.min(height, 188);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        buttonList
            .add(new IconButton(0, width / 2 - 50, bottom() - 34, 100, 20, I18n.format("akashicvoicechat.gui.done")));
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (btn.id == 0) mc.displayGuiScreen(parent);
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
        sheet(I18n.format("akashicvoicechat.gui.set.selectSpeaker"), Icon.HEADPHONES, 374);
        AudioPlayback playback = AudioPlayback.get();
        String device = playback != null ? playback.outputDeviceName() : null;
        if (device == null || device.trim()
            .isEmpty()) device = I18n.format("akashicvoicechat.gui.set.speakerUnknown");
        paragraph(I18n.format("akashicvoicechat.gui.set.speakerDevice", device), top() + 54, 0xFF84EFB9, 3);
        paragraph(I18n.format("akashicvoicechat.gui.set.speakerNote1"), top() + 88, 0xFFB2CDCB, 2);
        paragraph(I18n.format("akashicvoicechat.gui.set.speakerNote2"), top() + 116, 0xFFB2CDCB, 2);
        if (playback != null && playback.isOutputRecovering()) {
            paragraph(I18n.format("akashicvoicechat.gui.set.speakerRecovering"), top() + 141, 0xFFFFCC55, 1);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
