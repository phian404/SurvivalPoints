package com.phian404.survivalpoints.entity;

import com.phian404.survivalpoints.entity.ai.CampGateDutyGoal;
import com.phian404.survivalpoints.entity.ai.CampRestGoal;
import com.phian404.survivalpoints.entity.ai.CampWanderGoal;
import com.phian404.survivalpoints.entity.ai.FarmerStandWorkGoal;
import com.phian404.survivalpoints.entity.rules.NpcHeadRules;
import com.phian404.survivalpoints.entity.role.RoleAssignmentService;
import com.phian404.survivalpoints.entity.role.SurvivorRole;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

import javax.annotation.Nullable;

/**
 * Базовый пассивный выживший.
 *
 * <p>Не имеет боевых целей и оружия. Может быть превращён в стража через
 * {@code RoleAssignmentService} — тогда создаётся {@link BaseGuardianEntity}
 * с теми же identity UUID, скином и (если есть) лагерной привязкой.
 */
public class BaseSurvivorNpcEntity extends BaseSurvivorEntity {

    public BaseSurvivorNpcEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setRoleInternal(SurvivorRole.CIVILIAN);
    }

    /**
     * Поведение мирного жителя: прогулка по лагерю, осмотр и взгляд на игрока.
     *
     * <p>{@link CampWanderGoal} сама проверяет наличие лагеря и границы круга,
     * поэтому жители без привязки сохраняют прежнее поведение. Взгляд на игрока
     * использует только флаг LOOK и не прерывает прогулку.
     */
    @Override
    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // Работа фермера перебивает прогулку; для остальных Goal не активен.
        FarmerStandWorkGoal workGoal = new FarmerStandWorkGoal(this);
        this.workGoal = workGoal;
        this.goalSelector.addGoal(1, workGoal);
        // Временная обязанность у калитки: вечером закрыть створку, утром
        // открыть. Тот же приоритет, что у работы (её не прерывает), но выше
        // отдыха: вечером житель сначала закрывает калитку, потом идёт спать.
        // Обслуживание калитки не должно удерживать MOVE выше расписания отдыха.
        this.goalSelector.addGoal(3, new CampGateDutyGoal(this));
        // Вечером житель идёт к месту отдыха, ночью спит; свободная прогулка — только днём.
        this.goalSelector.addGoal(2, new CampRestGoal(this));
        this.goalSelector.addGoal(2, new CampWanderGoal(this));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
        this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
    }

    /** Ссылка на рабочую цель для отладки и тестов; {@code null} до registerGoals. */
    @Nullable
    public FarmerStandWorkGoal getWorkGoal() {
        return this.workGoal;
    }

    @Nullable
    private FarmerStandWorkGoal workGoal;

    /**
     * Назначение роли стража при клике арбалетом.
     *
     * <p>Вся логика выполняется на сервере; клиенту возвращается результат,
     * чтобы анимация руки и звук совпали с реальным действием.
     */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (!RoleAssignmentService.isGuardianAssignmentItem(player.getMainHandItem())) {
            // Снаряжение (оружие, патроны) забирает общая логика NPC.
            return super.mobInteract(player, hand);
        }
        if (this.level().isClientSide) {
            // Клиент не решает исход — сервер пришлёт актуальное состояние.
            return InteractionResult.SUCCESS;
        }
        BaseSurvivorEntity replacement = RoleAssignmentService.reassign(this, SurvivorRole.GUARDIAN);
        if (replacement == null) {
            return InteractionResult.PASS;
        }
        RoleAssignmentService.prepareGuardianEquipment(replacement);
        return InteractionResult.CONSUME;
    }

    @SuppressWarnings("deprecation")
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                        MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData,
                                        @Nullable net.minecraft.nbt.CompoundTag dataTag) {
        // Скин выбирается один раз на сервере при первичном появлении и затем
        // сохраняется в NBT, поэтому перезаход его не меняет. Рост назначается
        // следом: rollRandomScale() берёт диапазон из уже установленного пола.
        // Имя назначается последним: набор имён зависит от пола.
        if (!this.level().isClientSide && dataTag == null) {
            this.rollRandomSkin();
            this.rollRandomScale();
            this.ensureName();
        }
        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData, dataTag);
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 20.0D)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, 0.25D);
    }

    @Override
    public void tick() {
        // Замер головы на входе в тик: дальше её двигают ванильный
        // LookControl (до 50° за тик) и RandomLookAroundGoal, а собственное
        // ведение взгляда перекрывает их лишь при активном gaze. Ограничение
        // ставится здесь, по итогу тика, поэтому рывок не проскочит, кем бы он
        // ни был сделан, и клиент никогда не увидит шаг больше GAZE_STEP.
        float headYawBefore = this.getYHeadRot();
        float pitchBefore = this.getXRot();
        super.tick();
        this.limitHeadStep(headYawBefore, pitchBefore);
        // Mob, в отличие от Monster и Player, сам не тикает замах:
        // без этого swing() не проигрывает анимацию руки.
        this.updateSwingTime();
    }

    /**
     * Держит шаг головы за тик в пределах {@link #GAZE_STEP} по обоим углам.
     *
     * <p>Сравнение идёт с положением на входе в тик, а не с предыдущим
     * вызовом {@code setYHeadRot}: ваниль может двигать голову несколько раз
     * за тик, и по отдельности каждый шаг может быть в норме, а суммарный —
     * нет.
     */
    private void limitHeadStep(float headYawBefore, float pitchBefore) {
        // Сравнение идёт с положением на входе в тик, а не с предыдущим
        // вызовом setYHeadRot: ваниль может двигать голову несколько раз
        // за тик, и по отдельности каждый шаг может быть в норме, а суммарный —
        // нет. Сам предел и переход через 180° считает чистое правило.
        this.setYHeadRot(NpcHeadRules.clampYawStep(headYawBefore, this.getYHeadRot(), GAZE_STEP));
        this.setXRot(NpcHeadRules.clampPitchStep(pitchBefore, this.getXRot(), GAZE_STEP));
    }
}
