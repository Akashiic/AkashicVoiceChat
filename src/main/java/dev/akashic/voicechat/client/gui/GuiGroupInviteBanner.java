package dev.akashic.voicechat.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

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
    public void initGui() {
        buttonList.clear();
        int cx = width / 2;
        int cy = height / 2;
        buttonList.add(new GuiButton(0, cx - 110, cy + 20, 100, 22, I18n.format("akashicvoicechat.gui.invite.accept")));
        buttonList.add(new GuiButton(1, cx + 10, cy + 20, 100, 22, I18n.format("akashicvoicechat.gui.invite.decline")));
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
        drawDefaultBackground();
        int cx = width / 2;
        int cy = height / 2;
        drawCenteredString(fontRendererObj, I18n.format("akashicvoicechat.gui.invite.title"), cx, cy - 40, 0xFFFFFFFF);
        drawCenteredString(
            fontRendererObj,
            I18n.format("akashicvoicechat.gui.invite.body", invite.getInviterName(), invite.getGroupName()),
            cx,
            cy - 10,
            0xFFFFFFFF);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
