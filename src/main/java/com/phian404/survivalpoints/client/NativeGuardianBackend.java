package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import net.minecraft.client.model.HumanoidModel;

/**
 * Pass-through backend без PlayerAnimator.
 *
 * <p>Ничего не делает и ничего не дублирует: ванильная походка, оружейная
 * стойка из {@code SurvivorBodyModel.applyWeaponAim} и процедурная перезарядка
 * продолжают работать через обычный модельный конвейер
 * ({@code GuardianModel.setupAnim}). {@code NpcReloadAnimation} свои данные
 * читает модель, а не backend.
 */
final class NativeGuardianBackend implements GuardianAnimationBackend {
    static final NativeGuardianBackend INSTANCE = new NativeGuardianBackend();

    private NativeGuardianBackend() {
    }

    @Override
    public boolean apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick,
            GuardianPoseInputs inputs) {
        return false;
    }
}
