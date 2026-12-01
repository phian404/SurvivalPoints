package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;

/**
 * Снимок состояния стража для анимационных backend'ов.
 *
 * <p>Считается в фасаде ({@link GuardianAnimation}) один раз за вызов и
 * передаётся backend'у, чтобы тот не читал сущность заново на каждый слой.
 * Ссылок на типы PlayerAnimator здесь нет и быть не может.
 */
record GuardianPoseInputs(
        float aimProgress,
        boolean prone,
        boolean crouching,
        boolean sprinting,
        boolean inVehicle,
        boolean onGround,
        float movedThisTick) {

    static GuardianPoseInputs of(BaseGuardianEntity entity, float partialTick) {
        // TaCZ необязателен: без мода прицеливания нет, вместо падения — ноль.
        float aimProgress = 0.0F;
        if (NpcGuns.isLoaded()) {
            try {
                aimProgress = TaCZAimInterpolation.get(entity, partialTick);
            } catch (LinkageError absentMod) {
                aimProgress = 0.0F;
            }
        }
        return new GuardianPoseInputs(
                aimProgress,
                !entity.isSwimming() && entity.getPose() == Pose.SWIMMING,
                entity.isCrouching(),
                entity.isSprinting(),
                entity.getVehicle() != null,
                entity.onGround(),
                (float) Mth.length(entity.getX() - entity.xo, 0.0D, entity.getZ() - entity.zo));
    }
}
