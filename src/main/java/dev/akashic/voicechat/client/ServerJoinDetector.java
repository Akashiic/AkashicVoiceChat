package dev.akashic.voicechat.client;

/**
 * Sees when the proxy moves the player to another server. The connection stays open and no Forge event tells it
 * reliably, but only a join replaces the world and the player controller together: another dimension changes the world
 * alone, and a mod that installs its own controller, as Botania does, changes the controller alone.
 */
final class ServerJoinDetector {

    private Object world;
    private Object controller;

    /** @return true when the player joined another server since the last call */
    boolean movedTo(Object currentWorld, Object currentController) {
        boolean moved = world != null && currentWorld != world && currentController != controller;
        world = currentWorld;
        controller = currentController;
        return moved;
    }

    void reset() {
        world = null;
        controller = null;
    }
}
