package dev.akashic.voicechat.server.groups;

import java.util.List;
import java.util.UUID;

public final class GroupIndexSmoke {
    public static void main(String[] args) {
        UUID a = new UUID(1, 1), b = new UUID(1, 2), c = new UUID(1, 3), stranger = new UUID(1, 4);
        Group first = group(a, b), second = group(b, c);
        GroupMembershipIndex index = GroupMembershipIndex.of(List.of(first, second));
        check(index.haveCommonGroup(a, b) && index.haveCommonGroup(b, a), "members of one group");
        check(index.haveCommonGroup(b, c) && !index.haveCommonGroup(a, c), "groups must not leak into each other");
        check(!index.haveCommonGroup(a, stranger) && !index.haveCommonGroup(stranger, a), "stranger");
        first.members.remove(b);
        check(index.haveCommonGroup(a, b), "the index must be a copy");
        check(!GroupMembershipIndex.EMPTY.haveCommonGroup(a, b), "empty index");

        check("Party".equals(GroupNames.clean("  \u00a7cPar\nty\u200b ", "Ana")), "name not cleaned");
        check("Ana's group".equals(GroupNames.clean(" \u00a7k\t ", "Ana")), "empty name");
        check("Ana's group".equals(GroupNames.clean(null, "Ana")), "missing name");
        check("Grupo do Jo\u00e3o".equals(GroupNames.clean("Grupo do Jo\u00e3o", "Ana")), "accents lost");
        check(GroupNames.clean("x".repeat(500), "Ana").length() == GroupNames.MAX_LENGTH, "length limit");
        String emoji = GroupNames.clean("a" + "\ud83d\ude00".repeat(60), "Ana");
        check(emoji.length() <= GroupNames.MAX_LENGTH && !Character.isHighSurrogate(emoji.charAt(emoji.length() - 1)),
            "a character was cut in half");
        check("ab".equals(GroupNames.clean("a\ud83db", "Ana")), "lone surrogate");
        check("a".equals(GroupNames.clean("a\u00a7", "Ana")), "section sign at the end");
        System.out.println("GROUP_INDEX_OK");
    }

    private static Group group(UUID owner, UUID other) {
        Group group = new Group(UUID.randomUUID(), "g", owner);
        group.members.add(owner);
        group.members.add(other);
        return group;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
