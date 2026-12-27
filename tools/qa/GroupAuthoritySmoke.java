package dev.akashic.voicechat.server.groups;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import dev.akashic.voicechat.common.groups.GroupSnapshot;
import dev.akashic.voicechat.common.groups.RosterEntry;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketGroupStateSync;
import dev.akashic.voicechat.network.packets.AkashicVoiceChatPacketRosterSync;
import dev.akashic.voicechat.server.moderation.VoiceMutes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/** Issue #8: who owns a group, what survives a restart, how requests are limited and how large the messages get. */
public final class GroupAuthoritySmoke {

    /** The budget of the Gateway's codec, below the 32767 bytes of a custom payload. */
    private static final int MAX_MESSAGE_BYTES = 30_000;
    private static final int MAX_MEMBERS = 64;

    public static void main(String[] args) {
        ownership();
        persistence();
        requests();
        messageSizes();
        mutes();
        System.out.println("GROUP_AUTHORITY_OK");
    }

    private static void ownership() {
        UUID owner = id(1), second = id(2), third = id(3);
        Group group = new Group(id(100), "g", owner);
        group.members.addAll(List.of(owner, second, third));
        check(!group.remove(id(9)), "a stranger left");
        check(group.remove(third) && group.ownerId.equals(owner), "the owner changed when a member left");
        group.members.add(third);
        check(group.remove(owner) && group.ownerId.equals(second), "the next owner is who joined first");
        check(group.remove(second) && group.ownerId.equals(third), "last member");
        check(group.remove(third) && group.members.isEmpty(), "empty group");
    }

    private static void persistence() {
        GroupSavedData before = new GroupSavedData();
        Group group = new Group(id(100), "Grupo do Jo\u00e3o", id(2));
        for (int i = 3; i > 0; i--) group.members.add(id(i));
        Group longName = new Group(id(101), "x".repeat(3_000), id(7));
        longName.members.add(id(7));
        before.groups.put(group.id, group);
        before.groups.put(longName.id, longName);
        NBTTagCompound saved = new NBTTagCompound();
        before.writeToNBT(saved);

        GroupSavedData after = new GroupSavedData(GroupSavedData.LEGACY_KEY);
        after.readFromNBT(saved);
        Group read = after.groups.get(group.id);
        check(after.groups.size() == 2 && read != null, "groups lost");
        check(read.name.equals(group.name) && read.ownerId.equals(id(2)), "name or owner lost");
        check(new ArrayList<>(read.members).equals(List.of(id(3), id(2), id(1))), "the order of joining decides the owner");
        check(after.groups.get(longName.id).name.length() == GroupNames.MAX_LENGTH, "an old name of any length came back");
    }

    private static void requests() {
        GroupRequests requests = new GroupRequests();
        List<String> ran = new ArrayList<>();
        for (int i = 0; i < GroupRequests.MAX_WAITING; i++) {
            String name = "a" + i;
            check(requests.submit(id(1), () -> ran.add(name)), "refused too early");
        }
        check(!requests.submit(id(1), () -> ran.add("flood")), "a flood was accepted");
        check(requests.submit(id(2), () -> { throw new IllegalStateException("on purpose"); }), "second player");
        check(requests.submit(id(3), () -> ran.add("c")), "third player");
        check(ran.isEmpty(), "ran on the calling thread");
        requests.runNext();
        check(ran.equals(List.of("a0", "c")), "one per player and tick, and a failure stops nobody: " + ran);
        requests.runNext();
        check(ran.equals(List.of("a0", "c", "a1")), "order of one player: " + ran);
        requests.forget(id(1));
        requests.runNext();
        check(ran.size() == 3, "a player who left still acted");
    }

    private static void messageSizes() {
        List<GroupSnapshot.MemberEntry> members = new ArrayList<>();
        for (int i = 0; i < MAX_MEMBERS; i++) members.add(new GroupSnapshot.MemberEntry(id(i), "W".repeat(16)));
        // Three bytes per character is the most UTF-8 needs for one Java char.
        String name = GroupNames.clean("\u97f3".repeat(200), "Ana");
        ByteBuf state = Unpooled.buffer();
        new AkashicVoiceChatPacketGroupStateSync(List.of(new GroupSnapshot(id(1), name, id(1), members))).toBytes(state);
        check(state.readableBytes() < MAX_MESSAGE_BYTES / 10, "full group takes " + state.readableBytes() + " bytes");
        int groupBytes = state.readableBytes();
        AkashicVoiceChatPacketGroupStateSync back = new AkashicVoiceChatPacketGroupStateSync();
        back.fromBytes(state);
        check(back.getGroups().get(0).members.size() == MAX_MEMBERS && back.getGroups().get(0).name.equals(name), "round trip");

        List<RosterEntry> players = new ArrayList<>();
        for (int i = 0; i < 800; i++) players.add(new RosterEntry(id(i), "W".repeat(16)));
        ByteBuf roster = Unpooled.buffer();
        new AkashicVoiceChatPacketRosterSync(players).toBytes(roster);
        check(roster.readableBytes() < MAX_MESSAGE_BYTES, "800 players take " + roster.readableBytes() + " bytes");
        System.out.println("group_bytes=" + groupBytes + " roster_bytes_800=" + roster.readableBytes());
    }

    private static void mutes() {
        VoiceMutes before = new VoiceMutes("test");
        check(before.set(id(1), true) && before.set(id(2), true) && before.set(id(1), false), "changes");
        check(before.isDirty(), "a mute that is not saved");
        NBTTagCompound saved = new NBTTagCompound();
        before.writeToNBT(saved);
        VoiceMutes after = new VoiceMutes("test");
        after.readFromNBT(saved);
        check(after.count() == 1 && after.isMuted(id(2)) && !after.isMuted(id(1)), "mutes lost on restart");
        check(!VoiceMutes.isSilenced(id(2)), "no server is running");
        for (int i = 10; after.count() < 4096; i++) after.set(id(i), true);
        check(!after.set(id(99_999), true) && after.set(id(2), false), "limit");
    }

    private static UUID id(long number) {
        return new UUID(0x7700L, number);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
