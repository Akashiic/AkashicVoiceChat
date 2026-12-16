package dev.akashic.voicechat.platform.velocity;

import dev.akashic.voicechat.platform.bridge.AkashicVoiceChatSpeakerFrame;
import dev.akashic.voicechat.platform.bridge.ManagedPlayer;

import java.util.ArrayList;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class BackendRouteRegistry implements AutoCloseable {
    interface Route extends AutoCloseable {
        String backendName();
        boolean isOpen();
        boolean sendAttach(ManagedPlayer player);
        boolean sendDetach(UUID playerId);
        boolean sendFrame(AkashicVoiceChatSpeakerFrame frame);
        boolean sendReset(UUID speakerId);
        long droppedMediaFrames();
        int queuedMediaMessages();
        int queuedControlMessages();
        @Override
        void close();
    }

    private final ConcurrentHashMap<String, Route> routes = new ConcurrentHashMap<>();

    Route register(Route route) {
        Objects.requireNonNull(route, "route");
        String backend = validateBackend(route.backendName());
        return routes.put(backend, route);
    }
    Route readyRoute(String backendName) {
        Route route = routes.get(backendName);
        if (route == null || !route.isOpen()) return null;
        return route;
    }

    boolean isReady(String backendName) {
        return readyRoute(backendName) != null;
    }

    boolean unregister(Route route) {
        if (route == null) return false;
        return routes.remove(route.backendName(), route);
    }
    long droppedMediaFrames() {
        long total = 0L;
        for (Route route : routes.values()) total += route.droppedMediaFrames();
        return total;
    }

    int queuedMediaMessages() {
        int total = 0;
        for (Route route : routes.values()) total += route.queuedMediaMessages();
        return total;
    }

    int queuedControlMessages() {
        int total = 0;
        for (Route route : routes.values()) total += route.queuedControlMessages();
        return total;
    }

    @Override
    public void close() {
        ArrayList<Route> snapshot = new ArrayList<>(routes.values());
        routes.clear();
        for (Route route : snapshot) {
            try {
                route.close();
            } catch (RuntimeException ignored) {
                // best-effort shutdown
            }
        }
    }

    private static String validateBackend(String backendName) {
        if (backendName == null || backendName.isBlank() || backendName.length() > 64) {
            throw new IllegalArgumentException("invalid backend name");
        }
        return backendName;
    }
}
