package dev.akashic.voicechat.server.groups;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who shares a group with whom, as an immutable copy. The UDP thread asks this for every listener of every frame, so it
 * must neither walk all the saved groups nor wait for the server thread.
 */
final class GroupMembershipIndex {

    static final GroupMembershipIndex EMPTY = new GroupMembershipIndex(Map.of());

    private final Map<UUID, Set<UUID>> groupsByMember;

    private GroupMembershipIndex(Map<UUID, Set<UUID>> groupsByMember) {
        this.groupsByMember = groupsByMember;
    }

    static GroupMembershipIndex of(Collection<Group> groups) {
        Map<UUID, Set<UUID>> index = new HashMap<>();
        for (Group group : groups) {
            for (UUID member : group.members) {
                index.computeIfAbsent(member, ignored -> new HashSet<>(2))
                    .add(group.id);
            }
        }
        return new GroupMembershipIndex(index);
    }

    boolean haveCommonGroup(UUID first, UUID second) {
        Set<UUID> groups = groupsByMember.get(first);
        if (groups == null) return false;
        Set<UUID> others = groupsByMember.get(second);
        return others != null && !Collections.disjoint(groups, others);
    }
}
