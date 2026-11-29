package com.phian404.survivalpoints.mixin.client;

import com.phian404.survivalpoints.client.NpcReloadAnimation;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Применяет позу перезарядки после TACZ HumanoidModelMixin.
 *
 * <p>Обычный GuardianModel.setupAnim вызывается раньше, чем mixin TACZ,
 * поэтому поза перезарядки должна накладываться в самом конце setupAnim.
 */
@Mixin(value = HumanoidModel.class, priority = 900)
public abstract class HumanoidModelReloadMixin<T extends LivingEntity> {
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void survivalpoints$applyNpcReloadPose(T entity, float limbSwing, float limbSwingAmount,
                                                   float ageInTicks, float netHeadYaw, float headPitch,
                                                   CallbackInfo ci) {
        if (!(entity instanceof BaseGuardianEntity guardian)
                || guardian.isEating()
                || !NpcGuns.isGun(guardian.getMainHandItem())) {
            return;
        }

        NpcReloadAnimation.Pose pose = NpcReloadAnimation.getPose(guardian, Minecraft.getInstance().getFrameTime());
        float weight = pose.weight();
        if (weight <= 0.001F) {
            return;
        }

        float t = pose.elapsedTicks();

        // Этап 1: опустить оружие и освободить левую руку.
        float rightX = -1.4F + smooth(t, 0.0F, 5.0F) * 0.48F;
        float rightY = -0.30F + smooth(t, 0.0F, 5.0F) * 0.12F;

        // Этапы 2-5: извлечь магазин, вставить его, дослать затвор и вернуть руку.
        float leftX;
        float leftY;
        float leftZ;
        if (t < 5.0F) {
            float p = smooth(t, 0.0F, 5.0F);
            leftX = Mth.lerp(p, -1.4F, -1.02F);
            leftY = Mth.lerp(p, 0.80F, 0.95F);
            leftZ = Mth.lerp(p, 0.0F, -0.12F);
        } else if (t < 12.0F) {
            float p = smooth(t, 5.0F, 12.0F);
            leftX = Mth.lerp(p, -1.02F, -0.18F);
            leftY = Mth.lerp(p, 0.95F, 1.08F);
            leftZ = Mth.lerp(p, -0.12F, -0.28F);
        } else if (t < 18.0F) {
            float p = smooth(t, 12.0F, 18.0F);
            leftX = Mth.lerp(p, -0.18F, -0.82F);
            leftY = Mth.lerp(p, 1.08F, 0.94F);
            leftZ = Mth.lerp(p, -0.28F, 0.16F);
        } else if (t < 25.0F) {
            float p = smooth(t, 18.0F, 25.0F);
            leftX = Mth.lerp(p, -0.82F, -1.16F);
            leftY = Mth.lerp(p, 0.94F, 0.42F);
            leftZ = Mth.lerp(p, 0.16F, 0.24F);
        } else if (t < 34.0F) {
            float p = smooth(t, 25.0F, 34.0F);
            leftX = Mth.lerp(p, -1.16F, -1.4F);
            leftY = Mth.lerp(p, 0.42F, 0.80F);
            leftZ = Mth.lerp(p, 0.24F, 0.0F);
        } else {
            leftX = -1.4F;
            leftY = 0.80F;
            leftZ = 0.0F;
        }

        // Небольшое движение кисти во время работы с магазином, чтобы рука не выглядела статичной.
        if (t >= 7.0F && t <= 23.0F) {
            leftX += Mth.sin(t * 0.65F) * 0.035F;
        }

        rightArm.xRot = Mth.lerp(weight, rightArm.xRot, rightX);
        rightArm.yRot = Mth.lerp(weight, rightArm.yRot, rightY);
        leftArm.xRot = Mth.lerp(weight, leftArm.xRot, leftX);
        leftArm.yRot = Mth.lerp(weight, leftArm.yRot, leftY);
        leftArm.zRot = Mth.lerp(weight, leftArm.zRot, leftZ);
    }

    private static float smooth(float value, float start, float end) {
        float t = Mth.clamp((value - start) / (end - start), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
