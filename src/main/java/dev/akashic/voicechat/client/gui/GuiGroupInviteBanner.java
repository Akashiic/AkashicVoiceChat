package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteNotify;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteResponse;

/**
 * Modal banner shown when an invite arrives. Two buttons: Accept / Decline.
 * The pending-invites queue triggers it from the client tick handler.
 */
public class GuiGroupInviteBanner extends JadeScreen {

    private final AkashicVoiceChatPacketInviteNotify invite;

    public GuiGroupInviteBanner(AkashicVoiceChatPacketInviteNotify invite) {
        this.invite = invite;
    }

    @Override
    protected int menuHeight() {
        return Math.min(height, 124);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int cx = width / 2;
        int cy = height / 2;
        buttonList.add(
            new IconButton(0, cx - 110, cy + 20, 100, 22, I18n.format("akashicvoicechat.gui.invite.accept")).primary());
        buttonList
            .add(new IconButton(1, cx + 10, cy + 20, 100, 22, I18n.format("akashicvoicechat.gui.invite.decline")));
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        boolean accepted = btn.id == 0;
        AkashicVoiceChatChannel.get()
            .sendToServer(new AkashicVoiceChatPacketInviteResponse(invite.getGroupId(), accepted));
        mc.displayGuiScreen(null);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        sheet(I18n.format("akashicvoicechat.gui.invite.title"), Icon.INVITE, 344);
        int cy = height / 2;

        paragraph(
            I18n.format("akashicvoicechat.gui.invite.body", invite.getInviterName(), invite.getGroupName()),
            cy - 6,
            0xFFFFFFFF,
            3);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
