package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.config.GuardianFeatureFlags;
import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.debug.GuardianTrace;
import com.phian404.survivalpoints.entity.rules.GuardianLaneRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Бой на расстоянии и ответ на зов о помощи.
 *
 * <p>Работает ТОЛЬКО в состоянии {@link BaseGuardianEntity.GuardianState#RANGED}.
 * Два режима:
 * <ul>
 *   <li><b>Сбор</b> — страж принял призыв союзника и идёт к точке сбора.</li>
 *   <li><b>Бой</b> — страж один раз сближается до рабочей дистанции, занимает
 *       <b>рубеж</b> и больше за врагом не идёт: если враг подошёл слишком близко —
 *       отходит на занятую позицию, если отошёл далеко — стоит и стреляет.
 *       Разворот тела всегда лицом к врагу.</li>
 * </ul>
 *
 * <p>Движение — ванильное:
 * <ul>
 *   <li><b>Сближение</b> — маршрут ({@code navigation.moveTo}): тело ведёт путь,
 *       голка смотрит на врага;</li>
 *   <li><b>Отход</b> — шаг назад относительно курса тела ({@code MoveControl.strafe}):
 *       страж пятится, оставаясь лицом к врагу;</li>
 *   <li><b>Стоять на рубеже</b> — вход движения обнуляется, страж стоит.</li>
 * </ul>
 */
public class GuardianRangedAttackGoal extends Goal {

    private final BaseGuardianEntity guardian;
    private LivingEntity target;

    /** Цель, для которой страж уже выходил на рабочий рубеж. */
    private LivingEntity standoffTarget;

    /** Сколько тиков подряд на занятом рубеже нет линии огня. */
    private int blindTicks;

    /** Тики текущей попытки отхода и дистанция на её начало. */
    private int retreatTicks;
    private double retreatStartDistance;

    /**
     * Цель, от которой отход признан безнадёжным: она быстрее, дистанция
     * не растёт. От такой страж не пятится, а встаёт и ведёт огонь.
     */
    private LivingEntity hopelessTarget;

    /** Сколько тиков союзник стоит на линии огня. */
    private int laneBlockedTicks;

    /** Пауза перед следующей попыткой сдвига, если линия так и не освободилась. */
    private int laneRetryTicks;

    /** Остаток текущего шага вбок и его сторона. */
    private int laneStepTicks;
    private GuardianLaneRules.Side laneStepSide = GuardianLaneRules.Side.NONE;

    public GuardianRangedAttackGoal(BaseGuardianEntity guardian) {
        this.guardian = guardian;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        // Дальний бой — это «есть цель и это не ближний бой». Меч-гол забирает
        // цель себе на близкой дистанции (и уступает крипера), поэтому явная
        // проверка дистанции здесь не нужна: порядок регистрации решает (К1/К2).
        this.target = this.guardian.getTarget();
        if (this.target == null || !this.target.isAlive()) {
            return false;
        }
        if (!this.guardian.isAlive()) {
            return false;
        }
        return this.guardian.isPanicking() || !this.guardian.isMeleeActive();
    }

    @Override
    public boolean canContinueToUse() {
        // Гол обязан сверяться с целью сущности, а не только со своей ссылкой.
        // BaseGuardianEntity сбрасывает цель, когда та ушла из виду или слишком
        // далеко (validateTarget). Раньше гол этого не замечал: оставался
        // запущенным со старой целью, каждый тик держал рубеж и обнулял
        // маршрут. Страж замирал, оружие не поднималось (getTarget() уже null),
        // и выстрелов не было ни по старой цели, ни по новой.
        return this.target != null && this.target == this.guardian.getTarget()
                && this.target.isAlive()
                && this.guardian.isAlive()
                && (this.guardian.isPanicking() || !this.guardian.isMeleeActive());
    }

    @Override
    public void start() {
        this.guardian.resetNavigationTarget();
        this.blindTicks = 0;
        this.retreatTicks = 0;
        this.retreatStartDistance = 0.0D;
        this.laneBlockedTicks = 0;
        this.laneRetryTicks = 0;
        this.laneStepTicks = 0;
        this.laneStepSide = GuardianLaneRules.Side.NONE;
        if (this.hopelessTarget != this.target) {
            this.hopelessTarget = null;
        }
        // Флаг рабочего рубежа намеренно НЕ сбрасывается здесь: гол перезапускается
        // при каждом переходе MELEE ↔ RANGED, и сброс в этом месте возвращал
        // качели «приблизился — отошёл — приблизился». Рубеж сбрасывается только
        // при смене цели, уходе в панику и потере цели — см. BaseGuardianEntity.
    }

    @Override
    public void stop() {
        if (this.target != null && this.guardian.isAlive()
                && this.guardian.getTarget() != this.target) {
            GuardianTrace.event(this.guardian, "цель потеряна — выхожу из боя");
        }
        this.guardian.getNavigation().stop();
        this.guardian.standStill();
        this.laneBlockedTicks = 0;
        this.laneStepTicks = 0;
        this.laneStepSide = GuardianLaneRules.Side.NONE;
    }

    /**
     * Гол должен тикать каждый тик (20 Гц), а не через тик (10 Гц).
     *
     * <p>Ванильный {@code Mob.serverAiStep()} тикает голы полностью только на
     * чётных тиках, а на нечётных — только те, у которых
     * {@code requiresUpdateEveryTick() == true}. Без этого сближение, отход и
     * смена режима внутри гола обновлялись бы вдвое реже: движение шло рывками,
     * а реакция на приблизившегося врага запаздывала до 2 тиков.
     */
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.target == null || this.target != this.guardian.getTarget()) {
            return;
        }

        // --- Режим сбора: идём к точке, где звал союзник ---
        if (this.guardian.hasRallyPoint()) {
            BlockPos point = this.guardian.getRallyPoint();
            if (point != null) {
                double dx = point.getX() + 0.5D - this.guardian.getX();
                double dz = point.getZ() + 0.5D - this.guardian.getZ();
                double distSq = dx * dx + dz * dz;

                if (distSq > GuardianTuning.RALLY_ARRIVE_DISTANCE * GuardianTuning.RALLY_ARRIVE_DISTANCE) {
                    this.guardian.followPath(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D,
                            GuardianTuning.RALLY_SPEED);
                    return;
                }

                // Дошли — призыв выполнен, дальше работаем с целью.
                this.guardian.clearRally();
            }
        }

        // --- Бой на расстоянии ---
        double distance = this.guardian.distanceTo(this.target);

        // Смена цели — новый бой, рабочий рубеж достигается заново.
        if (this.standoffTarget != this.target) {
            this.standoffTarget = this.target;
            this.guardian.resetStandoff();
            this.blindTicks = 0;
        }

        boolean standoffEnabled = GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.STANDOFF);

        // Линия огня проверяется один раз за тик: от неё зависит и поза оружия
        // (BaseGuardianEntity.updateWeaponRaised), и решение занять рубеж.
        boolean visible = this.guardian.getSensing().hasLineOfSight(this.target);

        // Дежурный на вышке ведёт огонь с настила: и сближение, и пятящийся
        // отход увели бы его с поста. Меч-гол ближнего боя этим не отключён —
        // он перехватывает врага, который поднялся на вышку.
        if (this.guardian.isOnTowerDuty()) {
            this.holdPosition();
            return;
        }

        if (standoffEnabled && !this.guardian.isStandoffReached() && visible
                && distance < GuardianTuning.RETREAT_STOP_DISTANCE
                && this.target != this.hopelessTarget) {
            // Бой начался ближе безопасной дистанции: сначала отходим на неё,
            // и только потом поднимаем оружие (updateWeaponRaised не даёт
            // прицеливаться во время этого отхода). Иначе страж целился
            // вплотную к криперу и не успевал отойти.
            //
            // От цели, признанной безнадёжной, не пятимся и здесь: иначе
            // упёршийся в стену страж каждые RETREAT_PROGRESS_TICKS заново
            // начинал отход и весь бой стоял с опущенным оружием, пока его били.
            this.blindTicks = 0;
            this.retreatFromTarget();
            return;
        }

        if (standoffEnabled && this.guardian.isStandoffReached()) {
            // Рубеж занят. Сближаться больше НЕЛЬЗЯ — именно это и давало
            // «приблизился — отошёл — приблизился»: стоило врагу отойти, и страж
            // снова к нему подходил. Теперь сближение бывает ровно один раз.
            //
            // Но отступать страж по-прежнему должен: если враг подошёл слишком
            // близко — пятится, сохраняя дистанцию (лицом к врагу, стреляя).
            if (this.shouldRetreat(distance)) {
                this.blindTicks = 0;
                this.retreatFromTarget();
                return;
            }
            if (!visible) {
                // Рубеж есть, а цели не видно: оружие не поднимается и выстрелов
                // не будет. Несколько тиков ждём (цель нырнула за укрытие на
                // мгновение), потом рубеж сдаём и выходим из-за препятствия.
                // Паника не двигает рубеж: паникующий страж не идёт на врага.
                if (this.guardian.isPanicking()) {
                    this.holdPosition();
                    return;
                }
                this.blindTicks++;
                if (this.blindTicks < GuardianTuning.STANDOFF_BLIND_TICKS) {
                    this.holdPosition();
                    return;
                }
                GuardianTrace.event(this.guardian, "рубеж без линии огня — меняю позицию");
                this.guardian.resetStandoff();
                this.blindTicks = 0;
                // Рубеж сдан — проваливаемся к сближению ниже.
            } else {
                this.blindTicks = 0;
                if (this.stepAsideForAlly()) {
                    return;
                }
                this.holdPosition();
                return;
            }
        }

        if (standoffEnabled && !visible && !this.guardian.isPanicking()) {
            // Рабочий рубеж ещё не занят, а цели не видно: занимать его здесь
            // нельзя — страж замер бы слепым. Сближаемся по маршруту, пока цель
            // не появится в поле зрения, и только потом встаём на рубеж.
            this.guardian.followPath(this.target.getX(), this.target.getY(), this.target.getZ(),
                    GuardianTuning.ADVANCE_SPEED);
            return;
        }

        if (!NpcGuns.isGun(this.guardian.getMainHandItem())
                && distance > GuardianTuning.IDEAL_MAX_DISTANCE) {
            // Ещё не вышли на рабочую дистанцию — сближаемся по маршруту.
            // Это происходит один раз за бой: дальше страж держит занятую
            // позицию и не лезет обратно, даже если враг отошёл.
            // С оружием TaCZ сближение отключено совсем: ствол достаёт
            // заметно дальше, чем рубеж, и подходить незачем.
            this.guardian.followPath(this.target.getX(), this.target.getY(), this.target.getZ(),
                    GuardianTuning.ADVANCE_SPEED);
            return;
        }

        // Дошли до рабочей дистанции — занимаем рубеж и запоминаем его точку.
        if (standoffEnabled) {
            this.guardian.setStandoffReached(this.guardian.position());
            GuardianTrace.event(this.guardian, "занял рубеж");
        }
        if (this.stepAsideForAlly()) {
            return;
        }
        this.holdPosition();
    }

    /**
     * Стоять на месте: обнуляем вход движения и гасим навигацию.
     *
     * <p>Навигацию обязательно сбрасываем: иначе маршрут (а с ним прыжки
     * ванильного MoveControl) продолжает вести стража по старой цели.
     */
    private void holdPosition() {
        this.guardian.setRetreating(false);
        this.guardian.standStill();
    }

    /**
     * Короткий шаг вбок, если союзник стоит на линии огня.
     *
     * <p>Пока союзник не мешает, счётчик молчит. Как только линия перекрыта
     * дольше {@link GuardianTuning#ALLY_LANE_DELAY_TICKS}, страж делает один
     * шаг в ту сторону, где линия свободна, и дальше не двигается: повторный
     * шаг возможен только после паузы
     * {@link GuardianTuning#ALLY_LANE_RETRY_TICKS}. Выбор стороны — чистое
     * правило {@link GuardianLaneRules#chooseSide}: при свободных обеих
     * сторонах шаг всё равно делается (в сторону дальше от союзника), и
     * пропускается только когда перекрыты обе.
     *
     * @return {@code true} — этот тик занят шагом вбок
     */
    private boolean stepAsideForAlly() {
        if (this.laneRetryTicks > 0) {
            this.laneRetryTicks--;
        }
        if (this.laneStepTicks > 0) {
            this.laneStepTicks--;
            // Шаг закончен, когда линия свободна или отведённые тики вышли.
            // Раньше страж докручивал все тики и проезжал мимо точки.
            if (this.laneStepTicks == 0
                    || !this.guardian.isShotLaneBlockedByAlly(this.target)) {
                this.laneStepTicks = 0;
                this.laneRetryTicks = GuardianTuning.ALLY_LANE_RETRY_TICKS;
                GuardianTrace.event(this.guardian, "линия огня свободна — шаг закончен");
                return false;
            }
            this.guardian.stepAsideOfTarget(this.target, this.laneStepSide,
                    GuardianTuning.ALLY_LANE_STEP_SPEED);
            return true;
        }

        if (!this.guardian.isShotLaneBlockedByAlly(this.target)) {
            this.laneBlockedTicks = 0;
            return false;
        }

        this.laneBlockedTicks++;
        if (this.laneBlockedTicks < GuardianTuning.ALLY_LANE_DELAY_TICKS
                || this.laneRetryTicks > 0) {
            return false;
        }

        this.laneBlockedTicks = 0;
        GuardianLaneRules.Side side = this.guardian.startLaneStep(this.target);
        if (side == GuardianLaneRules.Side.NONE) {
            // Нет ни свободной, ни достижимой стороны: стоим, пробуем позже.
            this.laneRetryTicks = GuardianTuning.ALLY_LANE_RETRY_TICKS;
            GuardianTrace.event(this.guardian,
                    "союзник на линии огня — уходить некуда, жду");
            return false;
        }
        this.laneStepSide = side;
        this.laneStepTicks = GuardianTuning.ALLY_LANE_STEP_TICKS;
        GuardianTrace.event(this.guardian,
                "союзник на линии огня — иду " + side.name().toLowerCase());
        this.guardian.stepAsideOfTarget(this.target, side,
                GuardianTuning.ALLY_LANE_STEP_SPEED);
        return true;
    }

    /**
     * Отступать ли сейчас.
     *
     * <p>Гистерезис: начать отход — на близкой дистанции, прекратить — только
     * когда враг отошёл заметно дальше. Без гистерезиса страж дёргался туда-сюда
     * у самой границы: отступил на метр, вернулся к рубежу, снова отошёл.
     */
    private boolean shouldRetreat(double distance) {
        if (this.target == this.hopelessTarget) {
            // От такой цели уже не оторваться: пока она не отпустила сама,
            // отход только тратит бой — стреляем с места.
            if (distance >= GuardianTuning.RETREAT_STOP_DISTANCE) {
                this.hopelessTarget = null;
            } else {
                return false;
            }
        }
        if (this.guardian.isRetreating()) {
            return distance < GuardianTuning.RETREAT_STOP_DISTANCE;
        }
        return distance < GuardianTuning.RETREAT_START_DISTANCE;
    }

    /**
     * Отход от подошедшего вплотную врага.
     *
     * <p>Пятится страж ОТ врага (лицом к нему): шаг назад относительно курса
     * тела. Отход непрерывный, поэтому пятится плавно.
     *
     * <p>Конец отхода задаёт только текущая дистанция до цели
     * ({@link GuardianTuning#RETREAT_STOP_DISTANCE}): предел от старого якоря
     * рубежа не считается, иначе после прошлых отходов страж упирался
     * в невидимую стену, не дойдя до безопасной дистанции.
     */
    private void retreatFromTarget() {
        double distance = this.guardian.distanceTo(this.target);
        if (!this.guardian.isRetreating()) {
            // Новая попытка: запоминаем, откуда начали.
            this.retreatTicks = 0;
            this.retreatStartDistance = distance;
        }
        if (++this.retreatTicks >= GuardianTuning.RETREAT_PROGRESS_TICKS) {
            if (distance - this.retreatStartDistance < GuardianTuning.RETREAT_PROGRESS_DISTANCE) {
                // Цель быстрее: отход не даёт прироста. Встаём и стреляем —
                // вместо бесконечного пячения спиной без единого выстрела.
                this.hopelessTarget = this.target;
                GuardianTrace.event(this.guardian, "отход без прироста дистанции — держу рубеж");
                this.holdPosition();
                return;
            }
            this.retreatTicks = 0;
            this.retreatStartDistance = distance;
        }
        this.guardian.setRetreating(true);

        if (this.guardian.horizontalCollision) {
            // Упёрлись в стену — идём в обход по маршруту.
            Vec3 away = this.guardian.position().subtract(this.target.position());
            if (away.lengthSqr() < 1.0E-6D) {
                this.holdPosition();
                return;
            }
            Vec3 fleePoint = this.guardian.position().add(away.normalize().scale(2.0D));
            this.guardian.followPath(fleePoint.x, this.guardian.getY(), fleePoint.z,
                    GuardianTuning.RETREAT_SPEED);
            return;
        }

        if (GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.CUSTOM_MOVE)) {
            // Старая самодельная физика — оставлена только для сравнения
            // с ванильным движением (A/B по флагу CUSTOM_MOVE).
            Vec3 away = this.guardian.position().subtract(this.target.position());
            if (away.lengthSqr() > 1.0E-6D) {
                this.guardian.moveDirectly(away.normalize(), GuardianTuning.RETREAT_SPEED);
            }
            return;
        }
        this.guardian.strafeWithSpeed(-1.0F, 0.0F, GuardianTuning.RETREAT_SPEED);
    }
}
