package com.phian404.survivalpoints.client.model;

import com.phian404.survivalpoints.client.gun.NativeGunAimPose;
import com.phian404.survivalpoints.client.gun.NpcReloadAnimation;
import com.phian404.survivalpoints.client.gun.TaCZAimPose;
import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Items;

/**
 * Модель стража.
 *
 * <p>Вынесена из {@code ModEntityRenderers}, чтобы там осталась только
 * регистрация: класс содержит всю боевую анимацию — арбалет, перезарядку TaCZ,
 * нативный прицел и поворот рук вместе с торсом.
 */
public class GuardianModel extends SurvivorBodyModel<BaseGuardianEntity> {

    public GuardianModel(ModelPart root) {
        super(root);
    }

    @Override
    protected boolean deferWeaponAimToSubclass(BaseGuardianEntity entity) {
        // The final native aim pose must be applied after guardian overlays.
        return true;
    }

    @Override
    public void setupAnim(BaseGuardianEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        // Рендерер переиспользует по одному экземпляру модели на каждую
        // геометрию (WIDE/SLIM) для всех стражей соответствующего пола.
        // Возвращаем все части к baked pose, чтобы изменения позы прошлого
        // кадра или предыдущего NPC не переносились на следующую отрисовку.
        this.head.resetPose();
        this.hat.resetPose();
        this.body.resetPose();
        this.rightArm.resetPose();
        this.leftArm.resetPose();
        this.rightLeg.resetPose();
        this.leftLeg.resetPose();

        // Поза арбалета определяется предметом в руке, а не состоянием:
        // предмет доступен клиенту и не зависит от синхронизации enum.
        boolean holstered = entity.isWeaponHolstered();
        boolean currentCharging = !holstered && entity.isCharging();
        boolean currentEating = !holstered && entity.getMainHandItem().is(Items.BREAD);
        boolean holdingCrossbow = !holstered && entity.getMainHandItem().is(Items.CROSSBOW);

        float chargeProgress = entity.getCrossbowChargeProgress();
        if (holdingCrossbow && !currentEating) {
            if (currentCharging) {
                this.rightArmPose = HumanoidModel.ArmPose.EMPTY;
                this.leftArmPose = HumanoidModel.ArmPose.EMPTY;
            } else {
                this.rightArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
                this.leftArmPose = HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }
        } else {
            this.rightArmPose = HumanoidModel.ArmPose.EMPTY;
            this.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        }

        super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        if (currentCharging && !currentEating && holdingCrossbow) {
            // Повторяем ванильный animateCrossbowCharge для праворукой позы,
            // используя chargeProgress стража вместо getTicksUsingItem() игрока.
            float progress = Mth.clamp(chargeProgress, 0.0F, 1.0F);
            float baseArmX = -0.97079635F;

            this.rightArm.xRot = baseArmX;
            this.rightArm.yRot = -0.8F;
            this.leftArm.xRot = Mth.lerp(progress, baseArmX, (float) (-Math.PI / 2));
            this.leftArm.yRot = Mth.lerp(progress, 0.4F, 0.85F);
        }
        if (currentEating) {
            this.rightArm.xRot = 0.0F;
            this.rightArm.yRot = 0.0F;
            this.rightArm.zRot = 0.0F;
            this.leftArm.xRot = 0.0F;
            this.leftArm.yRot = 0.0F;
            this.leftArm.zRot = 0.0F;
        }

        // Перезарядка NPC использует только нативную процедурную позу.
        float reloadWeight = 0.0F;
        if (!holstered && !currentEating && NpcGuns.isGun(entity.getMainHandItem())) {
            NpcReloadAnimation.Pose reloadPose = NpcReloadAnimation.getPose(
                    entity, Minecraft.getInstance().getFrameTime());
            float weight = reloadPose.weight();
            reloadWeight = weight;
            if (weight > 0.001F) {
                float t = reloadPose.elapsedTicks();
                float lower = Mth.clamp(t / 5.0F, 0.0F, 1.0F);
                lower = lower * lower * (3.0F - 2.0F * lower);

                // Правая рука удерживает оружие, но опускает его для перезарядки.
                float rightX = Mth.lerp(lower, this.rightArm.xRot, -0.92F);
                float rightY = Mth.lerp(lower, this.rightArm.yRot, -0.18F);

                float leftX;
                float leftY;
                float leftZ;
                if (t < 5.0F) {
                    float p = smoothReloadStep(t, 0.0F, 5.0F);
                    leftX = Mth.lerp(p, this.leftArm.xRot, -1.02F);
                    leftY = Mth.lerp(p, this.leftArm.yRot, 0.92F);
                    leftZ = Mth.lerp(p, this.leftArm.zRot, -0.12F);
                } else if (t < 12.0F) {
                    // Рука сходит с цевья и тянется к магазину.
                    float p = smoothReloadStep(t, 5.0F, 12.0F);
                    leftX = Mth.lerp(p, -1.02F, -0.18F);
                    leftY = Mth.lerp(p, 0.92F, 1.08F);
                    leftZ = Mth.lerp(p, -0.12F, -0.30F);
                } else if (t < 18.0F) {
                    // Извлечение магазина.
                    float p = smoothReloadStep(t, 12.0F, 18.0F);
                    leftX = Mth.lerp(p, -0.18F, -0.72F);
                    leftY = Mth.lerp(p, 1.08F, 0.98F);
                    leftZ = Mth.lerp(p, -0.30F, -0.18F);
                } else if (t < 25.0F) {
                    // Вставка нового магазина.
                    float p = smoothReloadStep(t, 18.0F, 25.0F);
                    leftX = Mth.lerp(p, -0.72F, -0.92F);
                    leftY = Mth.lerp(p, 0.98F, 0.72F);
                    leftZ = Mth.lerp(p, -0.18F, 0.12F);
                } else if (t < 31.0F) {
                    // Движение к затвору / рукояти взведения.
                    float p = smoothReloadStep(t, 25.0F, 31.0F);
                    leftX = Mth.lerp(p, -0.92F, -1.18F);
                    leftY = Mth.lerp(p, 0.72F, 0.40F);
                    leftZ = Mth.lerp(p, 0.12F, 0.22F);
                } else if (t < 39.0F) {
                    // Возврат руки на цевьё.
                    float p = smoothReloadStep(t, 31.0F, 39.0F);
                    leftX = Mth.lerp(p, -1.18F, -1.40F);
                    leftY = Mth.lerp(p, 0.40F, 0.80F);
                    leftZ = Mth.lerp(p, 0.22F, 0.0F);
                } else {
                    // Если конкретное оружие перезаряжается дольше, NPC
                    // удерживает оружие в опущенной готовой стойке до события TACZ.
                    leftX = -1.40F;
                    leftY = 0.80F;
                    leftZ = 0.0F;
                }

                if (t >= 8.0F && t <= 25.0F) {
                    leftX += Mth.sin(t * 0.65F) * 0.035F;
                }

                this.rightArm.xRot = Mth.lerp(weight, this.rightArm.xRot, rightX);
                this.rightArm.yRot = Mth.lerp(weight, this.rightArm.yRot, rightY);
                this.leftArm.xRot = Mth.lerp(weight, this.leftArm.xRot, leftX);
                this.leftArm.yRot = Mth.lerp(weight, this.leftArm.yRot, leftY);
                this.leftArm.zRot = Mth.lerp(weight, this.leftArm.zRot, leftZ);
            }
        }

        // Прицел применяется последним и уступает процедурной позе перезарядки,
        // чтобы руки не перезаписывали движения извлечения и установки магазина.
        //
        // Владелец рук задаётся контрактом, а не backend'ом: для оружия TACZ
        // руки каждый кадр ставит сам TaCZ (HumanoidModelMixin → InnerThirdPersonManager),
        // и наша поза лишь перезаписывает его прицеливание стойкой удержания.
        // Поэтому при оружии TaCZ процедурный прицел не применяется; безоружный
        // страж и остальные предметы идут прежним путём.
        // Поза натягивания арбалета уже выставлена выше и должна остаться:
        // общая поза «оружие к плечу» перезаписывает обе руки и гасит
        // движение левой руки к тетиве.
        if (!holstered && !currentEating && !currentCharging && reloadWeight <= 0.001F
                && !NpcGuns.isGun(entity.getMainHandItem())) {
            applyWeaponAim(entity, netHeadYaw, headPitch);
        }

        boolean weaponPoseActive = !holstered && (entity.isWeaponRaised()
                || NpcGuns.isReloading(entity));

        // Фактическое прицеливание TaCZ, а не наша визуальная поза: poseRaised
        // может оставаться поднятым в подготовительном отходе, но прицельную
        // позу aim_upper страж принимает только при реальном прицеле.
        boolean taczAiming = !holstered && NpcGuns.isAiming(entity);
        float nativeAimBlendWeight = -1.0F;
        if (!holstered && !currentEating && reloadWeight <= 0.001F
                && NpcGuns.isGun(entity.getMainHandItem())) {
            nativeAimBlendWeight = NativeGunAimPose.applyBlended(
                    entity, this, this.head.xRot, Minecraft.getInstance().getFrameTime(),
                    taczAiming);
            // Packs without aim_upper retain the existing TaCZ third-person pose.
            if (nativeAimBlendWeight < 0.0F && taczAiming) {
                TaCZAimPose.apply(entity, this, Minecraft.getInstance().getFrameTime());
            }
        }

        // Apply the native body-yaw correction to the selected native arm pose.
        // The rigid arm transform preserves the gun-pack hand/grip alignment.
        boolean nativeAimBlendActive = nativeAimBlendWeight > 0.0001F;
        if ((weaponPoseActive || nativeAimBlendActive)
                && NpcGuns.isGun(entity.getMainHandItem())) {
            float aimCorrectionWeight = nativeAimBlendWeight >= 0.0F ? nativeAimBlendWeight : 1.0F;
            float headLimit = GuardianTuning.MAX_HEAD_YAW_OFFSET * Mth.DEG_TO_RAD;
            float wrappedHeadYaw = Mth.wrapDegrees(
                    this.head.yRot * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
            float clampedHeadYaw = Mth.clamp(wrappedHeadYaw, -headLimit, headLimit);
            float armTurn = (clampedHeadYaw - wrappedHeadYaw) * aimCorrectionWeight;
            this.head.yRot = clampedHeadYaw;
            if (armTurn != 0.0F) {
                this.rightArm.yRot += armTurn;
                this.leftArm.yRot += armTurn;
            }

            float torsoTurn = Mth.clamp(
                    clampedHeadYaw * GuardianTuning.TORSO_FOLLOW_SHARE,
                    -GuardianTuning.MAX_TORSO_YAW_OFFSET * Mth.DEG_TO_RAD,
                    GuardianTuning.MAX_TORSO_YAW_OFFSET * Mth.DEG_TO_RAD)
                    * aimCorrectionWeight;
            this.body.yRot += torsoTurn;
            // Keep both hands rigidly aligned with the torso turn. Adding
            // only yRot changes the arm's local Euler rotation and makes
            // the support hand drift away from the foregrip at large aim
            // offsets.
            turnArmWithTorso(this.rightArm, torsoTurn);
            turnArmWithTorso(this.leftArm, torsoTurn);
        }

        // В обычной стойке голова может смотреть в сторону, но руки не должны
        // повторять весь её yaw: иначе оружие проходит сквозь корпус или уходит
        // за спину. Для каждой руки сохраняем собственный offset исходной позы
        // ванильного/TaCZ хвата и ограничиваем только добавку от поворота головы.
        // Боевой прицел, заряд арбалета, перезарядка и еда остаются нетронутыми.
        boolean holdingYawLimitedWeapon = !holstered
                && (holdingCrossbow || NpcGuns.isGun(entity.getMainHandItem()));
        if (holdingYawLimitedWeapon && !currentCharging && !currentEating
                && !entity.isCombatGoalActive()
                && !entity.isWeaponRaised() && !entity.isFacingTarget()
                && !NpcGuns.isReloading(entity) && reloadWeight <= 0.001F) {
            float headYaw = Mth.wrapDegrees(
                    this.head.yRot * Mth.RAD_TO_DEG)
                    * Mth.DEG_TO_RAD;
            float limitedHeadYaw = Mth.clamp(
                    headYaw,
                    -GuardianTuning.NON_COMBAT_WEAPON_ARM_MAX_YAW_OFFSET * Mth.DEG_TO_RAD,
                    GuardianTuning.NON_COMBAT_WEAPON_ARM_MAX_YAW_OFFSET * Mth.DEG_TO_RAD);

            float rightArmYawOffset = this.rightArm.yRot - headYaw;
            this.rightArm.yRot = rightArmYawOffset + limitedHeadYaw;

            float leftArmYawOffset = this.leftArm.yRot - headYaw;
            this.leftArm.yRot = leftArmYawOffset + limitedHeadYaw;
        }

        // Ванильная HumanoidModel не рисует Pose.SITTING для гуманоидов.
        // Для посадки на землю опускаем всю модель, а не только торс:
        // иначе согнутые ноги остаются на высоте стоячей позы и NPC выглядит
        // подвешенным. Смещение одинаковое для всех основных частей, поэтому
        // стыки корпуса, головы и конечностей сохраняются.
        if (entity.getPose() == Pose.SITTING) {
            final float seatedDrop = 10.0F; // Raise the seated model by 1 px.
            this.head.y += seatedDrop;
            this.body.y += seatedDrop;
            this.rightArm.y += seatedDrop;
            this.leftArm.y += seatedDrop;
            this.rightLeg.y += seatedDrop;
            this.leftLeg.y += seatedDrop;

            this.body.xRot = 0.0F;
            this.rightLeg.xRot = -1.5F;
            this.leftLeg.xRot = -1.5F;
            this.rightLeg.yRot = 0.0F;
            this.leftLeg.yRot = 0.0F;
            this.rightArm.xRot = -0.2618F; // 15 degrees forward from the relaxed vertical pose.
            this.leftArm.xRot = -0.2618F;
            this.rightArm.yRot = 0.0F;
            this.leftArm.yRot = 0.0F;
            this.rightArm.zRot = 0.12F;
            this.leftArm.zRot = -0.12F;
        }

        // Волосы/шляпа — отдельная ModelPart: копируем после сидячего смещения,
        // чтобы они повторяли и наклон головы, и её новое положение.
        this.hat.copyFrom(this.head);

        // Анимацию удара мечом не трогаем: её рисует ванильная
        // HumanoidModel (setupAttackAnimation по LivingEntity.swingAnimation).
    }

    /**
     * Поворот части тела вместе с торсом — жёсткий поворот, а не добавка yaw.
     *
     * <p>Порядок углов у {@code ModelPart} — {@code Rz·Ry·Rx}: добавка к
     * {@code yRot} при больших {@code xRot}/{@code zRot} уводит кисть с цевья.
     * Поэтому пивот поворачивается в плоскости XZ, матрица умножается слева на
     * {@code Ry(turn)} и раскладывается обратно в углы Эйлера.
     */
    private static void turnArmWithTorso(ModelPart part, float turn) {
        if (turn == 0.0F) {
            return;
        }
        float cos = Mth.cos(turn);
        float sin = Mth.sin(turn);
        float x = part.x;
        float z = part.z;
        part.x = x * cos + z * sin;
        part.z = -x * sin + z * cos;
        float cx = Mth.cos(part.xRot);
        float sx = Mth.sin(part.xRot);
        float cy = Mth.cos(part.yRot);
        float sy = Mth.sin(part.yRot);
        float cz = Mth.cos(part.zRot);
        float sz = Mth.sin(part.zRot);
        float m00 = cz * cy;
        float m01 = cz * sy * sx - sz * cx;
        float m02 = cz * sy * cx + sz * sx;
        float m10 = sz * cy;
        float m20 = -sy;
        float m21 = cy * sx;
        float m22 = cy * cx;
        float n00 = cos * m00 + sin * m20;
        float n20 = -sin * m00 + cos * m20;
        float n21 = -sin * m01 + cos * m21;
        float n22 = -sin * m02 + cos * m22;
        part.yRot = (float) Math.asin(Mth.clamp(-n20, -1.0F, 1.0F));
        part.zRot = (float) Math.atan2(m10, n00);
        part.xRot = (float) Math.atan2(n21, n22);
    }

    private static float smoothReloadStep(float value, float start, float end) {
        float p = Mth.clamp((value - start) / (end - start), 0.0F, 1.0F);
        return p * p * (3.0F - 2.0F * p);
    }
}
