package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;

import dev.akashic.voicechat.client.MicGate;
import dev.akashic.voicechat.client.VoiceClientHolder;
import dev.akashic.voicechat.client.VoiceClientStatusSnapshot;
import dev.akashic.voicechat.client.groups.ClientGroupCache;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.PlayerHead;
import dev.akashic.voicechat.client.keybinds.AkashicVoiceChatKeybinds;
import dev.akashic.voicechat.client.playback.SpeakerControls;
import dev.akashic.voicechat.client.talk.TalkCache;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.config.AkashicVoiceChatConfig;

/** Jade hub. The full speaker screen still provides search, paging, UUIDs and reset. */
public class GuiVoiceChatHub extends JadeScreen {

    private static final int SETTINGS = 0, GROUP = 1, MIC = 2, SOUND = 3, PLAYERS = 4, QUALITY = 5, TOUCH = 6;
    private static final int CLOSE = 7, BACK = 8, MUTE_ROW = 10;
    private final SpeakerPanelModel model = new SpeakerPanelModel();
    private final IconButton[] muteButtons = new IconButton[JadeLayout.ROWS];
    private JadeLayout layout;
    private IconButton mic, sound;
    private int dragging = -1;
    private int ticks;

    private static String text(String key) {
        return I18n.format("akashicvoicechat.gui." + key);
    }

    private IconButton button(int id, int x, int y, int w, int h, Icon icon, String label) {
        IconButton button = new IconButton(id, x, y, w, h, icon, label);
        buttonList.add(button);
        return button;
    }

    @Override
    public void initGui() {
        finishDrag();
        buttonList.clear();
        if (width < 300 || height < 220) {
            layout = null;
            button(BACK, width / 2 - 50, height - 26, 100, 20, null, text("hub.back"));
            return;
        }
        JadeLayout l = layout = new JadeLayout(width, height);
        button(CLOSE, l.end - 18, l.top + 7, 18, 18, Icon.CLOSE, "");
        int x = l.sidebar + 5;
        int w = l.voices - l.sidebar - 16;
        button(GROUP, x, l.panelBottom - 49, w, 20, Icon.GROUP, text("hub.manage")).compact(text("hub.group"))
            .primary();
        button(SETTINGS, x, l.panelBottom - 26, w, 20, Icon.SETTINGS, text("hub.settings"))
            .compact(text("hub.shortSettings"));
        button(PLAYERS, l.end - 44, l.panelTop + 4, 39, 17, null, text("hub.all"));
        for (int i = 0; i < muteButtons.length; i++) {
            muteButtons[i] = button(MUTE_ROW + i, l.end - 23, l.rowY(i) - 9, 18, 18, Icon.VOLUME, "");
        }
        int y = l.bottom - 56;
        int step = (l.end - l.sidebar + 4) / 4;
        mic = button(MIC, l.sidebar, y, step - 4, 24, Icon.MIC, text("mic")).compact(text("hub.shortMic"));
        sound = button(SOUND, l.sidebar + step, y, step - 4, 24, Icon.HEADPHONES, text("hub.sound"));
        button(QUALITY, l.sidebar + 2 * step, y, step - 4, 24, Icon.QUALITY, text("hub.quality"));
        button(TOUCH, l.sidebar + 3 * step, y, l.end - l.sidebar - 3 * step, 24, Icon.TOUCH, text("hub.touchLabel"))
            .compact(text("hub.touch"));
        button(BACK, l.end - 104, l.bottom - 26, 104, 20, null, text("hub.back")).primary();
        refresh();
    }

    private void refresh() {
        model.refresh(GuiSpeakerControls.currentControls(), GuiSpeakerControls.speakerNames(), JadeLayout.ROWS);
        for (int i = 0; i < muteButtons.length; i++) {
            muteButtons[i].visible = i < model.rows()
                .size();
            if (muteButtons[i].visible) {
                muteButtons[i].setIcon(
                    model.rows()
                        .get(i).muted ? Icon.VOLUME_OFF : Icon.VOLUME);
            }
        }
    }

    @Override
    public void updateScreen() {
        if (layout != null && ++ticks % 10 == 0 && dragging < 0) refresh();
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        switch (btn.id) {
            case SETTINGS:
                mc.displayGuiScreen(new GuiVoiceChatSettings(this));
                return;
            case GROUP:
                mc.displayGuiScreen(new GuiGroup());
                return;
            case PLAYERS:
                mc.displayGuiScreen(new GuiSpeakerControls(this));
                return;
            case QUALITY:
                mc.displayGuiScreen(new GuiVoiceQuality(this));
                return;
            case TOUCH:
                mc.displayGuiScreen(new GuiTouchTalk(this));
                return;
            case MIC:
                MicGate.toggleMute();
                return;
            case SOUND:
                MicGate.toggleDeafened();
                return;
            case BACK:
            case CLOSE:
                mc.displayGuiScreen(null);
                return;
            default:
                if (btn.id >= MUTE_ROW && btn.id < MUTE_ROW + JadeLayout.ROWS && model.select(btn.id - MUTE_ROW)) {
                    model.toggleMute(GuiSpeakerControls.currentControls());
                    refresh();
                }
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button == 0 && layout != null) {
            int row = layout.hitSlider(x, y);
            if (row == JadeLayout.ROWS || model.select(row)) {
                dragging = row;
                dragTo(x);
                return;
            }
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (button == 0 && dragging >= 0) dragTo(x);
    }

    private void dragTo(int x) {
        if (dragging == JadeLayout.ROWS) {
            AkashicVoiceChatConfig.setPlaybackVolume(layout.percent(x, 300) / 100.0);
        } else {
            // The model pins the selected UUID and rejects edits after a session replacement.
            SpeakerControls current = GuiSpeakerControls.currentControls();
            int percent = layout.percent(x, 100);
            SpeakerPanelModel.Row selected = model.selected();
            if (selected == null || (selected.percent != percent && !model.setPercent(current, percent))) {
                dragging = -1;
                refresh();
            }
        }
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int state) {
        super.mouseMovedOrUp(x, y, state);
        if (state == 0) finishDrag();
    }

    private void finishDrag() {
        if (dragging == JadeLayout.ROWS) AkashicVoiceChatConfig.save();
        dragging = -1;
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        finishDrag();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private void label(String value, int x, int y, int maxWidth, int color) {
        fontRendererObj.drawStringWithShadow(fontRendererObj.trimStringToWidth(value, maxWidth), x, y, color);
    }

    private static void panel(int x, int y, int end, int bottom) {
        drawRect(x, y, end, bottom + 1, 0xFF526568);
        drawRect(x, y, end, bottom, 0xFF0C181D);
        drawRect(x + 1, y + 1, end - 1, bottom - 1, 0xFF172327);
    }

    private void drawGroup(JadeLayout l) {
        GroupSnapshot group = ClientGroupCache.personalGroup();
        int x = l.sidebar + 6, y = l.panelTop + 8;
        int w = l.voices - 12 - x;
        boolean leader = group != null && mc.thePlayer != null
            && mc.thePlayer.getUniqueID()
                .equals(group.ownerId);
        String name = mc.thePlayer == null ? "" : mc.thePlayer.getCommandSenderName();
        PlayerHead.draw(name, x, y, 21);
        label(name, x + 26, y + 1, w - 26, 0xFFFFFF);
        if (leader) IconRenderer.draw(Icon.CROWN, x + 31, y + 16, 11);
        label(
            text(leader ? "group.owner" : group == null ? "hub.solo" : "hub.member"),
            x + (leader ? 39 : 26),
            y + 12,
            w - (leader ? 39 : 26),
            leader ? 0xFFCF73 : 0xB2CDCB);
        drawRect(x, y + 26, x + w, y + 27, 0xFF35474B);
        y += (l.panelBottom - l.panelTop - 92) / 2 + 18;
        IconRenderer.draw(Icon.GROUP, x + 6, y, 13);
        label(group == null ? text("hub.group") : group.name, x + 16, y - 4, w - 16, 0xE8FCF5);
        if (group == null) {
            label(text("hub.noGroup"), x, y + 12, w, 0xAEC8C8);
            return;
        }
        int count = Math.min(4, group.members.size());
        int size = Math.min(21, (w - (group.members.size() > count ? 19 : 0)) / 4 - 3);
        for (int i = 0; i < count; i++) {
            PlayerHead.draw(group.members.get(i).name, x + i * (size + 3), y + 10, size);
        }
        if (count < group.members.size()) {
            label("+" + (group.members.size() - count), x + count * (size + 3), y + 12, 19, 0x8CF3BC);
        }
    }

    private void slider(int y, int percent, int max) {
        JadeLayout l = layout;
        int thumb = l.thumb(percent, max);
        drawRect(l.track - 1, y - 3, l.trackEnd + 1, y + 3, 0xFF091315);
        drawRect(l.track, y - 2, l.trackEnd, y + 2, 0xFF415458);
        drawRect(l.track, y - 2, thumb, y + 2, 0xFF53D695);
        if (max > 100) {
            int unity = l.thumb(100, max);
            drawRect(unity, y - 4, unity + 1, y + 4, 0xFFB4CDC9);
        }
        drawRect(thumb - 3, y - 6, thumb + 3, y + 6, 0xFF091315);
        drawRect(thumb - 2, y - 5, thumb + 2, y + 4, 0xFFDEECE7);
        drawCenteredString(fontRendererObj, percent + "%", l.trackEnd + 16, y - 4, 0x8AF5B9);
    }

    private void drawVoices(JadeLayout l) {
        int x = l.voices + 6;
        label(text("hub.players"), x, l.panelTop + 9, l.end - 47 - x, 0xE5F5F4);
        if (model.rows()
            .isEmpty()) {
            label(
                text(model.connected() ? "speakers.empty" : "speakers.offline"),
                x,
                l.rowY(1) - 4,
                l.end - x - 6,
                0xABBDBF);
        }
        for (int i = 0; i < model.rows()
            .size(); i++) {
            SpeakerPanelModel.Row row = model.rows()
                .get(i);
            int y = l.rowY(i);
            boolean talking = TalkCache.isSpeaking(row.id);
            PlayerHead.draw(row.name, x, y - 8, 16);
            int available = l.track - x - 24;
            String name = row.name;
            if (fontRendererObj.getStringWidth(name) > available && name.length() > 3) {
                String suffix = ".." + name.substring(name.offsetByCodePoints(name.length(), -2));
                name = fontRendererObj.trimStringToWidth(name, available - fontRendererObj.getStringWidth(suffix))
                    + suffix;
            }
            label(name, x + 19, y - (talking ? 9 : 4), available, 0xFFFFFF);
            if (talking) {
                IconRenderer.draw(Icon.TALK, x + 24, y + 5, 11);
                String talkingText = text("hub.talking");
                if (fontRendererObj.getStringWidth(talkingText) <= l.track - x - 35) {
                    drawString(fontRendererObj, talkingText, x + 31, y + 1, 0x82F4B9);
                }
            }
            slider(y, row.percent, 100);
            int line = y + l.rowHeight / 2;
            drawRect(x, line, l.end - 6, line + 1, 0xFF304044);
        }
        IconRenderer.draw(Icon.VOLUME, x + 6, l.masterY, 13);
        int space = l.track - x - 19;
        String master = text("hub.masterLabel");
        label(
            fontRendererObj.getStringWidth(master) <= space ? master : text("hub.master"),
            x + 15,
            l.masterY - 4,
            space,
            0xDFEFEB);
        slider(l.masterY, (int) Math.round(AkashicVoiceChatConfig.playbackVolume() * 100), 300);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        JadeLayout l = layout;
        if (l == null) {
            drawCenteredString(fontRendererObj, text("speakers.small"), width / 2, height / 2, 0xFFFFFF);
            super.drawScreen(mouseX, mouseY, partialTicks);
            return;
        }
        drawRect(l.left - 2, l.top - 2, l.right + 2, l.bottom + 5, 0xFF0A1217);
        drawRect(l.left, l.top, l.right, l.bottom, 0xFF76948D);
        drawRect(l.left + 2, l.top + 2, l.right - 2, l.bottom - 2, 0xFF253238);
        IconRenderer.drawJade(l.sidebar, l.top + 10);
        drawString(fontRendererObj, text("hub.title"), l.sidebar + 17, l.top + 12, 0xFFFFEC);
        VoiceClientStatusSnapshot status = VoiceClientHolder.statusSnapshot();
        String state = status.isAuthenticated() ? "online"
            : status.needsFreshBootstrap() ? "refreshing" : status.isPresent() ? "connecting" : "offline";
        String connection = text("hub." + state);
        int sx = l.end - 26 - fontRendererObj.getStringWidth(connection);
        int color = status.decoderCapacityDrops() > 0L ? 0xFFBB55 : status.isAuthenticated() ? 0x87F7B8 : 0xF8CAA1;
        drawRect(sx - 8, l.top + 14, sx - 4, l.top + 18, 0xFF000000 | color);
        drawString(fontRendererObj, connection, sx, l.top + 12, color);
        panel(l.sidebar, l.panelTop, l.voices - 6, l.panelBottom);
        panel(l.voices, l.panelTop, l.end, l.panelBottom);
        drawGroup(l);
        drawVoices(l);
        mic.setIcon(MicGate.isMuted() ? Icon.MIC_OFF : Icon.MIC);
        sound.setIcon(MicGate.isDeafened() ? Icon.HEADPHONES_OFF : Icon.HEADPHONES);
        String mode = MicGate.mode() == MicGate.Mode.PTT
            ? "[" + GameSettings.getKeyDisplayString(AkashicVoiceChatKeybinds.PTT.getKeyCode())
                + "] "
                + text("touch.title")
            : text(MicGate.mode() == MicGate.Mode.VOICE ? "mode.voice" : "mode.always");
        label(mode, l.sidebar, l.bottom - 20, l.end - l.sidebar - 110, 0xC0D6D2);
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (mouseX >= sx - 9 && mouseX < l.end - 20 && mouseY >= l.top + 6 && mouseY < l.top + 26) {
            String details = I18n.format(
                "akashicvoicechat.gui.hub.status." + state,
                status.receivedFrames(),
                status.activeDecoderStreams(),
                status.maxDecoderStreams(),
                status.decoderCapacityDrops());
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(details, width / 2),
                mouseX,
                mouseY,
                fontRendererObj);
        } else if (mouseX >= l.voices + 6 && mouseX < l.track - 4) {
            for (int i = 0; i < model.rows()
                .size(); i++) {
                if (Math.abs(mouseY - l.rowY(i)) > 9) continue;
                SpeakerPanelModel.Row row = model.rows()
                    .get(i);
                String identity = row.name + " ["
                    + row.id.toString()
                        .substring(0, 8)
                    + "]";
                drawHoveringText(
                    fontRendererObj.listFormattedStringToWidth(identity, width / 2),
                    mouseX,
                    mouseY,
                    fontRendererObj);
                return;
            }
        }
    }
}
