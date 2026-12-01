package com.phian404.survivalpoints.client;

import com.mojang.logging.LogUtils;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.phian404.survivalpoints.init.GuardianTrace;
import com.phian404.survivalpoints.init.GuardianTuning;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.api.layered.modifier.SpeedModifier;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.impl.animation.AnimationApplier;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;

import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Plays the same gun-pack PlayerAnimator locomotion and action clips that TaCZ
 * uses for players, but on SurvivalPoints Guardian humanoid models.
 *
 * <p>All state is client-only and keyed per entity. TaCZ remains authoritative
 * for aiming, shooting, melee and reload gameplay state. Все типы
 * {@code dev.kosmx.*} живут только здесь и в {@link NpcReloadAnimationAssets}.
 */
final class PlayerAnimatorBackend implements GuardianAnimationBackend {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LOWER_LAYER_PRIORITY = 10;
    private static final int UPPER_LOOP_LAYER_PRIORITY = 20;
    private static final int UPPER_ACTION_LAYER_PRIORITY = 30;
    private static final int LOOP_FADE_TICKS = 8;
    private static final int ACTION_FADE_TICKS = 5;
    // Фактическое смещение за тик в блоках: 0.015 — 0.3 м/с (начало шага),
    // 0.01 — 0.2 м/с (ниже этого страж уже стоит). Сглаженный
    // walkAnimation.speed() не используется: он после остановки ещё несколько
    // тиков держится выше порога, и walk_lower доигрывает лишний шаг.
    private static final float LOWER_START_SPEED = 0.015F;
    private static final float LOWER_STOP_SPEED = 0.01F;
    private static final int LOWER_START_TICKS = 2;
    // Остановка — два тика подряд без смещения: одиночный шаг NPC успевает
    // провалиться ниже порога на середине шага, и walk_lower обрывался на
    // полшаге; второй тик даёт клипу доиграть цикл.
    private static final int LOWER_STOP_TICKS = 2;
    // Ноги ведёт ванильная анимация (шаг, присед, бой): нижние клипы TaCZ
    // (hold_lower/walk_lower/run_lower) и запасная стойка к ним не применяются.
    private static final boolean NATIVE_LEGS = true;
    // Торс тоже ведёт ванильная модель и наш доворот, а не клип: у гуманоидной
    // модели торс не родитель головы и рук, поэтому наклон и сдвиг торса из
    // клипа приходилось переносить на них вручную, и поза расходилась.
    private static final boolean NATIVE_TORSO = true;

    private final Map<Integer, State> active = new HashMap<>();

    PlayerAnimatorBackend() {
    }

    /**
     * Called by the TaCZ reload event. The action layer takes priority over
     * locomotion while the lower-body walk cycle can continue independently.
     */
    @Override
    public boolean beginReload(BaseGuardianEntity entity, ItemStack gunStack) {
        State state = getOrCreateState(entity, gunStack);
        if (state == null) {
            return false;
        }

        boolean prone = isProne(entity);
        state.reloadClipAvailable = state.playOnce(prone ? "lie_reload" : "reload_upper", true);
        return state.reloadClipAvailable;
    }

    @Override
    public void finishReload(BaseGuardianEntity entity) {
        State state = getState(entity);
        if (state != null) {
            state.fadeAction();
        }
    }

    @Override
    public boolean reloadClipOwnsArms(BaseGuardianEntity entity) {
        State state = getState(entity);
        if (state == null || !state.reloadClipAvailable) {
            return false;
        }
        IAnimation current = state.upperAction.getAnimation();
        return current != null && current.isActive();
    }

    @Override
    public void shot(BaseGuardianEntity entity, ItemStack gunStack) {
        State state = getOrCreateState(entity, gunStack);
        if (state == null) {
            return;
        }

        boolean prone = isProne(entity);
        boolean aiming = aimingProgress(entity) > 0.05F;
        String animation = prone
                ? (aiming ? "lie_aim_fire" : "lie_normal_fire")
                : (aiming ? "aim_fire_upper" : "normal_fire_upper");
        boolean played = state.playOnce(animation, false);
        // Временная диагностика (убрать после разбора «при стрельбе
        // опускается»): какой fire-клип выбран и взял ли его action-слой.
        if (GuardianTrace.isEnabled()) {
            LOGGER.info("[SP-клиент] g{} выстрел: тик={} aimProgress={} клип={} сыгран={} верхнийЦикл={}",
                    entity.getId(), entity.tickCount, String.format("%.2f", aimingProgress(entity)),
                    animation, played, state.upperLoopName);
        }
    }

    @Override
    public void melee(BaseGuardianEntity entity, ItemStack gunStack) {
        State state = getOrCreateState(entity, gunStack);
        if (state == null) {
            return;
        }

        String animation = switch (entity.getRandom().nextInt(3)) {
            case 0 -> "melee_upper";
            case 1 -> "melee_2_upper";
            default -> "melee_3_upper";
        };
        state.playOnce(animation, false);
    }

    /**
     * Applies the current upper/lower animation stack after vanilla and TaCZ
     * have calculated the Guardian's base humanoid pose.
     */
    @Override
    public boolean apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick,
            GuardianPoseInputs inputs) {
        // Повторяем ограничения TaCZ AnimationManager: gun-pack клипы не
        // должны перезаписывать специальные позы сна, плавания, лазания и полёта.
        if (!canAnimate(entity)) {
            forget(entity);
            return false;
        }

        ItemStack held = entity.getMainHandItem();
        if (!NpcGuns.isGun(held)) {
            forget(entity);
            return false;
        }

        State state = getOrCreateState(entity, held);
        if (state == null) {
            return false;
        }

        boolean reloadPoseActive = NpcReloadAnimation.getPose(entity, partialTick).weight() > 0.001F;
        if (reloadPoseActive && !state.reloadClipAvailable) {
            return false;
        }
        if (!reloadPoseActive) {
            state.reloadClipAvailable = false;
        }

        float aimProgress = inputs.aimProgress();
        state.applier.setTickDelta(Mth.clamp(partialTick, 0.0F, 1.0F));
        // Голова и торс берутся из клипа. Направление головы принадлежит
        // синхронизации, а не клипу: в клипах TaCZ yaw головы нулевой, и без
        // этой защиты голова смотрит строго вперёд относительно корпуса —
        // head-first turn пропадает. Клип задаёт только наклон и крен.
        float headYaw = model.head.yRot;
        // Наклон по цели клип тоже перезаписывает своим ключом стойки, поэтому
        // взгляд по вертикали возвращаем добавкой, как делает TaCZ у игрока.
        float headPitch = model.head.xRot;
        updateRotationOnly(state.applier, "head", model.head);
        model.head.yRot = headYaw;
        model.head.xRot += headPitch;
        // Торс, голова и руки — соседние ModelPart, а не единая иерархия.
        // Поэтому смещение торса из gun-pack клипа переносим на голову и плечи
        // вручную: иначе клип двигает грудь, а руки остаются на старых пивотах.
        // С NATIVE_TORSO клип торс не трогает, смещения нулевые.
        float torsoOffsetX = 0.0F;
        float torsoOffsetY = 0.0F;
        float torsoOffsetZ = 0.0F;
        if (!NATIVE_TORSO) {
            float torsoX = model.body.x;
            float torsoY = model.body.y;
            float torsoZ = model.body.z;
            state.applier.updatePart("torso", model.body);
            torsoOffsetX = model.body.x - torsoX;
            torsoOffsetY = model.body.y - torsoY;
            torsoOffsetZ = model.body.z - torsoZ;
        }
        model.head.x += torsoOffsetX;
        model.head.y += torsoOffsetY;
        model.head.z += torsoOffsetZ;

        state.applier.updatePart("rightArm", model.rightArm);
        state.applier.updatePart("leftArm", model.leftArm);
        model.rightArm.x += torsoOffsetX;
        model.rightArm.y += torsoOffsetY;
        model.rightArm.z += torsoOffsetZ;
        model.leftArm.x += torsoOffsetX;
        model.leftArm.y += torsoOffsetY;
        model.leftArm.z += torsoOffsetZ;

        // Голова поворачивается первой, но полный headYaw на руках ломает хват:
        // при взгляде через плечо ствол уходит за спину. Корпус и обе руки
        // повторяют только долю поворота головы; остаток остаётся шее.
        // Сами руки продолжают получать pitch головы, чтобы оружие сопровождало
        // вертикальное наведение, но yaw не складывается с клипом целиком.
        float torsoTurn = 0.0F;
        if (entity.isWeaponRaised() && !reloadPoseActive && !reloadClipOwnsArms(entity)
                && NpcGuns.isGun(held)) {
            float headLimit = GuardianTuning.MAX_HEAD_YAW_OFFSET * Mth.DEG_TO_RAD;
            float clampedHeadYaw = Mth.clamp(
                    Mth.wrapDegrees(headYaw * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD,
                    -headLimit, headLimit);
            torsoTurn = Mth.clamp(
                    clampedHeadYaw * GuardianTuning.TORSO_FOLLOW_SHARE,
                    -GuardianTuning.MAX_TORSO_YAW_OFFSET * Mth.DEG_TO_RAD,
                    GuardianTuning.MAX_TORSO_YAW_OFFSET * Mth.DEG_TO_RAD);
            model.body.yRot += torsoTurn;
            turnRigidly(model.rightArm, torsoTurn);
            turnRigidly(model.leftArm, torsoTurn);
            model.rightArm.xRot += headPitch;
            model.leftArm.xRot += headPitch;
        }
        // Нижние клипы несут готовую стойку ног: их позиции — пивоты рига
        // (rightLeg -1.9/12/0.1, leftLeg 1.9/12/0.1 плюс смещение), а модель
        // стража собрана из ванильной сетки игрока. Поэтому позиция и поворот
        // ног применяются из клипа как есть, без пересчёта.
        if (!NATIVE_LEGS) {
            if (state.hasLowerClip()) {
                state.applier.updatePart("rightLeg", model.rightLeg);
                state.applier.updatePart("leftLeg", model.leftLeg);
            } else {
                applyStationaryCombatStance(entity, model, aimProgress);
            }
        }
        // Ванильный setupAnim копирует оверлей скина с головы до того, как клип её
        // поворачивает, поэтому волосы отстают от головы. Копируем после позы.
        model.hat.copyFrom(model.head);
        return true;
    }

    // Порядок углов ModelPart — Rz·Ry·Rx, поэтому «yRot += turn» не поворачивает
    // часть вокруг оси тела: при больших xRot/zRot из клипа (левая рука ~-110°)
    // кисть уезжает с цевья. Поворачиваем матрицу слева и раскладываем обратно.
    private static void turnRigidly(ModelPart part, float turn) {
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

    @Override
    public void tick(ClientLevel level) {
        Iterator<Map.Entry<Integer, State>> iterator = active.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, State> entry = iterator.next();
            State state = entry.getValue();
            Entity tracked = level.getEntity(entry.getKey());

            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || guardian.isRemoved()
                    || !guardian.getUUID().equals(state.uuid)
                    || !canAnimate(guardian)
                    || !NpcGuns.isGun(guardian.getMainHandItem())) {
                iterator.remove();
                continue;
            }

            state.tickLocomotion(guardian);
            state.stack.tick();
            state.cleanupFinishedAction();
        }
    }

    @Override
    public void forget(BaseGuardianEntity entity) {
        State state = active.get(entity.getId());
        if (state != null && state.uuid.equals(entity.getUUID())) {
            active.remove(entity.getId());
        }
    }

    @Override
    public void resetAll() {
        active.clear();
    }

    private State getState(BaseGuardianEntity entity) {
        State state = active.get(entity.getId());
        return state != null && state.uuid.equals(entity.getUUID()) ? state : null;
    }

    private State getOrCreateState(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!entity.level().isClientSide || !canAnimate(entity)
                || !(gunStack.getItem() instanceof IGun)) {
            return null;
        }

        Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(gunStack);
        if (display.isEmpty()) {
            return null;
        }

        ResourceLocation animationSet = display.get().getPlayerAnimator3rd();
        if (animationSet == null) {
            return null;
        }

        State current = getState(entity);
        if (current != null && current.animationSet.equals(animationSet)) {
            return current;
        }

        if (NpcReloadAnimationAssets.get().find(animationSet, "hold_upper").isEmpty()) {
            return null;
        }

        State created = new State(entity, animationSet);
        active.put(entity.getId(), created);
        com.mojang.logging.LogUtils.getLogger().info(
                "NPC PlayerAnimator enabled: entity={}, set={}, hold_upper={}, walk_upper={}, run_upper={}, aim_upper={}, hold_lower={}, walk_lower={}, run_lower={}, reload_upper={}",
                entity.getUUID(), animationSet,
                NpcReloadAnimationAssets.get().find(animationSet, "hold_upper").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "walk_upper").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "run_upper").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "aim_upper").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "hold_lower").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "walk_lower").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "run_lower").isPresent(),
                NpcReloadAnimationAssets.get().find(animationSet, "reload_upper").isPresent());
        return created;
    }

    private static float aimingProgress(BaseGuardianEntity entity) {
        return Mth.clamp(IGunOperator.fromLivingEntity(entity).getSynAimingProgress(), 0.0F, 1.0F);
    }

    private static boolean canAnimate(BaseGuardianEntity entity) {
        Pose pose = entity.getPose();
        // Gun-pack locomotion/action clips belong only to the active TaCZ
        // weapon state. A guardian may keep a gun equipped while executing
        // camp-rest, guard-post or other non-combat goals; those goals must
        // retain their own presentation. Reload is the sole exception because
        // its action clip must continue even while the weapon is lowered.
        boolean taczAction = entity.isWeaponRaised() || NpcGuns.isReloading(entity);
        return taczAction
                && pose != Pose.SLEEPING
                && pose != Pose.FALL_FLYING
                && !entity.onClimbable()
                && !entity.isSwimming();
    }

    private static boolean isProne(BaseGuardianEntity entity) {
        return !entity.isSwimming() && entity.getPose() == Pose.SWIMMING;
    }

    private static String upperLoopName(BaseGuardianEntity entity, float movement, boolean aiming) {
        if (isProne(entity)) {
            if (movement > 0.05F) {
                return "lie_move";
            }
            return aiming ? "lie_aim" : "lie";
        }

        if (aiming) {
            return "aim_upper";
        }
        if (entity.isSprinting()) {
            return entity.isCrouching() ? "crouch_walk_upper" : "run_upper";
        }
        if (movement > 0.05F) {
            return entity.isCrouching() ? "crouch_walk_upper" : "walk_upper";
        }
        return "hold_upper";
    }

    private static String lowerLoopName(BaseGuardianEntity entity, boolean moving) {
        if (entity.getVehicle() != null) {
            return "ride_lower";
        }
        if (!entity.onGround()) {
            return "hold_lower";
        }
        if (!moving && !entity.isSprinting()) {
            return entity.isCrouching() ? "crouch_lower" : "hold_lower";
        }
        if (entity.isSprinting()) {
            return entity.isCrouching() ? "crouch_walk_lower" : "run_lower";
        }
        return entity.isCrouching() ? "crouch_walk_lower" : "walk_lower";
    }

    /**
     * Запасная процедурная стойка на случай, когда клип нижнего слоя не найден:
     * TaCZ не предоставляет универсальный aim_lower, поэтому при неподвижном
     * прицеливании добавляем симметричное расставление ног и лёгкий перенос в
     * готовую стойку. Пока нижний клип играет, стойку задаёт он, и добавка не
     * применяется, чтобы не складывать две разные стойки.
     */
    private static void applyStationaryCombatStance(
            BaseGuardianEntity entity, HumanoidModel<?> model, float aimProgress) {
        if (aimProgress <= 0.05F
                || !entity.onGround()
                || entity.isCrouching()
                || entity.isSprinting()
                || entity.getVehicle() != null
                || entity.walkAnimation.speed() > 0.05F
                || isProne(entity)) {
            return;
        }

        float weight = Mth.clamp(aimProgress, 0.0F, 1.0F);
        float spread = 0.5F * weight;
        float legBend = 0.12F * weight;
        float legYaw = 0.10F * weight;
        float legRoll = 0.025F * weight;

        model.rightLeg.x -= spread;
        model.leftLeg.x += spread;
        model.rightLeg.xRot += legBend;
        model.leftLeg.xRot += legBend;
        model.rightLeg.yRot -= legYaw;
        model.leftLeg.yRot += legYaw;
        model.rightLeg.zRot += legRoll;
        model.leftLeg.zRot -= legRoll;
    }

    private static void updateRotationOnly(AnimationApplier applier, String partName, ModelPart part) {
        float x = part.x;
        float y = part.y;
        float z = part.z;
        applier.updatePart(partName, part);
        part.x = x;
        part.y = y;
        part.z = z;
    }

    private static final class State {
        private final UUID uuid;
        private final ResourceLocation animationSet;
        private final AnimationStack stack = new AnimationStack();
        private final ModifierLayer<IAnimation> lowerLoop =
                new ModifierLayer<>(null, new SpeedModifier(1.0F));
        private final ModifierLayer<IAnimation> upperLoop =
                new ModifierLayer<>(null, new SpeedModifier(1.0F));
        private final ModifierLayer<IAnimation> upperAction =
                new ModifierLayer<>(null, new SpeedModifier(1.0F));
        private final AnimationApplier applier;
        private String lowerLoopName = "";
        // Длина (в тиках) текущего нижнего клипа — для нормализованной фазы.
        private float lowerLoopTicks = 1.0F;
        // Фазу считаем сами: слой отдаёт наружу TransitionModifier, а не
        // KeyframeAnimationPlayer, поэтому тик у него не прочитать.
        private float lowerPhaseTicks = 0.0F;
        private boolean lowerLocomotion = false;
        private boolean moving = false;
        private int movingTicks = 0;
        private int idleTicks = 0;
        private float aimProgress = 0.0F;
        private String upperLoopName = "";
        private boolean reloadClipAvailable;

        private State(BaseGuardianEntity entity, ResourceLocation animationSet) {
            this.uuid = entity.getUUID();
            this.animationSet = animationSet;
            stack.addAnimLayer(LOWER_LAYER_PRIORITY, lowerLoop);
            stack.addAnimLayer(UPPER_LOOP_LAYER_PRIORITY, upperLoop);
            stack.addAnimLayer(UPPER_ACTION_LAYER_PRIORITY, upperAction);
            applier = new AnimationApplier(stack);
        }

        private boolean hasLowerClip() {
            return !lowerLoopName.isEmpty();
        }

        private void tickLocomotion(BaseGuardianEntity entity) {
            // Решение о шаге — по фактическому смещению позиции за тик (та же
            // величина, что в calculateEntityAnimation), а не по сглаженному
            // walkAnimation.speed(): он отстаёт от реальной остановки.
            float moved = (float) Mth.length(entity.getX() - entity.xo, 0.0D, entity.getZ() - entity.zo);
            float movement = entity.walkAnimation.speed();
            moving = resolveMoving(moved);
            aimProgress = aimingProgress(entity);
            boolean aiming = aimProgress > 0.05F;
            setLoop(upperLoop, upperLoopName(entity, movement, aiming), true);
            setLoop(lowerLoop, lowerLoopName(entity, moving), false);
            if (lowerLocomotion) {
                lowerPhaseTicks += 1.0F;
            }
        }

        /**
         * Гистерезис с антидребезгом: шаг включается только после двух тиков
         * с фактическим смещением выше {@link #LOWER_START_SPEED} и
         * выключается на первом же тике ниже {@link #LOWER_STOP_SPEED}. Между
         * порогами состояние не меняется, поэтому у нулевой скорости
         * walk/hold не переключаются подряд.
         */
        private boolean resolveMoving(float moved) {
            if (moving) {
                idleTicks = moved < LOWER_STOP_SPEED ? idleTicks + 1 : 0;
                if (idleTicks >= LOWER_STOP_TICKS) {
                    moving = false;
                    idleTicks = 0;
                }
            } else {
                movingTicks = moved > LOWER_START_SPEED ? movingTicks + 1 : 0;
                if (movingTicks >= LOWER_START_TICKS) {
                    moving = true;
                    movingTicks = 0;
                }
            }
            return moving;
        }

        private void setLoop(ModifierLayer<IAnimation> layer, String name, boolean upper) {
            String previous = upper ? upperLoopName : lowerLoopName;
            if (name.equals(previous)) {
                return;
            }

            Optional<KeyframeAnimation> animation = NpcReloadAnimationAssets.get().find(animationSet, name);
            if (animation.isEmpty()) {
                return;
            }

            // Временная диагностика (убрать после разбора «при стрельбе
            // опускается»): переключение верхнего цикла — так видно, роняет ли
            // синхронный aimProgress стойку прицела aim_upper -> hold_upper.
            if (upper && GuardianTrace.isEnabled()) {
                LOGGER.info("[SP-клиент] верхний слой: {} -> {}", previous, name);
            }

            int fadeTicks = LOOP_FADE_TICKS;
            KeyframeAnimationPlayer next = new KeyframeAnimationPlayer(animation.get());
            if (!upper) {
                // Покой — любой нижний клип без шага/бега: hold_lower,
                // crouch_lower, ride_lower.
                boolean idle = !name.contains("walk") && !name.contains("run");
                if (idle) {
                    // Остановка: стойка ставится тем же тиком, без перехода —
                    // шаг обрывается, а не доигрывается до конца цикла.
                    fadeTicks = 0;
                    lowerPhaseTicks = 0.0F;
                } else if (lowerLocomotion) {
                    // Ходьба↔бег: переносим нормализованную фазу цикла,
                    // чтобы шаг не начинался заново с нулевого тика.
                    next = new KeyframeAnimationPlayer(animation.get(), carriedStartTick(animation.get()));
                } else {
                    lowerPhaseTicks = 0.0F;
                }
                lowerLoopTicks = Math.max(1, animation.get().getLength());
                lowerLocomotion = !idle;
            }
            if (fadeTicks <= 0) {
                layer.setAnimation(next);
            } else {
                var fade = AbstractFadeModifier.standardFadeIn(fadeTicks, Ease.INOUTSINE);
                if (upper) {
                    // An empty upper layer has no previous animation to fade from.
                    // Fade from the model's already-computed base pose instead.
                    layer.replaceAnimationWithFade(fade, next, true);
                } else {
                    layer.replaceAnimationWithFade(fade, next);
                }
            }

            if (upper) {
                upperLoopName = name;
            } else {
                lowerLoopName = name;
            }
        }

        private int carriedStartTick(KeyframeAnimation target) {
            float phase = (lowerPhaseTicks % lowerLoopTicks) / lowerLoopTicks;
            return (int) (phase * target.getLength());
        }

        private boolean playOnce(String name, boolean replaceCurrent) {
            Optional<KeyframeAnimation> animation = NpcReloadAnimationAssets.get().find(animationSet, name);
            if (animation.isEmpty()) {
                return false;
            }

            IAnimation current = upperAction.getAnimation();
            if (!replaceCurrent && current != null && current.isActive()) {
                return false;
            }

            upperAction.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(ACTION_FADE_TICKS, Ease.INOUTSINE),
                    new KeyframeAnimationPlayer(animation.get()));
            return true;
        }

        private void fadeAction() {
            if (upperAction.getAnimation() != null) {
                upperAction.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(ACTION_FADE_TICKS, Ease.INOUTSINE), null);
            }
        }

        private void cleanupFinishedAction() {
            IAnimation current = upperAction.getAnimation();
            if (current != null && !current.isActive()) {
                fadeAction();
            }
        }
    }
}
