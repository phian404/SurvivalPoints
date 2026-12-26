package com.phian404.survivalpoints.entity;

import com.phian404.survivalpoints.camp.emotion.NpcEmotion;
import com.phian404.survivalpoints.camp.emotion.NpcEmotionController;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.camp.leader.LeaderMenu;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.server.level.ServerPlayer;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.phian404.survivalpoints.debug.GuardianTrace;
import com.phian404.survivalpoints.entity.role.SurvivorGender;
import com.phian404.survivalpoints.entity.role.SurvivorNames;
import com.phian404.survivalpoints.entity.role.SurvivorProfession;
import com.phian404.survivalpoints.entity.role.SurvivorRole;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Общая основа всех выживших NPC мода.
 *
 * <p>Здесь живут только данные, общие для любой роли: постоянный identity UUID,
 * роль, выбранный скин и необязательная привязка к лагерю/посту. Боевая логика
 * стража остаётся в {@link BaseGuardianEntity}, пассивное поведение — в
 * {@code BaseSurvivorNpcEntity}.
 *
 * <p><b>Почему identity UUID отдельно от {@code getUUID()}.</b> UUID сущности
 * Minecraft идентифицирует конкретный объект и меняется при замене типа
 * (в 1.20.1 {@code Mob.convertTo(...)} создаёт новую сущность). Лагерные записи
 * должны переживать замену, поэтому они ссылаются на стабильный identity UUID.
 */
public abstract class BaseSurvivorEntity extends PathfinderMob {

    private static final EntityDataAccessor<Boolean> BRONZE =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> CAMP_EMOTION =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.INT);
    private final NpcEmotionController emotionController =
            new NpcEmotionController(() -> 600 + this.getRandom().nextInt(601));
    private boolean emotionHit;
    private Player interlocutor;

    public NpcEmotion getCampEmotion() { return NpcEmotion.fromPacked(entityData.get(CAMP_EMOTION)); }
    public int getCampEmotionStartTick() { return NpcEmotion.startTick(entityData.get(CAMP_EMOTION)); }

    public boolean hasBronzeStar() { return entityData.get(BRONZE); }
    public Player talkingTo() { return interlocutor; }
    public void startConversation(@Nullable Player player) { interlocutor = player; }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(0, new Goal() {
            { setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK)); }
            @Override public boolean canUse() {
                return interlocutor != null && interlocutor.containerMenu instanceof LeaderMenu menu
                        && menu.npc == BaseSurvivorEntity.this && menu.stillValid(interlocutor);
            }
            @Override public void start() { getNavigation().stop(); }
            @Override public void tick() {
                if (interlocutor != null) getLookControl().setLookAt(interlocutor, 30, 30);
            }
        });
    }

    private static final EntityDataAccessor<Integer> DATA_SKIN =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.INT);

    /**
     * Направление «голова к стене» во время сна в палатке, как 3D-код
     * {@link Direction}; {@code -1} — сна в палатке нет.
     *
     * <p>Значение синхронизируется, потому что поворот спящего тела ванильный
     * рендер берёт из {@link #getBedOrientation()}, а не из yaw: без синхронизации
     * клиентская копия сущности возвращала {@code null} и все жители ложились
     * в одну сторону.
     */
    private static final EntityDataAccessor<Integer> DATA_SLEEP_FACING =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.INT);

    /**
     * Синхронизированный пол. Хранится как ordinal {@link SurvivorGender}.
     *
     * <p>Пол — самостоятельное постоянное свойство, а не производная от
     * индекса скина: игровой логике он нужен без обращения к клиентским
     * ресурсам, а сохранённое значение не должно переопределяться таблицей
     * скинов.
     */
    private static final EntityDataAccessor<Byte> DATA_GENDER =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.BYTE);

    /**
     * Синхронизированный индивидуальный масштаб модели.
     *
     * <p>Масштаб назначается один раз при первичном создании и сохраняется,
     * потому что он визуально отличает NPC друг от друга. Перегенерация при
     * загрузке мира или смене роли сделала бы рост «прыгающим» и сломала бы
     * узнаваемость конкретного выжившего.
     */
    private static final EntityDataAccessor<Float> DATA_SCALE =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Синхронизированный флаг «оружие поднято к плечу».
     *
     * <p>Решение принимает серверная логика (есть цель, прямая видимость),
     * а позу рук строит клиент. Клиент эти условия не знает, поэтому флаг
     * синхронизируется, а не вычисляется на месте.
     */
    private static final EntityDataAccessor<Boolean> DATA_WEAPON_RAISED =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.BOOLEAN);

    /** Синхронизированное состояние убранного оружия во время отдыха. */
    private static final EntityDataAccessor<Boolean> DATA_WEAPON_HOLSTERED =
            SynchedEntityData.defineId(BaseSurvivorEntity.class, EntityDataSerializers.BOOLEAN);

    /** Шаг подъёма оружия за тик: полный подъём занимает около 8 тиков. */
    private static final float WEAPON_RAISE_STEP = 0.13F;

    /** Диапазон роста для женского NPC. */
    public static final float SCALE_FEMALE_MIN = 0.90F;
    public static final float SCALE_FEMALE_MAX = 0.97F;

    /** Вместимость внутреннего инвентаря NPC. */
    public static final int INVENTORY_SIZE = 8;

    /** Диапазон роста для мужского NPC. */
    public static final float SCALE_MALE_MIN = 0.95F;
    public static final float SCALE_MALE_MAX = 1.02F;

    /**
     * Показывать ли имя NPC над головой.
     *
     * <p>Вынесено в константу, чтобы позже сделать настройкой без правки
     * логики назначения имени. Значение {@code true}: имя читается издалека,
     * а не только при наведении прицела.
     */
    public static final boolean CUSTOM_NAME_VISIBLE = true;

    /**
     * Валидационный коридор роста — объединение диапазонов обоих полов.
     * Используется при чтении NBT: значение вне коридора считается мусором.
     */
    public static final float SCALE_MIN = SCALE_FEMALE_MIN;
    public static final float SCALE_MAX = SCALE_MALE_MAX;

    /**
     * Сколько вариантов скина доступно. Индекс синхронизируется как 0..COUNT-1.
     *
     * <p>Значение должно совпадать с длиной таблицы вариантов
     * {@link SurvivorSkin}.
     */
    public static final int SKIN_COUNT = 14;

    /** Постоянный UUID выжившего, не зависящий от UUID текущей сущности. */
    private UUID identityId;

    /** Текущая роль. У базового NPC это CIVILIAN, у стража — GUARDIAN. */
    private SurvivorRole role = SurvivorRole.CIVILIAN;

    /** Необязательная привязка к лагерю. Независимый NPC её не имеет. */
    @Nullable
    private UUID campId;

    /** Необязательная привязка к посту лагеря. */
    @Nullable
    private UUID campPostId;

    /**
     * Профессия выжившего. Независима от боевой роли и от лидерства.
     *
     * <p>Старые сохранения без тега получают {@link SurvivorProfession#NONE}.
     */
    private SurvivorProfession profession = SurvivorProfession.NONE;

    /**
     * Рабочая точка фермера. Симметрична {@link #campPostId}: пост для стража,
     * POI пашни для фермера. {@code null} — точка не назначена.
     */
    @Nullable
    private BlockPos workPoiPos;

    /**
     * Номер суток, когда житель последний раз реально работал. {@code Long.MIN_VALUE}
     * означает «не работал никогда». Используется вечерним отдыхом: к палатке
     * идут только отработавшие, остальные продолжают блуждать по лагерю.
     */
    private long lastWorkDay = Long.MIN_VALUE;

    /**
     * Внутренний инвентарь NPC. Отделен от ванильной экипировки и не доступен
     * внешним системам через capability — только внутренней логике мода.
     */
    private final ItemStackHandler inventory = new ItemStackHandler(INVENTORY_SIZE);

    /** Инвентарь, выставленный наружу через capability. */
    private final LazyOptional<IItemHandler> inventoryCapability =
            LazyOptional.of(() -> this.inventory);

    protected BaseSurvivorEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        // Свой костёр не должен калечить: в само пламя житель не наступает.
        // Отрицательная «плата» пути означает «сюда нельзя», поэтому запрещён
        // только DAMAGE_FIRE — клетки огня. DANGER_FIRE (клетки рядом с огнём)
        // должна быть дорогой, но проходимой: с -1 навигация отказывалась
        // строить маршруты во всей округе костра, житель останавливался и
        // начинал шагать рывками.
        this.setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_FIRE, -1.0F);
        this.setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.DANGER_FIRE, 8.0F);
    }

    // ==================== Снаряжение ====================

    /**
     * Снаряжение, которое NPC принимает в инвентарь: оружие и патроны TACZ,
     * а из ванильного — арбалет, меч и стрелы.
     *
     * <p>Через этот фильтр идут и подбор с земли, и приём кликом (кроме оружия
     * TACZ: его клик не отдаёт, см. {@link #mobInteract}), поэтому новая роль
     * добавляет своё снаряжение в одном месте.
     */
    public static boolean isSupply(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (NpcGuns.isGun(stack) || NpcGuns.isAmmo(stack)) {
            return true;
        }
        return stack.is(Items.CROSSBOW) || stack.is(Items.IRON_SWORD) || stack.is(Items.ARROW);
    }

    /**
     * Подбирает лежащее рядом снаряжение в свой инвентарь.
     *
     * <p>Вызывается до {@code super.tick()}: ванильный подбор идёт внутри
     * {@code aiStep} и пытается надеть предмет в руку, поэтому снаряжение надо
     * забрать раньше него. Прочие предметы NPC не трогает.
     */
    private void pickUpNearbySupplies() {
        for (ItemEntity drop : this.level().getEntitiesOfClass(ItemEntity.class,
                this.getBoundingBox().inflate(1.0D, 0.0D, 1.0D))) {
            if (drop.isRemoved() || drop.hasPickUpDelay() || !isSupply(drop.getItem())) {
                continue;
            }
            ItemStack stack = drop.getItem();
            int taken = stack.getCount() - this.addItem(stack.copy()).getCount();
            if (taken <= 0) {
                continue;
            }
            this.onItemPickup(drop);
            stack.shrink(taken);
            if (stack.isEmpty()) {
                drop.discard();
            }
        }
    }

    /**
     * Правый клик снаряжением по NPC: предмет уходит в его инвентарь.
     *
     * <p>Оружие TACZ кликом не принимаем: у игрока с ним правая кнопка занята
     * прицеливанием, и отдать оружие было невозможно. Страж подбирает его
     * с земли сканом {@link #pickUpNearbySupplies()} — фильтр {@link #isSupply}
     * для подбора остался прежним.
     */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            if (player instanceof ServerPlayer server && LeaderMenu.open(this, server)) return InteractionResult.CONSUME;
            if (level().isClientSide && hasBronzeStar()) return InteractionResult.SUCCESS;
        }
        if (!isSupply(held) || NpcGuns.isGun(held)) {
            return super.mobInteract(player, hand);
        }
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        ItemStack leftover = this.addItem(held.copy());
        int taken = held.getCount() - leftover.getCount();
        if (taken <= 0) {
            // Инвентарь полон: предмет остаётся у игрока, клик считается обычным.
            return InteractionResult.PASS;
        }
        if (!player.getAbilities().instabuild) {
            held.shrink(taken);
        }
        this.playSound(SoundEvents.ITEM_PICKUP, 0.6F, 1.0F);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(BRONZE, false);
        this.entityData.define(CAMP_EMOTION, 0);
        this.entityData.define(DATA_SKIN, 0);
        this.entityData.define(DATA_SLEEP_FACING, -1);
        this.entityData.define(DATA_GENDER, (byte) SurvivorGender.MALE.ordinal());
        this.entityData.define(DATA_WEAPON_RAISED, false);
        this.entityData.define(DATA_WEAPON_HOLSTERED, false);
        this.entityData.define(DATA_SCALE, 1.0F);
    }

    // ==================== Идентичность ====================

    /**
     * Постоянный identity UUID.
     *
     * <p>При первом обращении создаётся из UUID сущности, чтобы уже существующие
     * стражи (у которых поля в NBT ещё нет) автоматически получили identity,
     * совпадающий с их текущим Entity UUID. Благодаря этому старые лагерные
     * записи {@code guardianPosts}, где ключом был UUID сущности, остаются
     * валидными без отдельной миграции.
     */
    public UUID getIdentityId() {
        if (this.identityId == null) {
            this.identityId = this.getUUID();
        }
        return this.identityId;
    }

    public void setIdentityId(UUID identityId) {
        this.identityId = identityId;
    }

    // ==================== Роль ====================

    public SurvivorRole getRole() {
        return this.role;
    }

    protected void setRoleInternal(SurvivorRole role) {
        this.role = role;
    }

    // ==================== Скин ====================

    public int getSkinIndex() {
        int index = this.entityData.get(DATA_SKIN);
        return index < 0 || index >= SKIN_COUNT ? 0 : index;
    }

    public void setSkinIndex(int index) {
        int clamped = index < 0 ? 0 : Math.min(index, SKIN_COUNT - 1);
        this.entityData.set(DATA_SKIN, clamped);
    }

    /**
     * Случайный скин. Вызывается только на сервере при первичном создании.
     *
     * <p>Пол назначается здесь же, из таблицы скинов: при первичном создании
     * пол и скин всегда согласованы. При смене роли и загрузке мира этот метод
     * не вызывается, поэтому сохранённый пол не перезаписывается.
     */
    public void rollRandomSkin() {
        int index = this.getRandom().nextInt(SKIN_COUNT);
        this.setSkinIndex(index);
        this.setGender(SurvivorSkin.genderFor(index));
    }

    // ==================== Поза оружия ====================

    /** Текущий и предыдущий прогресс подъёма оружия; считается на клиенте. */
    private float weaponRaise;
    private float weaponRaiseO;

    public boolean isWeaponRaised() {
        return this.entityData.get(DATA_WEAPON_RAISED);
    }

    /** Ставит позу «оружие поднято»; вызывается боевой логикой на сервере. */
    public void setWeaponRaised(boolean raised) {
        this.entityData.set(DATA_WEAPON_RAISED, raised);
    }

    /** Убрано ли оружие из визуальной стойки NPC. */
    public boolean isWeaponHolstered() {
        return this.entityData.get(DATA_WEAPON_HOLSTERED);
    }

    /** Переключает визуальное убирание оружия; предмет остаётся в экипировке. */
    public void setWeaponHolstered(boolean holstered) {
        this.entityData.set(DATA_WEAPON_HOLSTERED, holstered);
        if (holstered) {
            setWeaponRaised(false);
        }
    }

    /**
     * Прогресс подъёма оружия, 0..1, с интерполяцией между тиками.
     *
     * <p>Сглаживание живёт на клиенте: сервер присылает только флаг, а поза
     * должна меняться плавно, а не рывком на 20 Гц.
     */
    public float getWeaponRaiseProgress(float partialTicks) {
        return Mth.lerp(partialTicks, this.weaponRaiseO, this.weaponRaise);
    }

    /**
     * Скорость доворота взгляда, градусов за тик. AI-цель тикает через тик, а
     * ванильный {@code LookControl} живёт 2 тика и обнуляет наклон, поэтому
     * голову ведёт сама сущность — каждый тик, но не быстрее этого шага.
     */
    protected static final float GAZE_STEP = 10.0F;
    /** Предел наклона головы, градусов (ванильный {@code getMaxHeadXRot()}). */
    private static final float GAZE_PITCH_LIMIT = 40.0F;

    private boolean gazeActive;
    private boolean gazeReleasing;
    private float gazeYaw;
    private float gazePitch;
    private float gazeTargetYaw;
    private float gazeTargetPitch;

    /**
     * Направить взгляд в точку. Голова идёт к ней плавно, пока цель не сменится.
     *
     * <p>В отличие от {@code LookControl}, ведение не привязано к тику AI-цели:
     * иначе между вызовами контрол успевает выровнять голову по телу, и она
     * дёргается. Ведение полностью перекрывает {@code LookControl}, пока
     * активно, поэтому отпускать его нужно через {@link #releaseGaze()}.
     */
    public void aimGaze(double x, double y, double z) {
        Vec3 eye = this.getEyePosition();
        double dx = x - eye.x;
        double dy = y - eye.y;
        double dz = z - eye.z;
        if (!this.gazeActive) {
            this.gazeYaw = this.getYHeadRot();
            this.gazePitch = this.getXRot();
            this.gazeActive = true;
        }
        this.gazeReleasing = false;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        // Точка ровно над/под NPC: азимут не определён, оставляем прежний,
        // иначе голова дёргается в случайную сторону.
        if (horiz > 0.05D) {
            this.gazeTargetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        }
        this.gazeTargetPitch = Mth.clamp(
                (float) Math.toDegrees(Math.atan2(-dy, horiz)),
                -GAZE_PITCH_LIMIT, GAZE_PITCH_LIMIT);
    }

    /**
     * Отпустить взгляд: голова плавно возвращается вперёд, к направлению тела,
     * и только потом управление получает {@code LookControl}. Если отпустить
     * сразу, он обнулит наклон за один тик — это и есть видимый рывок.
     */
    public void releaseGaze() {
        if (!this.gazeActive) {
            return;
        }
        this.gazeReleasing = true;
    }

    /** Взгляд ведёт сущность, а не ванильный {@code LookControl}. */
    public boolean isGazeActive() {
        return this.gazeActive;
    }

    /**
     * Ведение взгляда: голову двигает сущность, а не ванильный {@code LookControl}.
     *
     * <p>Вызывается в конце тика. Если взгляд никто не запрашивал, метод ничего
     * не делает — собственная механика головы роли (например, повороты стража
     * в бою) остаётся нетронутой.
     */
    protected void tickGaze() {
        if (!this.gazeActive) {
            return;
        }
        if (this.gazeReleasing) {
            this.gazeTargetPitch = 0.0F;
            this.gazeTargetYaw = this.yBodyRot;
        }
        this.gazeYaw = Mth.approachDegrees(this.gazeYaw, this.gazeTargetYaw, GAZE_STEP);
        this.gazePitch += Mth.clamp(this.gazeTargetPitch - this.gazePitch, -GAZE_STEP, GAZE_STEP);
        this.setYHeadRot(this.gazeYaw);
        this.setXRot(this.gazePitch);
        if (this.gazeReleasing
                && Math.abs(Mth.wrapDegrees(this.gazeTargetYaw - this.gazeYaw)) < 0.5F
                && Math.abs(this.gazeTargetPitch - this.gazePitch) < 0.5F) {
            this.gazeActive = false;
            this.gazeReleasing = false;
        }
    }

    @Override
    public void tick() {
        if (!this.level().isClientSide) {
            entityData.set(BRONZE, LeaderMenu.leaderCamp(this) != null);
            if (interlocutor != null && (interlocutor.isRemoved()
                    || !(interlocutor.containerMenu instanceof LeaderMenu menu) || menu.npc != this)) {
                interlocutor = null;
            }
            this.pickUpNearbySupplies();
        }
        super.tick();
        this.tickGaze();
        if (this.level().isClientSide) {
            this.weaponRaiseO = this.weaponRaise;
            float target = this.isWeaponRaised() ? 1.0F : 0.0F;
            this.weaponRaise += Mth.clamp(target - this.weaponRaise,
                    -WEAPON_RAISE_STEP, WEAPON_RAISE_STEP);
            // Временная диагностика: что реально видит модель — синхронизированный
            // флаг и сглаженный прогресс, вместе с серверным снимком gunAimTicks.
            if (this instanceof BaseGuardianEntity guardian && this.tickCount % 5 == 0) {
                GuardianTrace.event(guardian, "клиент: raised=" + this.isWeaponRaised()
                        + " progress=" + (Math.round(this.getWeaponRaiseProgress(0.0F) * 100) / 100.0F));
            }
        } else {
            this.tickCampEmotion();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean accepted = super.hurt(source, amount);
        if (accepted && amount > 0.0F && !this.level().isClientSide
                && source.getEntity() instanceof LivingEntity attacker && attacker != this) {
            this.emotionHit = true;
        }
        return accepted;
    }

    /** A completed planting or harvest; the visual queue never affects the farming task. */
    public void recordCampFarmEmotion(NpcEmotion action) {
        if (!this.level().isClientSide) this.emotionController.recordFarmAction(action);
    }

    private void tickCampEmotion() {
        boolean enabled = this.getCampId() != null && this.isAlive() && !this.isSleeping();
        LivingEntity target = this.getTarget();
        boolean hasTarget = target != null && target.isAlive();
        boolean reloading = enabled && this instanceof BaseGuardianEntity && NpcGuns.isReloading(this);
        // Boredom is a quiet moment, not a second task or a reason to stop moving.
        boolean idle = enabled && this.interlocutor == null && this.hurtTime == 0
                && !this.isUsingItem() && this.getNavigation().isDone()
                && this.getDeltaMovement().horizontalDistanceSqr() < 0.0004D;
        this.entityData.set(CAMP_EMOTION,
                this.emotionController.tick(this.level().getGameTime(), enabled, idle, hasTarget,
                        this.emotionHit, reloading));
        this.emotionHit = false;
    }

    // ==================== Имя ====================

    /**
     * Назначает имя, если его ещё нет.
     *
     * <p>Метод идемпотентен: повторный вызов ничего не меняет. Это позволяет
     * вызывать его из всех точек появления NPC без риска перегенерировать имя
     * при смене роли или загрузке мира.
     *
     * <p>Имя хранится в ванильном {@code CustomName}: отдельного поля в NBT нет,
     * поэтому сохранение и синхронизация клиенту выполняются движком.
     *
     * <p>Пол должен быть уже установлен — от него зависит набор имён. Поэтому
     * вызовы из NBT идут после восстановления {@link #getGender()}.
     */
    public void ensureName() {
        if (this.hasCustomName()) {
            return;
        }
        this.setCustomName(Component.literal(SurvivorNames.random(this.getGender(), this.getRandom())));
        this.setCustomNameVisible(CUSTOM_NAME_VISIBLE);
    }

    // ==================== Пол ====================

    public SurvivorGender getGender() {
        return SurvivorGender.byOrdinal(this.entityData.get(DATA_GENDER));
    }

    public void setGender(SurvivorGender gender) {
        this.entityData.set(DATA_GENDER, (byte) gender.ordinal());
    }

    // ==================== Индивидуальный рост ====================

    public float getScale() {
        return this.entityData.get(DATA_SCALE);
    }

    public void setScale(float scale) {
        this.entityData.set(DATA_SCALE, scale);
    }

    /**
     * Случайный рост по полу. Вызывается только при первичном создании и при
     * миграции сохранения, где тега {@code Scale} нет или он невалиден.
     *
     * <p>Пол должен быть уже установлен: диапазон зависит от него. Поэтому
     * метод нельзя вызывать раньше {@link #setGender(SurvivorGender)}.
     */
    public void rollRandomScale() {
        float min = this.getGender() == SurvivorGender.FEMALE ? SCALE_FEMALE_MIN : SCALE_MALE_MIN;
        float max = this.getGender() == SurvivorGender.FEMALE ? SCALE_FEMALE_MAX : SCALE_MALE_MAX;
        this.setScale(Mth.nextFloat(this.getRandom(), min, max));
    }

    // ==================== Лагерь ====================

    @Nullable
    public UUID getCampId() {
        return this.campId;
    }

    public void setCampId(@Nullable UUID campId) {
        this.campId = campId;
    }

    @Nullable
    public UUID getCampPostId() {
        return this.campPostId;
    }

    public void setCampPostId(@Nullable UUID campPostId) {
        this.campPostId = campPostId;
    }

    /** Задаёт направление сна в палатке; {@code null} — обычная ванильная логика. */
    public void setSleepFacing(@Nullable Direction sleepFacing) {
        this.entityData.set(DATA_SLEEP_FACING, sleepFacing == null ? -1 : sleepFacing.get3DDataValue());
    }

    @Nullable
    @Override
    public Direction getBedOrientation() {
        int value = this.entityData.get(DATA_SLEEP_FACING);
        return value >= 0 ? Direction.from3DDataValue(value) : super.getBedOrientation();
    }

    public boolean hasCampBinding() {
        return this.campId != null;
    }

    // ==================== Профессия и рабочая точка ====================

    public SurvivorProfession getProfession() {
        return this.profession;
    }

    public void setProfession(SurvivorProfession profession) {
        this.profession = profession == null ? SurvivorProfession.NONE : profession;
    }

    @Nullable
    public BlockPos getWorkPoiPos() {
        return this.workPoiPos;
    }

    public void setWorkPoiPos(@Nullable BlockPos workPoiPos) {
        this.workPoiPos = workPoiPos;
    }

    /** Отметить, что житель сегодня уже выполнил работу. */
    public void markWorkToday(ServerLevel level) {
        this.lastWorkDay = Math.floorDiv(level.getDayTime(), CampSchedule.DAY_LENGTH);
    }

    /** Работал ли житель в текущие сутки (для вечернего отдыха). */
    public boolean workedToday(ServerLevel level) {
        return this.lastWorkDay == Math.floorDiv(level.getDayTime(), CampSchedule.DAY_LENGTH);
    }

    // ==================== Внутренний инвентарь ====================

    /** Внутренний инвентарь NPC (8 слотов). */
    public ItemStackHandler getInventory() {
        return this.inventory;
    }

    /**
     * Отдаёт инвентарь NPC наружу как {@code IItemHandler}.
     *
     * <p>Нужно, чтобы сторонние механики — в первую очередь патроны TACZ —
     * видели предметы внутри NPC, а не только в руке. Без этого оружие с
     * питанием из инвентаря считает, что патронов нет.
     */
    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> capability, @Nullable Direction side) {
        if (capability == ForgeCapabilities.ITEM_HANDLER) {
            return this.inventoryCapability.cast();
        }
        return super.getCapability(capability, side);
    }

    /** Есть ли хотя бы один предмет в инвентаре. */
    public boolean hasItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        for (int slot = 0; slot < this.inventory.getSlots(); slot++) {
            ItemStack stored = this.inventory.getStackInSlot(slot);
            if (!stored.isEmpty() && ItemStack.isSameItemSameTags(stored, stack)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Добавить предмет в инвентарь.
     *
     * @return остаток, который не поместился (пустой стек — всё добавлено)
     */
    public ItemStack addItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = stack.copy();
        for (int slot = 0; slot < this.inventory.getSlots() && !remaining.isEmpty(); slot++) {
            remaining = this.inventory.insertItem(slot, remaining, false);
        }
        return remaining;
    }

    /**
     * Извлечь предмет из инвентаря.
     *
     * @return извлечённый стек (пустой, если предмета нет)
     */
    public ItemStack extractItem(ItemStack stack, int amount) {
        if (stack.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack extracted = ItemStack.EMPTY;
        for (int slot = 0; slot < this.inventory.getSlots(); slot++) {
            ItemStack stored = this.inventory.getStackInSlot(slot);
            if (stored.isEmpty() || !ItemStack.isSameItemSameTags(stored, stack)) {
                continue;
            }
            ItemStack part = this.inventory.extractItem(slot, amount - extracted.getCount(), false);
            if (part.isEmpty()) {
                continue;
            }
            if (extracted.isEmpty()) {
                extracted = part;
            } else {
                extracted.grow(part.getCount());
            }
            if (extracted.getCount() >= amount) {
                break;
            }
        }
        return extracted;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putUUID("IdentityId", this.getIdentityId());
        tag.putString("Role", this.role.name());
        tag.putInt("Skin", this.getSkinIndex());
        tag.putString("Gender", this.getGender().name());
        tag.putFloat("Scale", this.getScale());
        if (this.campId != null) {
            tag.putUUID("CampId", this.campId);
        }
        if (this.campPostId != null) {
            tag.putUUID("CampPostId", this.campPostId);
        }
        tag.putString("Profession", this.profession.name());
        if (this.workPoiPos != null) {
            tag.putLong("WorkPoiPos", this.workPoiPos.asLong());
        }
        tag.putLong("WorkDay", this.lastWorkDay);
        tag.put("Inventory", this.inventory.serializeNBT());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("IdentityId")) {
            this.identityId = tag.getUUID("IdentityId");
        }
        this.role = SurvivorRole.byName(tag.getString("Role"));

        // Порядок важен: скин читается первым, потому что от него зависит
        // миграция пола у старых сохранений. getInt при отсутствии ключа
        // возвращает 0, поэтому читать пол раньше скина нельзя.
        this.setSkinIndex(tag.getInt("Skin"));

        if (tag.contains("Gender")) {
            this.setGender(SurvivorGender.byName(tag.getString("Gender")));
        } else {
            // Старое сохранение: тега пола ещё нет — восстанавливаем по скину.
            this.setGender(SurvivorSkin.genderFor(this.getSkinIndex()));
        }

        // Рост читается строго после пола: диапазон зависит от пола. При
        // отсутствии или мусоре в теге значение назначается один раз и
        // сохранится при следующей записи NBT.
        float savedScale = tag.getFloat("Scale");
        if (tag.contains("Scale")
                && !Float.isNaN(savedScale) && !Float.isInfinite(savedScale)
                && savedScale >= SCALE_MIN && savedScale <= SCALE_MAX) {
            this.setScale(savedScale);
        } else {
            this.rollRandomScale();
        }

        this.campId = tag.hasUUID("CampId") ? tag.getUUID("CampId") : null;
        this.campPostId = tag.hasUUID("CampPostId") ? tag.getUUID("CampPostId") : null;
        // Отсутствующий тег — старое сохранение: безопасное значение по умолчанию.
        this.profession = SurvivorProfession.byName(tag.getString("Profession"));
        this.workPoiPos = tag.contains("WorkPoiPos") ? BlockPos.of(tag.getLong("WorkPoiPos")) : null;
        // Старое сохранение: житель считается не работавшим в эти сутки.
        this.lastWorkDay = tag.contains("WorkDay")
                ? tag.getLong("WorkDay") : Long.MIN_VALUE;

        // Инвентарь грузим вручную, а не inventory.deserializeNBT(): стандартная
        // реализация берёт Size из тега и сузит handler при расширении слотов
        // в будущем. Читаем только Items в текущую вместимость.
        if (tag.contains("Inventory", Tag.TAG_COMPOUND)) {
            CompoundTag invTag = tag.getCompound("Inventory");
            ListTag items = invTag.getList("Items", Tag.TAG_COMPOUND);
            for (int i = 0; i < items.size(); i++) {
                CompoundTag itemTag = items.getCompound(i);
                int slot = itemTag.getInt("Slot");
                if (slot >= 0 && slot < this.inventory.getSlots()) {
                    this.inventory.setStackInSlot(slot, ItemStack.of(itemTag));
                }
            }
        }

        // Имя читается движком из ванильного CustomName до этого метода.
        // ensureName() покрывает только старые сохранения, где имени не было:
        // там оно назначается один раз и сохранится при следующей записи NBT.
        this.ensureName();
    }
}
