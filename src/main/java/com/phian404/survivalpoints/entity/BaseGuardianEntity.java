package com.phian404.survivalpoints.entity;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.rules.GuardianAimRules;
import com.phian404.survivalpoints.entity.rules.GuardianFacingRules;
import com.phian404.survivalpoints.entity.rules.GuardianLaneRules;
import com.phian404.survivalpoints.entity.rules.GuardianMoveRules;
import com.phian404.survivalpoints.entity.rules.GuardianShotRules;
import com.phian404.survivalpoints.entity.role.SurvivorRole;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;

import com.phian404.survivalpoints.entity.ai.GuardianEatBreadGoal;
import com.phian404.survivalpoints.entity.ai.GuardianLookAtPlayerGoal;
import com.phian404.survivalpoints.entity.ai.GuardianMeleeAttackGoal;
import com.phian404.survivalpoints.entity.ai.GuardianRangedAttackGoal;
import com.phian404.survivalpoints.entity.ai.GuardianRetreatGoal;
import com.phian404.survivalpoints.entity.ai.GuardianTargetGoal;
import com.phian404.survivalpoints.entity.ai.GuardPostGoal;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.phian404.survivalpoints.entity.ai.CampGateDutyGoal;
import com.phian404.survivalpoints.entity.ai.CampRestGoal;
import com.phian404.survivalpoints.entity.ai.CampRestrictedRandomStrollGoal;
import com.phian404.survivalpoints.entity.ai.CampWanderGoal;
import com.phian404.survivalpoints.config.GuardianFeatureFlags;
import com.phian404.survivalpoints.config.GuardianTuning;

import com.phian404.survivalpoints.debug.GuardianTrace;
import com.phian404.survivalpoints.event.ModEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Страж — гуманоидный защитник.
 *
 * <p>Архитектура: <b>боевое поведение определяют голы</b> ({@code GoalSelector}) —
 * они единственный источник истины. Каждый боевой гол сам проверяет живую цель
 * и дистанцию, поэтому одновременно перемещением управляет ровно один гол
 * (флаг {@code MOVE} у них один). Отдельного автомата состояний больше нет:
 * {@link GuardianState} остался только диагностическим описанием для {@code /sp_guard}.
 * Раньше два «мозга» рассинхронизировались, и это давало «статую с хлебом» и
 * задержку переключения в тик.
 *
 * <p>Перемещение в бою: <b>маршрут строит навигация</b> (она обходит стены, ищет
 * выход из ямы и умеет подъёмы на блок), а <b>скорость считает сам страж</b> — в
 * мировых координатах, от следующего узла маршрута. Благодаря этому тело можно
 * держать развёрнутым к врагу, даже когда маршрут уводит в сторону.
 */
public class BaseGuardianEntity extends BaseSurvivorEntity {

    private static final EntityDataAccessor<Boolean> DATA_CHARGING =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.BOOLEAN);

    /**
     * Диагностический кэш фактического состояния.
     *
     * <p>Раньше это был автомат состояний, который САМ решал, что делать («второй
     * мозг» рядом с {@code GoalSelector}). Теперь значение только описывает уже
     * случившееся: боевое поведение определяют голы, а поле заполняется из них
     * один раз в тик для {@code /sp_guard}. Логика его не читает.
     */
    private static final EntityDataAccessor<Byte> DATA_AI_STATE =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.BYTE);

    /**
     * Синхронизированный признак «страж развёрнут к цели».
     *
     * <p>Рендеру нужно знать, подставлять ли серверный курс тела. Из ванильного
     * состояния для этого годится только {@code isAggressive()} — но в дальнем
     * бою он {@code false}, поэтому отдельный признак.
     */
    private static final EntityDataAccessor<Boolean> DATA_FACING_TARGET =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Float> DATA_CROSSBOW_CHARGE_PROGRESS =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Последнее переданное в TACZ состояние прицеливания.
     *
     * <p>Нужно, чтобы {@code IGunOperator.aim} вызывался только на смене
     * состояния, а не каждый тик.
     */
    private boolean gunAiming;

    /** Пауза между попытками выстрела из оружия TACZ, в тиках. */
    private int gunShotDelay;

    /** Пауза между запросами на показ оружия, в тиках. */
    private int gunDrawCooldown;

    /** Сколько тиков страж ждёт показа оружия, не поднимая прицел. */
    private int gunDrawWait;

    /** Сколько тиков прицел уже отложен из-за идущей анимации показа оружия. */
    private int gunDrawAnimTicks;

    /** Предыдущее значение «оружие поднято» — по смене включается потиковая трасса. */
    private boolean gunTraceRaised;

    /** Тик, до которого пишется потиковая трасса оружия. */
    private int gunTraceUntilTick;

    /**
     * Сколько тиков страж держит прицел по текущей цели.
     *
     * <p>Первый выстрел ждёт {@link GuardianTuning#GUN_AIM_SETTLE_TICKS}: иначе
     * пуля уходила в тот же тик, что и подъём оружия, и прицеливание
     * происходило уже под выстрелами.
     */
    private int gunAimTicks;

    /**
     * Короткое окно сохранения визуального наведения после временного сброса GoalSelector.
     * Не участвует в разрешении выстрела и не меняет состояние оружия.
     */
    private int gunFacingGraceTicks;

    /**
     * Время удержания последней боевой позы после потери цели.
     * Сохраняет только визуальную стойку; заряд/готовность к выстрелу
     * по-прежнему рассчитываются по актуальной живой цели.
     */
    private int combatPoseGraceTicks;

    /**
     * Сколько тиков подряд корпус не считается повёрнутым к цели.
     *
     * <p>Нужен, чтобы отсчёт разворота головы не мигал вслед за флагами
     * движения: одиночный тик {@code followPath} не должен переключать голову
     * на курс маршрута и возвращать её обратно.
     */
    private int routeFacingTicks;

    /** Пауза между запросами перезарядки: мод нельзя дёргать каждый тик. */
    private int gunReloadCooldown;

    /**
     * Синхронизированный наклон головы (в градусах).
     *
     * <p>Курс тела передавать не нужно: он идёт ванильным пакетом поворота
     * ({@code getYRot()}), и клиент его и так получает. А вот наклон
     * ({@code xRot}) клиент обнуляет каждый тик в {@code LookControl}, поэтому
     * его приходится дублировать здесь.
     */
    private static final EntityDataAccessor<Float> DATA_HEAD_PITCH =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Синхронизированный курс головы (в градусах).
     *
     * <p>Курс головы передаётся ещё и ванильным пакетом
     * {@code ClientboundRotateHeadPacket}, но клиентский {@code LookControl}
     * каждый тик уводит {@code yHeadRot} к корпусу и зажимает его углами
     * (75°). Поэтому дублируем его здесь, а рендерер подставляет это значение
     * при отрисовке — тогда голова на клиенте точно такая же, как на сервере.
     */
    private static final EntityDataAccessor<Float> DATA_HEAD_YAW =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Сглаженный курс тела.
     *
     * <p>Собственное поле, а не {@code yBodyRot}: ванильный {@code yBodyRot}
     * каждый тик уводится по направлению движения, и доворот отсчитывался бы
     * каждый раз заново.
     */
    private float bodyYaw = 0.0F;

    /**
     * Курс головы — ведётся отдельно от корпуса.
     *
     * <p>Голова доворачивается к цели быстрее корпуса, но не может отойти от
     * него дальше, чем на {@link GuardianTuning#MAX_HEAD_YAW_OFFSET} — ровно
     * как в ванильном {@code LookControl.clampHeadRotationToBody()}.
     */
    private float headYaw = 0.0F;
    /**
     * Активен ли второй этап поворота: корпус доворачивается после того,
     * как голова первой достигла допустимого отклонения.
     */
    private boolean headLedBodyTurnActive;

    /** Цель, для которой начался последовательный поворот. */
    @Nullable
    private UUID headLedTurnTarget;


    /** Сглаженный наклон головы. */
    private float headPitch = 0.0F;

    // ==================== Плавность движения ====================

    /**
     * Текущий сглаженный курс движения (градусы) и признак, что он задан.
     *
     * <p>Направление движения берётся из узла навигационного маршрута, а узел
     * меняется при каждом пересчёте пути. Если писать скорость мгновенно,
     * страж дёргался, и анимация шага (walkAnimation) дёргалась вместе с ним.
     * Теперь курс доворачивается к нужному с пределом градусов за тик — так же,
     * как это делает ванильный {@code MoveControl.rotlerp}.
     */
    private float moveYaw = 0.0F;
    private boolean moveYawValid = false;

    /** Горизонтальная скорость: разгоняется и тормозится плавно. */
    private double moveSpeed = 0.0D;

    /** Просил ли кто-нибудь двигаться в прошлом тике. */
    private boolean moveRequested = false;

    /** Наш MoveControl: шаг относительно курса тела + удержание курса тела. */
    private final GuardianMoveControl guardianMoveControl;

    /**
     * Развёрнуто ли тело на врага.
     *
     * <p>В бою — да: тело смотрит на врага, а движение идёт шагом назад.
     * При ходьбе по маршруту — нет: тело ведёт маршрут, на цель смотрит голова.
     */
    private boolean bodyFacesTarget = true;


    /**
     * Диагностическое описание того, что страж делает прямо сейчас.
     *
     * <p><b>Не управляет поведением.</b> Раньше это был автомат состояний, и
     * каждый боевой гол работал «только в своём состоянии». Теперь решения
     * принимают сами голы (живая цель + дистанция), а это значение
     * восстанавливается из факта: активен ли меч-гол, паникует ли страж.
     * Нужно только для {@code /sp_guard}.
     */
    public enum GuardianState {
        /** Цели нет: ходит, ест хлеб, осматривается. */
        IDLE,
        /** Цель есть, держит дистанцию и стреляет из арбалета. */
        RANGED,
        /** Цель вплотную: достаёт меч. */
        MELEE,
        /** Мало ХП: отступает, стреляет и зовёт союзников. Всегда с арбалетом. */
        PANIC
    }

    // ==================== Заряд и кулдауны ====================

    private int crossbowChargeTime = 0;

    /**
     * «Взвод»: сколько тиков страж держит заряженный арбалет на цели,
     * прежде чем выпустить стрелу.
     *
     * <p>Без этой паузы выстрел вылетает ровно в тот тик, когда арбалет
     * дозарядился, — выглядит так, будто страж схватил арбалет и тут же
     * выстрелил. Полсекунды наводки на цель выглядит естественнее.
     */
    private int shotDelay = 0;

    private int helpScreamCooldown = 0;

    /**
     * Сколько тиков после полученного урона нельзя рулить движением.
     *
     * <p>Ванильный отброс подбрасывает стража вверх и толкает в сторону. Наша
     * система движения каждый тик перезаписывает горизонтальную скорость —
     * горизонтальная часть отброса гасилась, а вертикальный подброс оставался,
     * и страж «зависал» в воздухе. В эти несколько тиков мы не рулим движением
     * и даём отбросу отработать как положено.
     */
    private int damageStunTicks = 0;

    /**
     * Диагностика движения и боя: след тиков, счётчики и замеры аномалий.
     *
     * <p>Живёт отдельно от поведения: ни одно поле диагностики не сохраняется
     * в NBT и не влияет на игровую логику. Сущность остаётся единственным
     * источником правды, а здесь только наблюдаемые величины.
     */
    private final GuardianDiagnostics diagnostics = new GuardianDiagnostics();

    // ==================== Диагностика подскоков и погружения ====================
    // Поля нужны детектору GuardianHangDetector: он ловит НЕ «вишу и не падаю»
    // (старый симптом), а два наблюдаемых в игре случая:
    //   1) серия коротких подскоков в углу — airborne → grounded → airborne;
    //   2) погружение в воде — isInWater() и вертикальная скорость вниз.
    // Само состояние — в GuardianDiagnostics.

    // ==================== Диагностика «невидимого полублока» ====================
    // Владелец описал дефект как «встаёт на невидимый полублок, затем отвисает
    // и падает». Дословно это значит: onGround() переключается, а высота y при
    // этом НЕ меняется — то есть настоящего полёта не было.
    //
    // Прежний детектор подскоков такое не видел: он считал приземления после
    // реального полёта, а здесь полёта нет вовсе. Состояние —
    // в GuardianDiagnostics.

    // ==================== Диагностика отбрасывания (D1) ====================
    //
    // Разбор следа движения показал настоящую причину «зависания в воздухе»:
    //   - страж поднялся с -62.00 до -61.04, то есть ПОЧТИ НА БЛОК (0.96);
    //   - дуга ровная, симметричная: 0.275 → 0.191 → 0.109 → 0.028 → -0.050 …
    //   - флаг jumping всё это время false.
    // Это не прыжок (прыжок даёт подъём 0.42 и начинается с jumping=true),
    // а отбрасывание от удара: ванильный knockback даёт vy ≈ 0.4, что и
    // поднимает моба почти на блок.
    //
    // Наблюдаемая «полусекундная задержка» — это время полёта такой дуги.
    // Отдельно ловим аномалию: если vy у вершины замер на > KNOCKBACK_HANG_TICKS
    // тиков, значит вертикаль кто-то гасит. Состояние — в GuardianDiagnostics.

    // След последних тиков движения (замер M1).
    //
    // Хранится ПРИМИТИВАМИ, а не строками: снимок берётся каждый тик у каждого
    // стража, и строковая сборка на каждый тик — это постоянный мусор для GC.
    // По логу нагрузки (D4) наш код и без того выходил за бюджет, поэтому
    // диагностика не должна добавлять аллокаций в горячий путь. Строка
    // собирается один раз — только в момент отчёта.

    // собирается один раз — только в момент отчёта. Сам след и все его
    // столбцы живут в GuardianDiagnostics.

    // ==================== Диагностика источника прыжка ====================

    /**
     * Кто последний выставил {@code jumping = true} (класс.метод из стека).
     *
     * <p>Нужно для разбора «отрыва при op=WAIT»: MoveControl в WAIT прыжок не
     * заказывает, значит флаг выставил кто-то другой — подозреваемый
     * {@code FloatGoal}. Сами поля — в GuardianDiagnostics.
     */

    /**
     * Идёт ли сейчас отступление.
     *
     * <p>Живёт в сущности, а не в голу: гол дальнего боя перезапускается при
     * каждом переходе MELEE ↔ RANGED, и флаг в голе забывался бы — страж
     * дёргался: отошёл на метр, вернулся к рубежу, снова отошёл.
     */
    private boolean retreating = false;

    private int swingSoundCooldown = 0;
    private int breadCooldown = 0;
    private boolean eating = false;

    /**
     * Сколько тиков подряд цель не видна.
     *
     * <p>Защита от недостижимой цели: зомби под землёй или за глухой стеной не
     * виден, поэтому страж не может стрелять, но цель не теряет — дистанция в
     * пределах {@link GuardianTuning#TARGET_DROP_DISTANCE}. Счётчик доходит до
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS} и цель сбрасывается, иначе
     * страж навсегда остаётся «статуей» с бесконечным зовом на помощь.
     */
    private int noLineOfSightTicks = 0;

    /**
     * Кого страж уже признал недостижимым: UUID → тик, с которого цель можно
     * брать снова.
     *
     * <p>Без этой памяти сброс не работает: поиск берёт видимых монстров, но тот,
     * кого видно через щель и не достать, назначался бы снова следующим сканом —
     * цикл «сбросил → назначил» каждые
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS} тиков, бой не прекращается
     * и хлеб недоступен. Метка снимается в тот же тик, когда монстр снова
     * попадает в обзор.
     */
    private final Map<UUID, Integer> unreachableTargets = new HashMap<>();

    /**
     * Кто ударил стража и до какого тика остаётся для него врагом.
     *
     * <p>Цель из события удара сбрасывается через
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS} без обзора, а поиск цели
     * берёт только монстров. Без этой памяти страж, потеряв убежавшего игрока,
     * больше никогда его не замечал, даже когда тот возвращался вплотную.
     */
    @Nullable
    private LivingEntity provokedBy;
    private int provokedUntil = 0;

    /**
     * Сколько тиков осталось «пульсу» еды.
     *
     * <p>Флаг {@code eating} верен, только пока активен гол еды. Гол каждый
     * свой тик продлевает пульс ({@link #pulseEating()}). Если подтверждения
     * нет дольше {@link GuardianTuning#EAT_PULSE_TIMEOUT_TICKS} тиков — флаг
     * гаснет сам, и страж возвращается к оружию.
     *
     * <p>Без этого флаг залипал навсегда: {@code GuardianEatBreadGoal.canUse()}
     * требует {@code !isEating()}, значит гол больше не запускался, а
     * {@code stop()} — единственное место сброса — уже не вызывался.
     * Именно это наблюдалось как «страж застыл с хлебом в руках и не
     * реагирует на врагов».
     */
    private int eatPulse = 0;

    // ==================== Статистика стрельбы (диагностика) ====================
    // Сами счётчики — в GuardianDiagnostics: см. getShotsFired()/getArrowsHit()/
    // getDamageDealt() ниже.

    // ==================== Помощь союзникам ====================

    /** Куда союзник должен подойти (точка, где звал страж). */
    @Nullable
    private BlockPos rallyPoint = null;

    /** Кого союзник должен атаковать после прибытия. */
    @Nullable
    private LivingEntity rallyTarget = null;

    /** Сколько тиков ещё актуальна точка сбора. */
    private int rallyTimer = 0;

    // ==================== Рабочий рубеж ====================

    /**
     * Занят ли рабочий рубеж.
     *
     * <p>Смысл тот же, что и у одноимённого флага в голе, но состояние переживает
     * перезапуск гола (смена состояний {@code MELEE ↔ RANGED}) — из-за чего раньше
     * страж терял достигнутый рубеж и снова сближался с врагом.
     */
    private boolean standoffReached = false;

    /**
     * Мировая позиция занятого рубежа.
     *
     * <p>Отход считается от этой точки, а не от позиции врага: якорь стоит на месте,
     * поэтому маршрут не пересчитывается каждый тик и страж не «танцует» на рубеже.
     * Позже этот якорь заменит настоящий пост лагеря.
     */
    @Nullable
    private Vec3 standoffAnchor = null;

    /**
     * Высота глаз стража.
     *
     * <p>По умолчанию Minecraft считает её как {@code высота_хитбокса * 0.85}.
     * У игрока высота глаз ровно 1.62, а у стража получается 1.53 (при росте 1.8)
     * или 1.66 (при росте 1.95). Из-за разницы {@code LookControl} наклоняет голову
     * стража вниз, когда он смотрит на игрока. Ставим глаза на уровень игрока —
     * тогда наклон равен нулю по определению.
     *
     * <p>Переопределять {@code getEyeHeight()} нельзя — он final, но он вызывает
     * {@code getStandingEyeHeight()}, который переопределить можно.
     */
    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return GuardianTuning.EYE_HEIGHT;
    }

    public BaseGuardianEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setRoleInternal(SurvivorRole.GUARDIAN);
        this.setCanPickUpLoot(true);

        // Свой MoveControl: шагает относительно курса тела (ванильный strafe) и
        // не даёт ванильному MoveControl доворачивать корпус к маршруту, когда
        // страж в бою должен смотреть на врага.
        this.guardianMoveControl = new GuardianMoveControl(this);
        this.moveControl = this.guardianMoveControl;
    }

    // ==================== Регистрация ====================

    private static final EntityDataAccessor<ItemStack> BACK_WEAPON =
            SynchedEntityData.defineId(BaseGuardianEntity.class, EntityDataSerializers.ITEM_STACK);

    public ItemStack getBackWeapon() {
        return this.entityData.get(BACK_WEAPON);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(BACK_WEAPON, ItemStack.EMPTY);
        this.entityData.define(DATA_CHARGING, false);
        this.entityData.define(DATA_CROSSBOW_CHARGE_PROGRESS, 0.0F);
        this.entityData.define(DATA_AI_STATE, (byte) GuardianState.IDLE.ordinal());
        this.entityData.define(DATA_FACING_TARGET, false);
        this.entityData.define(DATA_HEAD_PITCH, 0.0F);
        this.entityData.define(DATA_HEAD_YAW, 0.0F);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();

        // ВАНИЛЬНОЕ ПЛАВАНИЕ — первый по важности (FloatGoal).
        //
        // Без него страж тонет: по логу видно `sink=10, vy=-0.005, state=IDLE,
        // goal=- , onGround=true` — он лежит на дне, никакой гол движения не
        // работает, поэтому всплытие не запускается. Ванильный FloatGoal берёт
        // флаг JUMP и на 80 % тиков зовёт getJumpControl().jump(); это ровно то,
        // что делают все ванильные мобы (зомби, скелеты).
        //
        // Регистрируем ПЕРВЫМ (priority 0 по флагу JUMP): флаг JUMP больше никто
        // не объявляет, поэтому конфликтов с боевыми голами нет.
        this.goalSelector.addGoal(0, new FloatGoal(this));

        // ПОРЯДОК РЕГИСТРАЦИИ — ЭТО ПРИОРИТЕТ (К1): обход идёт по порядку
        // регистрации, а не по числам priority (числа сравниваются только при
        // вытеснении). Флаг MOVE у боевых голов один (К2), поэтому одновременно
        // перемещением управляет ровно один гол — первый подходящий.
        //
        this.goalSelector.addGoal(0, new GuardianRetreatGoal(this));       // паника
        this.goalSelector.addGoal(1, new GuardianMeleeAttackGoal(this));   // меч
        this.goalSelector.addGoal(2, new GuardianRangedAttackGoal(this));  // арбалет
        this.goalSelector.addGoal(3, new GuardianEatBreadGoal(this));      // еда
        // Дежурство прерывает отдых, но уступает бою и спуску с вышки.
        this.goalSelector.addGoal(3, new CampGateDutyGoal(this));
        this.goalSelector.addGoal(4, new CampRestGoal(this, true));
        this.goalSelector.addGoal(4, new GuardPostGoal(this));             // пост
        this.goalSelector.addGoal(4, new CampWanderGoal(this));
        this.goalSelector.addGoal(4, new CampRestrictedRandomStrollGoal(this, 1.0D));     // покой

        // Взгляд на игрока — только в покое. Ванильный LookAtPlayerGoal при
        // появлении цели продолжает работать: его canUse() требует отсутствия
        // цели, а canContinueToUse() проверяет только наличие игрока рядом.
        // Из-за этого LookControl каждый тик уводил голову стража к игроку,
        // и голова доворачивалась отдельно от тела.
        this.goalSelector.addGoal(5, new GuardianLookAtPlayerGoal(this));

        this.targetSelector.addGoal(1, new GuardianTargetGoal(this));
    }

    // ==================== Рабочий рубеж ====================

    /**
     * Занят ли рабочий рубеж.
     *
     * <p>Флаг живёт в сущности, а не в голе: переключение состояний
     * {@code MELEE ↔ RANGED} перезапускает боевой гол, и если бы флаг остался в голе,
     * страж каждый раз «забывал» достигнутый рубеж и снова сближался — отсюда
     * качели «приблизился — отошёл — приблизился».
     */
    public boolean isStandoffReached() {
        return this.standoffReached;
    }

    /**
     * Пометить рубеж занятым и запомнить его позицию.
     *
     * @param anchor мировая позиция рубежа
     */
    public void setStandoffReached(Vec3 anchor) {
        this.standoffReached = true;
        this.standoffAnchor = anchor;
    }

    /**
     * Мировая позиция занятого рубежа.
     *
     * @return точка рубежа или {@code null}, если рубеж не занят
     */
    @Nullable
    public Vec3 getStandoffAnchor() {
        return this.standoffAnchor;
    }

    /** Забыть рубеж — следующий бой начнётся со сближения. */
    public void resetStandoff() {
        this.standoffReached = false;
        this.standoffAnchor = null;
    }

    // ==================== Состояние ====================

    /**
     * Диагностическое описание текущего состояния.
     *
     * <p>Только чтение для {@code /sp_guard}. Поведение на нём не строится —
     * источник истины для боевых решений это голы и живая цель.
     */
    public GuardianState getAIState() {
        byte id = this.entityData.get(DATA_AI_STATE);
        GuardianState[] values = GuardianState.values();
        if (id < 0 || id >= values.length) {
            return GuardianState.IDLE;
        }
        return values[id];
    }

    /**
     * Паникует ли страж: мало ХП и есть живая цель.
     *
     * <p>Раньше это было состояние автомата. Теперь — вычисляемый предикат:
     * он не может «залипнуть» и не требует синхронизации с порядком тиков.
     */
    public boolean isPanicking() {
        if (!GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.PANIC)) {
            return false;
        }
        LivingEntity target = this.getTarget();
        return target != null && target.isAlive()
                && this.getHealth() < this.getMaxHealth() * GuardianTuning.PANIC_HP_RATIO;
    }

    /** Активен ли гол ближнего боя — он владеет мечом и подходом вплотную. */
    public boolean isMeleeActive() {
        return this.goalSelector.getRunningGoals()
                .anyMatch(wrapped -> wrapped.getGoal() instanceof GuardianMeleeAttackGoal);
    }

    /**
     * Дежурит ли страж на вышке прямо сейчас.
     *
     * <p>Смотрим все голы, а не только активные: во время боя гол поста уже
     * остановлен, но выбранный на фазу пост остаётся, и страж всё ещё обязан
     * держать вышку вместо отступления или погони.
     */
    public boolean isOnTowerDuty() {
        if (!(this.level() instanceof ServerLevel level)) {
            return false;
        }
        for (WrappedGoal wrapped : this.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal && goal.isOnTowerDuty(level)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Страж ещё спускается с вышки после смены фазы.
     *
     * <p>Пока спуск не закончен, задачи нижних постов его не забирают: иначе
     * гол калитки ведёт его к воротам напролом с настила, и он падает с края
     * вместо лестницы.
     */
    public boolean isLeavingTower() {
        if (!(this.level() instanceof ServerLevel level)) {
            return false;
        }
        for (WrappedGoal wrapped : this.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal && goal.mustLeaveTower(level)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Страж выбрал вечернюю прогулку вместо сна или костра.
     *
     * <p>В этом режиме CampRestGoal не занимает движение, поэтому проверка
     * не даёт GuardPostGoal перехватить стража; прогулку выполняет
     * CampWanderGoal.
     */
    public boolean isEveningRestWandering() {
        if (!(this.level() instanceof ServerLevel level)
                || CampSchedule.of(level) != CampSchedule.EVENING) {
            return false;
        }
        long day = Math.floorDiv(level.getDayTime(), CampSchedule.DAY_LENGTH);
        CampRestGoal.Mode selected = CampRestGoal.modeFor(this.getIdentityId(), day);
        // Учитываем принудительный режим отладки и fallback текущих суток,
        // но не переносим случайно выбор предыдущего игрового дня.
        for (WrappedGoal wrapped : this.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CampRestGoal goal) {
                selected = goal.modeForDay(day);
                break;
            }
        }
        return selected == CampRestGoal.Mode.WANDER;
    }

    /**
     * Вечером страж всегда освобождает служебные посты. Проверка не должна
     * зависеть от того, успел ли GoalSelector вызвать CampRestGoal.canUse():
     * этот вызов может быть отложен конфликтующим MOVE-goal.
     */
    public boolean isEveningRestSelected() {
        return this.level() instanceof ServerLevel level
                && CampSchedule.of(level) == CampSchedule.EVENING;
    }

    /** Активен ли любой из боевых голов (меч, арбалет, отступление). */
    public boolean isCombatGoalActive() {
        return this.goalSelector.getRunningGoals()
                .anyMatch(wrapped -> {
                    Goal goal = wrapped.getGoal();
                    return goal instanceof GuardianMeleeAttackGoal
                            || goal instanceof GuardianRangedAttackGoal
                            || goal instanceof GuardianRetreatGoal;
                });
    }

    /**
     * Обновляет диагностический кэш состояния из фактического положения дел.
     *
     * <p>Вычисление идёт <b>из голы</b>, а не наоборот: если активен меч-гол —
     * состояние MELEE, если паника — PANIC, иначе RANGED либо IDLE. Раньше было
     * наоборот (голы спрашивали состояние), и это давало «второй мозг» с
     * задержкой в тик (К3/К4).
     */
    private void updateStateCache() {
        GuardianState next;
        LivingEntity target = this.getTarget();
        if (this.isEating() || target == null || !target.isAlive()) {
            next = GuardianState.IDLE;
        } else if (this.isPanicking()) {
            next = GuardianState.PANIC;
        } else if (this.isMeleeActive()) {
            next = GuardianState.MELEE;
        } else {
            next = GuardianState.RANGED;
        }

        byte id = (byte) next.ordinal();
        if (this.entityData.get(DATA_AI_STATE) != id) {
            GuardianTrace.event(this, "state -> " + next);
            this.entityData.set(DATA_AI_STATE, id);
        }

        // Синхронный флаг разворота — для рендера. Короткое окно grace не даёт
        // GoalSelector на один тик погасить визуальный разворот, пока TaCZ ещё
        // проигрывает позу прицеливания. Это только визуальное состояние.
        LivingEntity facingTarget = this.getTarget();
        boolean hasFacingTarget = facingTarget != null && facingTarget.isAlive();
        boolean combatGoalActive = this.isCombatGoalActive();
        ItemStack heldWeapon = this.getMainHandItem();
        boolean gunInHand = NpcGuns.isGun(heldWeapon);
        this.gunFacingGraceTicks = GuardianAimRules.nextFacingGraceTicks(
                this.gunFacingGraceTicks, hasFacingTarget, gunInHand, combatGoalActive,
                this.isWeaponRaised(), GuardianTuning.GUN_FACING_GRACE_TICKS);

        boolean facing = this.shouldFaceTarget();
        if (this.entityData.get(DATA_FACING_TARGET) != facing) {
            this.entityData.set(DATA_FACING_TARGET, facing);
        }
    }

    /** Развёрнут ли страж к цели (синхронизировано; читается рендером). */
    public boolean isFacingTarget() {
        return this.entityData.get(DATA_FACING_TARGET);
    }

    /**
     * Приводит оружие в соответствие с активным боевым голом.
     * Вызывается каждый тик — самовосстанавливается, если предмет выпал.
     */
    public void syncEquipmentToState() {
        if (this.isEating()) {
            return;
        }

        ItemStack current = this.getItemBySlot(EquipmentSlot.MAINHAND);
        if (isWeaponHolstered()) {
            if (current.is(Items.CROSSBOW) && getBackWeapon().isEmpty()) {
                this.entityData.set(BACK_WEAPON, current);
                this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            if (!getBackWeapon().isEmpty()) return;
        } else if (!getBackWeapon().isEmpty() && current.isEmpty()) {
            current = getBackWeapon();
            this.entityData.set(BACK_WEAPON, ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.MAINHAND, current);
        }
        // Оружие TACZ выдаёт игрок, а не режим боя: не отбираем его под арбалет
        // или меч. Если оружие лежит в инвентаре NPC — берём в руку сами.
        if (NpcGuns.isGun(current) || this.equipGunFromInventory(current)) {
            return;
        }
        if (this.isMeleeActive()) {
            if (!current.is(Items.IRON_SWORD)) {
                this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                GuardianTrace.event(this, "оружие: меч");
            }
        } else {
            // Арбалет — во всех остальных случаях (дальний бой, паника, покой).
            if (!current.is(Items.CROSSBOW)) {
                this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
                GuardianTrace.event(this, "оружие: арбалет");
            }
        }
    }

    // ==================== Тик ====================

    @Override
    public void tick() {
        // Если в прошлом тике никто не просил двигаться (страж стоял на месте),
        // накопленная скорость гаснет — иначе следующий старт был бы мгновенным.
        if (!this.moveRequested) {
            this.moveSpeed = 0.0D;
        }
        this.moveRequested = false;

        super.tick();
        this.updateSwingTime();
        if (this.level().isClientSide) {
            return;
        }

        // После смерти сущность ещё 20 тиков доигрывает анимацию смерти
        // (LivingEntity.tickDeath()), и наша логика в tick() продолжает работать.
        //
        // Ванильные голы в это время уже отключены: LivingEntity.aiStep() при
        // isImmobile() (это isDeadOrDying()) не вызывает serverAiStep(), то есть
        // goalSelector.tick() не тикает. А наша стрельба вызывается напрямую
        // из tick(), мимо aiStep() — поэтому без этой проверки страж успевает
        // зарядить арбалет (CROSSBOW_CHARGE_TICKS = 20 ровно равен длительности
        // анимации смерти) и выстрелить уже после смерти.
        if (!this.isAlive()) {
            this.resetChargeTime();
            this.getNavigation().stop();
            return;
        }

        this.tickCountdowns();
        // Снимаем метки «недостижим» с тех, кто снова виден или подошёл вплотную,
        // ДО выбора цели — иначе подошедший враг остался бы проигнорированным.
        this.tickUnreachableTargets();
        this.validateTarget();
        // Сначала кэш состояния — он описывает уже принятые голами решения
        // этого тика (голы тикали внутри super.tick() выше). Затем экипировка:
        // она зависит от того, какой боевой гол активен.
        this.updateStateCache();
        this.setWeaponHolstered(this.getCampId() != null && isEveningRestSelected()
                && this.getTarget() == null && !isCombatGoalActive() && !isLeavingTower());
        this.syncEquipmentToState();

        // Разворот тела делаем ДО выстрела: страж должен быть уже повёрнут
        // лицом к врагу в тот тик, когда из арбалета вылетает стрела.
        // Голы и навигация к этому моменту уже отработали — они тикают
        // внутри super.tick(), до нашей логики.
        this.applyFacing();

        // Не переносим внутренние углы боевого наведения в следующий режим.
        // Когда боевой разворот выключен, ванильные голы/LookControl снова
        // управляют yRot и yHeadRot. Подхватываем их фактические значения,
        // чтобы следующий вход в бой не продолжал поворот из устаревшего
        // bodyYaw/headYaw, оставшихся от предыдущей боевой стойки.
        if (!this.isFacingTarget()) {
            this.bodyYaw = Mth.wrapDegrees(this.getYRot());
            this.headYaw = Mth.wrapDegrees(this.getYHeadRot());
            this.headLedBodyTurnActive = false;
            this.headLedTurnTarget = null;
            this.routeFacingTicks = 0;
        }

        // Обычное наблюдение за игроком сохраняет ванильный LookAtPlayerGoal.
        // Когда голова отклоняется более чем на 40°, плавно доворачиваем корпус.
        this.applyIdleLookBodyFollow();

        this.updateWeaponRaised();
        this.updateRangedCombat();
        this.updateChargingFlag();

        // Замер M1: снимок тика в кольцевой след. Копится всегда, но никуда
        // не пишется, пока не сработает детектор — так диагностика не заливает
        // лог и не создаёт мусор для GC (см. D4 — нагрузка и без того высокая).
        this.recordMotionSample();

        // Детектор «зависания в воздухе»: ловим редкий случай, когда страж
        // остаётся висеть после отбрасывания.
        GuardianHangDetector.check(this);

        // Во время еды голова не застывает в боевом развороте: гол еды держит
        // Flag.LOOK, LookControl молчит, и без этого страж доедает хлеб с
        // головой, свёрнутой на цель, — из-за неё на клиенте скручивает и позу.
        if (this.isEating()) {
            float offset = Mth.clamp(Mth.wrapDegrees(this.getYRot() - this.headYaw),
                    -GuardianTuning.EAT_HEAD_RELAX_SPEED_DEG, GuardianTuning.EAT_HEAD_RELAX_SPEED_DEG);
            this.headYaw = Mth.wrapDegrees(this.headYaw + offset);
            this.setYHeadRot(this.headYaw);
        }

        // В покое голова держится строго ровно. LookControl каждый тик сбрасывает
        // наклон в ноль, но если активен LookAtPlayerGoal, он тут же снова наклоняет
        // голову к игроку. Гасим наклон принудительно — в покое страж смотрит перед собой.
        // Нет активного боевого гола — страж в покое, наклон гасим.
        if (!this.isCombatGoalActive()) {
            this.setXRot(0.0F);
        }
    }

    /**
     * Снимок тика для замера M1 (без аллокаций и без записи в лог).
     *
     * <p>Пишет в кольцевой след всё, чего не хватало прежним отчётам:
     * высоту, вертикальную скорость, вход движения, флаг прыжка и операцию
     * {@code MoveControl}. Строка собирается только когда детектор решит
     * отчитаться.
     */
    private void recordMotionSample() {
        this.pushMotionTrail(this.onGround(), this.getY(), this.getDeltaMovement().y,
                this.zza, this.xxa, this.jumping,
                this.guardianMoveControl.getOperationOrdinal(),
                this.damageStunTicks, this.horizontalCollision);
    }

    /**
     * Перехват заказа прыжка — замер M2.
     *
     * <p>Разбор дефекта D1 упёрся в вопрос: при {@code opОтрыва=WAIT} отрыв от
     * земли даёт не {@code MoveControl} (в состоянии {@code WAIT} он прыжок не
     * заказывает). Значит флаг выставляет кто-то ещё — подозреваемый
     * {@code FloatGoal}. Чтобы не гадать, запоминаем стек в момент установки
     * флага и пишем событие.
     *
     * <p>Поведение не меняется: вызов уходит в {@code super} как обычно.
     */
    @Override
    public void setJumping(boolean jumping) {
        boolean wasJumping = this.jumping;
        super.setJumping(jumping);

        if (!jumping || wasJumping || this.level().isClientSide) {
            return;
        }

        // Определение источника — снятие стека, операция дорогая. Делаем её не
        // чаще JUMP_SOURCE_LOG_COOLDOWN тиков: важен сам факт «кто заказывает»,
        // а не каждый тик.
        if (!this.diagnostics.consumeJumpSourceCooldown()) {
            return;
        }
        this.diagnostics.setJumpSource(GuardianDiagnostics.resolveJumpSource());
        GuardianTrace.event(this, "прыжок заказан: " + this.diagnostics.getJumpSource()
                + " | op=" + this.guardianMoveControl.getOperationName()
                + " | grounded=" + this.onGround()
                + " | water=" + this.isInWater());
    }

    /**
     * Должен ли страж разворачиваться к цели.
     *
     * <p>В режиме сбора (союзник идёт к точке) разворот запрещён: навигация
     * поворачивает тело по направлению пути, и принудительный разворот
     * сломает направление движения.
     */
    public boolean shouldFaceTarget() {
        LivingEntity target = this.getTarget();
        boolean hasLiveTarget = target != null && target.isAlive();
        ItemStack held = this.getMainHandItem();
        boolean gunInHand = NpcGuns.isGun(held);
        boolean rangedWeapon = gunInHand || held.is(Items.CROSSBOW);
        return GuardianAimRules.shouldFaceTarget(hasLiveTarget, this.isCombatGoalActive(),
                this.hasRallyPoint(), rangedWeapon, gunInHand, this.combatPoseGraceTicks,
                this.gunFacingGraceTicks);
    }

    /**
     * Перекрывает ли союзник линию огня до цели.
     *
     * <p>Ванильный обзор видит только блоки, поэтому союзник на линии его не
     * смущает. Здесь линия считается отдельно и только по живым союзникам в
     * радиусе боя — этот же ответ используют и стрельба, и выбор шага вбок.
     *
     * @param target цель
     * @return {@code true} — выстрел ушёл бы в союзника
     */
    public boolean isShotLaneBlockedByAlly(LivingEntity target) {
        return GuardianLaneRules.blockedAlong(shotEye(), shotAim(target),
                GuardianTuning.ALLY_LANE_BEHIND_BLOCKS, GuardianTuning.ALLY_LANE_MARGIN,
                laneBlockers(target));
    }

    /**
     * Куда шагнуть вбок, чтобы освободить линию огня.
     *
     * <p>Считается по тому же лучу, что и проверка выстрела (с запасом и
     * продолжением за цель), иначе правило выберет сторону, из которой
     * {@link #isShotLaneBlockedByAlly} всё равно запретит стрелять.
     *
     * @param target цель
     * @return сторона шага или {@link GuardianLaneRules.Side#NONE}
     */
    public GuardianLaneRules.Side chooseLaneSide(LivingEntity target) {
        double step = GuardianTuning.ALLY_LANE_STEP_BLOCKS;
        GuardianLaneRules.Point right = GuardianLaneRules.sideways(
                this.getX(), this.getZ(), target.getX(), target.getZ(), step);
        GuardianLaneRules.Point left = GuardianLaneRules.sideways(
                this.getX(), this.getZ(), target.getX(), target.getZ(), -step);
        double eyeY = this.getEyeY();
        return GuardianLaneRules.chooseSide(shotAim(target),
                new GuardianLaneRules.Point(left.x(), eyeY, left.z()),
                new GuardianLaneRules.Point(right.x(), eyeY, right.z()),
                laneBlockers(target),
                GuardianTuning.ALLY_LANE_BEHIND_BLOCKS, GuardianTuning.ALLY_LANE_MARGIN);
    }

    private GuardianLaneRules.Point shotEye() {
        return new GuardianLaneRules.Point(this.getX(), this.getEyeY(), this.getZ());
    }

    /**
     * Точка, по которой реально уходит выстрел.
     *
     * <p>И арбалет, и оружие TaCZ целятся в глаз цели ({@code target.getEyeY()}).
     * Раньше линия проверялась до пояса ({@code getY(0.85)}) — это другой луч,
     * и союзник, поднявшийся выше или ниже пояса, в проверку не попадал.
     */
    private static GuardianLaneRules.Point shotAim(LivingEntity target) {
        return new GuardianLaneRules.Point(target.getX(), target.getEyeY(), target.getZ());
    }

    /**
     * Габариты живых союзников, которые могут оказаться под выстрелом.
     *
     * <p>Берутся все {@link BaseSurvivorEntity}: страж — тоже союзник, и
     * житель под пулей так же недопустим, как и страж. Раньше фильтр стоял по
     * {@code BaseGuardianEntity}, и жителя гейт просто не видел.
     */
    private List<GuardianLaneRules.Box> laneBlockers(LivingEntity target) {
        double radius = Math.min(this.distanceTo(target),
                GuardianTuning.ALLY_LANE_SEARCH_RADIUS);
        List<GuardianLaneRules.Box> boxes = new ArrayList<>();
        for (BaseSurvivorEntity ally : this.level().getEntitiesOfClass(
                BaseSurvivorEntity.class, this.getBoundingBox().inflate(radius))) {
            if (ally == this || ally == target || !ally.isAlive()) {
                continue;
            }
            AABB box = ally.getBoundingBox();
            boxes.add(new GuardianLaneRules.Box(box.minX, box.minY, box.minZ,
                    box.maxX, box.maxY, box.maxZ));
        }
        return boxes;
    }

    /** Имена активных голов — для диагностической команды /sp_guard. */
    public String getActiveGoalNames() {
        return this.goalSelector.getRunningGoals()
                .map(wrapped -> wrapped.getGoal().getClass().getSimpleName())
                .collect(Collectors.joining(", "));
    }


    /**
     * Правильный курс на цель (в градусах).
     *
     * <p>Считается так же, как в ванильном {@code LookControl.getYRotD()}:
     * {@code atan2(dz, dx) * 180/PI - 90}. С перепутанными аргументами
     * ({@code atan2(dx, dz)}) курс получается зеркальным: страж доворачивается
     * в сторону, противоположную цели, и визуально стреляет боком или спиной.
     * Ошибка была не видна в диагностике, потому что {@link #getDesiredYaw()}
     * считался той же неверной формулой и всегда совпадал с фактическим курсом.
     */
    public static float yawToTarget(double dx, double dz) {
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
    }

    /** Курс, на который страж должен смотреть (в градусах), либо NaN если цели нет. */
    public float getDesiredYaw() {
        LivingEntity target = this.getTarget();
        if (target == null) {
            return Float.NaN;
        }
        return yawToTarget(target.getX() - this.getX(), target.getZ() - this.getZ());
    }

    /** Расхождение фактического курса тела с направлением на цель (градусы). */
    public float getBodyYawError(LivingEntity target) {
        if (target == null) {
            return Float.NaN;
        }
        return Mth.wrapDegrees(yawToTarget(target.getX() - this.getX(),
                target.getZ() - this.getZ()) - this.bodyYaw);
    }

    /** Наведён ли корпус на цель достаточно, чтобы стрелять. */
    public boolean isBodyAlignedWithTarget(LivingEntity target) {
        float error = this.getBodyYawError(target);
        return !Float.isNaN(error)
                && Math.abs(error) <= GuardianTuning.FIRE_AIM_TOLERANCE_DEG;
    }

    /** Синхронизированный наклон головы (градусы) — его подставляет рендерер. */
    public float getSyncedHeadPitch() {
        return this.entityData.get(DATA_HEAD_PITCH);
    }

    /** Синхронизированный курс головы (градусы) — его подставляет рендерер. */
    public float getSyncedHeadYaw() {
        return this.entityData.get(DATA_HEAD_YAW);
    }

    /** Фактический курс корпуса после сглаживания (градусы). */
    public float getFacingBodyYaw() {
        return this.bodyYaw;
    }

    private void applyFacing() {
        // Используем тот же флаг, который уже вычислен в updateStateCache():
        // рендер и серверное наведение не должны расходиться в один тик.
        if (!this.isFacingTarget()) {
            this.headLedBodyTurnActive = false;
            this.headLedTurnTarget = null;
            return;
        }
        if (this.isMeleeActive()) {
            this.headLedBodyTurnActive = false;
            this.headLedTurnTarget = null;
            // Направление корпуса определяется ванильной системой движения,
            // взгляд — ванильным LookControl. Синхронизируем фактическую голову.
            this.entityData.set(DATA_HEAD_PITCH, this.getXRot());
            this.entityData.set(DATA_HEAD_YAW, this.getYHeadRot());
            return;
        }
        LivingEntity target = this.getTarget();
        if (target != null && target.isAlive()) {
            this.faceTarget(target);
        } else {
            this.headLedBodyTurnActive = false;
            this.headLedTurnTarget = null;
        }
    }

    /**
     * Плавный доворот корпуса при обычном наблюдении за игроком.
     *
     * <p>Сам LookAtPlayerGoal и LookControl остаются ванильными: они по-прежнему
     * выбирают игрока и ведут голову. Мы только повторяем курс головы корпусом,
     * когда отклонение превышает BODY_TURN_START_DEG. Метод не вмешивается
     * в бой, еду или движение по маршруту.
     */
    private void applyIdleLookBodyFollow() {
        if (this.isFacingTarget() || this.isCombatGoalActive() || this.isEating()
                || this.getDeltaMovement().horizontalDistanceSqr() > 0.0025D) {
            return;
        }

        boolean lookingAtPlayer = this.goalSelector.getRunningGoals()
                .anyMatch(wrapped -> wrapped.getGoal() instanceof GuardianLookAtPlayerGoal);
        if (!lookingAtPlayer) {
            return;
        }

        float currentBodyYaw = Mth.wrapDegrees(this.getYRot());
        float currentHeadYaw = Mth.wrapDegrees(this.getYHeadRot());
        float headOffset = Mth.wrapDegrees(currentHeadYaw - currentBodyYaw);
        if (Math.abs(headOffset) <= GuardianTuning.BODY_TURN_START_DEG) {
            return;
        }

        this.bodyYaw = currentBodyYaw;
        this.advanceBodyYaw(currentHeadYaw);

        // Обновляем курс сущности и визуального корпуса одним значением.
        this.setYRot(this.bodyYaw);
        this.yBodyRot = this.bodyYaw;

        // Сохраняем направление взгляда, не позволяя голове выйти за ванильный предел.
        float adjustedHeadOffset = Mth.clamp(
                Mth.wrapDegrees(currentHeadYaw - this.bodyYaw),
                -GuardianTuning.MAX_HEAD_YAW_OFFSET,
                GuardianTuning.MAX_HEAD_YAW_OFFSET);
        this.headYaw = Mth.wrapDegrees(this.bodyYaw + adjustedHeadOffset);
        this.setYHeadRot(this.headYaw);
    }

    private void tickCountdowns() {
        if (this.helpScreamCooldown > 0) this.helpScreamCooldown--;
        if (this.swingSoundCooldown > 0) this.swingSoundCooldown--;
        if (this.breadCooldown > 0) this.breadCooldown--;
        if (this.damageStunTicks > 0) this.damageStunTicks--;
        this.diagnostics.tickCooldowns();

        // Сторож флага еды: гол еды обязан каждый тик продлевать пульс
        // (pulseEating). Если подтверждения нет — флаг гаснет сам. Срабатывает,
        // когда гол был оборван без stop(): выгрузка чанка, выход игрока из
        // мира, перезагрузка. Экипировку поправит общий syncEquipmentToState()
        // ниже в tick() — состояние к этому моменту уже пересчитано.
        if (this.eating) {
            GuardianAimRules.EatPulse pulse = GuardianAimRules.nextEatPulse(this.eatPulse, true,
                    GuardianTuning.EAT_PULSE_TIMEOUT_TICKS);
            this.eatPulse = pulse.pulse();
            if (pulse.expired()) {
                this.setEating(false);
                GuardianTrace.event(this, "watchdog: флаг еды снят (гол еды не подтверждает)");
            }
        }


        if (this.rallyTimer > 0) {
            this.rallyTimer--;
            if (this.rallyTimer == 0) {
                this.clearRally();
            }
        }
    }

    /**
     * Сбрасываем цель, если враг мёртв, слишком далеко **или недостижим**.
     *
     * <p>Последнее — ключевое: цель за землёй/стеной не видна, поэтому страж
     * не может ни выстрелить, ни сблизиться, но формально держит её. Без этого
     * он остаётся в панике навсегда и бесконечно зовёт на помощь.
     */
    private void validateTarget() {
        LivingEntity target = this.getTarget();
        if (target == null) {
            this.noLineOfSightTicks = 0;
            return;
        }

        // Сколько тиков цель остаётся невидимой. Счётчик копится только пока
        // цель есть и жива: при сбросе цели он обнуляется ниже.
        if (target.isAlive() && this.getSensing().hasLineOfSight(target)) {
            this.noLineOfSightTicks = 0;
        } else if (target.isAlive()) {
            this.noLineOfSightTicks++;
        }

        double max = GuardianTuning.TARGET_DROP_DISTANCE * GuardianTuning.TARGET_DROP_DISTANCE;
        boolean unreachable = this.noLineOfSightTicks >= GuardianTuning.NO_LINE_OF_SIGHT_TICKS;
        boolean leftTerritory = target.isAlive() && this.leftCampTerritory(target);

        if (!target.isAlive() || this.distanceToSqr(target) > max || unreachable || leftTerritory) {
            if (unreachable) {
                // Запоминаем монстра, иначе поиск цели (он идёт только по
                // расстоянию) назначит его же следующим сканом, и цикл
                // «сбросил → назначил» не даст стражу выйти из боя.
                this.markTargetUnreachable(target);
                GuardianTrace.event(this, "цель недостижима ("
                        + this.noLineOfSightTicks + " тиков без обзора) — сбрасываю");
            } else if (leftTerritory) {
                GuardianTrace.event(this, "цель вышла за территорию лагеря — сбрасываю");
            } else if (target.isAlive()) {
                GuardianTrace.event(this, "цель ушла далеко ("
                        + (int) Math.sqrt(this.distanceToSqr(target)) + " бл.) — сбрасываю");
            }
            this.setTarget(null);
            this.clearRally();
            this.noLineOfSightTicks = 0;
            // Цель потеряна — рубеж больше не актуален, следующий бой начнётся
            // со сближения. Раньше это делал автомат состояний; после его удаления
            // сброс обязан жить там, где теряется цель (риск R4 решения R0.1).
            this.resetStandoff();
        }
    }

    /**
     * Ушла ли цель за территорию лагеря.
     *
     * <p>Бой идёт на территории — двор плюс полоса вокруг забора
     * ({@link CampTuning#CAMP_TERRITORY_MARGIN}), — поэтому монстр, ушедший
     * за неё, перестаёт быть угрозой и не уводит стража от поста. Кто сам
     * ударил стража, преследуется где угодно; страж без лагеря живёт по
     * прежнему правилу «дальность и обзор».
     */
    private boolean leftCampTerritory(LivingEntity target) {
        if (target == this.getProvokedBy() || this.getCampId() == null) {
            return false;
        }
        if (!(this.level() instanceof ServerLevel level)) {
            return false;
        }
        CampRecord camp = CampManager.getCamp(level, this.getCampId());
        return camp != null && !camp.isInsideTerritory(target.blockPosition());
    }

    /**
     * Обслужить память о недостижимых целях: снять устаревшие метки и метки с
     * тех, кто снова стал досягаемым.
     *
     * <p>Ключевое — снятие по факту: если монстр, помеченный недостижимым,
     * **сам пошёл на стража** (вышел из укрытия) или подошёл вплотную, метку
     * надо снять немедленно. Иначе страж до конца кулдауна игнорирует врага,
     * который стоит рядом и бьёт его, — то есть отходит вместо боя.
     */
    private void tickUnreachableTargets() {
        if (this.unreachableTargets.isEmpty()) {
            return;
        }

        int now = this.tickCount;
        Iterator<Map.Entry<UUID, Integer>> iterator = this.unreachableTargets.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Integer> entry = iterator.next();

            // Срок истёк — метка больше не действует.
            if (entry.getValue() <= now) {
                iterator.remove();
                continue;
            }

            // Монстр снова досягаем? Проверяем только живых: мёртвых снимаем
            // вместе с истечением, отдельная ветка не нужна.
            if (!(this.level() instanceof ServerLevel serverLevel)) {
                continue;
            }
            Entity flagged = serverLevel.getEntity(entry.getKey());
            if (flagged instanceof LivingEntity living && living.isAlive()
                    && this.isReachableAgain(living)) {
                GuardianTrace.event(this, "цель снова досягаема — метка снята: "
                        + living.getType().getDescription().getString());
                iterator.remove();
            }
        }
    }

    /**
     * Стал ли помеченный недостижимым монстр снова доступен для атаки.
     *
     * <p>Два независимых признака: он снова виден, либо подошёл вплотную —
     * в упор он опасен независимо от обзора, и страж обязан реагировать.
     */
    private boolean isReachableAgain(LivingEntity flagged) {
        if (this.getSensing().hasLineOfSight(flagged)) {
            return true;
        }
        return this.distanceTo(flagged) <= GuardianTuning.MELEE_ENTER_DISTANCE;
    }

    /**
     * Запомнить монстра как недостижимого на
     * {@link GuardianTuning#UNREACHABLE_TARGET_COOLDOWN_TICKS} тиков.
     *
     * <p>Память чистится здесь же: истёкшие записи удаляются, так что карта
     * не растёт при долгой жизни стража.
     */
    private void markTargetUnreachable(LivingEntity target) {
        int now = this.tickCount;
        this.unreachableTargets.entrySet().removeIf(entry -> entry.getValue() <= now);

        if (this.unreachableTargets.size() >= GuardianTuning.UNREACHABLE_TARGETS_MAX
                && !this.unreachableTargets.containsKey(target.getUUID())) {
            // Карта переполнена: освобождаем место под новую запись, удаляя
            // запись с самым ранним сроком истечения.
            this.unreachableTargets.entrySet().stream()
                    .min(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .ifPresent(this.unreachableTargets::remove);
        }

        this.unreachableTargets.put(target.getUUID(),
                now + GuardianTuning.UNREACHABLE_TARGET_COOLDOWN_TICKS);
    }

    /** Считается ли монстр недостижимым прямо сейчас (для выбора цели). */
    public boolean isTargetUnreachable(LivingEntity candidate) {
        if (this.unreachableTargets.isEmpty()) {
            return false;
        }
        Integer until = this.unreachableTargets.get(candidate.getUUID());
        return until != null && until > this.tickCount;
    }

    /** Сколько монстров сейчас в памяти недостижимых (для диагностики). */
    public int getUnreachableTargetCount() {
        return this.unreachableTargets.size();
    }

    /**
     * Запомнить того, кто ударил стража.
     *
     * <p>Цель из удара живёт дольше обычной: если игрок убежал и обзор
     * пропал, страж всё равно должен снова взять его в цель, когда увидит,
     * а не забыть навсегда.
     */
    public void noteProvoker(@Nullable LivingEntity attacker) {
        if (attacker == null || attacker == this || !attacker.isAlive()
                || attacker instanceof BaseGuardianEntity) {
            return;
        }
        this.provokedBy = attacker;
        this.provokedUntil = this.tickCount + GuardianTuning.PROVOKED_TARGET_TICKS;
    }

    /** Тот, кто ударил стража и ещё не забыт, иначе {@code null}. */
    @Nullable
    public LivingEntity getProvokedBy() {
        if (this.provokedBy == null) {
            return null;
        }
        if (!this.provokedBy.isAlive() || this.tickCount > this.provokedUntil) {
            this.provokedBy = null;
            return null;
        }
        return this.provokedBy;
    }

    /**
     * Смена цели — новый бой, значит и обход препятствия начинается заново.
     *
     * <p>Без сброса страж мог бы унаследовать «упор» от прошлой цели и сразу
     * пойти по подобранному ранее углу, хотя перед ним уже другое окружение.
     */

    private void updateChargingFlag() {
        ItemStack weapon = this.getMainHandItem();
        // Поза CROSSBOW_CHARGE — пока арбалет поднимается (заряд ещё идёт).
        // Как только заряд полный, поза меняется на CROSSBOW_HOLD: это видимый
        // «взвод» — страж держит арбалет готовым и наведённым, но ещё не стреляет.
        boolean raising = this.crossbowChargeTime > 0
                && this.crossbowChargeTime < GuardianTuning.CROSSBOW_CHARGE_TICKS
                && weapon.is(Items.CROSSBOW);
        if (this.entityData.get(DATA_CHARGING) != raising) {
            this.entityData.set(DATA_CHARGING, raising);
        }

        float chargeProgress = weapon.is(Items.CROSSBOW)
                ? Mth.clamp((float) this.crossbowChargeTime / GuardianTuning.CROSSBOW_CHARGE_TICKS, 0.0F, 1.0F)
                : 0.0F;
        if (this.entityData.get(DATA_CROSSBOW_CHARGE_PROGRESS) != chargeProgress) {
            this.entityData.set(DATA_CROSSBOW_CHARGE_PROGRESS, chargeProgress);
        }

        // Тег «Charged» на самом арбалете означает «заряжен» — он должен стоять
        // и во время взвода, когда заряд уже полный, а выстрела ещё нет.
        this.updateCrossbowNBT(this.crossbowChargeTime >= GuardianTuning.CROSSBOW_CHARGE_TICKS);
    }

    /**
     * Берёт оружие TACZ из инвентаря NPC в главную руку.
     *
     * <p>Так игроку достаточно положить оружие в инвентарь стража: тот сам
     * сменит арбалет на него. Арбалет при этом уходит в тот же слот, чтобы не
     * пропал и вернулся в руку, если оружие заберут.
     */
    private boolean equipGunFromInventory(ItemStack current) {
        if (!NpcGuns.isLoaded()) {
            return false;
        }
        for (int slot = 0; slot < this.getInventory().getSlots(); slot++) {
            ItemStack stored = this.getInventory().getStackInSlot(slot);
            if (!NpcGuns.isGun(stored)) {
                continue;
            }
            this.getInventory().setStackInSlot(slot, current);
            this.setItemSlot(EquipmentSlot.MAINHAND, stored);
            GuardianTrace.event(this, "оружие: TACZ из инвентаря, слот " + slot);
            return true;
        }
        return false;
    }

    /**
     * Убирает оружие TACZ из руки на время еды.
     *
     * <p>Хлеб кладётся в руку поверх стека, а NPC, в отличие от игрока, старое
     * оружие не сохраняет — оно просто исчезало, и после еды в руке оказывался
     * новый арбалет. Поэтому оружие переезжает в инвентарь и возвращается
     * оттуда через {@link #equipGunFromInventory(ItemStack)}.
     */
    public boolean canStowGunForEating() {
        ItemStack held = this.getMainHandItem();
        if (!NpcGuns.isGun(held)) {
            return true;
        }
        // Симулируем вставку по всем слотам: оружие может поместиться не
        // в первый слот, а в любой свободный или совместимый слот инвентаря.
        ItemStack remaining = held.copy();
        for (int slot = 0; slot < this.getInventory().getSlots() && !remaining.isEmpty(); slot++) {
            remaining = this.getInventory().insertItem(slot, remaining, true);
        }
        return remaining.isEmpty();
    }

    public boolean stowGunForEating() {
        ItemStack held = this.getMainHandItem();
        if (!NpcGuns.isGun(held)) {
            return true;
        }

        // Повторяем ту же проверку перед реальной вставкой, чтобы не потерять
        // оружие, если инвентарь изменился после canUse().
        if (!this.canStowGunForEating()) {
            GuardianTrace.event(this, "оружие: не удалось убрать для еды");
            return false;
        }

        ItemStack remaining = held;
        for (int slot = 0; slot < this.getInventory().getSlots() && !remaining.isEmpty(); slot++) {
            remaining = this.getInventory().insertItem(slot, remaining, false);
        }
        GuardianTrace.event(this, "оружие: убрано на время еды");
        return remaining.isEmpty();
    }

    /**
     * Поза «оружие поднято» — визуальное состояние, не боевое.
     *
     * <p>Страж поднимает оружие к плечу, когда цель видна и попадает в окно
     * стрельбы, и опускает, когда уходит в ближний бой, теряет цель или цель
     * вышла из окна. Для оружия TACZ тот же флаг дублируется в
     * {@code IGunOperator.aim}, чтобы мод считал стража прицелившимся.
     */
    private void updateWeaponRaised() {
        ItemStack weapon = this.getMainHandItem();
        boolean gun = NpcGuns.isGun(weapon);
        boolean crossbow = weapon.is(Items.CROSSBOW);
        LivingEntity target = this.getTarget();
        boolean combat = this.isCombatGoalActive();
        boolean melee = this.isMeleeActive();
        boolean reloadActive = gun && NpcGuns.isReloading(this);
        boolean needsReload = false;
        boolean needsReloadChecked = false;
        // Расстояние и обзор нужны только в боевом режиме: вне его правило
        // отвечает раньше и лишних проверок мира не делает.
        boolean armed = gun || crossbow;
        boolean active = armed && combat && (!melee || this.isPanicking())
                && target != null && target.isAlive();
        double distance = active ? this.distanceTo(target) : 0.0D;
        boolean visible = active && this.getSensing().hasLineOfSight(target);
        GuardianAimRules.Window window = GuardianAimRules.window(gun, crossbow, combat, melee,
                this.isPanicking(), target != null, target != null && target.isAlive(),
                distance, visible, this.isRetreating(), this.isStandoffReached());
        boolean raised = window.raised();
        double max = window.maxRange();
        double min = window.minRange();
        String lowerReason = window.reason().wire();
        if (window.reason() == GuardianAimRules.Reason.RETREAT_TO_SAFE_DISTANCE) {
            // Первый рубеж ещё не занят, а враг подошёл ближе безопасной
            // дистанции: сначала отход, оружие поднимем после него.
            this.combatPoseGraceTicks = 0;
        }
        if (window.inWindow()) {
            if (gun) {
                boolean hasAmmo = NpcGuns.hasAmmoToAim(this);
                // Стадию выбирает чистое правило, а счётчики и команды TaCZ
                // остаются здесь: сущность — единственный владелец gunDrawWait,
                // gunDrawAnimTicks и задержек перезарядки.
                GuardianAimRules.StageDecision decision = GuardianAimRules.stage(hasAmmo,
                        NpcGuns.isDrawn(this), NpcGuns.isDrawing(this), reloadActive, raised,
                        this.gunDrawWait, this.gunDrawAnimTicks);
                switch (decision.stage()) {
                    case NO_AMMO -> {
                        // Ни в магазине, ни в патроннике, ни в инвентаре нет патронов:
                        // поднимать ствол и целиться нечем, поэтому стойка не занимается.
                        this.gunDrawWait = 0;
                        this.gunDrawAnimTicks = 0;
                        this.combatPoseGraceTicks = 0;
                    }
                    case DRAW -> {
                        // Оружие показываем раньше прицела: draw() в TACZ снимает aim
                        // и роняет руки, поэтому на первый выстрел его оставлять нельзя.
                        this.gunDrawWait++;
                        this.gunDrawAnimTicks = 0;
                        if (this.gunDrawCooldown <= 0) {
                            NpcGuns.prepareDraw(this);
                            this.gunDrawCooldown = 5;
                        }
                    }
                    case DRAW_RUNNING -> {
                        // Пока TACZ проигрывает анимацию показа оружия, ствол уходит
                        // вниз и возвращается: если поднять прицел в этот момент,
                        // страж «поднимает и роняет» руки перед первым выстрелом.
                        // Ждём окончания показа, но не дольше 20 тиков — зависший
                        // счётчик TACZ не должен навсегда запретить прицел.
                        this.gunDrawAnimTicks++;
                        this.gunDrawWait = 0;
                    }
                    case STEADY -> {
                        this.gunDrawWait = 0;
                        this.gunDrawAnimTicks = 0;
                    }
                }
                raised = decision.raised();
                if (decision.trace() != null) {
                    lowerReason = decision.trace().wire();
                }
                // Перезарядка не снимает стойку: игрок с зажатой ПКМ тоже
                // продолжает целиться, пока меняет магазин. Флаг отвечает
                // только за позу, а выстрел запрещён отдельно — через gunAimTicks.
                // Если магазин и патронник пусты, сначала перезаряжаемся,
                // но только когда в инвентаре есть подходящие патроны.
                if (!reloadActive && raised) {
                    needsReload = NpcGuns.needsReloadBeforeAiming(this);
                    needsReloadChecked = true;
                    if (needsReload) {
                        lowerReason = GuardianAimRules.Reason.NEEDS_RELOAD.wire();
                        if (this.gunReloadCooldown <= 0) {
                            if (NpcGuns.prepareForReload(this)) {
                                NpcGuns.reload(this);
                                this.gunReloadCooldown = 40;
                            } else {
                                // Первый запрос только инициализирует оружие через draw().
                                this.gunReloadCooldown = 2;
                            }
                        }
                    }
                }
            }
            if (gun && !raised && this.tickCount % 20 == 0) {
                GuardianTrace.event(this, "gun: не поднято dist=" + (Math.round(distance * 10) / 10.0D)
                        + " окно=" + min + ".." + max + " видно=" + visible
                        + " причина=" + lowerReason
                        + (visible ? "" : " мешает=" + describeLineBlocker(target)));
            }
        } else if (target != null && target.isAlive() && this.tickCount % 20 == 0) {
            // Сюда попадаем, когда стрелять нечем или сейчас не время: показываем,
            // что реально в руке, — иначе «gun:» молчит и причину не видно.
            GuardianTrace.event(this, "рука=" + weapon.getItem() + " gun=" + gun
                    + " арбалет=" + crossbow + " бой=" + combat + " меч=" + melee
                    + " паника=" + this.isPanicking());
        }
        // Таймер относится только к визуальному выходу из боевой позы.
        // Обновляем его по фактической готовности оружия, а не по синхронизированному
        // isWeaponRaised(): последний включает сам grace и иначе мог бы бесконечно
        // продлевать задержку, пока боевой goal активен.
        this.combatPoseGraceTicks = GuardianAimRules.nextCombatPoseGraceTicks(
                this.combatPoseGraceTicks, gun || crossbow, raised,
                GuardianTuning.COMBAT_POSE_EXIT_DELAY_TICKS);

        // Grace сохраняет только позу и TaCZ aim. Реальная готовность raised по-прежнему
        // управляет gunAimTicks и стрельбой, поэтому это не задерживает выбор цели.
        boolean poseRaised = raised || this.combatPoseGraceTicks > 0;
        this.setWeaponRaised(poseRaised);
        if (gun && raised != this.gunTraceRaised) {
            this.gunTraceRaised = raised;
            this.gunTraceUntilTick = this.tickCount + 20;
        }
        this.gunAimTicks = GuardianAimRules.nextAimTicks(this.gunAimTicks, gun, raised,
                NpcGuns.isReloading(this), needsReload, GuardianTuning.GUN_AIM_SETTLE_TICKS);
        if (gun) {
            boolean reloading = NpcGuns.isReloading(this);
            boolean bolting = NpcGuns.isBolting(this);
            boolean drawing = NpcGuns.isDrawing(this);
            boolean taczAiming = NpcGuns.isAiming(this);
            // TACZ сам сбрасывает aim при перезарядке/досылании, в том числе
            // при forceAimExitOnReload. Одного локального gunAiming недостаточно:
            // после такого сброса он может считать, что команда aim(true) уже отправлена.
            // Сверяем фактическое состояние TACZ и восстанавливаем прицел после
            // завершения операции, не заспамливая API во время самой операции.
            boolean needsAimSync = GuardianAimRules.needsAimSync(this.gunAiming, poseRaised,
                    reloading, bolting, drawing, taczAiming);
            if (needsAimSync) {
                this.gunAiming = poseRaised;
                NpcGuns.setAiming(this, poseRaised);
                LivingEntity traceTarget = this.getTarget();
                GuardianTrace.event(this, (poseRaised ? "gun: поднят" : "gun: опущен")
                        + " тик=" + this.tickCount
                        + " dist=" + (traceTarget == null ? -1.0D
                                : Math.round(this.distanceTo(traceTarget) * 10) / 10.0D)
                        + " видно=" + (traceTarget != null && this.getSensing().hasLineOfSight(traceTarget))
                        + " бой=" + this.isCombatGoalActive() + " меч=" + this.isMeleeActive()
                        + " причина=" + (raised ? "ready" : lowerReason)
                        + " reloadActive=" + reloadActive
                        + " needsReload=" + (needsReloadChecked ? String.valueOf(needsReload) : "not_checked")
                        + " gunReloadCooldown=" + this.gunReloadCooldown
                        + (gun ? " ammo={" + NpcGuns.describe(this) + "}" : "")
                        + " перезарядка=" + reloading + " досылание=" + bolting
                        + " TACZ_aim_до=" + taczAiming
                        + " aim=" + this.gunAimTicks);
            }
            // Потиковая трасса: только в окне 20 тиков после смены позы
            // или выстрела. Нужна, чтобы поймать момент, когда руки падают
            // между подъёмом и выстрелом, — раз в 20 тиков этот переход
            // в лог не попадает.
            if (this.tickCount <= this.gunTraceUntilTick) {
                GuardianTrace.event(this, "gun: тик " + this.tickCount
                        + " raised=" + raised
                        + " aim=" + this.gunAimTicks + "/" + GuardianTuning.GUN_AIM_SETTLE_TICKS
                        + " taczAim=" + taczAiming
                        + " drawn=" + NpcGuns.isDrawn(this)
                        + " drawing=" + drawing
                        + " reloading=" + reloading
                        + " bolting=" + bolting
                        + " shotDelay=" + this.gunShotDelay
                        + " drawCooldown=" + this.gunDrawCooldown
                        + " result=" + NpcGuns.lastResult(this));
            }
        }
        // Временная диагностика: серверный снимок для сопоставления с клиентским
        // прогрессом — raised, gunAimTicks и номер текущей цели.
        if (gun && this.tickCount % 20 == 0) {
            GuardianTrace.event(this, "gun: снимок raised=" + raised
                    + " aim=" + this.gunAimTicks + "/" + GuardianTuning.GUN_AIM_SETTLE_TICKS
                    + " цель=" + (this.getTarget() == null ? "-" : this.getTarget().getId()));
        }
    }

    // ==================== Стрельба ====================

    /**
     * Какой блок закрывает линию огня до цели.
     *
     * <p>Нужен трассировке: «видно=false» без причины не отличить от ошибки
     * в самой проверке обзора. «нет преграды» — обзор режет не блок.
     */
    private String describeLineBlocker(LivingEntity target) {
        ClipContext context = new ClipContext(
                this.getEyePosition(), target.getEyePosition(),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this);
        BlockHitResult hit = this.level().clip(context);
        if (hit.getType() == HitResult.Type.MISS) {
            return "нет преграды";
        }
        BlockPos pos = hit.getBlockPos();
        return this.level().getBlockState(pos).getBlock() + " @" + pos.toShortString();
    }

    /**
     * Стрельба из оружия TACZ: решение принимает мод, мы держим ритм.
     *
     * <p>Стреляем только из прицела — без цели в окне и без прямой видимости
     * патроны не тратятся. Что случилось (пустой магазин, нужно досылание,
     * оружие ещё не достали) мод сообщает результатом выстрела, поэтому своих
     * догадок о состоянии оружия здесь нет.
     */
    private void updateGunCombat(LivingEntity target) {
        if (this.gunShotDelay > 0) {
            this.gunShotDelay--;
        }
        if (this.gunReloadCooldown > 0) {
            this.gunReloadCooldown--;
        }
        if (this.gunDrawCooldown > 0) {
            this.gunDrawCooldown--;
        }
        if (!this.isWeaponRaised() || this.gunShotDelay > 0) {
            return;
        }
        // Сначала прицел, потом выстрел: TACZ доводит оружие к глазу не мгновенно.
        if (this.gunAimTicks < GuardianTuning.GUN_AIM_SETTLE_TICKS) {
            if (this.tickCount % 20 == 0) {
                GuardianTrace.event(this, "gun: прицел " + this.gunAimTicks
                        + "/" + GuardianTuning.GUN_AIM_SETTLE_TICKS);
            }
            return;
        }

        // Союзник на линии огня: в него стрелять нельзя. Поза оружия, заряд и
        // прицел не сбрасываются — как только союзник уйдёт, выстрел пройдёт
        // сразу, полным залпом, а не после повторного прицеливания.
        if (this.isShotLaneBlockedByAlly(target)) {
            if (this.tickCount % 20 == 0) {
                GuardianTrace.event(this, "gun: союзник на линии огня — не стреляю");
            }
            return;
        }

        NpcGuns.FireOutcome outcome = NpcGuns.fire(this, target);
        if (this.tickCount % 20 == 0) {
            GuardianTrace.event(this, "gun: result=" + NpcGuns.lastResult(this)
                    + " outcome=" + outcome
                    + " | " + NpcGuns.describe(this)
                    + " | " + NpcGuns.describeOperatorState(this));
        }
        switch (outcome) {
            case FIRED -> {
                this.gunShotDelay = 2;
                // Выстрел тоже открывает окно: TaCZ играет свою анимацию
                // отдачи, и его нужно видеть рядом с нашими углами рук.
                this.gunTraceUntilTick = this.tickCount + 20;
            }
            case NEEDS_RELOAD -> {
                this.gunShotDelay = 10;
                if (this.gunReloadCooldown <= 0) {
                    NpcGuns.reload(this);
                    this.gunReloadCooldown = 40;
                }
            }
            default -> {
                this.gunShotDelay = 5;
                if (this.tickCount % 20 == 0) {
                    GuardianTrace.event(this, "gun: " + outcome);
                }
            }
        }
    }

    /**
     * Заряд и выстрел. Вынесено из гола в сущность, чтобы паника и обычный бой
     * использовали одну и ту же логику и не зависели от того, какой гол активен.
     */
    private void updateRangedCombat() {
        if (!GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.RANGED)) {
            this.resetChargeTime();
            return;
        }
        // Стреляет только дальний бой и паника. В ближнем бою арбалет убран,
        // поэтому проверка по оружию ниже и так отсечёт лишнее — но явный
        // выход дешевле и не даёт копить заряд «в мечевом» бою.
        if (!this.isCombatGoalActive() || (this.isMeleeActive() && !this.isPanicking())) {
            this.resetChargeTime();
            return;
        }

        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            this.resetChargeTime();
            return;
        }

        if (NpcGuns.isGun(this.getMainHandItem())) {
            this.updateGunCombat(target);
            return;
        }

        if (!this.getMainHandItem().is(Items.CROSSBOW)) {
            this.resetChargeTime();
            return;
        }

        double distance = this.distanceTo(target);
        if (distance > GuardianTuning.FIRE_MAX_DISTANCE || distance < GuardianTuning.FIRE_MIN_DISTANCE) {
            // Слишком далеко (не долетает) или слишком близко (бессмысленно) — не стреляем.
            this.decrementChargeTime();
            this.shotDelay = 0;
            return;
        }

        // Союзник на линии огня: заряд сохраняется, стреляем сразу как уйдёт.
        if (this.isShotLaneBlockedByAlly(target)) {
            this.shotDelay = 0;
            return;
        }

        if (this.getSensing().hasLineOfSight(target)) {
            this.incrementChargeTime();
            if (this.getCrossbowChargeTime() >= GuardianTuning.CROSSBOW_CHARGE_TICKS) {
                // Стреляем, только когда корпус доворачивается на цель: иначе
                // выстрел уходит боком, а если разворот невозможен — вообще
                // в произвольную сторону. Пока не наведён, ждём: заряд копится,
                // и выстрел пройдёт сразу, как только тело встанет на цель.
                if (this.isBodyAlignedWithTarget(target)) {
                    // «Взвод»: держим оружие на цели ещё PRE_SHOT_DELAY_TICKS,
                    // и только потом стреляем. Заряд при этом не сбрасывается,
                    // поэтому арбалет всё это время остаётся в позе готовности.
                    this.shotDelay++;
                    if (this.shotDelay >= GuardianTuning.PRE_SHOT_DELAY_TICKS) {
                        this.performRangedAttack(target, 1.0F);
                        this.resetChargeTime();
                        this.shotDelay = 0;
                    }
                }
            }
        } else {
            this.decrementChargeTime();
            this.shotDelay = 0;
        }
    }

    public void performRangedAttack(LivingEntity target, float pullProgress) {
        // Мёртвый страж не стреляет. Сущность ещё 20 тиков доигрывает анимацию
        // смерти, и вызов может прийти откуда угодно — проверяем здесь, у самого
        // выстрела, а не только в тике.
        if (!this.isAlive()) {
            return;
        }

        ItemStack weapon = this.getMainHandItem();
        if (!weapon.is(Items.CROSSBOW)) return;

        this.diagnostics.countShot();
        GuardianTrace.event(this, "выстрел");

        // Ванильная стрела. Отдельный подкласс не нужен: «отскок» при отменённом
        // уроне — штатная ванильная механика (else-ветка AbstractArrow.onHitEntity),
        // одинаковая и для скелетов. Подавлять её было бессмысленно — отскок
        // пролетает меньше двух блоков, и на исходную проблему «стрела попала
        // в союзников» он не влияет вообще. Настоящая причина — промахи,
        // поэтому ниже добавлено упреждение по скорости цели.
        Arrow arrow = new Arrow(this.level(), this);

        Vec3 eyePos = this.getEyePosition();
        Vec3 look = this.getLookAngle();
        Vec3 targetDelta = target.getDeltaMovement();

        // Стрела появляется не из головы, а чуть впереди — из руки с арбалетом,
        // упреждение и сброс от гравитации считает чистое правило.
        GuardianShotRules.Solution shot = GuardianShotRules.solve(
                new GuardianShotRules.Vector(eyePos.x, eyePos.y, eyePos.z),
                new GuardianShotRules.Vector(target.getX(), target.getY(), target.getZ()),
                target.getEyeY(),
                new GuardianShotRules.Vector(targetDelta.x, targetDelta.y, targetDelta.z),
                new GuardianShotRules.Vector(look.x, 0.0D, look.z),
                GuardianTuning.ARROW_SPEED, GuardianTuning.ARROW_LEAD_FACTOR,
                GuardianTuning.ARROW_GRAVITY, GuardianTuning.ARROW_SPAWN_OFFSET,
                GuardianTuning.ARROW_SPAWN_FORWARD, GuardianTuning.ARROW_SPAWN_DOWN);
        Vec3 aim = new Vec3(shot.aim().x(), shot.aim().y(), shot.aim().z());
        Vec3 spawn = new Vec3(shot.spawn().x(), shot.spawn().y(), shot.spawn().z());

        arrow.setPos(spawn.x, spawn.y, spawn.z);
        arrow.setDeltaMovement(aim.scale(GuardianTuning.ARROW_SPEED));

        // Урон стрелы в 1.20.1 равен ceil(длина вектора скорости × baseDamage),
        // поэтому множитель подбирается под нужный урон.
        arrow.setBaseDamage(GuardianTuning.ARROW_DAMAGE_MULTIPLIER);

        // Без этого клиент получает позицию стрелы раз в 10-20 тиков — визуально
        // стрела «телепортируется» и выглядит лагающей.
        arrow.hasImpulse = true;

        this.level().addFreshEntity(arrow);
        this.playSound(SoundEvents.CROSSBOW_SHOOT, 1.0F,
                1.0F / (this.getRandom().nextFloat() * 0.4F + 0.8F));

        this.entityData.set(DATA_CHARGING, false);
        this.updateCrossbowNBT(false);
    }

    private void updateCrossbowNBT(boolean charging) {
        ItemStack weapon = this.getMainHandItem();
        if (weapon.isEmpty()) return;

        CompoundTag tag = weapon.getTag();
        if (tag == null) {
            tag = new CompoundTag();
        }

        if (tag.getBoolean("Charged") != charging) {
            tag.putBoolean("Charged", charging);
            weapon.setTag(tag);
        }
    }

    // ==================== Заряд (доступ для голов) ====================

    public void incrementChargeTime() {
        this.crossbowChargeTime++;
    }

    public void resetChargeTime() {
        this.crossbowChargeTime = 0;
        this.shotDelay = 0;
    }

    /** Сколько тиков осталось до выстрела («взвод») — для диагностики. */
    public int getShotDelay() {
        return this.shotDelay;
    }

    public void decrementChargeTime() {
        this.crossbowChargeTime = Math.max(0, this.crossbowChargeTime - 1);
    }

    public boolean isCharging() {
        return this.entityData.get(DATA_CHARGING);
    }

    public float getCrossbowChargeProgress() {
        return this.entityData.get(DATA_CROSSBOW_CHARGE_PROGRESS);
    }

    public int getCrossbowChargeTime() {
        return this.crossbowChargeTime;
    }

    // ==================== Статистика стрельбы ====================

    /** Регистрация попадания стрелы (вызывается из обработчика урона). */
    public void onArrowHit(float amount) {
        this.diagnostics.countArrowHit(this, amount);
    }

    // ==================== Зов о помощи ====================

    public boolean canScreamForHelp() {
        return this.helpScreamCooldown <= 0;
    }

    public void startScreamCooldown() {
        this.helpScreamCooldown = GuardianTuning.HELP_SCREAM_COOLDOWN;
    }

    /**
     * Зов о помощи. Союзники в радиусе получают точку сбора и цель,
     * после чего реально приходят к зовущему (а не просто «берут цель на себя»).
     */
    /**
     * Сколько тиков цель остаётся без прямой видимости.
     *
     * <p>Для диагностики: при приближении к
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS} видно, что страж вот-вот
     * откажется от недостижимой цели.
     */
    public int getNoLineOfSightTicks() {
        return this.noLineOfSightTicks;
    }

    public void callForHelp(LivingEntity attacker) {
        if (this.level().isClientSide) return;
        if (!GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.RALLY)) return;
        if (!this.canScreamForHelp()) return;
        // Зов имеет смысл, только если угроза реальна — то есть видна.
        // Иначе страж, застрявший на цели под землёй, зовёт бесконечно.
        if (attacker != null && !this.getSensing().hasLineOfSight(attacker)) return;

        int responders = 0;
        for (BaseGuardianEntity ally : this.getAlliesInRadius(GuardianTuning.ALLY_SEARCH_RADIUS)) {
            if (ally == this) continue;
            if (this.distanceTo(ally) > GuardianTuning.RALLY_RADIUS) continue;

            ally.rallyTo(this.blockPosition(), attacker);
            ally.syncEquipmentToState();
            responders++;
        }

        if (responders > 0) {
            this.level().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("§c[Страж] §fПомогите мне!"), false);
        }

        this.playSound(SoundEvents.VILLAGER_NO, 1.0F, 1.0F);
        this.startScreamCooldown();
    }

    /**
     * Союзник принял призыв: идёт к точке сбора и атакует указанную цель.
     */
    public void rallyTo(BlockPos point, LivingEntity attacker) {
        this.rallyPoint = point;
        this.rallyTarget = attacker;
        this.rallyTimer = GuardianTuning.RALLY_DURATION;

        if (attacker != null && attacker.isAlive()) {
            this.setTarget(attacker);
        }
    }

    public boolean hasRallyPoint() {
        return this.rallyPoint != null && this.rallyTimer > 0;
    }

    @Nullable
    public BlockPos getRallyPoint() {
        return this.rallyPoint;
    }

    public void clearRally() {
        this.rallyPoint = null;
        this.rallyTarget = null;
        this.rallyTimer = 0;
    }

    /**
     * Союзники рядом. Поиск выполняется не каждый тик, а раз в ALLY_SEARCH_INTERVAL,
     * результат кэшируется и фильтруется по реальной дистанции на момент вызова.
     */
    public List<BaseGuardianEntity> getAlliesInRadius(double radius) {
        if (this.level().isClientSide) {
            return List.of();
        }

        double r2 = radius * radius;
        List<BaseGuardianEntity> result = new ArrayList<>();
        // Список стражей берётся из общего кэша мода: один перебор сущностей
        // на весь мир, а не отдельный перебор на каждого стража.
        for (BaseGuardianEntity ally : ModEntityEvents.getGuardians(this.level())) {
            if (ally == this || !ally.isAlive()) continue;
            if (this.distanceToSqr(ally) > r2) continue;
            result.add(ally);
        }
        return result;
    }

    // ==================== Перемещение и застревание ====================

    /**
     * Шаг относительно курса тела.
     *
     * <p>Тело при этом развёрнуто на врага, поэтому шаг назад (-1, 0) — это
     * отход лицом к врагу. Движение считает ванильная физика: трение, гравитация
     * и отбрасывание работают как положено (своя перезапись скорости их гасила).
     *
     * @param forwards      1 — вперёд, -1 — назад
     * @param right         1 — вправо, -1 — влево
     * @param blocksPerTick скорость в блоках за тик
     */
    public void strafeWithSpeed(float forwards, float right, double blocksPerTick) {
        this.guardianMoveControl.setKeepYaw(true);
        this.bodyFacesTarget = true;
        this.guardianMoveControl.strafeWithSpeed(forwards, right,
                this.combatMoveSpeed(blocksPerTick));
    }

    /**
     * Уйти с линии огня: выбрать сторону, где есть место и чистый коридор.
     *
     * <p>Прямой шаг упирался в забор: направление и скорость задавались, не
     * спрашивая, свободна ли клетка и нет ли препятствия по пути. Точка
     * принимается, только если в ней помещается тело и весь коридор до неё
     * свободен.
     *
     * <p>Кандидатов два (вбок влево и вправо на
     * {@link GuardianTuning#ALLY_LANE_STEP_BLOCKS}), порядок задаёт
     * {@link #chooseLaneSide}: сначала сторона, из которой линия огня уже
     * свободна.
     *
     * @param target цель
     * @return сторона, по которой можно идти, или {@link GuardianLaneRules.Side#NONE}
     */
    public GuardianLaneRules.Side startLaneStep(LivingEntity target) {
        GuardianLaneRules.Side preferred = chooseLaneSide(target);
        if (preferred == GuardianLaneRules.Side.NONE) {
            return GuardianLaneRules.Side.NONE;
        }
        GuardianLaneRules.Side other = preferred == GuardianLaneRules.Side.LEFT
                ? GuardianLaneRules.Side.RIGHT : GuardianLaneRules.Side.LEFT;
        for (GuardianLaneRules.Side side : new GuardianLaneRules.Side[]{preferred, other}) {
            GuardianLaneRules.Point aside = GuardianLaneRules.sideways(
                    this.getX(), this.getZ(), target.getX(), target.getZ(),
                    side == GuardianLaneRules.Side.RIGHT ? 1.0D : -1.0D);
            if (this.canStepTo(aside.x(), aside.z())) {
                return side;
            }
        }
        return GuardianLaneRules.Side.NONE;
    }

    /**
     * Шаг с линии огня в выбранную сторону.
     *
     * @param target        цель, от линии на которую уходим
     * @param side          сторона шага
     * @param blocksPerTick скорость в блоках за тик, без поправки на прицел
     */
    public void stepAsideOfTarget(LivingEntity target, GuardianLaneRules.Side side,
                                  double blocksPerTick) {
        this.guardianMoveControl.setKeepYaw(true);
        this.bodyFacesTarget = true;
        GuardianLaneRules.Point aside = GuardianLaneRules.sideways(
                this.getX(), this.getZ(), target.getX(), target.getZ(),
                side == GuardianLaneRules.Side.RIGHT ? 1.0D : -1.0D);
        this.stepAsideWorld(aside.x() - this.getX(), aside.z() - this.getZ(),
                blocksPerTick);
    }

    /**
     * Помещается ли тело в точке и свободен ли весь коридор до неё.
     *
     * <p>Без этого шаг уходил в забор: проверялась одна точка, а препятствие
     * по дороге — никак.
     */
    private boolean canStepTo(double x, double z) {
        double dx = x - this.getX();
        double dz = z - this.getZ();
        for (double t = 0.35D; t <= 1.0001D; t += 0.325D) {
            AABB at = this.getBoundingBox().move(dx * t, 0.0D, dz * t);
            if (!this.level().noCollision(this, at)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Текущая операция MoveControl — только для диагностики.
     *
     * <p>Показывает, что реально делает ваниль в этот тик: {@code STRAFE} (наш
     * шаг), {@code MOVE_TO} (маршрут), {@code JUMPING} (прыжок),
     * {@code WAIT} (стоит). По {@code JUMPING} видно, прыгает ли страж в углу.
     */
    public String getMoveControlOperation() {
        return this.guardianMoveControl.getOperationName();
    }

    /**
     * Операция, которую заказал гол в этом тике (до ванильного тика).
     *
     * <p>Это правильный ответ на вопрос «что страж хотел делать». Прежний
     * {@link #getMoveControlOperation()} читал операцию ПОСЛЕ тика, а ванильный
     * {@code MoveControl} сбрасывает её в {@code WAIT} прямо внутри своего
     * тика — поэтому в логах почти всегда был {@code WAIT}, и вывод
     * «гол ничего не заказывал» был ошибочным.
     */
    public String getMoveControlOperationBeforeTick() {
        return this.guardianMoveControl.getOperationBeforeTickName();
    }

    /** Операция, оставшаяся после ванильного тика (для сравнения с заказом). */
    public String getMoveControlOperationAfterTick() {
        return this.guardianMoveControl.getOperationAfterTickName();
    }

    /** Задан ли наш шаг (strafe) прямо сейчас — для диагностики. */
    public boolean isStrafeStepActive() {
        return this.guardianMoveControl.isOurStepActive();
    }

    /**
     * Держится ли тело развёрнутым к цели прямо сейчас — для замера M3.
     *
     * <p>Если {@code true} во время движения по маршруту, значит курс тела
     * перезаписывается на цель после {@code MoveControl}, и шаг считается не
     * по узлам пути, а «в сторону врага». Это и есть проверяемая гипотеза C1.
     */
    public boolean isBodyFacesTarget() {
        return this.bodyFacesTarget;
    }

    /**
     * Держит ли страж сейчас стойку оружия: целится из TaCZ или перезаряжается.
     *
     * <p>Берётся фактическое состояние мода (после синхронизации), а не наша
     * поза: при перезарядке TaCZ опускает прицел, но замедление обязано
     * остаться. Ближний бой и арбалет без TaCZ сюда не входят.
     */
    public boolean isAimMoveSlowed() {
        if (this.isMeleeActive()) {
            return false;
        }
        return NpcGuns.isAiming(this) || NpcGuns.isReloading(this);
    }

    /** Запрошенная скорость шага с поправкой на стойку оружия. */
    private double combatMoveSpeed(double blocksPerTick) {
        // Отход — отдельный коэффициент: с общим 0.30 страж пятился на 0.075
        // блока за тик и не отрывался ни от кого, кто идёт быстрее 0.075.
        return GuardianMoveRules.combatSpeed(blocksPerTick,
                this.isAimMoveSlowed(), this.isRetreating());
    }

    /**
     * Идти к точке по маршруту.
     *
     * <p>Тело ведёт маршрут (ванильная навигация обходит стены, ищет выход из
     * ямы и умеет подъёмы), на цель смотрит только голова.
     *
     * @param blocksPerTick скорость в блоках за тик
     */
    public void followPath(double x, double y, double z, double blocksPerTick) {
        this.guardianMoveControl.clearStrafe();
        this.guardianMoveControl.setKeepYaw(false);
        this.bodyFacesTarget = false;
        double modifier = GuardianMoveRules.navModifier(this.combatMoveSpeed(blocksPerTick),
                this.getAttributeValue(Attributes.MOVEMENT_SPEED));
        this.navigateTo(x, y, z, modifier);
    }

    /** Стоять на месте: обнулить вход движения и сбросить маршрут. */
    public void standStill() {
        this.guardianMoveControl.clearStrafe();
        this.guardianMoveControl.setKeepYaw(true);
        this.bodyFacesTarget = true;
        this.resetNavigationTarget();
    }

    /**
     * Сбросить наш шаг (strafe), не трогая маршрут.
     *
     * <p>Нужен голам, которые ведут моба по навигации: остаток шага назад
     * от предыдущего RANGED-состояния иначе перебивает маршрут ближнего боя.
     */
    public void clearStrafeInput() {
        this.guardianMoveControl.clearStrafe();
        this.guardianMoveControl.setKeepYaw(false); // разрешить поворот к цели
        // Сбросить курс движения: иначе stale moveYaw (например, 72,6° от
        // отступления) перебивает маршрут ближнего боя.
        this.moveYawValid = false;
        this.moveYaw = 0.0F;
        this.moveRequested = false;
        this.moveSpeed = 0.0D;
    }

    /**
     * Поворачивает моба лицом к точке и записывает горизонтальную скорость
     * в мировых координатах. Направление не зависит от текущего курса моба,
     * поэтому страж может одновременно смотреть на врага и от него отходить.
     */
    public void moveDirectly(Vec3 direction, double speed) {
        this.moveDirectly(direction, speed, true);
    }

    /**
     * Шаг с линии огня вбок: мировой вектор, скорость не режется прицеливанием.
     *
     * <p>{@link #moveDirectly} умножает скорость на
     * {@link GuardianTuning#AIM_MOVE_FACTOR} в стойке прицела — для
     * перестановки из-под союзника это превращало шаг в медленное скольжение.
     *
     * @param dirX          направление шага по X
     * @param dirZ          направление шага по Z
     * @param blocksPerTick скорость в блоках за тик
     */
    public void stepAsideWorld(double dirX, double dirZ, double blocksPerTick) {
        this.moveDirectly(new Vec3(dirX, 0.0D, dirZ), blocksPerTick, false);
    }

    private void moveDirectly(Vec3 direction, double speed, boolean aimSlowed) {
        if (this.isMeleeActive()) {
            return;
        }
        if (direction.lengthSqr() < 1.0E-6D) {
            return;
        }
        // Механика отключена флагом — тогда движением ведёт только ванильная
        // навигация (так сравниваем самописную физику с ванильной).
        if (!GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.CUSTOM_MOVE)) {
            return;
        }
        this.moveRequested = true;

        // Только что отбросили: не рулим движением, пока страж в воздухе.
        // Иначе горизонтальная часть отброса гасится нашей перезаписью
        // скорости, а подброс остаётся — получается «зависание» в воздухе.
        if (this.damageStunTicks > 0 && !this.onGround()) {
            return;
        }

        Vec3 target = direction.normalize();

        // --- Плавный доворот направления ---
        // Курс в градусах: направление (x, z) разворачивается в yaw по той же
        // формуле, что и у ванильного getLookAngle(): yaw = atan2(-x, z).
        float targetYaw = GuardianMoveRules.yawForDirection(target.x, target.z);
        if (!this.moveYawValid) {
            this.moveYaw = targetYaw;
            this.moveYawValid = true;
        } else {
            this.moveYaw = GuardianMoveRules.turnClamped(this.moveYaw, targetYaw);
        }
        double dirX = GuardianMoveRules.directionX(this.moveYaw);
        double dirZ = GuardianMoveRules.directionZ(this.moveYaw);

        // --- Разгон и торможение ---
        // Если страж только что стоял, первый тик даёт полную скорость: живой
        // моб отталкивается сразу, и ждать разгона нельзя — иначе отходящий
        // страж не успевает отойти от подошедшего вплотную врага (тот за это
        // время успевает подойти ещё на блок). На ходу скорость меняется плавно.
        // В стойке прицела/перезарядки цель скорости ниже, поэтому разгон и
        // торможение остаются такими же плавными, а не превращаются в рывок.
        double targetSpeed = aimSlowed ? this.combatMoveSpeed(speed) : speed;
        this.moveSpeed = GuardianMoveRules.approachSpeed(this.moveSpeed, targetSpeed);

        Vec3 delta = this.getDeltaMovement();

        if (this.isInWater()) {
            // В воде вязкость каждый тик уменьшает скорость, поэтому задаём её заново —
            // иначе страж постепенно «замирает» на месте. Небольшая тяга вверх держит
            // его на поверхности, а не на дне.
            this.setDeltaMovement(dirX * this.moveSpeed * GuardianTuning.SWIM_SPEED_FACTOR,
                    Math.max(delta.y, GuardianTuning.SWIM_BUOYANCY),
                    dirZ * this.moveSpeed * GuardianTuning.SWIM_SPEED_FACTOR);
            return;
        }

        this.setDeltaMovement(dirX * this.moveSpeed, delta.y, dirZ * this.moveSpeed);
    }

    /** Текущий сглаженный курс движения (градусы) — для диагностики. */
    public float getMoveYaw() {
        return this.moveYaw;
    }

    /** Текущая горизонтальная скорость — для диагностики. */
    public double getMoveSpeed() {
        return this.moveSpeed;
    }

    // ==================== Навигация ====================

    private double navTargetX = 0.0D;
    private double navTargetY = 0.0D;
    private double navTargetZ = 0.0D;
    private int navRetargetTimer = 0;
    /** Скорость, с которой построен текущий маршрут; NaN — маршрута ещё нет. */
    private double navSpeed = Double.NaN;

    /**
     * Задаёт точку, к которой нужно дойти.
     *
     * <p>Маршрут строит ванильная навигация: она обходит стены, ищет выход из ямы
     * и умеет подъёмы на блок. Раньше обход был самодельным (проверка одного блока
     * впереди плюс семь фиксированных углов), из-за чего страж «скользил вдоль стен»
     * и колебался между направлениями в яме.
     *
     * <p>Путь пересчитывается не каждый тик — это дорого. Только когда маршрут
     * закончился, цель сместилась заметно или подошло время планового обновления.
     */
    public void navigateTo(double x, double y, double z, double speed) {
        if (this.navRetargetTimer > 0) {
            this.navRetargetTimer--;
        }

        double dx = x - this.navTargetX;
        double dz = z - this.navTargetZ;
        // Порог намеренно большой. При отступлении точка отхода привязана к
        // движущемуся врагу, и при частом пересчёте маршрута менялись узлы пути —
        // направление шага дёргалось, и это читалось как тряска. Маршрут
        // пересчитываем по таймеру, а быстрое смещение цели учитываем только
        // тогда, когда цель ушла совсем.
        boolean targetMoved = (dx * dx + dz * dz) > 25.0D;
        // Смена скорости (вход в стойку прицела/перезарядку и выход из неё)
        // должна применяться сразу, а не через NAV_RETARGET_INTERVAL тиков:
        // иначе замедление запаздывает на полсекунды и читается как рывок.
        boolean speedChanged = Double.compare(speed, this.navSpeed) != 0;

        // Путь перестраивается по таймеру, а не «как только закончился»: на
        // короткой дистанции маршрут строился бы каждый тик (дорого).
        if (this.navRetargetTimer <= 0 || targetMoved || speedChanged) {
            long start = System.nanoTime();
            this.getNavigation().moveTo(x, y, z, speed);
            GuardianDiagnostics.addPathRebuild(System.nanoTime() - start);
            this.navTargetX = x;
            this.navTargetY = y;
            this.navTargetZ = z;
            this.navSpeed = speed;
            this.navRetargetTimer = GuardianTuning.NAV_RETARGET_INTERVAL;
        }
    }

    /**
     * Сбрасывает привязку к навигационной цели — следующий вызов построит путь заново.
     *
     * <p>Замер M4: пишем, КТО сбрасывает маршрут. Дефект D2 выглядит как
     * «маршрут есть ({@code navDone=false}), но страж стоит». Один из
     * кандидатов — голы удержания, которые зовут {@code standStill()} каждый
     * тик, а тот сбрасывает навигацию. Без записи источника это не проверить.
     *
     * <p>Запись ограничена по частоте: информативен факт «кто сбрасывает»,
     * а не количество сбросов в секунду.
     */
    public void resetNavigationTarget() {
        this.navRetargetTimer = 0;
        this.getNavigation().stop();

        if (this.level().isClientSide || !GuardianTrace.isEnabled()) {
            return;
        }
        if (!this.diagnostics.shouldLogNavReset(this.tickCount)) {
            return;
        }
        this.diagnostics.markNavResetLogged(this.tickCount);
        GuardianTrace.event(this, "сброс маршрута: " + GuardianDiagnostics.resolveNavResetCaller()
                + " | op=" + this.guardianMoveControl.getOperationName()
                + " | strafe=" + this.guardianMoveControl.isOurStepActive());
    }

    /**
     * Разворачивает тело и голову к цели. Страж всегда смотрит на врага лицом,
     * даже когда от него отступает.
     */
    public void faceTarget(LivingEntity target) {
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        double dy = target.getEyeY() - this.getEyeY();
        float desiredYaw = yawToTarget(dx, dz);

        // Последовательный поворот включаем только когда страж стоит на месте.
        // Активный strafe (в том числе отступление лицом к врагу), режим паники
        // и движение по маршруту сохраняют прежнюю схему одновременного поворота.
        boolean headFirstTurn = GuardianFacingRules.headFirstTurn(this.bodyFacesTarget,
                this.guardianMoveControl.isOurStepActive(), this.isRetreating(),
                this.getDeltaMovement().horizontalDistanceSqr());

        // Двухэтапный разворот «голова → корпус» целиком считает правило:
        // смена цели, порог старта корпуса и возврат головы к корпусу.
        GuardianFacingRules.HeadLedTurnResult turn = GuardianFacingRules.headLedTurn(
                new GuardianFacingRules.HeadLedTurnState(this.bodyYaw, this.headYaw,
                        this.headLedTurnTarget, this.headLedBodyTurnActive),
                desiredYaw, target.getUUID(), headFirstTurn);
        this.bodyYaw = turn.bodyYaw();
        this.headYaw = turn.headYaw();
        this.headLedTurnTarget = turn.targetId();
        this.headLedBodyTurnActive = turn.bodyTurnActive();

        boolean gunAiming = NpcGuns.isGun(this.getMainHandItem())
                && this.gunFacingGraceTicks > 0;
        boolean bodyOnTarget = this.bodyFacesTarget || gunAiming;

        // Голова никогда не выходит за допустимый угол относительно корпуса.
        // Отсчёт идёт от того курса, который увидит клиент: при движении по
        // маршруту корпус ведёт путь (yRot), а не доворот к цели (bodyYaw).
        // Если мерить от bodyYaw, корпус и голова на клиенте расходятся больше
        // человеческого предела, и руки разворачиваются на пол-оборота.
        // Переключение отсчёта держим по нескольким тикам: временные флаги
        // движения не должны давать разворот головы на мгновение и возврат.
        if (bodyOnTarget) {
            this.routeFacingTicks = 0;
        } else if (this.routeFacingTicks < GuardianTuning.ROUTE_FACING_GRACE_TICKS) {
            this.routeFacingTicks++;
        }
        boolean onAimCourse = bodyOnTarget
                || this.routeFacingTicks < GuardianTuning.ROUTE_FACING_GRACE_TICKS;
        float visibleBodyYaw = onAimCourse ? this.bodyYaw : this.getYRot();
        this.headYaw = GuardianFacingRules.limitedHeadYaw(this.headYaw, visibleBodyYaw,
                GuardianTuning.MAX_HEAD_YAW_OFFSET);

        // Наклон головы ведётся отдельно от yaw и ограничен по вертикали.
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float desiredPitch = GuardianFacingRules.pitchTowards(dy, horizontal,
                GuardianTuning.MAX_HEAD_PITCH);
        this.headPitch = Mth.lerp(GuardianTuning.FACE_PITCH_SPEED, this.headPitch, desiredPitch);

        if (bodyOnTarget) {
            // При strafe bodyFacesTarget уже true: сохраняем штатный курс тела.
            // На маршруте поворот остаётся прежним и не меняет вектор движения.
            this.setYRot(this.bodyYaw);
            this.yBodyRot = this.bodyYaw;
        }
        this.setYHeadRot(this.headYaw);
        this.setXRot(this.headPitch);

        this.entityData.set(DATA_HEAD_PITCH, this.headPitch);
        this.entityData.set(DATA_HEAD_YAW, this.headYaw);
        this.hasImpulse = true;
    }

    /** Плавно продвигает корпус к курсу, не меняя существующие скорости. */
    private boolean advanceBodyYaw(float desiredYaw) {
        GuardianFacingRules.YawStep step =
                GuardianFacingRules.advance(this.bodyYaw, desiredYaw, GuardianTuning.FACE_TURN_SPEED_DEG);
        this.bodyYaw = step.yaw();
        return step.snapped();
    }

    /** Плавно продвигает голову к цели с прежней скоростью. */
    private void advanceHeadYaw(float desiredYaw) {
        this.headYaw = GuardianFacingRules
                .advance(this.headYaw, desiredYaw, GuardianTuning.FACE_HEAD_SPEED_DEG)
                .yaw();
    }

    /**
     * Плавно разворачивает тело и голову к заданному курсу без цели.
     *
     * <p>Нужен на посту: страж осматривается по курсу, и доворот должен быть
     * таким же плавным, как в бою. Наклон головы сводится к нулю — на посту
     * разглядывать пол или небо нечего.
     */
    public void turnTowardsYaw(float desiredYaw) {
        this.headLedBodyTurnActive = false;
        this.headLedTurnTarget = null;
        float previousBodyYaw = this.bodyYaw;
        float previousHeadYaw = this.headYaw;

        // --- Курс тела и головы: та же плавная доводка, что и в бою ---
        this.advanceBodyYaw(desiredYaw);
        this.advanceHeadYaw(desiredYaw);
        this.headYaw = GuardianFacingRules.limitedHeadYaw(this.headYaw, this.bodyYaw,
                GuardianTuning.MAX_HEAD_YAW_OFFSET);

        // --- Наклон головы ---
        this.headPitch = Mth.lerp(GuardianTuning.FACE_PITCH_SPEED, this.headPitch, 0.0F);

        if (this.bodyFacesTarget) {
            this.setYRot(this.bodyYaw);
            this.yBodyRot = this.bodyYaw;
        }
        this.setYHeadRot(this.headYaw);
        this.setXRot(this.headPitch);
        this.entityData.set(DATA_HEAD_PITCH, this.headPitch);
        this.entityData.set(DATA_HEAD_YAW, this.headYaw);

        // Пакет поворота шлём только когда угол реально сдвинулся: на посту
        // осмотр медленный, и держать hasImpulse включённым каждый тик незачем.
        if (Math.abs(Mth.wrapDegrees(this.bodyYaw - previousBodyYaw)) > 0.05F
                || Math.abs(Mth.wrapDegrees(this.headYaw - previousHeadYaw)) > 0.05F) {
            this.hasImpulse = true;
        }
    }

    // ==================== Еда ====================

    public boolean isEating() {
        return this.eating;
    }

    /** Сколько тиков после урона нельзя рулить движением. */
    public int getDamageStunTicks() {
        return this.damageStunTicks;
    }

    // ==================== Диагностика: тонкие мосты ====================
    // Состояние и логика живут в GuardianDiagnostics. Здесь только проброс:
    // голы, детектор и команды не знают, где именно лежит диагностика.

    /** Диагностическое состояние стража. */
    public GuardianDiagnostics diagnostics() {
        return this.diagnostics;
    }

    public int getAirborneTicks() { return this.diagnostics.getAirborneTicks(); }
    public void setAirborneTicks(int ticks) { this.diagnostics.setAirborneTicks(ticks); }

    public String getTakeoffOperation() { return this.diagnostics.getTakeoffOperation(); }
    public void setTakeoffOperation(String operation) { this.diagnostics.setTakeoffOperation(operation); }

    public boolean isWasAirborne() { return this.diagnostics.isWasAirborne(); }
    public void setWasAirborne(boolean value) { this.diagnostics.setWasAirborne(value); }

    public int getLastLandingTick() { return this.diagnostics.getLastLandingTick(); }
    public void setLastLandingTick(int tick) { this.diagnostics.setLastLandingTick(tick); }

    public int getBounceCount() { return this.diagnostics.getBounceCount(); }
    public void setBounceCount(int count) { this.diagnostics.setBounceCount(count); }

    public boolean isBounceReported() { return this.diagnostics.isBounceReported(); }
    public void setBounceReported(boolean reported) { this.diagnostics.setBounceReported(reported); }

    public int getSinkingTicks() { return this.diagnostics.getSinkingTicks(); }
    public void setSinkingTicks(int ticks) { this.diagnostics.setSinkingTicks(ticks); }

    public boolean isSinkingReported() { return this.diagnostics.isSinkingReported(); }
    public void setSinkingReported(boolean reported) { this.diagnostics.setSinkingReported(reported); }

    public boolean isHangReported() { return this.diagnostics.isHangReported(); }
    public void setHangReported(boolean reported) { this.diagnostics.setHangReported(reported); }

    public boolean isPrevGroundedDiag() { return this.diagnostics.isPrevGroundedDiag(); }
    public void setPrevGroundedDiag(boolean value) { this.diagnostics.setPrevGroundedDiag(value); }

    public double getLastGroundToggleY() { return this.diagnostics.getLastGroundToggleY(); }
    public void setLastGroundToggleY(double value) { this.diagnostics.setLastGroundToggleY(value); }

    public int getLastGroundToggleTick() { return this.diagnostics.getLastGroundToggleTick(); }
    public void setLastGroundToggleTick(int tick) { this.diagnostics.setLastGroundToggleTick(tick); }

    public int getFloatHangCount() { return this.diagnostics.getFloatHangCount(); }
    public void setFloatHangCount(int count) { this.diagnostics.setFloatHangCount(count); }

    public double getAirborneYSpan() { return this.diagnostics.getAirborneYSpan(); }
    public void setAirborneYSpan(double value) { this.diagnostics.setAirborneYSpan(value); }

    public boolean isFloatHangReported() { return this.diagnostics.isFloatHangReported(); }
    public void setFloatHangReported(boolean reported) { this.diagnostics.setFloatHangReported(reported); }

    public void pushMotionTrail(boolean grounded, double y, double vy,
                                float zza, float xxa, boolean jumping, int opOrdinal,
                                int stunTicks, boolean horizontalCollision) {
        this.diagnostics.pushMotionTrail(grounded, y, vy, zza, xxa, jumping, opOrdinal,
                stunTicks, horizontalCollision);
    }

    public boolean hasMotionTrail() { return this.diagnostics.hasMotionTrail(); }
    public String describeMotionTrail() { return this.diagnostics.describeMotionTrail(); }
    public void clearMotionTrail() { this.diagnostics.clearMotionTrail(); }

    public void dumpSnapshot(String reason) { this.diagnostics.dumpSnapshot(this, reason); }

    public String getJumpSource() { return this.diagnostics.getJumpSource(); }
    public int getJumpCount() { return this.diagnostics.getJumpCount(); }
    public void setJumpCount(int count) { this.diagnostics.setJumpCount(count); }
    public void setLastJumpTick(int tick) { this.diagnostics.setLastJumpTick(tick); }
    public int getJumpingStreak() { return this.diagnostics.getJumpingStreak(); }
    public void setJumpingStreak(int ticks) { this.diagnostics.setJumpingStreak(ticks); }
    public boolean isJumpingStreakReported() { return this.diagnostics.isJumpingStreakReported(); }
    public void setJumpingStreakReported(boolean reported) {
        this.diagnostics.setJumpingStreakReported(reported);
    }

    /** Значение флага {@code jumping} — только для диагностики. */
    public boolean isJumpFlagSet() {
        return this.jumping;
    }

    /** Держит ли MoveControl курс тела при шаге — только для снимка. */
    public boolean isKeepYawOn() {
        return this.guardianMoveControl.isKeepYawOn();
    }

    public int getKnockbackHangTicks() { return this.diagnostics.getKnockbackHangTicks(); }
    public void setKnockbackHangTicks(int ticks) { this.diagnostics.setKnockbackHangTicks(ticks); }
    public double getAirPhaseStartY() { return this.diagnostics.getAirPhaseStartY(); }
    public void setAirPhaseStartY(double y) { this.diagnostics.setAirPhaseStartY(y); }
    public double getAirPhaseMaxY() { return this.diagnostics.getAirPhaseMaxY(); }
    public void setAirPhaseMaxY(double y) { this.diagnostics.setAirPhaseMaxY(y); }
    public boolean isKnockbackReported() { return this.diagnostics.isKnockbackReported(); }
    public void setKnockbackReported(boolean reported) {
        this.diagnostics.setKnockbackReported(reported);
    }

    public String getBlockBelowName() { return this.diagnostics.getBlockBelowName(this); }
    public double getHeightAboveBlock() { return this.diagnostics.getHeightAboveBlock(this); }
    public String describePathEnd() { return this.diagnostics.describePathEnd(this); }
    public boolean isPathExhausted() { return this.diagnostics.isPathExhausted(this); }
    public String describePostHitDisplacement() {
        return this.diagnostics.describePostHitDisplacement(this);
    }
    public String describeAttackCounters() { return this.diagnostics.describeAttackCounters(); }
    public int getShotsFired() { return this.diagnostics.getShotsFired(); }
    public int getArrowsHit() { return this.diagnostics.getArrowsHit(); }
    public float getDamageDealt() { return this.diagnostics.getDamageDealt(); }

    /** Идёт ли сейчас отступление от врага. */
    public boolean isRetreating() {
        return this.retreating;
    }

    public void setRetreating(boolean retreating) {
        this.retreating = retreating;
    }

    public void setEating(boolean eating) {
        this.eating = eating;
        this.eatPulse = eating ? GuardianTuning.EAT_PULSE_TIMEOUT_TICKS : 0;
    }

    /**
     * Продлить «пульс» еды на этот тик.
     *
     * <p>Вызывается голом еды каждый его тик. Пока гол тикает — флаг еды
     * живёт; как только тики прекратились (гол остановлен, сущность выгружена
     * или мир перезагружен), пульс истекает и состояние еды снимает сторож в
     * {@link #tickCountdowns()}.
     */
    public void pulseEating() {
        this.eating = true;
        this.eatPulse = GuardianTuning.EAT_PULSE_TIMEOUT_TICKS;
    }

    public int getBreadCooldown() {
        return this.breadCooldown;
    }

    public void setBreadCooldown(int cooldown) {
        this.breadCooldown = cooldown;
    }

    // ==================== Звук и атака ====================

    @Override
    public void swing(net.minecraft.world.InteractionHand hand) {
        super.swing(hand);
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND
                && this.isMeleeActive()) {
            this.diagnostics.countSwing();
            this.playSwordSwingSound();
        }
    }

    private void playSwordSwingSound() {
        if (this.swingSoundCooldown > 0) return;
        this.swingSoundCooldown = 8;
        this.playSound(SoundEvents.IRON_GOLEM_ATTACK, 0.6F,
                1.0F / (this.getRandom().nextFloat() * 0.4F + 0.8F));
    }

    @Override
    public boolean doHurtTarget(Entity entityIn) {
        boolean flag = super.doHurtTarget(entityIn);
        if (this.isMeleeActive()) {
            // Считаем ПОПЫТКУ, а не только успех: если урон не прошёл
            // (неуязвимость, щит, имунность), flag = false, но удар был.
            this.diagnostics.countHit();
        }
        if (flag && this.isMeleeActive()) {
            this.playSound(SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1.0F, 1.0F);
            GuardianTrace.event(this, "удар мечом");
        }
        return flag;
    }

    /**
     * Страж получил урон.
     *
     * <p>Несколько тиков после удара мы не рулим движением: наша система
     * ежетиково перезаписывает горизонтальную скорость, и она гасит
     * отбрасывание, тогда как вертикальный подброс остаётся — из-за этого
     * страж «зависал» в воздухе после попадания.
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt) {
            this.damageStunTicks = 3;
            // Замер M8: запоминаем точку удара, чтобы потом посчитать, сдвинулся
            // ли страж вообще. Снимок показывает только текущую позицию и на
            // вопрос «он пытался выйти или зафиксирован» не отвечает.
            this.diagnostics.noteHurt(this);
            // Сводка по нагрузке сервера в момент удара (если включён /sp_perf on).
            if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
                GuardianDiagnostics.onHurt(serverLevel, this, source, amount);
            }
        }
        return hurt;
    }

    // ==================== Сохранение ====================

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (!getBackWeapon().isEmpty()) tag.put("BackWeapon", getBackWeapon().save(new CompoundTag()));
        tag.putInt("CrossbowCharge", this.crossbowChargeTime);
        tag.putInt("HelpScreamCooldown", this.helpScreamCooldown);
        tag.putInt("BreadCooldown", this.breadCooldown);
        // «Еда» намеренно НЕ сохраняется: состояние голов не сериализуется,
        // поэтому после загрузки активного гола еды нет. Восстановленный флаг
        // означал бы «навсегда застыл с хлебом». Гол запустится заново сам,
        // если здоровье всё ещё ниже порога.
        tag.putInt("RallyTimer", this.rallyTimer);
        tag.putBoolean("Standoff", this.standoffReached);
        if (this.standoffAnchor != null) {
            tag.putBoolean("HasStandoffAnchor", true);
            tag.putDouble("StandoffX", this.standoffAnchor.x);
            tag.putDouble("StandoffY", this.standoffAnchor.y);
            tag.putDouble("StandoffZ", this.standoffAnchor.z);
        } else {
            tag.putBoolean("HasStandoffAnchor", false);
        }

        if (this.rallyPoint != null) {
            tag.putBoolean("HasRally", true);
            tag.putInt("RallyX", this.rallyPoint.getX());
            tag.putInt("RallyY", this.rallyPoint.getY());
            tag.putInt("RallyZ", this.rallyPoint.getZ());
        } else {
            tag.putBoolean("HasRally", false);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(BACK_WEAPON, ItemStack.of(tag.getCompound("BackWeapon")));
        this.crossbowChargeTime = tag.getInt("CrossbowCharge");
        this.helpScreamCooldown = tag.getInt("HelpScreamCooldown");
        this.breadCooldown = tag.getInt("BreadCooldown");
        this.rallyTimer = tag.getInt("RallyTimer");
        this.standoffReached = tag.getBoolean("Standoff");
        if (tag.getBoolean("HasStandoffAnchor")) {
            this.standoffAnchor = new Vec3(tag.getDouble("StandoffX"),
                    tag.getDouble("StandoffY"), tag.getDouble("StandoffZ"));
        } else {
            this.standoffAnchor = null;
        }

        if (tag.getBoolean("HasRally")) {
            this.rallyPoint = new BlockPos(tag.getInt("RallyX"), tag.getInt("RallyY"), tag.getInt("RallyZ"));
        } else {
            this.rallyPoint = null;
        }
    }

    // ==================== Характеристики ====================

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.FOLLOW_RANGE, 16.0D)
                .add(Attributes.ATTACK_DAMAGE, 3.0D);
    }

    @SuppressWarnings("deprecation")
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, net.minecraft.world.DifficultyInstance difficulty,
                                        MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData,
                                        @Nullable CompoundTag dataTag) {
        this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
        // Скин выбирается один раз при первичном появлении и сохраняется в NBT.
        // Рост назначается следом: диапазон зависит от уже установленного пола.
        // Имя назначается последним: набор имён зависит от пола.
        if (!this.level().isClientSide && dataTag == null) {
            this.rollRandomSkin();
            this.rollRandomScale();
            this.ensureName();
        }
        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData, dataTag);
    }
}
