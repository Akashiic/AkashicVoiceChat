package dev.akashic.voicechat.server.moderation;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

/**
 * Players whose voice the server does not pass on, as the Gateway's moderation does. Saved with the world. Changes come
 * from commands, on the server thread; the voice thread reads an immutable copy.
 */
public final class VoiceMutes extends WorldSavedData {

    static final String KEY = "akashicvoicechat_mutes";
    /** The same limit as the Gateway. */
    static final int MAX_ENTRIES = 4096;

    private static volatile VoiceMutes instance;

    private volatile Set<UUID> muted = Set.of();

    public VoiceMutes(String key) {
        super(key);
    }

    public static VoiceMutes get() {
        return instance;
    }

    /** The question of the voice thread, for every frame it receives. */
    public static boolean isSilenced(UUID playerId) {
        VoiceMutes current = instance;
        return current != null && current.isMuted(playerId);
    }

    public static void loadFromOverworld() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;
        World world = server.worldServerForDimension(0);
        VoiceMutes data = (VoiceMutes) world.mapStorage.loadData(VoiceMutes.class, KEY);
        if (data == null) {
            data = new VoiceMutes(KEY);
            world.mapStorage.setData(KEY, data);
        }
        use(data);
    }

    public static void unload() {
        use(null);
    }

    public static void use(VoiceMutes data) {
        instance = data;
    }

    public boolean isMuted(UUID playerId) {
        return muted.contains(playerId);
    }

    public int count() {
        return muted.size();
    }

    /** @return false when nothing changed: already so, or the list is full */
    public synchronized boolean set(UUID playerId, boolean mute) {
        Set<UUID> next = new HashSet<>(muted);
        if (mute ? next.size() >= MAX_ENTRIES || !next.add(playerId) : !next.remove(playerId)) return false;
        muted = Set.copyOf(next);
        markDirty();
        return true;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        Set<UUID> read = new HashSet<>();
        NBTTagList list = nbt.getTagList("muted", 10);
        for (int i = 0; i < list.tagCount() && read.size() < MAX_ENTRIES; i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            read.add(new UUID(entry.getLong("h"), entry.getLong("l")));
        }
        muted = Set.copyOf(read);
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list = new NBTTagList();
        for (UUID id : muted) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setLong("h", id.getMostSignificantBits());
            entry.setLong("l", id.getLeastSignificantBits());
            list.appendTag(entry);
        }
        nbt.setTag("muted", list);
    }
}
