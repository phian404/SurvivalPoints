package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.tacz.guns.api.entity.IGunOperator;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Render interpolation for TaCZ's synchronized NPC aim progress.
 *
 * <p>TaCZ advances and synchronizes this value on the server, but its third-person
 * HumanoidModel hook reads the latest synchronized sample directly. We retain
 * the previous client-tick sample so the rendered arm pose can interpolate
 * between updates without changing the authoritative aim state.
 */
final class TaCZAimInterpolation {
    private static final Map<Integer, Sample> SAMPLES = new HashMap<>();

    private TaCZAimInterpolation() {
    }

    static void sample(BaseGuardianEntity entity) {
        float progress = 0.0F;
        if (NpcGuns.isGun(entity.getMainHandItem())) {
            progress = Mth.clamp(
                    IGunOperator.fromLivingEntity(entity).getSynAimingProgress(), 0.0F, 1.0F);
        }

        int entityId = entity.getId();
        UUID uuid = entity.getUUID();
        Sample sample = SAMPLES.get(entityId);
        if (sample == null || !sample.uuid.equals(uuid)) {
            SAMPLES.put(entityId, new Sample(uuid, progress, entity.tickCount));
            return;
        }

        if (sample.tickCount != entity.tickCount) {
            sample.previous = sample.current;
            sample.current = progress;
            sample.tickCount = entity.tickCount;
        }
    }

    static float get(BaseGuardianEntity entity, float partialTick) {
        Sample sample = SAMPLES.get(entity.getId());
        if (sample == null || !sample.uuid.equals(entity.getUUID())) {
            if (!NpcGuns.isGun(entity.getMainHandItem())) {
                return 0.0F;
            }
            return Mth.clamp(
                    IGunOperator.fromLivingEntity(entity).getSynAimingProgress(), 0.0F, 1.0F);
        }

        return Mth.clamp(
                Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), sample.previous, sample.current),
                0.0F, 1.0F);
    }

    static void forget(int entityId) {
        SAMPLES.remove(entityId);
    }

    static void clear() {
        SAMPLES.clear();
    }

    private static final class Sample {
        private final UUID uuid;
        private float previous;
        private float current;
        private int tickCount;

        private Sample(UUID uuid, float progress, int tickCount) {
            this.uuid = uuid;
            this.previous = progress;
            this.current = progress;
            this.tickCount = tickCount;
        }
    }
}
