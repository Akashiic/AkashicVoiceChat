package dev.akashic.voicechat.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ChatComponentText;

import dev.akashic.voicechat.client.groups.ClientGroupCache;
import dev.akashic.voicechat.client.groups.ClientPlayerRoster;
import dev.akashic.voicechat.client.gui.widget.IconButton;
import dev.akashic.voicechat.client.gui.widget.IconRenderer.Icon;
import dev.akashic.voicechat.client.gui.widget.PlayerHead;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.common.groups.RosterEntry;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteToGroup;

/**
 * Player picker shown after the user clicks "Invite player" in {@link GuiGroup}.
 * Lists every other voice-mod-online player; row click sends a {@link AkashicVoiceChatPacketInviteToGroup}
 * and shows a chat confirmation.
 */
public class GuiInvitePlayers extends JadeScreen {

    private final GuiScreen parent;
    private final UUID groupId;

    private List<RosterEntry> candidates;
    private int rowH = 22;
    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private int scrollOffset;
    private IconButton previous, next;

    private void scroll(int delta) {
        int max = Math.max(0, candidates.size() - listH / rowH);
        scrollOffset = Math.min(max, Math.max(0, scrollOffset + delta));
        previous.visible = next.visible = max > 0;
        previous.enabled = scrollOffset > 0;
        next.enabled = scrollOffset < max;
    }

    public GuiInvitePlayers(GuiScreen parent, UUID groupId) {
        this.parent = parent;
        this.groupId = groupId;
    }

    @Override
    protected int menuHeight() {
        return Math.min(height, 334);
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int cx = width / 2;

        listX = cx - 132;
        listY = top() + 35;
        listW = 264;
        listH = Math.max(rowH, menuHeight() - 85);

        recomputeCandidates();
        previous = new IconButton(1, cx - 132, bottom() - 34, 34, 22, "<");
        next = new IconButton(2, cx + 98, bottom() - 34, 34, 22, ">");
        buttonList.add(previous);
        buttonList.add(next);
        scroll(0);

        buttonList.add(new IconButton(0, cx - 50, bottom() - 34, 100, 22, I18n.format("akashicvoicechat.gui.cancel")));
    }

    static boolean visibleHit(int dy, int area, int step) {
        return dy >= 0 && dy / step < area / step && dy % step < step - 2;
    }

    private void recomputeCandidates() {
        Minecraft mc = Minecraft.getMinecraft();
        UUID myId = mc.thePlayer != null ? mc.thePlayer.getUniqueID() : null;
        GroupSnapshot myGroup = mc.thePlayer != null ? ClientGroupCache.personalGroup() : null;
        candidates = new ArrayList<>();
        for (RosterEntry e : ClientPlayerRoster.all()) {
            if (myId != null && e.id.equals(myId)) continue;
            if (myGroup != null && containsMember(myGroup, e.id)) continue;
            candidates.add(e);
        }
    }

    private static boolean containsMember(GroupSnapshot g, UUID id) {
        for (GroupSnapshot.MemberEntry m : g.members) {
            if (m.id.equals(id)) return true;
        }
        return false;
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (btn == previous || btn == next) {
            scroll((btn == previous ? -1 : 1) * (listH / rowH));
        } else if (btn.id == 0) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        super.mouseClicked(mouseX, mouseY, button);
        if (button != 0) return;
        if (mouseX < listX || mouseX >= listX + listW) return;
        int dy = mouseY - listY;
        if (!visibleHit(dy, listH, rowH)) return;
        int idx = (mouseY - listY) / rowH + scrollOffset;
        if (idx < 0 || idx >= candidates.size()) return;
        RosterEntry chosen = candidates.get(idx);
        AkashicVoiceChatChannel.get()
            .sendToServer(new AkashicVoiceChatPacketInviteToGroup(groupId, chosen.id));
        if (mc.thePlayer != null) {
            mc.thePlayer
                .addChatMessage(new ChatComponentText(I18n.format("akashicvoicechat.gui.group.invited", chosen.name)));
        }
        mc.displayGuiScreen(parent);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int dwheel = org.lwjgl.input.Mouse.getEventDWheel();
        if (dwheel == 0) return;
        scroll(dwheel > 0 ? -1 : 1);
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
        sheet(I18n.format("akashicvoicechat.gui.group.invitePicker"), Icon.INVITE, 302);
        int cx = width / 2;

        int visibleRows = listH / rowH;
        int end = Math.min(candidates.size(), scrollOffset + visibleRows);

        if (candidates.size() > visibleRows) {
            drawCenteredString(
                fontRendererObj,
                (scrollOffset + 1) + "-" + end + " / " + candidates.size(),
                cx,
                bottom() - 46,
                0xFF84EFB9);
        }
        if (candidates.isEmpty()) {
            drawCenteredString(
                fontRendererObj,
                I18n.format("akashicvoicechat.gui.group.noOne"),
                cx,
                height / 2 - 8,
                0xFFB2CDCB);
        }

        for (int i = scrollOffset; i < end; i++) {
            RosterEntry e = candidates.get(i);
            int y = listY + (i - scrollOffset) * rowH;
            boolean hover = mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + rowH - 2;
            drawRect(listX, y, listX + listW, y + rowH - 2, hover ? 0xFF246D51 : 0xFF25363B);
            PlayerHead.draw(e.name, listX + 3, y + 2, 16);
            fontRendererObj.drawStringWithShadow(e.name, listX + 24, y + 7, 0xFFFFFFFF);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
