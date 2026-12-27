package dev.akashic.voicechat.client.spatial;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;

/** Reads the same interpolated positions that the current frame is drawn with. Client thread only. */
public final class SpatialSceneSampler {

    private static final double MOUTH_HEIGHT = 0.9;
    private static final double SNEAK_DROP = 0.2;

    private SpatialSceneSampler() {}

    /** Returns null while there is no world to listen in. */
    @SuppressWarnings("unchecked")
    public static SpatialScene sample(Minecraft mc, float partialTicks) {
        EntityPlayer self = mc.thePlayer;
        if (self == null || mc.theWorld == null) return null;
        // The local player's posY is already at the eyes in 1.7.10. Everyone else's is at the feet.
        SpatialScene.Point ears = position(self, partialTicks, 0.0);
        float yaw = self.prevRotationYaw + (self.rotationYaw - self.prevRotationYaw) * partialTicks;
        float pitch = self.prevRotationPitch + (self.rotationPitch - self.prevRotationPitch) * partialTicks;
        if (!ears.finite() || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return null;

        Map<UUID, SpatialScene.Point> speakers = new HashMap<>();
        for (EntityPlayer player : (List<EntityPlayer>) mc.theWorld.playerEntities) {
            if (player == self) continue;
            double mouth = player.height * MOUTH_HEIGHT - (player.isSneaking() ? SNEAK_DROP : 0.0);
            speakers.put(player.getUniqueID(), position(player, partialTicks, Math.max(0.0, mouth)));
        }
        return new SpatialScene(ears, yaw, pitch, speakers);
    }

    private static SpatialScene.Point position(Entity entity, float partialTicks, double height) {
        return new SpatialScene.Point(
            entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks,
            entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks + height,
            entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks);
    }
}
