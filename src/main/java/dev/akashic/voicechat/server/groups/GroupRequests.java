package dev.akashic.voicechat.server.groups;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.akashic.voicechat.AkashicVoiceChat;

/**
 * Carries the group requests of the players from the network threads to the server thread, one per player and tick.
 * Groups are saved with the world and read the list of online players, and both belong to the server thread: a world
 * save that met a change made by a network thread could end the server.
 */
public final class GroupRequests {

    /** More than this waiting for one player is not somebody using the menu. */
    static final int MAX_WAITING = 16;

    public static final GroupRequests INSTANCE = new GroupRequests();

    private final Map<UUID, ArrayDeque<Runnable>> waiting = new LinkedHashMap<>();

    GroupRequests() {}

    /** @return false when the player already has too many waiting and this one is dropped */
    public synchronized boolean submit(UUID playerId, Runnable request) {
        ArrayDeque<Runnable> requests = waiting.computeIfAbsent(playerId, id -> new ArrayDeque<>());
        if (requests.size() >= MAX_WAITING) return false;
        requests.add(request);
        return true;
    }

    public void runNext() {
        for (Runnable request : takeNext()) {
            try {
                request.run();
            } catch (RuntimeException failure) {
                // One player's request must not end the server.
                AkashicVoiceChat.LOG.warn("A voice group request failed", failure);
            }
        }
    }

    private synchronized List<Runnable> takeNext() {
        if (waiting.isEmpty()) return List.of();
        List<Runnable> next = new ArrayList<>(waiting.size());
        waiting.values()
            .removeIf(requests -> {
                next.add(requests.poll());
                return requests.isEmpty();
            });
        return next;
    }

    public synchronized void forget(UUID playerId) {
        waiting.remove(playerId);
    }

    public synchronized void clear() {
        waiting.clear();
    }
}
