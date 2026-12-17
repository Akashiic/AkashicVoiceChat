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
    private int page;
    private IconButton previous, next;

    private int capacity() {
        return Math.max(1, (menuHeight() - 100) / 22);
    }

    private void updatePages() {
        if (myGroup == null) return;
        int last = Math.max(0, (myGroup.members.size() - 1) / capacity());
        page = Math.max(0, Math.min(last, page));
        previous.visible = next.visible = last > 0;
        previous.enabled = page > 0;
        next.enabled = page < last;
    }

    @Override
    protected int menuHeight() {
        return Math.min(height, 334);
    }

    @Override
    public void initGui() {
        Minecraft mc = Minecraft.getMinecraft();
        myGroup = mc.thePlayer != null ? ClientGroupCache.personalGroup() : null;

        buttonList.clear();
        int cx = width / 2;

        previous = new IconButton(4, cx - 132, bottom() - 34, 34, 22, "<");
        next = new IconButton(5, cx + 98, bottom() - 34, 34, 22, ">");
        if (myGroup == null) {
            buttonList.add(
                new IconButton(
                    BTN_CREATE,
                    cx - 100,
                    bottom() - 61,
                    200,
                    22,
                    Icon.GROUP,
                    I18n.format("akashicvoicechat.gui.group.create")).primary());
            buttonList.add(
                new IconButton(BTN_DONE, cx - 50, bottom() - 34, 100, 22, I18n.format("akashicvoicechat.gui.done")));
        } else {
            buttonList.add(previous);
            buttonList.add(next);
            updatePages();
            buttonList.add(
                new IconButton(
                    BTN_INVITE,
                    cx - 132,
                    bottom() - 61,
                    128,
                    22,
                    Icon.INVITE,
                    I18n.format("akashicvoicechat.gui.group.invite")).primary());
            buttonList.add(
                new IconButton(
                    BTN_LEAVE,
                    cx + 4,
                    bottom() - 61,
                    128,
                    22,
                    Icon.LEAVE,
                    I18n.format("akashicvoicechat.gui.group.leave")));
            buttonList.add(
                new IconButton(BTN_DONE, cx - 50, bottom() - 34, 100, 22, I18n.format("akashicvoicechat.gui.done")));
        }
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        switch (btn.id) {
            case 4:
            case 5:
                page += btn.id == 4 ? -1 : 1;
                updatePages();
                return;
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
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == org.lwjgl.input.Keyboard.KEY_ESCAPE) mc.displayGuiScreen(new GuiVoiceChatHub());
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
        else updatePages();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        sheet(myGroup == null ? I18n.format("akashicvoicechat.gui.group.title") : myGroup.name, Icon.GROUP, 302);
        int cx = width / 2;
        if (myGroup == null) {
            drawCenteredString(
                fontRendererObj,
                I18n.format("akashicvoicechat.gui.group.notInOne"),
                cx,
                height / 2 - 8,
                0xFFB2CDCB);
        } else {
            int rowH = 22;
            int listX = cx - 132;
            int y = top() + 35;
            int start = page * capacity();
            int end = Math.min(start + capacity(), myGroup.members.size());
            if (next.visible) drawCenteredString(
                fontRendererObj,
                (page + 1) + "/" + ((myGroup.members.size() + capacity() - 1) / capacity()),
                cx + 74,
                bottom() - 27,
                0xFF84EFB9);
            for (int i = start; i < end; i++) {
                GroupSnapshot.MemberEntry m = myGroup.members.get(i);
                drawRect(listX, y, listX + 264, y + rowH - 2, 0xFF25363B);
                PlayerHead.draw(m.name, listX + 3, y + 2, 16);
                fontRendererObj.drawStringWithShadow(m.name, listX + 24, y + 7, 0xFFFFFFFF);
                if (m.id.equals(myGroup.ownerId)) {
                    IconRenderer.draw(
                        Icon.CROWN,
                        listX + 252 - fontRendererObj.getStringWidth(I18n.format("akashicvoicechat.gui.group.owner")),
                        y + 10,
                        12);
                    fontRendererObj.drawStringWithShadow(
                        I18n.format("akashicvoicechat.gui.group.owner"),
                        listX + 264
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
