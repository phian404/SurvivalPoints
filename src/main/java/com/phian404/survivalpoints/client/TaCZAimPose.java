package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.client.other.IThirdPersonAnimation;
import com.tacz.guns.api.client.other.ThirdPersonManager;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;

/**
 * Reapplies TaCZ's third-person gun pose with the synchronized NPC aim progress.
 *
 * <p>TaCZ's HumanoidModel mixin has already applied the raw synchronized value.
 * This pass replaces only arm rotations; body/head transforms and arm pivots are
 * restored so custom third-person animations and the existing turn pose remain
 * owned by their current pipeline.
 */
final class TaCZAimPose {
    private TaCZAimPose() {
    }

    static void apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick) {
        float progress = IGunOperator.fromLivingEntity(entity).getSynAimingProgress();
        TimelessAPI.getGunDisplay(entity.getMainHandItem()).ifPresent(display -> {
            Transform body = Transform.capture(model.body);
            Transform head = Transform.capture(model.head);
            Position rightArm = Position.capture(model.rightArm);
            Position leftArm = Position.capture(model.leftArm);

            IThirdPersonAnimation animation = ThirdPersonManager.getAnimation(display.getThirdPersonAnimation());
            if (progress <= 0.0F) {
                animation.animateGunHold(entity, model.rightArm, model.leftArm, model.body, model.head);
            } else {
                animation.animateGunAim(
                        entity, model.rightArm, model.leftArm, model.body, model.head, progress);
            }

            body.restore(model.body);
            head.restore(model.head);
            rightArm.restore(model.rightArm);
            leftArm.restore(model.leftArm);
        });
    }

    private record Transform(float x, float y, float z, float xRot, float yRot, float zRot) {
        private static Transform capture(ModelPart part) {
            return new Transform(part.x, part.y, part.z, part.xRot, part.yRot, part.zRot);
        }

        private void restore(ModelPart part) {
            part.x = x;
            part.y = y;
            part.z = z;
            part.xRot = xRot;
            part.yRot = yRot;
            part.zRot = zRot;
        }
    }

    private record Position(float x, float y, float z) {
        private static Position capture(ModelPart part) {
            return new Position(part.x, part.y, part.z);
        }

        private void restore(ModelPart part) {
            part.x = x;
            part.y = y;
            part.z = z;
        }
    }
}
