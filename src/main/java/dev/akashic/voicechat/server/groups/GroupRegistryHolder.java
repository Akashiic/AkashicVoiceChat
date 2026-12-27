package dev.akashic.voicechat.server.groups;

import java.util.function.Consumer;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

public final class GroupRegistryHolder {

    private static volatile GroupRegistry instance;

    private GroupRegistryHolder() {}

    public static synchronized void initFromOverworld() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;
        instance = GroupRegistry.loadFor(server.worldServerForDimension(0));
    }

    public static synchronized void clear() {
        instance = null;
        GroupRequests.INSTANCE.clear();
    }

    /** For the network threads: runs on the server thread, unless the player is gone or the server stops first. */
    public static void submit(EntityPlayerMP player, Consumer<GroupRegistry> request) {
        GroupRequests.INSTANCE.submit(player.getUniqueID(), () -> {
            GroupRegistry groups = instance;
            if (groups != null) request.accept(groups);
        });
    }

    public static GroupRegistry get() {
        return instance;
    }
}
