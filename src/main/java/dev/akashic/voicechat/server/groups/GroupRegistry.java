package dev.akashic.voicechat.server.groups;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

import com.mojang.authlib.GameProfile;

import dev.akashic.voicechat.AkashicVoiceChat;
import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.common.groups.RosterEntry;
import dev.akashic.voicechat.network.AkashicVoiceChatChannel;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketGroupStateSync;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketInviteNotify;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRosterSync;

/**
 * Server-side authority for groups: create, invite, accept/decline, leave.
 * Distribution check {@link #haveCommonGroup(UUID, UUID)} is read on the UDP
 * receive thread from an immutable copy. Everything else is guarded by the
 * registry's intrinsic lock.
 */
public final class GroupRegistry {

    private final GroupSavedData saved;
    private static final int MAX_GROUP_MEMBERS = 64;
    private static final int INVITE_MAINTENANCE_TICKS = 100;
    private final LegacyGroupInviteBook pendingInvites = new LegacyGroupInviteBook();
    private int inviteMaintenanceTicks;
    private volatile GroupMembershipIndex membership = GroupMembershipIndex.EMPTY;

    public GroupRegistry(GroupSavedData saved) {
        this.saved = saved;
        this.membership = GroupMembershipIndex.of(saved.groups.values());
    }

    private void membersChanged() {
        membership = GroupMembershipIndex.of(saved.groups.values());
        saved.markDirty();
    }

    /* --- queries used by VoiceServer --- */

    public boolean haveCommonGroup(UUID a, UUID b) {
        return membership.haveCommonGroup(a, b);
    }

    public synchronized List<GroupSnapshot> snapshotsFor(UUID playerId) {
        List<GroupSnapshot> out = new ArrayList<>();
        for (Group g : saved.groups.values()) {
            if (!g.members.contains(playerId)) continue;
            out.add(toSnapshot(g));
        }
        return out;
    }

    /* --- mutations --- */

    public synchronized void createGroup(UUID ownerId, String ownerName, String requestedName) {
        // One group per player at a time.
        for (Group g : saved.groups.values()) {
            if (g.members.contains(ownerId)) return;
        }
        UUID id = UUID.randomUUID();
        String name = GroupNames.clean(requestedName, ownerName);
        Group g = new Group(id, name, ownerId);
        g.members.add(ownerId);
        saved.groups.put(id, g);
        membersChanged();
        broadcastGroupState(g);
        AkashicVoiceChat.LOG.info("Group '{}' created by {}", name, ownerName);
    }

    public synchronized void invite(EntityPlayerMP inviter, UUID groupId, UUID targetId) {
        Group g = saved.groups.get(groupId);
        if (g == null) return;
        if (!g.members.contains(inviter.getUniqueID())) return; // only members can invite
        if (g.members.contains(targetId)) return; // already in
        // already in any other group? skip (one group per player rule).
        for (Group other : saved.groups.values()) {
            if (other.members.contains(targetId)) return;
        }
        if (g.members.size() >= MAX_GROUP_MEMBERS) return;
        EntityPlayerMP target = findOnline(targetId);
        if (target == null) return;
        if (!pendingInvites.offer(groupId, inviter.getUniqueID(), targetId)) return;
        AkashicVoiceChatChannel.get()
            .sendTo(
                new AkashicVoiceChatPacketInviteNotify(
                    groupId,
                    g.name,
                    inviter.getUniqueID(),
                    inviter.getCommandSenderName()),
                target);
    }

    public synchronized void respondToInvite(EntityPlayerMP responder, UUID groupId, boolean accepted) {
        UUID inviterId = pendingInvites.consume(groupId, responder.getUniqueID());
        if (inviterId == null || !accepted) return;
        Group g = saved.groups.get(groupId);
        if (g == null || !g.members.contains(inviterId) || g.members.size() >= MAX_GROUP_MEMBERS) return;
        for (Group other : saved.groups.values()) {
            if (other.members.contains(responder.getUniqueID())) return;
        }
        g.members.add(responder.getUniqueID());
        membersChanged();
        broadcastGroupState(g);
        AkashicVoiceChat.LOG.info("{} joined group '{}'", responder.getCommandSenderName(), g.name);
    }

    public synchronized void leaveGroup(EntityPlayerMP player, UUID groupId) {
        Group g = saved.groups.get(groupId);
        if (g == null) return;
        if (!g.members.remove(player.getUniqueID())) return;
        pendingInvites.removePlayer(player.getUniqueID());
        if (g.members.isEmpty()) saved.groups.remove(groupId);
        else if (player.getUniqueID()
            .equals(g.ownerId)) {
                // The member who joined first after the owner.
                g.ownerId = g.members.iterator()
                    .next();
            }
        membersChanged();
        if (g.members.isEmpty()) {
            pendingInvites.removeGroup(groupId);
            AkashicVoiceChat.LOG.info("Group '{}' dissolved (last member left)", g.name);
            // Send empty state to the leaver so client clears the group.
            sendStateTo(player.getUniqueID());
            return;
        }
        broadcastGroupState(g);
        sendStateTo(player.getUniqueID()); // leaver also gets refreshed (now empty / minus this group)
        AkashicVoiceChat.LOG.info("{} left group '{}'", player.getCommandSenderName(), g.name);
    }

    public synchronized void onPlayerLogout(UUID playerId) {
        pendingInvites.removePlayer(playerId);
    }

    public synchronized void maintenanceTick() {
        if (++inviteMaintenanceTicks < INVITE_MAINTENANCE_TICKS) return;
        inviteMaintenanceTicks = 0;
        pendingInvites.expire();
    }

    /* --- broadcasts --- */

    public synchronized void sendStateTo(UUID playerId) {
        EntityPlayerMP target = findOnline(playerId);
        if (target == null) return;
        AkashicVoiceChatChannel.get()
            .sendTo(new AkashicVoiceChatPacketGroupStateSync(snapshotsFor(playerId)), target);
    }

    public synchronized void broadcastGroupState(Group g) {
        for (UUID memberId : g.members) sendStateTo(memberId);
    }

    public void broadcastRoster() {
        broadcastRoster(null);
    }

    /** @param leaving a player who is logging out, and whom the server still lists while it says so, or null */
    public synchronized void broadcastRoster(UUID leaving) {
        ServerConfigurationManager scm = MinecraftServer.getServer()
            .getConfigurationManager();
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = new ArrayList<>((List<EntityPlayerMP>) scm.playerEntityList);
        players.removeIf(
            player -> player.getUniqueID()
                .equals(leaving));
        List<RosterEntry> entries = new ArrayList<>(players.size());
        for (EntityPlayerMP p : players) {
            entries.add(new RosterEntry(p.getUniqueID(), p.getCommandSenderName()));
        }
        for (EntityPlayerMP p : players) {
            AkashicVoiceChatChannel.get()
                .sendTo(new AkashicVoiceChatPacketRosterSync(entries), p);
        }
    }

    /* --- helpers --- */

    private GroupSnapshot toSnapshot(Group g) {
        List<GroupSnapshot.MemberEntry> members = new ArrayList<>(g.members.size());
        for (UUID memberId : g.members) {
            EntityPlayerMP online = findOnline(memberId);
            String name = online != null ? online.getCommandSenderName() : offlineName(memberId);
            members.add(new GroupSnapshot.MemberEntry(memberId, name));
        }
        return new GroupSnapshot(g.id, g.name, g.ownerId, members);
    }

    private static String offlineName(UUID id) {
        // Reads the names the server has seen (usercache.json). It never asks Mojang by id.
        GameProfile known = MinecraftServer.getServer()
            .func_152358_ax()
            .func_152652_a(id);
        String name = known != null ? known.getName() : null;
        return name != null && !name.isEmpty() ? name
            : id.toString()
                .substring(0, 8);
    }

    private EntityPlayerMP findOnline(UUID id) {
        ServerConfigurationManager scm = MinecraftServer.getServer()
            .getConfigurationManager();
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = scm.playerEntityList;
        for (EntityPlayerMP p : players) {
            if (p.getUniqueID()
                .equals(id)) return p;
        }
        return null;
    }

    public synchronized Collection<Group> debugGroups() {
        return Collections.unmodifiableCollection(new ArrayList<>(saved.groups.values()));
    }

    /** Notify the user when their inviter sends a message — used for chat fallback. */
    @SuppressWarnings("unused")
    private void chat(EntityPlayerMP target, String text) {
        target.addChatMessage(new ChatComponentText(text));
    }

    public static GroupRegistry loadFor(World world) {
        GroupSavedData data = (GroupSavedData) world.mapStorage.loadData(GroupSavedData.class, GroupSavedData.KEY);
        if (data == null) {
            data = new GroupSavedData();
            GroupSavedData legacy = (GroupSavedData) world.mapStorage
                .loadData(GroupSavedData.class, GroupSavedData.LEGACY_KEY);
            if (legacy != null) {
                data.groups.putAll(legacy.groups);
                data.markDirty();
                AkashicVoiceChat.LOG
                    .info("Imported {} groups saved by the version named AkashicVoice", data.groups.size());
            }
            world.mapStorage.setData(GroupSavedData.KEY, data);
        }
        return new GroupRegistry(data);
    }
}
