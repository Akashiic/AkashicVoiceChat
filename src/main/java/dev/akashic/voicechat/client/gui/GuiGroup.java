package dev.akashic.voicechat.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.resources.I18n;

import dev.akashic.voicechat.client.groups.ClientGroupCache;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.PlayerHead;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketCreateGroup;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketLeaveGroup;

/**
 * State-aware group screen.
 * - When you are not in a group: "Create group" button + (currently no other action).
 * - When you are in a group: title = group name, list of members with skin heads,
 * "Invite player" → GuiInvitePlayers, "Leave group", "Done".
 */
public class GuiGroup extends JadeScreen {

    private static final int BTN_CREATE = 0;
    private static final int BTN_INVITE = 1;
    private static final int BTN_LEAVE = 2;
    private static final int BTN_DONE = 3;

    private GroupSnapshot myGroup;

    @Override
    public void initGui() {
        Minecraft mc = Minecraft.getMinecraft();
        myGroup = mc.thePlayer != null ? ClientGroupCache.personalGroup() : null;

        buttonList.clear();
        int cx = width / 2;

        if (myGroup == null) {
            buttonList.add(
                new IconButton(
                    BTN_CREATE,
                    cx - 100,
                    height - 60,
                    200,
                    22,
                    Icon.GROUP,
                    I18n.format("akashicvoicechat.gui.group.create")));
            buttonList.add(new GuiButton(BTN_DONE, cx - 50, height - 30, 100, 22, I18n.format("gui.done")));
        } else {
            buttonList.add(
                new IconButton(
                    BTN_INVITE,
                    cx - 132,
                    height - 60,
                    128,
                    22,
                    Icon.INVITE,
                    I18n.format("akashicvoicechat.gui.group.invite")));
            buttonList.add(
                new IconButton(
                    BTN_LEAVE,
                    cx + 4,
                    height - 60,
                    128,
                    22,
                    Icon.LEAVE,
                    I18n.format("akashicvoicechat.gui.group.leave")));
            buttonList.add(new GuiButton(BTN_DONE, cx - 50, height - 30, 100, 22, I18n.format("gui.done")));
        }
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        switch (btn.id) {
            case BTN_CREATE: {
                String myName = mc.thePlayer != null ? mc.thePlayer.getCommandSenderName() : "Player";
                AkashicVoiceChatChannel.get()
                    .sendToServer(new AkashicVoiceChatPacketCreateGroup(myName + "'s group"));
                break;
            }
            case BTN_INVITE:
                if (myGroup != null) mc.displayGuiScreen(new GuiInvitePlayers(this, myGroup.groupId));
                return;
            case BTN_LEAVE:
                if (myGroup != null) {
                    AkashicVoiceChatChannel.get()
                        .sendToServer(new AkashicVoiceChatPacketLeaveGroup(myGroup.groupId));
                }
                break;
            case BTN_DONE:
                mc.displayGuiScreen(new GuiVoiceChatHub());
                return;
            default:
                break;
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void updateScreen() {
        // Refresh group state if the server pushed an update while we sit here.
        GroupSnapshot now = mc.thePlayer != null ? ClientGroupCache.personalGroup() : null;
        boolean wasIn = myGroup != null;
        boolean isIn = now != null;
        myGroup = now;
        if (wasIn != isIn) initGui();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int cx = width / 2;
        if (myGroup == null) {
            drawCenteredString(fontRendererObj, I18n.format("akashicvoicechat.gui.group.title"), cx, 30, 0xFFFFFFFF);
            drawCenteredString(
                fontRendererObj,
                I18n.format("akashicvoicechat.gui.group.notInOne"),
                cx,
                height / 2 - 8,
                0xFFAAAAAA);
        } else {
            drawCenteredString(fontRendererObj, myGroup.name, cx, 20, 0xFFFFFFFF);
            int rowH = 22;
            int listX = cx - 110;
            int y = 50;
            for (GroupSnapshot.MemberEntry m : myGroup.members) {
                drawRect(listX, y, listX + 220, y + rowH - 2, 0x55000000);
                PlayerHead.draw(m.name, listX + 3, y + 2, 16);
                fontRendererObj.drawStringWithShadow(m.name, listX + 24, y + 7, 0xFFFFFFFF);
                if (m.id.equals(myGroup.ownerId)) {
                    IconRenderer.draw(
                        Icon.CROWN,
                        listX + 208 - fontRendererObj.getStringWidth(I18n.format("akashicvoicechat.gui.group.owner")),
                        y + 10,
                        12);
                    fontRendererObj.drawStringWithShadow(
                        I18n.format("akashicvoicechat.gui.group.owner"),
                        listX + 220
                            - fontRendererObj.getStringWidth(I18n.format("akashicvoicechat.gui.group.owner"))
                            - 5,
                        y + 7,
                        0xFFFFD040);
                }
                y += rowH;
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
